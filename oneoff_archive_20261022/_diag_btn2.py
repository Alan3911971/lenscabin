# -*- coding: utf-8 -*-
"""诊断：3 个重跑按钮各自在视口里的坐标、最顶层元素是否就是它自己（是否被遮挡）。只读。"""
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
c.goto(BASE + "/ai/pipeline?tab=pipeline", wait_ms=4000)
c.send("Page.reload", {"ignoreCache": True})
time.sleep(4.5)

pos = c.js("""(function(){var el=document.querySelector('[onclick*="plPickTask(\\'%s\\')"]');
  if(!el) return null; el.scrollIntoView({block:'center'});
  var r=el.getBoundingClientRect(); return {x:r.left+r.width/2,y:r.top+r.height/2};})()""" % TARGET)
for t in ("mousePressed", "mouseReleased"):
    c.send("Input.dispatchMouseEvent", {"type": t, "x": pos["x"], "y": pos["y"], "button": "left",
                                        "clickCount": 1, "buttons": 1 if t == "mousePressed" else 0}, wait=False)
time.sleep(2.5)

print("视口:", c.js("JSON.stringify({w:innerWidth,h:innerHeight,scrollY:Math.round(scrollY),dpr:devicePixelRatio,zoom:Math.round((outerWidth/innerWidth)*100)/100})"))
info = c.js("""(function(){
  var a=Array.from(document.querySelectorAll('span[onclick*="plRerun"]'));
  return a.map(function(e,i){
    var r0=e.getBoundingClientRect();
    var r=r0;
    var cx=r.left+r.width/2, cy=r.top+r.height/2;
    var top=document.elementFromPoint(cx,cy);
    return {i:i, txt:(e.textContent||'').trim().slice(0,16),
            x:Math.round(cx), y:Math.round(cy), w:Math.round(r.width), h:Math.round(r.height),
            inView:(r.top>=0&&r.bottom<=innerHeight),
            topTag: top?top.tagName:null, topClass:(top&&top.className)?String(top.className).slice(0,30):null,
            hitSelf: top===e, hitChild: !!(top&&e.contains(top)),
            pos:e.style.position||'(static)', z:e.style.zIndex||'-'};
  });})()""")
for d in (info or []):
    print("  ", json.dumps(d, ensure_ascii=False))

# 看看按钮祖先里有没有把它盖住的定位元素
print("\n按钮祖先链（第1个）:")
print(c.js("""(function(){var e=document.querySelector('span[onclick*="plRerun"]');
  var out=[]; while(e && out.length<8){ var s=getComputedStyle(e);
    out.push(e.tagName+'.'+String(e.className||'').slice(0,26)+' pos='+s.position+' z='+s.zIndex+' ov='+s.overflow);
    e=e.parentElement;} return out.join('\\n');})()"""))
c.shot("_diag_btn2.png")
c.close()
