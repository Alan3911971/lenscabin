# -*- coding: utf-8 -*-
"""诊断3：抓出是谁在反复调用 /select（记录 fetch 调用栈）。只读。"""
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

# 在页面脚本执行前注入 fetch 拦截，记录 /select 的调用栈
c.send("Page.addScriptToEvaluateOnNewDocument", {"source": """
(function(){
  window.__sel = [];
  var of = window.fetch;
  window.fetch = function(u){
    try{ if(String(u).indexOf('/select')>=0){ window.__sel.push({t:Date.now(), stack:(new Error()).stack}); } }catch(e){}
    return of.apply(this, arguments);
  };
})();
"""})

c.goto(BASE + "/ai/pipeline?tab=pipeline", wait_ms=5000)
c.drain(6)

n = c.js("(window.__sel||[]).length")
print("select 调用次数:", n)
if n:
    st = c.js("(window.__sel||[])[0].stack")
    print("首次调用栈:\n", st)
    # 相邻间隔
    ts = c.js("(window.__sel||[]).map(function(x){return x.t;})")
    if ts and len(ts) > 2:
        gaps = [ts[i+1]-ts[i] for i in range(len(ts)-1)]
        print("调用间隔(ms):", gaps[:12])
c.shot("_diag_net3.png")
c.close()
