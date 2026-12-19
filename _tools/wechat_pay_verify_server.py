# -*- coding: utf-8 -*-
"""
门店微信充值「真实链路」验证页服务端
------------------------------------------------
用途：验证微信 V2 回调 → 验签 → 幂等抢占 → 同一事务加余额 + 写 lc_quota_topup 台账
做法：本地起 HTTP 服务，页面展示 recruit 码，JS 每 3 秒拉 /status，
     /status 由本进程 ssh 到生产查库，返回订单状态 + 台账 + 账本校验。
"""
import io, os, re, json, time, threading, subprocess, http.server, socketserver
import qrcode
from qrcode.image.svg import SvgPathImage

ORDER_NO   = "LC1793107657119500A8521"
PURCHASE_ID = 6
CODE_URL   = "weixin://wxpay/bizpayurl?pr=5QQN85iMA4n4hVJu"
AMOUNT_FEN = 1
TOKENS     = 100
PORT       = 8765

SSH_KEY = os.path.expanduser("~/.ssh/lenscabin_5366_key")
SSH_OPTS = [
    "-i", SSH_KEY, "-p", "5366",
    "-o", "HostKeyAlgorithms=+ssh-rsa",
    "-o", "PubkeyAcceptedAlgorithms=+ssh-rsa",
    "-o", "KexAlgorithms=+diffie-hellman-group1-sha1",
    "-o", "StrictHostKeyChecking=no",
    "-o", "BatchMode=yes",
]
HOST = "root@121.229.160.2"

# 远端一次性脚本：把所有要查的指标在一个 SQL 里吐完，减少往返
REMOTE_SQL = r"""
PW=$(sed -n '1p' /root/mysql_pw_20261022.txt | awk '{print $NF}')
mysql -ulenscabin_com -p$PW lenscabin_com -N -B -e "
SELECT id,payment_status FROM lc_store_quota_purchase WHERE id=__PID__;
SELECT id,quota_type,amount,channel,status,operator FROM lc_quota_topup WHERE payment_ref='__ORDER__';
SELECT balance FROM lc_store_quota_model WHERE store_id=1;
SELECT (SELECT COALESCE(SUM(amount),0) FROM lc_quota_topup WHERE store_id=1 AND quota_type='MODEL' AND status='EFFECTIVE')
     - (SELECT COALESCE(SUM(model_tokens),0) FROM lc_quota_consumption WHERE store_id=1 AND quota_type='MODEL');
SELECT (SELECT COALESCE(SUM(amount),0) FROM lc_quota_topup WHERE store_id=1 AND quota_type='TRYON' AND status='EFFECTIVE')
     - (SELECT COALESCE(SUM(tryon_count),0) FROM lc_quota_consumption WHERE store_id=1 AND quota_type='TRYON');
SELECT balance FROM lc_store_quota_tryon WHERE store_id=1;
" 2>/dev/null
"""
_remote_ready = threading.Event()


def push_remote_script():
    """把远端查询脚本推上去，之后每次轮询只需一次 ssh 往返"""
    sql = REMOTE_SQL.replace("__PID__", str(PURCHASE_ID)).replace("__ORDER__", ORDER_NO)
    # ⚠ 本机是 Windows，源码行尾是 CRLF；推到 Linux 会变成 "\r: command not found"（老规矩 3）
    sql = sql.replace("\r\n", "\n").replace("\r", "")
    # ⚠ 必须用二进制写 stdin：text=True 在 Windows 上会把 \n 反向翻译成 \r\n，上面的清理白做
    p = subprocess.run(["ssh"] + SSH_OPTS + [HOST, "cat > /tmp/_paycheck.sh"],
                       input=sql.encode("utf-8"), capture_output=True)
    if p.returncode != 0:
        print("[push] FAILED:", p.stderr[-300:], flush=True)
    else:
        print("[push] remote script ready", flush=True)
    _remote_ready.set()


def remote_query():
    p = subprocess.run(["ssh"] + SSH_OPTS + [HOST, "bash /tmp/_paycheck.sh"],
                       capture_output=True, text=True, encoding="utf-8", timeout=30)
    return p.stdout


_cache = {"ts": 0.0, "data": None}
_cache_lock = threading.Lock()


def build_status(force=False):
    """查库并组装状态；3 秒内复用缓存，避免轮询把 SSH 打死"""
    now = time.time()
    with _cache_lock:
        if not force and _cache["data"] and now - _cache["ts"] < 2.5:
            return _cache["data"]

    try:
        out = remote_query()
        lines = [l for l in out.strip().split("\n") if l.strip()]
        (pid, pay_status) = lines[0].split("\t") if lines else ("?", "?")
        topup = None
        if len(lines) > 1:
            parts = lines[1].split("\t")
            if len(parts) >= 6:
                topup = dict(zip(
                    ["id", "quotaType", "amount", "channel", "status", "operator"], parts[:6]))
        model_balance    = lines[2] if len(lines) > 2 else "?"
        model_calc       = lines[3] if len(lines) > 3 else "?"
        tryon_calc       = lines[4] if len(lines) > 4 else "?"
        tryon_balance    = lines[5] if len(lines) > 5 else "?"
        model_ok = (model_calc == model_balance) and model_calc != "?"
        tryon_ok = (tryon_calc == tryon_balance) and tryon_calc != "?"
        paid = (pay_status == "PAID")
        data = {
            "ok": True, "paid": paid, "payStatus": pay_status,
            "purchaseId": pid, "topup": topup,
            "model": {"calc": model_calc, "balance": model_balance, "ok": model_ok},
            "tryon": {"calc": tryon_calc, "balance": tryon_balance, "ok": tryon_ok},
            "checkedAt": time.strftime("%H:%M:%S"),
        }
    except Exception as e:
        data = {"ok": False, "error": "%s: %s" % (type(e).__name__, e)}

    with _cache_lock:
        _cache["ts"] = time.time()
        _cache["data"] = data
    return data


def render_qr_svg():
    qr = qrcode.QRCode(error_correction=qrcode.constants.ERROR_CORRECT_M, box_size=10, border=2)
    qr.add_data(CODE_URL)
    qr.make(fit=True)
    img = qr.make_image(image_factory=SvgPathImage)
    buf = io.BytesIO()
    img.save(buf)
    svg = buf.getvalue().decode("utf-8")
    # 去掉自带的宽高，交给 CSS 控制
    svg = re.sub(r'\s(width|height)="[^"]*"', '', svg, count=2)
    return svg


QR_SVG = None

PAGE = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>LensCabin 门店充值 · 真实链路 1 分钱验证</title>
<style>
  *{box-sizing:border-box}
  body{margin:0;background:#f4f6f9;color:#1f2937;
       font-family:"PingFang SC","Microsoft YaHei",system-ui,-apple-system,sans-serif;
       display:flex;align-items:center;justify-content:center;min-height:100vh;padding:24px}
  .card{background:#fff;border-radius:16px;box-shadow:0 8px 32px rgba(0,0,0,.10);
        padding:32px 40px;max-width:520px;width:100%;text-align:center}
  h1{font-size:19px;margin:0 0 6px;font-weight:600}
  .sub{color:#6b7280;font-size:13px;margin-bottom:20px}
  .price{font-size:44px;font-weight:700;color:#e11d48;line-height:1.1;margin:8px 0 2px}
  .price small{font-size:18px;font-weight:600}
  .desc{color:#4b5563;font-size:13px;margin-bottom:20px}
  .qrbox{background:#fff;border:1px solid #e5e7eb;border-radius:12px;padding:14px;
         display:inline-block;margin-bottom:6px}
  .qrbox svg{display:block;width:240px;height:240px}
  .tip{font-size:13px;color:#6b7280;margin:12px 0 18px}
  .tip b{color:#111827}
  #status{padding:12px 14px;border-radius:10px;font-size:13px;line-height:1.7;text-align:left;
          background:#f9fafb;border:1px solid #e5e7eb;color:#374151}
  #status.paid{background:#ecfdf5;border-color:#10b981;color:#065f46}
  #status.fail{background:#fef2f2;border-color:#ef4444;color:#991b1b}
  .kv{display:flex;justify-content:space-between;gap:12px}
  .kv span:first-child{color:#6b7280}
  .kv span:last-child{font-family:ui-monospace,Consolas,monospace;font-weight:600}
  .mono{font-family:ui-monospace,Consolas,monospace;font-size:12px;color:#6b7280;
        margin-top:14px;word-break:break-all}
  .dot{display:inline-block;width:7px;height:7px;border-radius:50%;background:#9ca3af;
       margin-right:6px;vertical-align:middle}
  .pulse{background:#10b981;animation:p 1.2s infinite}
  @keyframes p{0%,100%{opacity:1}50%{opacity:.3}}
</style>
</head>
<body>
<div class="card">
  <h1>门店充值 · 真实链路验证</h1>
  <div class="sub">LensCabin 额度双账本 · QUOTA-LEDGER-001</div>

  <div class="price"><small>¥</small>0.01</div>
  <div class="desc">模型 Token × 100（单价 ¥0.0001，由服务端按定价表计算）</div>

  <div class="qrbox">__QR__</div>
  <div class="tip">请用 <b>微信 App「扫一扫」</b> 扫码支付</div>

  <div id="status"><span class="dot"></span>正在连接…</div>

  <div class="mono">
    订单号 __ORDER__<br>
    购买记录 #__PID__ · 门店1/工厂1 · total_fee=1 分<br>
    回调 https://saas.lenscabin.com/api/wechat-pay/callback
  </div>
</div>
<script>
const el = document.getElementById('status');
let paid = false;
function row(k, v){ return '<div class="kv"><span>'+k+'</span><span>'+v+'</span></div>'; }
async function poll(){
  try{
    const r = await fetch('/status?t=' + Date.now()).then(x=>x.json());
    if(!r.ok){ el.className='fail'; el.textContent='查库失败：'+r.error; return; }
    if(r.paid){
      paid = true;
      el.className = 'paid';
      let h = '<span class="dot pulse"></span><b>支付成功，额度已入账</b>';
      h += row('购买单状态', r.payStatus);
      if(r.topup){
        h += row('台账ID', '#'+r.topup.id);
        h += row('channel', r.topup.channel);
        h += row('入账数量', r.topup.amount + ' token');
        h += row('台账状态', r.topup.status);
      } else {
        h += row('台账', '未找到（异常！）');
      }
      h += row('MODEL 账本', (r.model.ok?'✅ OK':'❌ 不符') + '  ∑充值−∑消耗=' + r.model.calc + ' / balance=' + r.model.balance);
      h += row('TRYON 账本', (r.tryon.ok?'✅ OK':'❌ 不符') + '  ' + r.tryon.calc + ' / ' + r.tryon.balance);
      h += row('核对时间', r.checkedAt);
      el.innerHTML = h;
      return;
    }
    el.className = '';
    el.innerHTML = '<span class="dot pulse"></span>等待微信回调…当前 <b>' + r.payStatus +
                   '</b>，每 3 秒自动核对一次　<span style="color:#9ca3af">' + r.checkedAt + '</span>';
  }catch(e){
    el.className='fail'; el.textContent='轮询异常：'+e;
  }
}
poll();
const t = setInterval(()=>{ if(paid){ clearInterval(t); return; } poll(); }, 3000);
</script>
</body>
</html>
"""


class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def _send(self, body, ctype, code=200):
        b = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(b)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(b)

    def do_GET(self):
        path = self.path.split("?")[0]
        if path == "/status":
            self._send(json.dumps(build_status(force=True), ensure_ascii=False),
                       "application/json; charset=utf-8")
        else:
            page = (PAGE.replace("__QR__", QR_SVG)
                        .replace("__ORDER__", ORDER_NO)
                        .replace("__PID__", str(PURCHASE_ID)))
            self._send(page, "text/html; charset=utf-8")


if __name__ == "__main__":
    QR_SVG = render_qr_svg()
    print("[qr] svg bytes =", len(QR_SVG), flush=True)
    push_remote_script()
    _remote_ready.wait(15)
    print("[boot] first query:", json.dumps(build_status(force=True), ensure_ascii=False), flush=True)
    socketserver.ThreadingTCPServer.allow_reuse_address = True
    with socketserver.ThreadingTCPServer(("127.0.0.1", PORT), Handler) as httpd:
        print("[boot] serving http://127.0.0.1:%d" % PORT, flush=True)
        httpd.serve_forever()
