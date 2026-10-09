# -*- coding: utf-8 -*-
"""诊断2：打印所有 /merchant/api 请求的状态与响应体开头，找出返回 HTML 的接口。只读。"""
import sys, time, json, os
sys.path.insert(0, '.')
os.environ.setdefault("CDP_PORT", "9224")
from _cdp import open_tab

BASE = "https://lenscabin.com/merchant"
c, _ = open_tab(BASE + "/login", wait_ms=2500)
if "login" in (c.js("location.href") or ""):
    c.type_text('input[name="username"]', "sjdz", wait_ms=250)
    c.type_text('input[name="password"]', "admin321", wait_ms=250)
    c.click('button[type="submit"]', wait_ms=3500)

c.send("Network.enable")
c.send("Runtime.enable")
c.events = []
c.goto(BASE + "/ai/pipeline?tab=pipeline", wait_ms=4000)
c.drain(6)

# 记录每条请求
info = {}
for ev in c.events:
    m, p = ev.get("method"), ev.get("params", {})
    if m == "Network.requestWillBeSent":
        r = p.get("request", {})
        if "/api/" in r.get("url", ""):
            info[p.get("requestId")] = {"url": r["url"].split("/merchant")[-1], "method": r.get("method")}
    elif m == "Network.responseReceived":
        r = p.get("response", {})
        d = info.setdefault(p.get("requestId"), {})
        d["status"] = r.get("status")
        d["mime"] = r.get("mimeType")
        d.setdefault("url", r.get("url", "").split("/merchant")[-1])

print("=== 页面加载期间的 API 调用 ===")
for rid, d in info.items():
    if "status" not in d:
        continue
    line = "  [%s] %-6s %s (mime=%s)" % (d["status"], d.get("method", "?"), d["url"], d.get("mime"))
    print(line)
    if d["status"] != 200:
        try:
            b = c.send("Network.getResponseBody", {"requestId": rid}).get("body", "")
            print("        body:", b[:200].replace("\n", " "))
        except Exception as e:
            print("        取body失败:", e)

# 再模拟一次点击任务（用户操作路径），看是否出现 HTML
c.events = []
c.click_text("CP", ".pl-task-item", wait_ms=3000) if False else None
c.drain(5)
print("\n=== 点击后新增的非200 ===")
for ev in c.events:
    if ev.get("method") == "Network.responseReceived":
        r = ev.get("params", {}).get("response", {})
        if "/api/" in r.get("url", "") and r.get("status") != 200:
            print("  [%s] %s" % (r.get("status"), r["url"].split("/merchant")[-1]))

c.shot("_diag_net2.png")
c.close()
