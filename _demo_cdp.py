# -*- coding: utf-8 -*-
"""生产后台真实操作演示（规矩30）：CDP 驱动真实浏览器
登录 → 进创作流水线 → 真实点击任务 → 检查本次上线的面板。
只读探查 + 界面交互，不写任何生产业务数据。
"""
import sys, time
sys.path.insert(0, '.')
from _cdp import open_tab

BASE = "https://lenscabin.com/merchant"
USER, PWD = "sjdz", "admin321"

c, _ = open_tab(BASE + "/login", wait_ms=2500)

print("== 步骤1 打开生产登录页 ==")
print("   URL  :", c.js("location.href"))
print("   TITLE:", c.js("document.title"))
c.shot("_demo_s1_login.png")

print("== 步骤2 真实输入账号密码并点登录 ==")
c.type_text('input[name="username"]', USER, wait_ms=400)
c.type_text('input[name="password"]', PWD, wait_ms=400)
print("   已输入 username=%s password=%s" % (
    c.js("document.querySelector('input[name=username]').value"),
    c.js("(document.querySelector('input[name=password]').value||'').length + ' 位'")))
c.shot("_demo_s2_filled.png")
c.click('button[type="submit"]', wait_ms=3500)
print("   登录后 URL:", c.js("location.href"))
print("   登录后 TITLE:", c.js("document.title"))
err = c.js("(function(){var a=document.querySelector('.alert-danger,.alert,.error,text-danger');return a?a.textContent.trim():'';})()")
print("   页面提示:", err or '(无)'[:0] or '(无)')
c.shot("_demo_s3_after_login.png")

print("== 步骤3 进入创作流水线 ==")
c.goto(BASE + "/ai/pipeline?v=20261009-2012", wait_ms=4000)
print("   URL  :", c.js("location.href"))
print("   TITLE:", c.js("document.title"))
print("   页面是否含 plIsStuck:", c.js("document.documentElement.innerHTML.indexOf('plIsStuck') >= 0"))
print("   页面是否含 plRerun  :", c.js("document.documentElement.innerHTML.indexOf('plRerun') >= 0"))
print("   页面是否含 重跑     :", c.js("document.documentElement.innerHTML.indexOf('重跑') >= 0"))
tasks = c.js("(function(){var t=document.querySelectorAll('[onclick*=\"selectTask\"],[onclick*=\"plPick\"],.task-card,.pipeline-task');"
             "return {count:document.querySelectorAll('[onclick]').length, body:document.body.innerText.slice(0,300)};})()")
print("   可见文本片段:", (tasks.get('body') or '').replace('\n', ' | ')[:220])
c.shot("_demo_s4_pipeline.png")

print("== 步骤4 真实点击第一个任务，展开内容详情 ==")
clicked = c.js("""(function(){
  var sels=['[onclick*="selectTask"]','[onclick*="plPick"]','.task-item','.task-card','[data-task-id]'];
  for(var s=0;s<sels.length;s++){
    var el=document.querySelector(sels[s]);
    if(el){ el.scrollIntoView({block:'center'});
      var r=el.getBoundingClientRect();
      return {sel:sels[s],x:r.left+r.width/2,y:r.top+r.height/2}; }
  }
  return null;})()""")
print("   命中元素:", clicked)
if clicked:
    for t in ("mousePressed", "mouseReleased"):
        c.send("Input.dispatchMouseEvent", {"type": t, "x": clicked["x"], "y": clicked["y"],
                                            "button": "left", "clickCount": 1,
                                            "buttons": 1 if t == "mousePressed" else 0}, wait=False)
    time.sleep(3)
    print("   点击后 是否出现 操作过程:", c.js("document.body.innerText.indexOf('操作过程') >= 0"))
    print("   点击后 是否出现 生成过程:", c.js("document.body.innerText.indexOf('生成过程') >= 0"))
    print("   点击后 是否出现 二次调整:", c.js("document.body.innerText.indexOf('二次调整') >= 0"))
    print("   点击后 是否出现 重跑    :", c.js("document.body.innerText.indexOf('重跑') >= 0"))
c.shot("_demo_s5_detail.png")

print("== 步骤5 检查当前可见任务的状态（判定重跑按钮为何不出现）==")
print("   页面任务状态文本:", (c.js("document.body.innerText.slice(0,600)") or '').replace('\n', ' | ')[:400])
c.shot("_demo_s6_status.png")
c.close()
print("演示完成，截图: _demo_s1_login.png ~ _demo_s6_status.png")
