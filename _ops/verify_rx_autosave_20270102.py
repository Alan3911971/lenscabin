"""2027-01-02 会员配镜参数自动带出/自动保存生产真链路验收（测试档案验后清理）。"""
import json
import ssl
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
    req=urllib.request.Request(BASE+path, data=data, headers=hdr)
    return json.loads(urllib.request.urlopen(req, context=CTX, timeout=25).read())

tok=api("/merchant/api/app/login", body={"username":"li","password":"123123"}).get("token")
assert tok, "login failed"
before=api("/merchant/api/app/customers/%d"%MID, tok)
print("BEFORE_RX_COUNT", len(before.get("member",{}).get("prescriptions",[])))

rx1={"rightSph":"-3.25","rightCyl":"-0.75","rightAxis":"180","rightPd":"31",
     "leftSph":"-3.00","leftCyl":"-0.50","leftAxis":"175","leftPd":"31"}
s1=api("/merchant/api/app/customers/%d/prescription"%MID, tok, rx1)
print("SAVE1", json.dumps({"success":s1.get("success"),"saved":s1.get("saved"),"message":s1.get("message")}, ensure_ascii=False))
assert s1.get("success") and s1.get("saved")

after1=api("/merchant/api/app/customers/%d"%MID, tok)
top1=(after1.get("member",{}).get("prescriptions") or [{}])[0]
print("AFTER1_TOP", json.dumps({k:top1.get(k) for k in rx1}, ensure_ascii=False))
assert float(top1.get("rightSph")) == -3.25 and top1.get("source") == "PROFILE"

# 修改后自动保存 → 下次带出修改值
rx2=dict(rx1); rx2["rightSph"]="-3.50"
s2=api("/merchant/api/app/customers/%d/prescription"%MID, tok, rx2)
assert s2.get("success") and s2.get("saved")
after2=api("/merchant/api/app/customers/%d"%MID, tok)
top2=(after2.get("member",{}).get("prescriptions") or [{}])[0]
print("AFTER2_TOP", json.dumps({k:top2.get(k) for k in rx2}, ensure_ascii=False))
assert float(top2.get("rightSph")) == -3.50

# 前端真页面：从会员选人自动带出 + 修改后防抖自动保存
errs=[]
with sync_playwright() as p:
    b=p.chromium.launch(headless=False, args=["--no-zygote","--no-sandbox"])
    pg=b.new_page(viewport={"width":390,"height":844})
    pg.on("pageerror", lambda e: errs.append(str(e)))
    url=BASE+"/storeapp/home.html?v=20270102rxautosave#s-order&mid=%d"%MID
    pg.goto(url, wait_until="domcontentloaded")
    pg.evaluate("(t)=>localStorage.setItem('lc_app_token',t)", tok)
    pg.goto(url, wait_until="domcontentloaded")
    pg.wait_for_timeout(1500)
    vals=pg.evaluate("""()=>{
      var o={}; document.querySelectorAll('[data-ordrx]').forEach(function(i){o[i.getAttribute('data-ordrx')]=i.value;});
      return {vals:o, hint:(document.getElementById('ordRxHint')||{}).textContent};
    }""")
    print("UI_LOADED", json.dumps(vals, ensure_ascii=False))
    assert float(vals["vals"].get("rightSph")) == -3.50, "开单页未带出会员最新配镜参数"
    assert float(vals["vals"].get("leftSph")) == -3.00

    # 修改一个字段，触发防抖自动保存
    pg.evaluate("""()=>{
      var i=document.querySelector('[data-ordrx="rightSph"]');
      i.value='-4.00'; i.dispatchEvent(new Event('input',{bubbles:true}));
    }""")
    pg.wait_for_timeout(1800)
    hint=pg.evaluate("(document.getElementById('ordRxHint')||{}).textContent")
    print("UI_HINT_AFTER_EDIT", hint)
    assert "已自动保存" in (hint or ""), "修改后未显示自动保存成功"

    # 重新进入开单页（重新拉会员详情）确认带出修改后的值
    pg.goto(url+"&_=2", wait_until="domcontentloaded")
    pg.wait_for_timeout(1500)
    v2=pg.evaluate("document.querySelector('[data-ordrx=\"rightSph\"]').value")
    print("UI_RELOAD_RIGHT_SPH", v2)
    assert float(v2) == -4.00, "重新进入后未带出修改后的值"
    print("PAGE_ERRORS", json.dumps(errs, ensure_ascii=False))
    b.close()
PY
'''.replace("\r\n", "\n")

CLEAN = r'''
mysql --defaults-file=/root/.my.cnf -D lenscabin_com -N -e \
  "DELETE FROM lc_prescription WHERE member_id=3 AND sph_right IN (-3.25,-3.50,-4.00); SELECT COUNT(*) FROM lc_prescription WHERE member_id=3;"
'''

res = subprocess.run(SSH + ["bash -s --"], input=REMOTE.encode("utf-8"), capture_output=True)
out = res.stdout.decode("utf-8", "replace")
print(out.strip())
if res.returncode != 0:
    print(res.stderr.decode("utf-8", "replace"), file=sys.stderr)
    raise SystemExit(res.returncode)
assert "PAGE_ERRORS []" in out
assert "UI_RELOAD_RIGHT_SPH -4.0" in out

cl = subprocess.run(SSH + ["bash -s --"], input=CLEAN.encode("utf-8"), capture_output=True)
print("CLEANUP_REMAIN", cl.stdout.decode("utf-8", "replace").strip())
if cl.returncode != 0:
    print(cl.stderr.decode("utf-8", "replace"), file=sys.stderr)
    raise SystemExit(cl.returncode)
print("RX_AUTOSAVE_ALL_PASS")
