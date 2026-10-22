# -*- coding: utf-8 -*-
"""生产后台演示（续）：登录后点进「创作流水线」→ 真实点击任务 → 看内容详情面板"""
import sys, time
sys.path.insert(0, '.')
from _cdp import open_tab

BASE = "https://lenscabin.com/merchant"
USER, PWD = "sjdz", "admin321"

c, _ = open_tab(BASE + "/login", wait_ms=2000)
if "login" in (c.js("location.href") or ""):
    c.type_text('input[name="username"]', USER, wait_ms=300)
    c.type_text('input[name="password"]', PWD, wait_ms=300)
    c.click('button[type="submit"]', wait_ms=3500)
print("== 登录 ==", c.js("location.href"), "|", c.js("document.title"))

print("\n== 找创作流水线入口 ==")
tabs = c.js("""(function(){
  return Array.from(document.querySelectorAll('[onclick],a[href]')).map(function(e){
    var t=(e.textContent||'').trim().replace(/\\s+/g,' ').slice(0,14);
    var a=e.getAttribute('onclick')||e.getAttribute('href')||'';
    return t+'  >>  '+a.slice(0,50);
  }).filter(function(s){return s.indexOf('流水线')>=0||s.indexOf('pipeline')>=0;});})()""")
for t in (tabs or []):
    print("   ", t)

print("\n== 点进创作流水线 ==")
c.goto(BASE + "/ai/pipeline?tab=pipeline", wait_ms=3500)
print("   URL:", c.js("location.href"))
txt = c.js("document.body.innerText.slice(0,400)") or ''
print("   页面文本:", txt.replace('\n', ' | ')[:260])
has_cols = c.js("""(function(){var t=document.body.innerText;
  return {kw:t.indexOf('关键词')>=0, topic:t.indexOf('选题')>=0, content:t.indexOf('内容')>=0};})()""")
print("   五列关键词/选题/内容:", has_cols)
c.shot("_demo_p1_pipeline_tab.png")

print("\n== 真实点击第一个任务 ==")
hit = c.js("""(function(){
  var sels=['[onclick*="selectTask"]','[onclick*="plPick"]','.task-card','.task-item','[data-task-id]','[data-id]'];
  for(var s=0;s<sels.length;s++){
    var els=document.querySelectorAll(sels[s]);
    if(els.length){ var e=els[0]; e.scrollIntoView({block:'center'});
      var r=e.getBoundingClientRect();
      return {sel:sels[s],n:els.length,x:r.left+r.width/2,y:r.top+r.height/2,txt:(e.textContent||'').trim().slice(0,60)}; }
  }
  return null;})()""")
print("   命中:", hit)
if hit:
    for t in ("mousePressed", "mouseReleased"):
        c.send("Input.dispatchMouseEvent", {"type": t, "x": hit["x"], "y": hit["y"], "button": "left",
                                            "clickCount": 1, "buttons": 1 if t == "mousePressed" else 0}, wait=False)
    time.sleep(3)
    chk = c.js("""(function(){var t=document.body.innerText;return {
      操作过程:t.indexOf('操作过程')>=0, 生成过程:t.indexOf('生成过程')>=0,
      二次调整:t.indexOf('二次调整')>=0, 重跑:t.indexOf('重跑')>=0};})()""")
    print("   内容详情面板:", chk)
    print("   重跑按钮文本:", c.js("""(function(){var a=Array.from(document.querySelectorAll('span,button,a'));
      var r=a.filter(function(e){return (e.textContent||'').indexOf('重跑')>=0;});
      return r.length?r.map(function(e){return e.textContent.trim();}):'(无)';})()"""))
c.shot("_demo_p2_task_detail.png")
c.close()
print("\n截图: _demo_p1_pipeline_tab.png, _demo_p2_task_detail.png")
