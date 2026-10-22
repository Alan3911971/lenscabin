# -*- coding: utf-8 -*-
"""生成分发页静态预览：把改造后的 distribute.html 注入生产真实只读数据，供用户线下查看样式"""
import json, re, io, os, subprocess

BASE = r"D:\workspace-java\lenscabin-platform"
SRC = os.path.join(BASE, "mod-merchant", "src", "main", "resources", "templates", "merchant", "ai", "distribute.html")
OUT = os.path.join(BASE, "_preview_distribute.html")
NODE = r"C:\Users\Administrator\.workbuddy\binaries\node\versions\22.22.2-6\node.exe"

tasks = json.load(open(os.path.join(BASE, "_distribute_real.json"), encoding="utf-8"))
accounts = {
    "抖音": [
        {"id": "69c92aac398e5ae930132536", "name": "门店主号"},
        {"id": "69c92aac398e5ae930139999", "name": "员工小号（演示）"},
    ],
    "快手": [{"id": "69c92af5546bcc77c0b1bd7b", "name": "门店主号"}],
    "小红书": [{"id": "69c92b95398e5ae9301332b6", "name": "门店种草号"}],
    "哔哩哔哩": [{"id": "69c92bbf1b69ccf11cfdf632", "name": ""}],
    "头条号": [{"id": "69c92bfd398e5ae9301339bb", "name": ""}],
}
for t in tasks:
    p = t.get("platform")
    t["accountName"] = (accounts.get(p) or [{}])[0].get("name", "") or ""
    if p == "抖音" and int(t["id"]) % 2 == 0:
        t["accountName"] = "员工小号（演示）"

# 个人账号体系真实数据（lc_platform_account，只读导出）
pa_rows = []
_pa = os.path.join(BASE, "_pa_raw.tsv")
if os.path.exists(_pa):
    for line in open(_pa, encoding="utf-8"):
        line = line.rstrip("\n")
        if not line.strip():
            continue
        p = line.split("\t")
        if len(p) < 8:
            continue
        login_state = ("VALID" if p[7] == "valid" else "EXPIRED") if p[4] == "ACTIVE" else "UNBOUND"
        pa_rows.append({"id": int(p[0]), "platform": p[1], "platformName": p[2], "accountName": p[3],
                        "status": p[4], "lastActiveAt": p[5], "bindAt": p[6], "loginState": login_state})
pa_list = pa_rows

html = open(SRC, encoding="utf-8").read()

# 1) JS 语法校验
m = re.search(r"<script>(.*?)</script>", html, re.S)
if m:
    js = m.group(1)
    tmp = os.path.join(BASE, "_ds_check.js")
    open(tmp, "w", encoding="utf-8").write(js)
    r = subprocess.run([NODE, "--check", tmp], capture_output=True, text=True)
    print("node --check:", "PASS" if r.returncode == 0 else "FAIL\n" + r.stderr[:800])

# 2) 注入真实数据（离线预览）
demo = json.dumps({"accounts": accounts, "tasks": tasks, "paList": pa_list}, ensure_ascii=False)
old = "var DS_DEMO = null;"
assert old in html, "未找到 DS_DEMO 声明锚点"
html = html.replace(old, "var DS_DEMO = " + demo + ";", 1)
print("个人账号:", len(pa_list), "条 | ACTIVE",
      len([r for r in pa_list if r["status"] == "ACTIVE"]),
      "| 登录态有效", len([r for r in pa_list if r["loginState"] == "VALID"]))

# 2.5) 内联平台图标（预览是离线文件，访问不到 /merchant/img/）
import base64
ICON_DIR = os.path.join(BASE, "mod-merchant", "src", "main", "resources", "static", "merchant", "img", "platform")
icons = {}
if os.path.isdir(ICON_DIR):
    for fn in sorted(os.listdir(ICON_DIR)):
        ext = fn.rsplit(".", 1)[-1].lower()
        mime = {"png": "image/png", "svg": "image/svg+xml"}.get(ext, "application/octet-stream")
        with open(os.path.join(ICON_DIR, fn), "rb") as f:
            icons[fn] = "data:%s;base64,%s" % (mime, base64.b64encode(f.read()).decode())
html = html.replace("<script>", "<script>window.__ICON_DATA = " + json.dumps(icons, ensure_ascii=False) + ";", 1)
print("icons inlined:", len(icons))

# 3) 预览页顶部加一条说明条
note = ('<div style="background:#fffbeb;border-bottom:1px solid #fde68a;padding:10px 20px;font-size:12px;color:#92400e;">'
        '静态预览：平台账号（个人账号体系）与发布台账均为<b>生产真实只读数据</b>，扫码/解绑在预览模式下不会真的执行。</div>')
html = html.replace('<div style="flex:1;background:#f8fafc;padding:20px;', note + '<div style="flex:1;background:#f8fafc;padding:20px;', 1)

open(OUT, "w", encoding="utf-8").write(html)
print("preview:", OUT, len(html), "chars")
print("accounts:", len(accounts), "tasks:", len(tasks))
