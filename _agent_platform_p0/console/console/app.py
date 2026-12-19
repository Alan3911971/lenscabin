"""内网控制台（console）。

定位（对应规范 03 §5 人审流程）：
  1. **人审入口** —— 谁、哪个 Agent、要调什么工具、参数摘要、影响范围，一屏看清，
     批准/拒绝各一键。
  2. **票/桶可视化** —— 配额票状态、降级、余额、消耗，一眼看出"还能不能用"。

★ 三条硬约束（与网关同一套）：
  1. **只绑回环端口**（compose 里 `127.0.0.1:18081:80`），由客户自己的网关暴露，
     不把管理面直接摊在内网。
  2. **console 不直连数据库**，一律经 gw 的 HTTP 接口 —— 否则会出现第二条写路径，
     而写路径一多，"谁改的"就说不清了。
  3. **★ 人审动作必须带操作人**：审批记录里 `decided_by` 是追责依据，
     匿名审批等于没有审批。

技术选型：不引框架（与 gateway 一致 —— "能起、能查、能验"，不追求框架）。
用标准库 http.server + 手写 HTML，零 CDN、零外部字体（架构约束：数据面制品零公网依赖）。
"""

from __future__ import annotations

import hashlib
import hmac
import html
import json
import os
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class ApprovalToken:
    """人审令牌。

    ★★ 为什么必须有它（这是本轮真机验证发现的漏洞）：
      `rt`（运行时）和 `console` 挂在**同一张 edge 网**上，所以 rt 能直接调
      console 的批准接口 —— 那等于**运行时给自己批 EXEC 工单**，人审形同虚设。
      网络拓扑挡不住"同一张网里的兄弟容器"，只能靠**凭证**：
      rt 不挂这个令牌文件，console 的写接口就只对持有令牌的人开放。

    ★ 失败必须**关闭**（fail closed）：令牌文件读不到 → 写接口一律拒绝，
      绝不能"没令牌就放行" —— 那等于默认所有人都有权批准。
    """

    def __init__(self, token: str | None, source: str = "none"):
        self.token = (token or "").strip()
        self.source = source

    @classmethod
    def from_env(cls) -> "ApprovalToken":
        path = os.environ.get("AP_APPROVAL_TOKEN_FILE") or "/run/secrets/console/token"
        try:
            with open(path, "r", encoding="utf-8") as f:
                return cls(f.read().strip(), f"file:{path}")
        except OSError:
            pass
        env = (os.environ.get("AP_APPROVAL_TOKEN") or "").strip()
        if env:
            return cls(env, "env")
        return cls(None, "none")

    def ok(self) -> bool:
        return bool(self.token)

    def check(self, provided: str | None) -> bool:
        if not self.ok():
            return False
        if not provided:
            return False
        # 定长比较：避免通过响应时间差猜令牌
        return hmac.compare_digest(self.token, provided.strip())


class GatewayClient:
    """console → gw 的唯一通道。只用 HTTP，不碰数据库。"""

    def __init__(self, base: str, timeout: float = 15.0):
        self.base = base.rstrip("/")
        self.timeout = timeout
        # ★ 显式禁用代理。原因：urllib 默认读环境变量 http_proxy/https_proxy，
        #   一旦客户环境里设了代理，"访问内网网关"这件事就会被塞给代理 ——
        #   代理通常访问不到内网网段，于是报一个跟真实原因完全无关的错误
        #   （"upstream connect failed"），排查方向直接跑偏。
        #   console 只连一个内网网关，代理在这里永远没有意义。
        self._opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))

    def _call(self, req) -> tuple[int, dict]:
        try:
            with self._opener.open(req, timeout=self.timeout) as r:
                raw = r.read()
                return r.status, (json.loads(raw) if raw else {})
        except urllib.error.HTTPError as e:
            raw = e.read()
            try:
                return e.code, json.loads(raw)
            except Exception:  # noqa: BLE001
                return e.code, {"raw": raw[:300].decode("utf-8", "replace")}
        except Exception as e:  # noqa: BLE001
            # 网关不可达时不能把 console 自己的错误说成"网关返回的错误"
            return 0, {"error": f"无法连接网关 {self.base}：{type(e).__name__}: {e}"}

    def get(self, path: str) -> tuple[int, dict]:
        req = urllib.request.Request(self.base + path, method="GET")
        return self._call(req)

    def post(self, path: str, body: dict) -> tuple[int, dict]:
        req = urllib.request.Request(
            self.base + path, data=json.dumps(body).encode("utf-8"), method="POST",
            headers={"Content-Type": "application/json"})
        return self._call(req)


def _esc(v) -> str:
    return html.escape(str(v if v is not None else ""))


def _fmt_int(v) -> str:
    try:
        return f"{int(v):,}"
    except Exception:  # noqa: BLE001
        return str(v)


def _fmt_ts(v) -> str:
    """ISO UTC → 本地可读。★ 保留原始值在旁边：时间格式化出错时至少还有原文。"""
    if not v:
        return "—"
    s = str(v)
    try:
        from datetime import datetime, timedelta, timezone

        dt = datetime.strptime(s[:19], "%Y-%m-%dT%H:%M:%S").replace(tzinfo=timezone.utc)
        return dt.astimezone(timezone(timedelta(hours=8))).strftime("%Y-%m-%d %H:%M:%S")
    except Exception:  # noqa: BLE001
        return s


CSS = """
:root{--bg:#0f1115;--panel:#171a21;--line:#262b36;--fg:#e6e9ef;--mut:#8b93a3;
--ok:#3fb950;--warn:#d29922;--bad:#f85149;--acc:#58a6ff}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--fg);
font:14px/1.6 -apple-system,BlinkMacSystemFont,"Segoe UI","PingFang SC","Microsoft YaHei",sans-serif}
header{padding:16px 24px;border-bottom:1px solid var(--line);display:flex;
align-items:baseline;gap:16px;flex-wrap:wrap}
header h1{font-size:17px;margin:0;font-weight:600}
header .sub{color:var(--mut);font-size:12px}
nav{padding:10px 24px;border-bottom:1px solid var(--line);display:flex;gap:6px;flex-wrap:wrap}
nav a{color:var(--mut);text-decoration:none;padding:5px 12px;border-radius:6px;font-size:13px}
nav a:hover{background:var(--panel);color:var(--fg)}
nav a.on{background:var(--acc);color:#0b0d12;font-weight:600}
main{padding:20px 24px;max-width:1400px}
.cards{display:grid;grid-template-columns:repeat(auto-fill,minmax(210px,1fr));gap:12px;margin-bottom:22px}
.card{background:var(--panel);border:1px solid var(--line);border-radius:9px;padding:14px 16px}
.card .k{color:var(--mut);font-size:12px;margin-bottom:6px}
.card .v{font-size:21px;font-weight:600;font-variant-numeric:tabular-nums}
.card .n{color:var(--mut);font-size:11px;margin-top:3px}
.ok{color:var(--ok)}.warn{color:var(--warn)}.bad{color:var(--bad)}.mut{color:var(--mut)}
table{width:100%;border-collapse:collapse;background:var(--panel);
border:1px solid var(--line);border-radius:9px;overflow:hidden}
th,td{padding:9px 12px;text-align:left;border-bottom:1px solid var(--line);vertical-align:top}
th{background:#1c2029;color:var(--mut);font-weight:500;font-size:12px;white-space:nowrap}
tr:last-child td{border-bottom:none}
code,.mono{font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;font-size:12px}
.pill{display:inline-block;padding:2px 8px;border-radius:20px;font-size:11px;font-weight:600}
.pill.ALLOW,.pill.APPROVED{background:rgba(63,185,80,.16);color:var(--ok)}
.pill.DENY,.pill.REJECTED,.pill.EXPIRED{background:rgba(248,81,73,.16);color:var(--bad)}
.pill.NEED_HUMAN,.pill.PENDING{background:rgba(210,153,34,.16);color:var(--warn)}
.pill.READ{background:rgba(88,166,255,.14);color:var(--acc)}
.pill.WRITE{background:rgba(163,113,247,.16);color:#a371f7}
.pill.EXEC,.pill.EGRESS{background:rgba(248,81,73,.16);color:var(--bad)}
button{font:inherit;font-size:13px;padding:5px 13px;border-radius:6px;border:1px solid var(--line);
background:#232833;color:var(--fg);cursor:pointer}
button:hover{background:#2b313d}
button.ok-btn{border-color:rgba(63,185,80,.5);color:var(--ok)}
button.bad-btn{border-color:rgba(248,81,73,.5);color:var(--bad)}
.actions{display:flex;gap:8px;white-space:nowrap}
.empty{padding:34px;text-align:center;color:var(--mut);background:var(--panel);
border:1px solid var(--line);border-radius:9px}
.sum{font-family:ui-monospace,Menlo,Consolas,monospace;font-size:12px;color:var(--fg);
background:#11141a;padding:8px 10px;border-radius:6px;border:1px solid var(--line);
max-width:520px;word-break:break-all}
.foot{margin-top:24px;color:var(--mut);font-size:12px}
.err{background:rgba(248,81,73,.1);border:1px solid rgba(248,81,73,.35);color:#ffb4ae;
padding:10px 14px;border-radius:8px;margin-bottom:16px}
"""


def _page(title: str, active: str, body: str, operator: str = "console",
          token_box: str = "") -> bytes:
    nav = [("/", "概览"), ("/approvals", "人审工单"), ("/invocations", "调用审计"),
           ("/tools", "工具注册"), ("/quota", "配额与票")]
    links = "".join(
        f'<a href="{h}" class="{"on" if h == active else ""}">{_esc(n)}</a>'
        for h, n in nav)
    html_doc = f"""<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>{_esc(title)} · LensCabin Agent 控制台</title>
<style>{CSS}</style></head><body>
<header>
  <h1>LensCabin Agent 控制台</h1>
  <span class="sub">数据面管理台 · 端口只绑回环，由客户网关决定是否暴露</span>
</header>
<nav>{links}</nav>
<main>
{token_box}
{body}
</main>
<script>
// 令牌只存在浏览器 localStorage，提交时填进所有 approval_token 隐藏域。
// ★ 不放进 URL（会进浏览器历史/日志），也不发给网关以外的任何地方。
(function(){{
  var KEY = 'agentp_approval_token';
  var t = document.getElementById('tok');
  if (!t) return;
  t.value = localStorage.getItem(KEY) || '';
  t.addEventListener('change', function(){{ localStorage.setItem(KEY, t.value); }});
  document.querySelectorAll('input[name=approval_token]').forEach(function(el){{
    el.value = localStorage.getItem(KEY) || '';
  }});
  document.querySelectorAll('form').forEach(function(f){{
    f.addEventListener('submit', function(){{
      var el = f.querySelector('input[name=approval_token]');
      if (el) el.value = localStorage.getItem(KEY) || '';
    }});
  }});
}})();
</script>
</body></html>"""
    return html_doc.encode("utf-8")


class ConsoleHandler(BaseHTTPRequestHandler):
    server_version = "agentp-console/0.1"
    protocol_version = "HTTP/1.1"

    gw: GatewayClient = None  # type: ignore[assignment]
    operator: str = "console"
    # ★ 人审令牌。None/空 = 未配置 → 写接口一律拒绝（fail closed）。
    token: ApprovalToken = None  # type: ignore[assignment]

    def log_message(self, fmt: str, *args) -> None:  # noqa: A003
        pass

    def _page(self, title: str, active: str, body: str) -> bytes:
        box = ("<div class='card' style='margin-bottom:16px'>"
               "<div class='k'>人审令牌（保存在本机浏览器，不随页面传输到网关）</div>"
               "<input id='tok' type='password' placeholder='粘贴人审令牌' "
               "style='padding:6px 10px;border-radius:6px;border:1px solid var(--line);"
               "background:#11141a;color:var(--fg);width:320px'>"
               "<div class='n'>★ 令牌是「谁能批准高危动作」的凭证。运行时（rt）没有它，"
               "所以它不能自己批自己的工单。</div></div>")
        return _page(title, active, body, self.operator, box)

    def _html(self, status: int, body: bytes) -> None:
        self.send_response(status)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def _json(self, status: int, payload: dict) -> None:
        raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    # ------------------------------------------------------------ GET
    def do_GET(self) -> None:  # noqa: N802
        path = self.path.split("?", 1)[0].rstrip("/") or "/"
        try:
            if path == "/":
                self._html(200, self._page("概览", "/", self._overview()))
            elif path == "/approvals":
                self._html(200, self._page("人审工单", "/approvals", self._approvals()))
            elif path == "/invocations":
                self._html(200, self._page("调用审计", "/invocations", self._invocations()))
            elif path == "/tools":
                self._html(200, self._page("工具注册", "/tools", self._tools()))
            elif path == "/quota":
                self._html(200, self._page("配额与票", "/quota", self._quota()))
            elif path == "/healthz":
                self._json(200, {"ok": True})
            else:
                self._html(404, self._page("未找到", "", "<div class='empty'>没有这个页面</div>"))
        except Exception as e:  # noqa: BLE001
            self._html(500, _page("错误", "", f"<div class='err'>页面渲染失败：{_esc(type(e).__name__)}</div>"))

    # ------------------------------------------------------------ POST
    def do_POST(self) -> None:  # noqa: N802
        path = self.path.split("?", 1)[0].rstrip("/")
        n = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(n) if n else b"{}"
        try:
            body = json.loads(raw or b"{}")
        except Exception:  # noqa: BLE001
            self._json(400, {"code": "BAD_REQUEST", "message": "请求体不是合法 JSON"})
            return

        if path == "/approvals/decide":
            self._decide(body, self._token_from(body))
            return
        if path == "/api/approvals/decide":
            # ★ 必须透传网关的状态码与错误体。
            #   曾经一律返回 200，把网关的 409/400 藏进 JSON 里 ——
            #   于是"工单已被别人处理"在调用方看是"成功"，这是最坏的一种藏错：
            #   页面说批准了，实际没批准。
            st, payload = self._decide_api(body, self._token_from(body))
            self._json(st, payload)
            return
        self._json(404, {"code": "NOT_FOUND", "message": "未知路径"})

    # ------------------------------------------------------------ 动作
    def _token_from(self, body: dict) -> str | None:
        """令牌来自请求头 X-Approval-Token，或 body/form 里的 approval_token。"""
        t = self.headers.get("X-Approval-Token")
        if t:
            return t
        return body.get("approval_token")

    def _decide(self, body: dict, token: str | None = None) -> None:
        st, payload = self._decide_api(body, token)
        # 表单提交后回到人审列表；失败时把原因显示在页面上而不是空跳转
        if st == 200:
            self.send_response(303)
            self.send_header("Location", "/approvals")
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        err = payload.get("message") or payload.get("raw") or "未知原因"
        self._html(400, _page("人审工单", "/approvals",
                              f"<div class='err'>操作失败：{_esc(err)}</div>"
                              + self._approvals()))

    def _decide_api(self, body: dict, token: str | None = None) -> tuple[int, dict]:
        ap_id = str(body.get("approval_id") or "")
        approve = bool(body.get("approve"))
        # ★ 操作人必填：decided_by 是追责依据，匿名审批等于没有审批。
        #   ★★ 注意这里的取法：**请求里带了 operator 就用它，哪怕它是空的**。
        #   写成 `body.get("operator") or self.operator` 的话，空字符串会被
        #   短路成默认操作人 —— 匿名审批就变成了"默认操作人审批"，
        #   而审计里记下的是那个默认名，看着像有人批过，实际没人认领。
        #   只有请求里**根本没有** operator 这个键时，才用服务端默认值兜底。
        if "operator" in body:
            who = str(body.get("operator") or "").strip()
        else:
            who = str(self.operator or "").strip()
        # ★★ 人审令牌必填。rt 与 console 同在 edge 网，rt 能直接调这个接口 ——
        #   没有令牌的话，运行时可以自己批自己的 EXEC 工单，人审形同虚设。
        if self.token is None or not self.token.ok():
            return 503, {"code": "APPROVAL_TOKEN_NOT_CONFIGURED",
                         "message": "人审令牌未配置：控制台拒绝所有写操作（fail closed）"}
        if not self.token.check(token):
            return 401, {"code": "APPROVAL_TOKEN_INVALID",
                         "message": "人审令牌不正确"}
        if not ap_id:
            return 400, {"code": "BAD_REQUEST", "message": "缺少 approval_id"}
        if not who:
            return 400, {"code": "BAD_REQUEST", "message": "缺少操作人 operator"}
        st, payload = self.gw.post("/internal/v1/tool/approve", {
            "approval_id": ap_id, "approve": approve, "user_id": who})
        if st != 200:
            # 网关的错误原样透出：调用方要靠 code 分支（错误码是分支依据，不许笼统 200）
            return st, payload if isinstance(payload, dict) else {"message": str(payload)}
        return 200, {"approval_id": ap_id, "status": payload.get("status"),
                     "decided_by": who, "ok": True}

    # ------------------------------------------------------------ 页面片段
    def _overview(self) -> str:
        st, s = self.gw.get("/internal/v1/status")
        if st != 200:
            return (f"<div class='err'>读取网关状态失败（HTTP {st}）："
                    f"{_esc(s.get('message') or s.get('error') or s.get('raw') or '')}</div>")
        bucket = s.get("bucket") or {}
        ticket = s.get("ticket") or {}
        caps = ticket.get("caps") or {}
        degraded = ticket.get("degraded")
        deg_txt = {"ok": ("正常", "ok"), "read_only": ("只读（票已过期，宽限期内）", "warn"),
                   "locked": ("锁定（票已过宽限期）", "bad")}.get(degraded, (str(degraded), "mut"))
        # ★ 注意这里的元组形状：卡片是 (标题, 值, 副说明[, 颜色]) 四元组。
        #   曾经写成三元组却在下面按四元组解包，页面直接 500 —— 而且是在
        #   "数据一切正常"的时候 500，最容易误判成网关的问题。
        cards = [
            ("租户", _esc(s.get("tenant") or "—"), "数据面绑定租户", ""),
            ("当前余额", _fmt_int(bucket.get("balance")), "可继续调用模型的 token", ""),
            ("累计消耗", _fmt_int(bucket.get("total_consumed")), "自本期起", ""),
            ("预扣中", _fmt_int(bucket.get("reserved")), "在途请求占用", ""),
            ("配额票", _esc(ticket.get("ticket_no") or "—"),
             f"rev {_esc(ticket.get('rev'))} · {_fmt_ts(ticket.get('period_end'))} 止", ""),
            ("票状态", deg_txt[0], f"降级状态 {degraded}", deg_txt[1]),
        ]
        ch = "".join(
            f"<div class='card'><div class='k'>{_esc(k)}</div>"
            f"<div class='v {cls}'>{v}</div><div class='n'>{_esc(n)}</div></div>"
            for k, v, n, cls in cards)
        cap_rows = "".join(
            f"<tr><td><code>{_esc(k)}</code></td>"
            f"<td class='{'ok' if v else 'mut'}'>{'已授予' if v else '未授予'}</td></tr>"
            for k, v in sorted(caps.items()))
        aps = self.gw.get("/internal/v1/tool/approvals?status=PENDING")[1]
        pending = aps.get("approvals") or []
        pending_html = (f"<div class='card' style='margin-bottom:18px'><div class='k'>待人审工单</div>"
                        f"<div class='v'>{len(pending)}</div>"
                        f"<div class='n'>EXEC/EGRESS 必须人工确认，超时按拒绝</div></div>")
        return (f"<div class='cards'>{ch}{pending_html}</div>"
                f"<h3 style='font-size:14px;margin:0 0 10px'>能力授予情况（票 ∩ 本地策略）</h3>"
                f"<table><tr><th>cap</th><th>状态</th></tr>{cap_rows}</table>"
                f"<div class='foot'>数据只读来自网关的 HTTP 接口；本页不直连数据库。"
                f"写操作（人审）也走网关，所以每一笔都有审计。</div>")

    def _approvals(self) -> str:
        st, s = self.gw.get("/internal/v1/tool/approvals")
        if st != 200:
            return f"<div class='err'>读取工单失败（HTTP {st}）</div>"
        rows = s.get("approvals") or []
        if not rows:
            return ("<div class='empty'>当前没有工单。<br>EXEC/EGRESS 工具被调用时会自动生成"
                    "待审工单。</div>")
        trs = []
        for a in rows:
            status = a.get("status")
            actions = ""
            if status == "PENDING":
                actions = (
                    f"<form method='post' action='/approvals/decide' style='display:inline'>"
                    f"<input type='hidden' name='approval_id' value='{_esc(a.get('id'))}'>"
                    f"<input type='hidden' name='operator' value='{_esc(self.operator)}'>"
                    f"<input type='hidden' name='approval_token'>"
                    f"<input type='hidden' name='approve' value='true'>"
                    f"<button class='ok-btn' type='submit'>批准</button></form>"
                    f"<form method='post' action='/approvals/decide' style='display:inline;margin-left:6px'>"
                    f"<input type='hidden' name='approval_id' value='{_esc(a.get('id'))}'>"
                    f"<input type='hidden' name='operator' value='{_esc(self.operator)}'>"
                    f"<input type='hidden' name='approval_token'>"
                    f"<input type='hidden' name='approve' value='false'>"
                    f"<button class='bad-btn' type='submit'>拒绝</button></form>")
            trs.append(
                f"<tr><td class='mono'>{_esc(a.get('id'))}</td>"
                f"<td><span class='pill {_esc(a.get('risk_level'))}'>{_esc(a.get('risk_level'))}</span></td>"
                f"<td class='mono'>{_esc(a.get('tool_name'))}</td>"
                f"<td><div class='sum'>{_esc(a.get('params_summary'))}</div></td>"
                f"<td class='mut'>{_fmt_ts(a.get('expires_at'))}</td>"
                f"<td><span class='pill {_esc(status)}'>{_esc(status)}</span></td>"
                f"<td>{actions}</td></tr>")
        return ("<table><tr><th>工单号</th><th>风险</th><th>工具</th><th>参数摘要</th>"
                "<th>过期时间</th><th>状态</th><th>操作</th></tr>"
                + "".join(trs) + "</table>"
                "<div class='foot'>★ 批准绑定的是<strong>参数摘要</strong>："
                "Agent 拿到批准后改了参数再重放，网关会以 <code>TOOL_APPROVAL_MISMATCH</code> 拒绝。<br>"
                "★ 超时按<strong>拒绝</strong>处理，不是按通过处理 —— 沉默不等于同意。</div>")

    def _invocations(self) -> str:
        st, s = self.gw.get("/internal/v1/tool/invocations")
        if st != 200:
            return f"<div class='err'>读取审计失败（HTTP {st}）</div>"
        rows = s.get("invocations") or []
        if not rows:
            return "<div class='empty'>还没有工具调用记录。</div>"
        trs = []
        for i in rows:
            err = i.get("error_code")
            trs.append(
                f"<tr><td class='mut'>{_fmt_ts(i.get('created_at'))}</td>"
                f"<td class='mono'>{_esc(i.get('tool_name'))}</td>"
                f"<td><span class='pill {_esc(i.get('decision'))}'>{_esc(i.get('decision'))}</span></td>"
                f"<td class='mut'>{_esc(i.get('decided_by') or '—')}</td>"
                f"<td class='mono mut'>{_esc((i.get('args_digest') or '')[:16])}</td>"
                f"<td class='mono mut'>{_esc((i.get('result_digest') or '')[:16] or '—')}</td>"
                f"<td class='{'bad' if err else 'mut'}'>{_esc(err or '—')}</td></tr>")
        return ("<table><tr><th>时间</th><th>工具</th><th>决定</th><th>决定人</th>"
                "<th>参数摘要</th><th>结果摘要</th><th>错误</th></tr>" + "".join(trs) + "</table>"
                "<div class='foot'>每次调用必落一行，<strong>包括被拒的</strong> —— "
                "拒绝不留痕，出事后无法复盘「当时是没权限还是没调用」。"
                "参数与结果只存 sha256 摘要，不存明文。</div>")

    def _tools(self) -> str:
        st, s = self.gw.get("/internal/v1/tool/registry")
        if st != 200:
            return f"<div class='err'>读取工具注册失败（HTTP {st}）</div>"
        rows = s.get("tools") or []
        if not rows:
            return ("<div class='empty'>还没有注册任何工具。<br>"
                    "注册需要 Schema、additionalProperties=false、risk_level 等，"
                    "不合规一律拒收不落库。</div>")
        trs = "".join(
            f"<tr><td class='mono'>{_esc(t.get('name'))}</td>"
            f"<td class='mut'>{_esc(t.get('version'))}</td>"
            f"<td><span class='pill {_esc(t.get('risk_level'))}'>{_esc(t.get('risk_level'))}</span></td>"
            f"<td class='{'ok' if t.get('enabled') else 'mut'}'>"
            f"{'启用' if t.get('enabled') else '停用'}</td></tr>" for t in rows)
        return ("<table><tr><th>工具</th><th>版本</th><th>风险级别</th><th>状态</th></tr>"
                + trs + "</table>")

    def _quota(self) -> str:
        st, s = self.gw.get("/internal/v1/quota")
        if st != 200:
            return f"<div class='err'>读取配额失败（HTTP {st}）</div>"
        b = s.get("bucket") or {}
        t = s.get("ticket") or {}
        rows = "".join(
            f"<tr><td>{_esc(k)}</td><td class='mono'>{_fmt_int(v)}</td></tr>"
            for k, v in (("余额 balance", b.get("balance")),
                         ("预扣 reserved", b.get("reserved")),
                         ("累计消耗 total_consumed", b.get("total_consumed"))))
        trows = "".join(
            f"<tr><td>{_esc(k)}</td><td class='mono'>{_esc(v)}</td></tr>"
            for k, v in (("票号", t.get("ticket_no")), ("rev", t.get("rev")),
                         ("周期起", _fmt_ts(t.get("period_start"))),
                         ("周期止", _fmt_ts(t.get("period_end"))),
                         ("宽限至", _fmt_ts(t.get("grace_until"))),
                         ("降级", t.get("degraded"))))
        return (f"<h3 style='font-size:14px;margin:0 0 10px'>配额桶</h3>"
                f"<table>{rows}</table>"
                f"<h3 style='font-size:14px;margin:22px 0 10px'>配额票</h3>"
                f"<table>{trows}</table>")


def make_server(gw: GatewayClient, listen: str, operator: str = "console",
                token: ApprovalToken | None = None) -> ThreadingHTTPServer:
    host, port = _split_listen(listen)

    class Srv(ThreadingHTTPServer):
        daemon_threads = True
        request_queue_size = 128
        allow_reuse_address = True

    class Bound(ConsoleHandler):
        pass

    Bound.gw = gw
    Bound.operator = operator
    Bound.token = token if token is not None else ApprovalToken(None)
    return Srv((host, port), Bound)


def _split_listen(listen: str) -> tuple[str, int]:
    if listen.startswith(":"):
        return "0.0.0.0", int(listen[1:])
    host, _, port = listen.rpartition(":")
    return host or "0.0.0.0", int(port)


def main() -> int:
    import sys

    base = os.environ.get("AP_GATEWAY") or "http://gw:8080"
    listen = os.environ.get("AP_LISTEN") or ":80"
    operator = os.environ.get("AP_OPERATOR") or "console"
    gw = GatewayClient(base)
    token = ApprovalToken.from_env()
    srv = make_server(gw, listen, operator, token)
    host, port = srv.server_address[:2]
    print(f"[console] gateway={base} listening on {host}:{port} operator={operator}", flush=True)
    if not token.ok():
        # ★ 必须显式告警：令牌没配 = 人审功能不可用（fail closed，不是"先开着"）
        print("[console] ★ 警告：未配置人审令牌，所有写操作（人审）将被拒绝。"
              "请把令牌放到 AP_APPROVAL_TOKEN_FILE 指向的文件里。", file=sys.stderr, flush=True)
    else:
        print(f"[console] 人审令牌已就绪（来源 {token.source}）", flush=True)
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        srv.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
