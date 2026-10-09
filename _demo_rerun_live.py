# -*- coding: utf-8 -*-
"""真实浏览器现场演示：打开失败任务 → 看到「重跑失败步骤」按钮 → 真实点击 → 看结果。
（该任务已由用户授权临时放开可见，演示完会还原）"""
import sys, time, os
sys.path.insert(0, '.')
os.environ.setdefault("CDP_PORT", "9224")
from _cdp import open_tab

BASE = "https://lenscabin.com/merchant"
TARGET = "CP886FEDCF"

c, tid = open_tab(BASE + "/login", wait_ms=2500)
c.bring_to_front()
if "login" in (c.js("location.href") or ""):
    c.type_text('input[name="username"]', "sjdz", wait_ms=300)
    c.type_text('input[name="password"]', "admin321", wait_ms=300)
    c.click('button[type="submit"]', wait_ms=3500)
    print(">>> 登录:", c.js("location.href"))

c.goto(BASE + "/ai/pipeline?tab=pipeline", wait_ms=4500)
print(">>> 页面任务数:", c.js("(typeof PL_TASKS!=='undefined')?PL_TASKS.length:'?'"),
      "| 目标任务在列表里:", c.js("(typeof PL_TASKS!=='undefined')&&PL_TASKS.some(function(t){return t.taskId==='%s';})" % TARGET))

# 真实鼠标点击那条失败任务（先滚到可见区）
pos = c.js("""(function(){
  var el=document.querySelector('[onclick*="plPickTask(\\'%s\\')"]');
  if(!el) return null;
  el.scrollIntoView({block:'center'});
  var r=el.getBoundingClientRect();
  return {x:r.left+r.width/2, y:r.top+r.height/2, txt:(el.textContent||'').trim().slice(0,40)};})()""" % TARGET)
print(">>> 目标任务元素:", pos)
if not pos:
    print("!! 列表里没找到该任务"); c.close(); sys.exit(1)
for t in ("mousePressed", "mouseReleased"):
    c.send("Input.dispatchMouseEvent", {"type": t, "x": pos["x"], "y": pos["y"], "button": "left",
                                        "clickCount": 1, "buttons": 1 if t == "mousePressed" else 0}, wait=False)
time.sleep(2.5)
print(">>> 已点击，当前任务:", c.js("(typeof PL_TASK!=='undefined'&&PL_TASK)?(PL_TASK.taskId+' / '+PL_TASK.status):'(无)'"))

# 找重跑按钮
btn = c.js("""(function(){
  var a=Array.from(document.querySelectorAll('span[onclick*="plRerun"],button[onclick*="plRerun"]'));
  if(!a.length) return null;
  a[0].scrollIntoView({block:'center'});
  a[0].style.outline='3px solid #ef4444'; a[0].style.outlineOffset='3px';
  var r=a[0].getBoundingClientRect();
  return {n:a.length, txt:(a[0].textContent||'').trim(), onclick:a[0].getAttribute('onclick'),
          x:r.left+r.width/2, y:r.top+r.height/2};})()""")
print(">>> 重跑按钮:", btn)
c.shot("_live_rerun_1_button.png")
if not btn:
    print("!! 没找到重跑按钮"); c.close(); sys.exit(1)

print(">>> 真实鼠标点击「%s」…" % btn["txt"])
for t in ("mousePressed", "mouseReleased"):
    c.send("Input.dispatchMouseEvent", {"type": t, "x": btn["x"], "y": btn["y"], "button": "left",
                                        "clickCount": 1, "buttons": 1 if t == "mousePressed" else 0}, wait=False)
time.sleep(2)
print(">>> 点击后提示:", c.js("(function(){var t=document.getElementById('globalToast');return t?(t.innerText||'').trim():'(无)';})()"))

print(">>> 等待重跑完成（最多 90 秒）…")
done = False
for i in range(30):
    time.sleep(3)
    st = c.js("(typeof PL_TASK!=='undefined'&&PL_TASK)?(PL_TASK.status+' / step2='+PL_TASK.step2Status+' / 字数='+String(PL_TASK.step2Output||'').length):'?'")
    if i % 3 == 0:
        print("    [%2ds] %s" % ((i + 1) * 3, st))
    if st and ("REVIEW" in st or "COMPLETED" in st):
        done = True
        break
print(">>> 结束状态:", c.js("(typeof PL_TASK!=='undefined'&&PL_TASK)?(PL_TASK.taskId+' / '+PL_TASK.status+' / step2='+PL_TASK.step2Status+' / step2字数='+String(PL_TASK.step2Output||'').length):'?'"))
print(">>> 重跑按钮现在还在吗:", c.js("!!document.querySelector('span[onclick*=\"plRerun\"]')"))
c.shot("_live_rerun_2_after.png")
c.close()
