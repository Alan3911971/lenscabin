"""截取试镜舱 App 开单页「从会员选人 → 自动带出配镜参数」实图，验后清理演示档案。"""
import subprocess
import sys

SSH = [
    "ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=20",
    "-o", "HostKeyAlgorithms=+ssh-rsa", "-o", "PubkeyAcceptedAlgorithms=+ssh-rsa",
    "-o", "KexAlgorithms=+diffie-hellman-group1-sha1", "tycloud",
]

REMOTE = r'''
DISPLAY=:55 python3 - <<'PY'
import json, ssl, urllib.request
from playwright.sync_api import sync_playwright
BASE="https://lenscabin.com"
MID=3
CTX=ssl.create_default_context(); CTX.check_hostname=False; CTX.verify_mode=ssl.CERT_NONE
def api(path, token=None, body=None):
    data=None if body is None else json.dumps(body).encode()
    hdr={"Content-Type":"application/json"}
    if token: hdr["Authorization"]="Bearer "+token
    return json.loads(urllib.request.urlopen(urllib.request.Request(BASE+path, data=data, headers=hdr), context=CTX, timeout=25).read())
tok=api("/merchant/api/app/login", body={"username":"li","password":"123123"}).get("token")
api("/merchant/api/app/customers/%d/prescription"%MID, tok, {
  "rightSph":"-3.25","rightCyl":"-0.75","rightAxis":"180","rightPd":"31",
  "leftSph":"-3.00","leftCyl":"-0.50","leftAxis":"175","leftPd":"31"})
errs=[]
with sync_playwright() as p:
    b=p.chromium.launch(headless=False, args=["--no-zygote","--no-sandbox"])
    pg=b.new_page(viewport={"width":390,"height":844})
    pg.on("pageerror", lambda e: errs.append(str(e)))
    url=BASE+"/storeapp/home.html?v=20270102rxautosave#s-order&mid=%d"%MID
    pg.goto(url, wait_until="domcontentloaded")
    pg.evaluate("(t)=>localStorage.setItem('lc_app_token',t)", tok)
    pg.goto(url, wait_until="domcontentloaded")
    pg.wait_for_timeout(1600)
    pg.screenshot(path="/root/_live_rx_autosave.png", full_page=True)
    print("SHOT_OK", json.dumps(errs, ensure_ascii=False))
    b.close()
PY
'''.replace("\r\n", "\n")

CLEAN = r'''mysql --defaults-file=/root/.my.cnf -D lenscabin_com -N -e "DELETE FROM lc_prescription WHERE member_id=3 AND sph_right=-3.25; SELECT COUNT(*) FROM lc_prescription WHERE member_id=3;"'''

try:
    res = subprocess.run(SSH + ["bash -s --"], input=REMOTE.encode("utf-8"), capture_output=True)
    print(res.stdout.decode("utf-8", "replace").strip())
    if res.returncode != 0:
        print(res.stderr.decode("utf-8", "replace"), file=sys.stderr)
        raise SystemExit(res.returncode)
finally:
    cl = subprocess.run(SSH + ["bash -s --"], input=CLEAN.encode("utf-8"), capture_output=True)
    print("CLEANUP_REMAIN", cl.stdout.decode("utf-8", "replace").strip())
