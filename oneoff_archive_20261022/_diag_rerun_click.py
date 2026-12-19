# -*- coding: utf-8 -*-
"""诊断：重跑按钮在视口里的实际位置、是否被遮挡（elementFromPoint）。只读，不点。"""
import sys, time, os, json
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

pos = c.js("""(function(){var el=document.querySelector('[onclick*="plPickTask(\\'%s\\')"]');
  if(!el) return null; el.scrollIntoView({block:'center'});
  var r=el.getBoundingClientRect(); return {x:r.left+r.width/2,y:r.top+r.height/2};})()""" % TARGET)
for t in ("mousePressed", "mouseReleased"):
    c.send("Input.dispatchMouseEvent", {"type": t, "x": pos["x"], "y": pos["y"], "button": "left",
                                        "clickCount": 1, "buttons": 1 if t == "mousePressed" else 0}, wait=False)
time.sleep(2.5)

print("视口尺寸:", c.js("JSON.stringify({w:innerWidth,h:innerHeight,scrollY:scrollY})"))
info = c.js("""(function(){
  var a=Array.from(document.querySelectorAll('span[onclick*="plRerun"],button[onclick*="plRerun"]'));
  return a.map(function(e,i){
    e.scrollIntoView({block:'center'});
    var r=e.getBoundingClientRect();
    var cx=r.left+r.width/2, cy=r.top+r.height/2;
    var top=document.elementFromPoint(cx,cy);
    return {i:i, txt:(e.textContent||'').trim().slice(0,20), onclick:e.getAttribute('onclick'),
            x:Math.round(cx), y:Math.round(cy), w:Math.round(r.width), h:Math.round(r.height),
            inView: (r.top>=0 && r.bottom<=innerHeight),
            topEl: top ? (top.tagName+'.'+(top.className||'').toString().slice(0,24)) : 'null',
            isSelf: top===e, isChild: !!(top&&e.contains(top))};
  });})()""")
for d in (info or []):
    print("  ", json.dumps(d, ensure_ascii=False))

print("\nPL_RERUNNING 当前值:", c.js("typeof PL_RERUNNING!=='undefined' ? PL_RERUNNING : '(未定义)'"))
print("PL_TASK 状态:", c.js("(typeof PL_TASK!=='undefined'&&PL_TASK)?PL_TASK.status+' / step2='+PL_TASK.step2Status:'(无)'"))
print("plFailedStep 计算的目标步骤:", c.js("(typeof plFailedStep==='function'&&PL_TASK)?plFailedStep(PL_TASK):'?'"))
c.shot("_diag_rerun_pos.png")
c.close()
