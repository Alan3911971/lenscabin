# -*- coding: utf-8 -*-
"""现场验证修复效果：在真实有头浏览器里清掉会话，再触发一次接口调用，
应该看到「登录已过期，正在跳转登录页…」而不是「网络错误：Unexpected token '<'」。"""
import sys, time, os
sys.path.insert(0, '.')
os.environ.setdefault("CDP_PORT", "9224")
from _cdp import open_tab

BASE = "https://lenscabin.com/merchant"
c, tid = open_tab(BASE + "/login", wait_ms=2500)
c.bring_to_front()
if "login" in (c.js("location.href") or ""):
    c.type_text('input[name="username"]', "sjdz", wait_ms=300)
    c.type_text('input[name="password"]', "admin321", wait_ms=300)
    c.click('button[type="submit"]', wait_ms=3500)
    print(">>> 已登录:", c.js("location.href"))
c.goto(BASE + "/ai/pipeline?tab=pipeline", wait_ms=4000)
# 强制绕过缓存重新加载，确保拿到这次部署的新版页面
c.send("Page.reload", {"ignoreCache": True})
time.sleep(4.5)
print("页面已加载，plApi 含 401 判断:", c.js("String(plApi).indexOf('401') >= 0"))
c.send("Network.enable")
c.send("Network.clearBrowserCookies")
print(">>> 已清掉会话 cookie（模拟服务重启后会话失效）")
time.sleep(1)

c.js("(function(){try{plApi('GET','/merchant/api/ai/pipeline/list',null,function(){});}catch(e){}})()")
# 提示出现后 1.2 秒就会跳走，这里轮询赶在跳转前抓住它
toast = ''
for _ in range(16):          # 最多等 3.2 秒
    time.sleep(0.2)
    toast = c.js("(function(){var t=document.getElementById('globalToast');"
                 "return t ? (t.innerText||'').trim() : '';})()") or ''
    if toast:
        break
print(">>> 屏幕提示:", toast or '(未捕获到)')
c.shot("_live_fix_expired.png")
time.sleep(2.5)
print(">>> 2.5 秒后所在页面:", c.js("location.href"))
c.shot("_live_fix_redirect.png")
c.close()
