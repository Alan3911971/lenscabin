# -*- coding: utf-8 -*-
"""闭环复现：在真实浏览器里清掉会话 cookie（模拟服务重启后的会话失效），
再触发一次接口调用，看是否重现用户截图里的
"网络错误：Unexpected token '<', "<!DOCTYPE "... is not valid JSON"。
复现后重新登录恢复。"""
import sys, time, os
sys.path.insert(0, '.')
os.environ.setdefault("CDP_PORT", "9224")
from _cdp import open_tab

BASE = "https://lenscabin.com/merchant"
c, tid = open_tab(BASE + "/ai/pipeline?tab=pipeline", wait_ms=4000)
c.bring_to_front()
print("当前页:", c.js("location.href"), "| 登录态:", "有" if c.js("!!document.querySelector('[onclick*=\"plPickTask\"]')") else "未知")

c.send("Network.enable")
c.js("(function(){var t=Array.from(document.querySelectorAll('*')).filter(function(e){"
     "return e.children.length===0 && (e.textContent||'').indexOf('网络错误')>=0;});"
     "t.forEach(function(e){e.remove();});})()")

print("\n>>> 清除会话 cookie（模拟服务重启后的会话失效）")
c.send("Network.clearBrowserCookies")
time.sleep(1)

print(">>> 页面内触发一次真实接口调用（走页面上真实存在的 plApi）")
r = c.js("""(function(){
  try { plApi('GET','/merchant/api/ai/pipeline/list',null,function(){}); return 'REQUEST_SENT'; }
  catch(e){ return 'SYNC_ERR:'+e.message; }})()""")
print("   调用结果:", r)
time.sleep(3.5)

toast = c.js("""(function(){
  var a=Array.from(document.querySelectorAll('*')).filter(function(e){
    return e.children.length===0 && (e.textContent||'').indexOf('网络错误')>=0;});
  return a.length ? a[0].textContent.trim() : '(没抓到提示)';})()""")
print("\n>>> 屏幕上的提示:", toast)
c.shot("_repro_error.png")
print(">>> 已截图 _repro_error.png")

# 恢复登录态，便于后续继续演示
print("\n>>> 重新登录恢复")
c.goto(BASE + "/login", wait_ms=2500)
if "login" in (c.js("location.href") or ""):
    c.type_text('input[name="username"]', "sjdz", wait_ms=300)
    c.type_text('input[name="password"]', "admin321", wait_ms=300)
    c.click('button[type="submit"]', wait_ms=3500)
print("   恢复后:", c.js("location.href"))
