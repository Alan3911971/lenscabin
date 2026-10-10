# -*- coding: utf-8 -*-
"""在干净的标签里静置观察：不做任何点击，看 /select 会不会自己反复触发。只读。"""
import sys, time, json, os, urllib.request
sys.path.insert(0, '.')
os.environ.setdefault("CDP_PORT", "9224")
from _cdp import open_tab, list_tabs

# 注意：关掉最后一个标签会让 Chrome 直接退出，所以这里只新建、不关闭
tabs = [t for t in list_tabs() if t.get("type") == "page"]
print("当前标签数:", len(tabs))

BASE = "https://lenscabin.com/merchant"
c, _ = open_tab(BASE + "/login", wait_ms=2500)
if "login" in (c.js("location.href") or ""):
    c.type_text('input[name="username"]', "sjdz", wait_ms=250)
    c.type_text('input[name="password"]', "admin321", wait_ms=250)
    c.click('button[type="submit"]', wait_ms=3500)

c.send("Page.addScriptToEvaluateOnNewDocument", {"source": """
(function(){
  window.__sel=[]; window.__clicks=[];
  var of=window.fetch;
  window.fetch=function(u){
    try{ if(String(u).indexOf('/select')>=0){ window.__sel.push({t:Date.now(), trust:'fetch', stack:(new Error()).stack}); } }catch(e){}
    return of.apply(this,arguments);
  };
  document.addEventListener('click', function(e){
    window.__clicks.push({t:Date.now(), x:e.clientX, y:e.clientY, isTrusted:e.isTrusted, tag:(e.target&&e.target.className)||''});
  }, true);
})();
"""})

c.send("Network.enable")
c.events = []
c.goto(BASE + "/ai/pipeline?tab=pipeline", wait_ms=5000)
print("静置 20 秒，不做任何点击…")
c.drain(20)

print("select 调用次数:", c.js("(window.__sel||[]).length"))
print("页面收到的点击事件:", c.js("JSON.stringify(window.__clicks||[])"))

# 网络层统计
sel_net = 0
for ev in c.events:
    if ev.get("method") == "Network.requestWillBeSent":
        if "/select" in ev.get("params", {}).get("request", {}).get("url", ""):
            sel_net += 1
print("网络层 select 请求数:", sel_net)

if c.js("(window.__sel||[]).length"):
    print("首次栈:\n", c.js("(window.__sel||[])[0].stack"))
c.close()
