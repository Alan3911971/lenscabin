# -*- coding: utf-8 -*-
"""诊断：页面加载时报 "Unexpected token '<'" 是哪个接口返回了 HTML。
只读：登录 + 打开页面 + 监听网络，不做任何写操作。"""
import sys, time, json
sys.path.insert(0, '.')
import os
os.environ.setdefault("CDP_PORT", "9224")
from _cdp import open_tab

BASE = "https://lenscabin.com/merchant"
c, _ = open_tab(BASE + "/login", wait_ms=2500)
if "login" in (c.js("location.href") or ""):
    c.type_text('input[name="username"]', "sjdz", wait_ms=250)
    c.type_text('input[name="password"]', "admin321", wait_ms=250)
    c.click('button[type="submit"]', wait_ms=3500)
print("登录后:", c.js("location.href"))

c.send("Network.enable")
c.send("Runtime.enable")
c.goto(BASE + "/ai/pipeline?tab=pipeline", wait_ms=3000)
c.drain(7)

reqs, bad, failed = {}, [], []
for ev in c.events:
    m = ev.get("method")
    p = ev.get("params", {})
    if m == "Network.responseReceived":
        r = p.get("response", {})
        rid = p.get("requestId")
        reqs[rid] = r.get("url", "")
        ct = (r.get("mimeType") or "")
        url = r.get("url", "")
        if "/merchant/" in url and ("api/" in url):
            print("  [%s] %s  mime=%s" % (r.get("status"), url.split("/merchant")[-1], ct))
        if "html" in ct and ("/api/" in url or "fetch" in url):
            bad.append((rid, r.get("status"), url))
    elif m == "Network.loadingFailed":
        failed.append((p.get("requestId"), p.get("errorText")))
    elif m == "Runtime.exceptionThrown":
        d = p.get("exceptionDetails", {})
        print("  !! JS异常:", (d.get("text") or "")[:120])
    elif m == "Runtime.consoleAPICalled":
        if p.get("type") in ("error", "warning"):
            args = " ".join(str(a.get("value", a.get("description", "")))[:90] for a in p.get("args", []))
            print("  ! 控制台%s: %s" % (p.get("type"), args))

print("\n=== 返回 HTML 的接口（就是报错源头）===")
for rid, st, url in bad:
    print("  http=%s %s" % (st, url))
    try:
        b = c.send("Network.getResponseBody", {"requestId": rid}).get("body", "")
        print("     body前160字符:", b[:160].replace("\n", " "))
    except Exception as e:
        print("     取body失败:", e)
if not bad:
    print("  无（未捕获到 HTML 响应）")

print("\n=== 失败请求 ===")
for rid, err in failed:
    print("  %s %s" % (reqs.get(rid, rid), err))

c.shot("_diag_net.png")
c.close()
