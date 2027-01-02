"""2027-01-02 试镜舱店员端 App 补加工台入口：静态层备份→上传→真链路验收。

只改 App 静态层（5 个文件），不碰 jar / DB / 商家后台 / 工厂端。
入口链路：
  首页「待办速览 → 待加工」→ processing.html（拍备料照 / 派单送厂）
  首页「单据 → 加工段 → 去加工」→ processing.html?id=<订单id>
"""
import base64
import hashlib
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SSH = [
    "ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=20",
    "-o", "HostKeyAlgorithms=+ssh-rsa", "-o", "PubkeyAcceptedAlgorithms=+ssh-rsa",
    "-o", "KexAlgorithms=+diffie-hellman-group1-sha1", "tycloud",
]
REMOTE_DIR = "/www/wwwroot/lenscabin.com/storeapp"
TAG = "bak-20270102_procentry"
FILES = [
    ("_app_v2/_live/home.html", "home.html"),
    ("_app_v2/_live/home-v5.css", "home-v5.css"),
    ("_app_v2/_live/orders.html", "orders.html"),
    ("_app_v2/_live_js/page-home-v5.js", "page-home-v5.js"),
    ("_app_v2/_live_js/page-orders.js", "page-orders.js"),
]

VERIFY_PY = r'''
import json, ssl, urllib.request
from playwright.sync_api import sync_playwright
BASE='https://lenscabin.com'
CTX=ssl.create_default_context(); CTX.check_hostname=False; CTX.verify_mode=ssl.CERT_NONE
req=urllib.request.Request(BASE+'/merchant/api/app/login', data=json.dumps({'username':'li','password':'123123'}).encode(), headers={'Content-Type':'application/json'})
token=json.loads(urllib.request.urlopen(req, context=CTX, timeout=20).read()).get('token')
assert token, 'App login failed'
errs=[]
with sync_playwright() as p:
    b=p.chromium.launch(headless=False, args=['--no-zygote','--no-sandbox'])
    pg=b.new_page(viewport={'width':390,'height':844})
    pg.on('pageerror', lambda e: errs.append(str(e)))
    home=BASE+'/storeapp/home.html?v=20270102procentry'
    pg.goto(home, wait_until='domcontentloaded')
    pg.evaluate('(t)=>localStorage.setItem("lc_app_token",t)', token)
    pg.goto(home, wait_until='domcontentloaded')
    pg.wait_for_timeout(1600)
    pill=pg.locator('#h5Pills [data-open="processing"]')
    assert pill.count()==1, '首页待加工胶囊缺少 data-open=processing'
    pill.click()
    pg.wait_for_url('**/processing.html**', timeout=12000)
    pg.wait_for_timeout(1400)
    prep=pg.locator('button:has-text("拍备料照")').count()
    print('HOME_TO_PROC', json.dumps({'url':pg.url.split('?')[0].split('/')[-1], 'prepBtns':prep, 'errs':errs}, ensure_ascii=False))
    assert prep>0, '从首页点进加工台后未渲染拍备料照'
    pg.screenshot(path='/root/_live_proc_entry_from_home.png', full_page=False)

    # 单据页加工段「去加工」
    pg.goto(BASE+'/storeapp/orders.html?v=20270102procentry#s-orders&seg=process', wait_until='domcontentloaded')
    pg.wait_for_timeout(1600)
    goproc=pg.locator('button[data-proc-open]')
    cnt=goproc.count()
    print('ORDERS_GO_PROC_BTNS', cnt)
    if cnt>0:
        oid=goproc.first.get_attribute('data-proc-open')
        goproc.first.click()
        pg.wait_for_url('**/processing.html**', timeout=12000)
        pg.wait_for_timeout(1200)
        print('ORDERS_TO_PROC', json.dumps({'oid':oid, 'urlHasId': ('id='+str(oid)) in pg.url, 'prepBtns':pg.locator('button:has-text("拍备料照")').count()}, ensure_ascii=False))
        assert ('id='+str(oid)) in pg.url, '去加工未带订单 id'
    print('PAGE_ERRORS', json.dumps(errs, ensure_ascii=False))
    assert not errs, '页面 JS 报错'
    b.close()
'''


def run(cmd, **kw):
    return subprocess.run(cmd, check=True, **kw)


def md5(p):
    return hashlib.md5(p.read_bytes()).hexdigest()


def main():
    # 1) 生产备份（幂等，已有备份不覆盖）
    bak = "set -euo pipefail\ncd %s\n" % REMOTE_DIR
    for _, name in FILES:
        bak += '[ -f "%s.%s" ] || cp -f "%s" "%s.%s"\n' % (name, TAG, name, name, TAG)
    run(SSH + ["bash -s --"], input=bak.replace("\r\n", "\n").encode("utf-8"), capture_output=True)
    print("BACKUP_OK", TAG)

    # 2) 上传 5 文件
    for local, name in FILES:
        data = (ROOT / local).read_bytes()
        run(SSH + ["cat > %s/%s" % (REMOTE_DIR, name)], input=data, capture_output=True)
        print("UPLOAD", name, len(data), md5(ROOT / local))

    # 3) 生产 md5 逐位对齐 + HTTP 200
    chk = "set -euo pipefail\ncd %s\n" % REMOTE_DIR
    for _, name in FILES:
        chk += 'echo "%s $(md5sum %s | cut -d" " -f1)"\n' % (name, name)
    chk += 'echo "HTTP_HOME $(curl -s -o /dev/null -w %{http_code} https://lenscabin.com/storeapp/home.html?v=20270102procentry)"\n'
    chk += 'echo "HTTP_ORDERS $(curl -s -o /dev/null -w %{http_code} https://lenscabin.com/storeapp/orders.html?v=20270102procentry)"\n'
    out = run(SSH + ["bash -s --"], input=chk.replace("\r\n", "\n").encode("utf-8"),
              capture_output=True).stdout.decode("utf-8", "replace").strip()
    print(out, flush=True)
    for line in out.splitlines():
        parts = line.split()
        if len(parts) == 2 and parts[0].endswith((".html", ".css", ".js")):
            local_md5 = md5(ROOT / next(l for l, n in FILES if n == parts[0]))
            assert parts[1] == local_md5, "md5 不一致: " + parts[0]
    assert "HTTP_HOME 200" in out and "HTTP_ORDERS 200" in out, "HTTP 非 200"

    # 4) 真链路点击验收
    b64 = base64.b64encode(VERIFY_PY.replace("\r\n", "\n").encode("utf-8")).decode("ascii")
    cmd = "echo '%s' | base64 -d > /root/_lc_verify_proc_entry.py && DISPLAY=:55 python3 /root/_lc_verify_proc_entry.py" % b64
    res = run(SSH + ["bash -s --"], input=cmd.encode("utf-8"), capture_output=True)
    out_s = res.stdout.decode("utf-8", "replace").strip()
    err_s = res.stderr.decode("utf-8", "replace").strip()
    print(out_s)
    if res.returncode != 0:
        print(err_s, file=sys.stderr)
        raise SystemExit(res.returncode)
    print("ALL_PASS")


if __name__ == "__main__":
    main()
