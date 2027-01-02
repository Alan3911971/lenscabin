"""离线验证 v1.0.15 下拉刷新 JS 判据（无真机时，用生产 Playwright 跑同一份线上 H5）。"""
import json
import re
import ssl
import subprocess
import sys
import urllib.request
from pathlib import Path

ROOT = Path("Y:/")
JAVA = (ROOT / "_app_v2/android/app/src/main/java/com/lenscabin/storeapp/MainActivity.java").read_text(encoding="utf-8")
lines = JAVA.splitlines()
start = next(i for i, l in enumerate(lines) if "String SCROLL_SYNC_JS =" in l)
end = next(i for i in range(start, len(lines)) if '"})();";' in lines[i])
block = "\n".join(lines[start:end + 1])
parts = re.findall(r'"((?:[^"\\]|\\.)*)"', block)
JS = "".join(p.replace('\\"', '"') for p in parts)
assert "LCScroll" in JS and "__lcScrollBridgeInstalled" in JS

SSH = [
    "ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=20",
    "-o", "HostKeyAlgorithms=+ssh-rsa", "-o", "PubkeyAcceptedAlgorithms=+ssh-rsa",
    "-o", "KexAlgorithms=+diffie-hellman-group1-sha1", "tycloud",
]

CTX = ssl.create_default_context()
CTX.check_hostname = False
CTX.verify_mode = ssl.CERT_NONE
req = urllib.request.Request(
    "https://lenscabin.com/merchant/api/app/login",
    data=json.dumps({"username": "li", "password": "123123"}).encode(),
    headers={"Content-Type": "application/json"},
)
token = json.loads(urllib.request.urlopen(req, context=CTX, timeout=20).read()).get("token")
assert token, "login failed"

REMOTE = f'''
DISPLAY=:55 python3 - <<'PY'
import json, ssl, urllib.request
from playwright.sync_api import sync_playwright
JS = {json.dumps(JS, ensure_ascii=False)}
TOKEN = {json.dumps(token)}
BASE = "https://lenscabin.com"
CTX = ssl.create_default_context(); CTX.check_hostname=False; CTX.verify_mode=ssl.CERT_NONE
errs=[]
with sync_playwright() as p:
    b = p.chromium.launch(headless=False, args=["--no-zygote","--no-sandbox"])
    pg = b.new_page(viewport={{"width":390,"height":844}})
    pg.on("pageerror", lambda e: errs.append(str(e)))
    for path in ["/storeapp/home.html?v=20270102procentry", "/storeapp/todo.html"]:
        pg.goto(BASE + path, wait_until="domcontentloaded")
        pg.evaluate("(t)=>localStorage.setItem('lc_app_token',t)", TOKEN)
        pg.goto(BASE + path, wait_until="domcontentloaded")
        pg.wait_for_timeout(800)
        pg.evaluate("""()=>{{
          window.__ys=[];
          window.LCScroll = {{ onScroll: (y)=>window.__ys.push(y) }};
        }}""")
        pg.evaluate(JS)
        # 1) 顶部
        top = pg.evaluate("window.__ys[window.__ys.length-1]")
        # 2) 页面滚到一半（window 滚动）
        pg.evaluate("window.scrollTo(0, 300)")
        pg.wait_for_timeout(150)
        mid = pg.evaluate("window.__ys[window.__ys.length-1]")
        # 3) 回顶
        pg.evaluate("window.scrollTo(0, 0)")
        pg.wait_for_timeout(150)
        back = pg.evaluate("window.__ys[window.__ys.length-1]")
        # 4) 内部 .scroll 容器滚动（旧壳）
        inner = pg.evaluate("""()=>{{
          var c=document.querySelector('.scroll');
          if(!c) return null;
          c.scrollTop=220;
          c.dispatchEvent(new Event('scroll'));
          return window.__ys[window.__ys.length-1];
        }}""")
        print("SCROLL_CHECK", path, json.dumps({{"top":top,"mid":mid,"back":back,"inner":inner,
              "topAllowed":top<=2,"midBlocked":mid>2,"backAllowed":back<=2,
              "innerBlocked":(inner is None or inner>2)}}, ensure_ascii=False))
    print("PAGE_ERRORS", json.dumps(errs, ensure_ascii=False))
    b.close()
PY
'''.replace("\r\n", "\n")

res = subprocess.run(SSH + ["bash -s --"], input=REMOTE.encode("utf-8"), capture_output=True)
out = res.stdout.decode("utf-8", "replace")
print(out.strip())
if res.returncode != 0:
    print(res.stderr.decode("utf-8", "replace"), file=sys.stderr)
    raise SystemExit(res.returncode)
assert "PAGE_ERRORS []" in out
assert out.count('"topAllowed": true') == 2
assert out.count('"backAllowed": true') == 2
assert out.count('"innerBlocked": true') == 2
assert '"mid": 300' in out and '"inner": 220' in out
print("SCROLL_BRIDGE_PASS")
