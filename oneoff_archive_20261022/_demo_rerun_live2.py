# -*- coding: utf-8 -*-
"""二次演示（带打桩）：真实点击重跑按钮，同时记录 plRerun 调用、regenerate 请求状态、
toast 文案，以及点击后页面是否自动刷新。"""
import sys, time, os
sys.path.insert(0, '.')
os.environ.setdefault("CDP_PORT", "9224")
from _cdp import open_tab

BASE = "https://lenscabin.com/merchant"
TARGET = "CP886FEDCF"
c, tid = open_tab(BASE + "/login", wait_ms=2500)
if "login" in (c.js("location.href") or ""):
    c.type_text('input[name="username"]', "sjdz", wait_ms=250)
    c.type_text('input[name="password"]', "admin321", wait_ms=250)
    c.click('button[type="submit"]', wait_ms=3500)
c.goto(BASE + "/ai/pipeline?tab=pipeline", wait_ms=4000)
c.send("Page.reload", {"ignoreCache": True})
time.sleep(4.5)
c.bring_to_front()

# 打桩：记录 plRerun 调用 / regenerate 请求 / toast
c.js("""(function(){
  window.__log={rerun:[],regen:[],toasts:[]};
  var _f=window.fetch;
  window.fetch=function(u,o){
    var url=String(u);
    if(url.indexOf('/regenerate')>=0){
      var rec={url:url,t:Date.now(),status:null,ct:null};
      window.__log.regen.push(rec);
      var p=_f.apply(this,arguments);
      p.then(function(r){rec.status=r.status;rec.ct=r.headers.get('content-type');},
             function(e){rec.err=String(e);});
      return p;
    }
    return _f.apply(this,arguments);
  };
  var _st=window.showToast;
  window.showToast=function(m){window.__log.toasts.push(m);return _st.apply(this,arguments);};
  var _rr=window.plRerun;
  window.plRerun=function(s){window.__log.rerun.push(s===undefined?'(undefined)':s);return _rr.apply(this,arguments);};
  return 'ok';})()""")

pos = c.js("""(function(){var el=document.querySelector('[onclick*="plPickTask(\\'%s\\')"]');
  if(!el) return null; el.scrollIntoView({block:'center'});
  var r=el.getBoundingClientRect(); return {x:r.left+r.width/2,y:r.top+r.height/2};})()""" % TARGET)
for t in ("mousePressed", "mouseReleased"):
    c.send("Input.dispatchMouseEvent", {"type": t, "x": pos["x"], "y": pos["y"], "button": "left",
                                        "clickCount": 1, "buttons": 1 if t == "mousePressed" else 0}, wait=False)
time.sleep(2.5)
print("点击前任务:", c.js("PL_TASK.taskId+' / '+PL_TASK.status+' / step2='+PL_TASK.step2Status"))

# 关键：内容详情是 overflow:auto 的滚动容器，scrollIntoView 后必须等滚动停下再取坐标，
# 否则算出来的是旧位置（上一次演示就是这么点空的）。
print("重跑按钮数量:", c.js("document.querySelectorAll('span[onclick*=\"plRerun\"]').length"))
c.js("""(function(){var a=document.querySelectorAll('span[onclick*="plRerun"]');
  a[0].scrollIntoView({block:'center'});
  a[0].style.outline='3px solid #ef4444'; a[0].style.outlineOffset='3px';})()""")
time.sleep(1.2)          # 等滚动容器停稳
btn = c.js("""(function(){var e=document.querySelectorAll('span[onclick*="plRerun"]')[0];
  var r=e.getBoundingClientRect(); var cx=r.left+r.width/2, cy=r.top+r.height/2;
  var top=document.elementFromPoint(cx,cy);
  return {txt:(e.textContent||'').trim(),x:cx,y:cy,hit:(top===e||e.contains(top)),topTag:top?top.tagName:'null'};})()""")
print("重跑按钮（滚动停稳后重取坐标）:", btn)
c.shot("_live_rerun_3_before.png")
if not btn or not btn.get("hit"):
    print("!! 坐标未命中按钮，放弃点击"); c.close(); sys.exit(1)

for t in ("mousePressed", "mouseReleased"):
    c.send("Input.dispatchMouseEvent", {"type": t, "x": btn["x"], "y": btn["y"], "button": "left",
                                        "clickCount": 1, "buttons": 1 if t == "mousePressed" else 0}, wait=False)
time.sleep(1.2)
print("\n>>> 点击后 1.2 秒:")
print("    打桩记录 plRerun 入参:", c.js("JSON.stringify(window.__log.rerun)"))
print("    打桩记录 toast:", c.js("JSON.stringify(window.__log.toasts)"))
print("    PL_RERUNNING:", c.js("typeof PL_RERUNNING!=='undefined'?PL_RERUNNING:'(未定义)'"))
print("    屏幕 toast:", c.js("(function(){var t=document.getElementById('globalToast');return t?(t.innerText||'').trim():'(无)';})()"))
print("    regenerate 请求:", c.js("JSON.stringify(window.__log.regen)"))

print("\n>>> 轮询等待（每 4 秒看一次页面内存数据是否刷新）…")
for i in range(11):
    time.sleep(4)
    st = c.js("PL_TASK.status+' / step2='+PL_TASK.step2Status+' / 字数='+String(PL_TASK.step2Output||'').length")
    print("    [%2ds] %s | rerunLog=%s | toast=%s" % ((i + 1) * 4, st,
          c.js("JSON.stringify(window.__log.regen.map(function(r){return r.status;}))"),
          c.js("JSON.stringify(window.__log.toasts.slice(-1))")))
    if "REVIEW" in st:
        break
print("\n>>> 结束:")
print("    页面任务状态:", c.js("PL_TASK.taskId+' / '+PL_TASK.status+' / step2='+PL_TASK.step2Status"))
print("    重跑按钮还在吗:", c.js("document.querySelectorAll('span[onclick*=\"plRerun\"]').length"))
c.shot("_live_rerun_4_after.png")
c.close()
