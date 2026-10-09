# -*- coding: utf-8 -*-
"""真实浏览器现场演示（有头窗口，用户肉眼可见）：
登录 → 创作流水线 → 真实点击任务 → 操作过程 / 生成过程 / 二次调整 三个面板。
纯前端操作，不写任何生产数据（二次调整只输入不提交）。"""
import sys, time, os
sys.path.insert(0, '.')
os.environ.setdefault("CDP_PORT", "9224")
from _cdp import open_tab

BASE = "https://lenscabin.com/merchant"
USER, PWD = "sjdz", "admin321"


def say(s):
    print(s, flush=True)
    time.sleep(0.4)


c, tid = open_tab(BASE + "/login", wait_ms=2500)

# 窗口最大化 + 切到前台，确保用户能看见
try:
    w = c.send("Browser.getWindowForTarget", {"targetId": tid})
    c.send("Browser.setWindowBounds", {"windowId": w["windowId"], "bounds": {"windowState": "maximized"}})
    say("① 窗口已最大化并切到前台")
except Exception as e:
    say("窗口最大化失败(不影响演示): %s" % e)
c.bring_to_front()
time.sleep(1.5)

say("② 当前页: %s | %s" % (c.js("location.href"), c.js("document.title")))

if "login" in (c.js("location.href") or ""):
    say("③ 真实键盘输入账号密码…")
    c.type_text('input[name="username"]', USER, wait_ms=400)
    c.type_text('input[name="password"]', PWD, wait_ms=400)
    c.highlight('button[type="submit"]', ms=1200)
    say("④ 点击「登录」")
    c.click('button[type="submit"]', wait_ms=4000)
    say("   登录后: %s" % c.js("location.href"))
else:
    say("③ 已有登录态，跳过登录")

say("⑤ 打开「创作流水线」")
c.goto(BASE + "/ai/pipeline?tab=pipeline", wait_ms=4000)
say("   URL: %s | 标题: %s" % (c.js("location.href"), c.js("document.title")))

# 高亮左侧任务列表
n_task = c.js("document.querySelectorAll('[onclick*=\"plPickTask\"]').length")
say("⑥ 左侧任务列表共 %s 条，高亮列表区域" % n_task)
c.highlight('[onclick*="plPickTask"]', ms=1500)

say("⑦ 真实鼠标点击第 1 条任务")
c.click('[onclick*="plPickTask"]', wait_ms=2500)
say("   已选任务: %s" % c.js("(typeof PL_TASK!=='undefined'&&PL_TASK)?(PL_TASK.taskId+' / '+PL_TASK.status):'(无)'"))
c.shot("_live_1_task_detail.png")

# 操作过程（五步条）
say("⑧ 高亮「操作过程」五步流程条")
ok_bar = c.js("""(function(){var a=Array.from(document.querySelectorAll('*')).filter(function(e){
   return e.children.length===0 && (e.textContent||'').trim()==='操作过程';});
   if(!a.length) return false; a[0].scrollIntoView({block:'center'}); return true;})()""")
c.highlight('#plProcessBar', ms=2000) if c.js("!!document.getElementById('plProcessBar')") else c.js(
    "(function(){var a=Array.from(document.querySelectorAll('div')).filter(function(e){"
    "return (e.textContent||'').indexOf('操作过程')>=0;})[0];if(a){a.scrollIntoView({block:'center'});"
    "a.style.outline='3px solid #ef4444';a.style.outlineOffset='3px';}})()")
say("   操作过程存在: %s" % ok_bar)

# 生成过程（时间线，默认折叠）
say("⑨ 展开并高亮「生成过程」时间线")
c.js("(function(){if(typeof plToggleGen==='function'){var b=document.getElementById('plGenBox');"
     "if(b) plToggleGen('plGenBox');}})()")
time.sleep(0.8)
c.js("(function(){var a=Array.from(document.querySelectorAll('div')).filter(function(e){"
     "return (e.textContent||'').indexOf('生成过程')>=0;})[0];if(a&&a.scrollIntoView)a.scrollIntoView({block:'center'});})()")
time.sleep(0.6)
say("   生成过程模块: %s" % ("有" if c.js("(document.body.innerText||'').indexOf('生成过程')>=0") else "无"))
c.shot("_live_2_gen_process.png")

# 二次调整面板（只输入，不提交 → 不写库）
say("⑩ 高亮「二次调整」面板，真实键盘输入一段调整要求（不提交）")
c.js("(function(){var a=Array.from(document.querySelectorAll('div')).filter(function(e){"
     "return (e.textContent||'').indexOf('二次调整')>=0;})[0];if(a&&a.scrollIntoView)a.scrollIntoView({block:'center'});})()")
time.sleep(0.8)
box = c.js("""(function(){var t=document.querySelectorAll('textarea');
   for(var i=0;i<t.length;i++){ if(t[i].offsetParent!==null) return i; } return -1;})()""")
say("   可见输入框索引: %s" % box)
if box is not None and box >= 0:
    # 先聚焦到可见的那个 textarea，再逐字符真实键盘输入（只输入，不点提交 → 不写库）
    c.js("(function(){var t=document.querySelectorAll('textarea');"
         "for(var i=0;i<t.length;i++){if(t[i].offsetParent!==null){t[i].focus();"
         "t[i].style.outline='3px solid #ef4444';t[i].style.outlineOffset='3px';return i;}}return -1;})()")
    time.sleep(0.8)
    for ch in "口语化一点，别太像广告文案":
        c.send("Input.dispatchKeyEvent", {"type": "char", "text": ch}, wait=False)
        time.sleep(0.04)
    time.sleep(0.8)
    say("   输入内容: %s" % c.js("(function(){var t=document.querySelectorAll('textarea');"
                                "for(var i=0;i<t.length;i++){if(t[i].offsetParent!==null)return t[i].value;}return '';})()"))
c.shot("_live_3_tune_panel.png")

say("\n演示完成。窗口保持打开，你可以自己继续点。")
say("截图: _live_1_task_detail.png / _live_2_gen_process.png / _live_3_tune_panel.png")
