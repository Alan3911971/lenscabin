# -*- coding: utf-8 -*-
"""重跑完成后：刷新页面看界面（step2 已生成、重跑按钮是否消失）。只读。"""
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
c.goto(BASE + "/ai/pipeline?tab=pipeline", wait_ms=4500)
c.send("Page.reload", {"ignoreCache": True})
time.sleep(4.5)

pos = c.js("""(function(){var el=document.querySelector('[onclick*="plPickTask(\\'%s\\')"]');
  if(!el) return null; el.scrollIntoView({block:'center'});
  var r=el.getBoundingClientRect(); return {x:r.left+r.width/2,y:r.top+r.height/2};})()""" % TARGET)
if pos:
    for t in ("mousePressed", "mouseReleased"):
        c.send("Input.dispatchMouseEvent", {"type": t, "x": pos["x"], "y": pos["y"], "button": "left",
                                            "clickCount": 1, "buttons": 1 if t == "mousePressed" else 0}, wait=False)
    time.sleep(2.5)

print("任务状态:", c.js("(typeof PL_TASK!=='undefined'&&PL_TASK)?(PL_TASK.taskId+' / '+PL_TASK.status+' / step2='+PL_TASK.step2Status):'?'"))
print("step2 产出字数:", c.js("(typeof PL_TASK!=='undefined'&&PL_TASK)?String(PL_TASK.step2Output||'').length:0"))
print("step2 内容开头:", c.js("(function(){if(typeof PL_TASK==='undefined'||!PL_TASK)return '';return String(PL_TASK.step2Output||'').replace(/\\n/g,' | ').slice(0,120);})()"))
print("重跑按钮还有吗:", c.js("!!document.querySelector('span[onclick*=\"plRerun\"]')"))
print("按钮数量:", c.js("document.querySelectorAll('span[onclick*=\"plRerun\"]').length"))
c.shot("_live_rerun_after_refresh.png")
c.close()
