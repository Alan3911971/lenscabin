# -*- coding: utf-8 -*-
"""规矩30：部署后打开生产后台真实操作演示
登录 -> 分发页 -> 读取真实状态 -> 截图 -> 真实点击「绑定账号」-> 切发布台账
"""
import os, sys, time, base64, json
os.environ.setdefault("CDP_PORT", "9223")
sys.path.insert(0, '.')
import _cdp

BASE = "https://lenscabin.com"
c, tid = _cdp.open_tab(BASE + "/merchant/login")
time.sleep(4)
print("[1] 登录页 URL :", c.js("location.href"))
print("    标题      :", c.js("document.title"))
print("    表单      :", c.js("Array.from(document.querySelectorAll('form')).map(f=>f.action+'|'+f.method).join(' ;; ')"))
print("    输入框    :", c.js("Array.from(document.querySelectorAll('input')).map(i=>i.name+':'+i.type).join(' ;; ')"))
print("    按钮      :", c.js("Array.from(document.querySelectorAll('button')).map(b=>b.type+':'+(b.textContent||'').trim()).join(' ;; ')"))
c.shot("_demo48_01_login.png")
print("    截图      : _demo48_01_login.png")

# 真实键盘输入
c.type_text("input[name=username]", "sjdz")
c.type_text("input[name=password]", "admin321")
print("    回读账号  :", c.js("document.querySelector('input[name=username]').value"))
c.shot("_demo48_02_filled.png")

# 提交：优先点按钮，失败则 form.submit()
btn = c.js("(function(){var b=document.querySelector('form button[type=submit]')||document.querySelector('form button');if(!b)return null;b.click();return b.textContent.trim();})()")
if not btn:
    c.js("document.querySelector('form').submit()")
print("[2] 点击登录按钮:", btn or "(form.submit)")
time.sleep(5)
print("    登录后 URL :", c.js("location.href"))
print("    页面标题   :", c.js("document.title"))
c.shot("_demo48_03_after_login.png")

# 进分发页
c.goto(BASE + "/merchant/ai/distribute?v=20261010-dist48", 4000)
time.sleep(3)
print("[3] 分发页 URL :", c.js("location.href"))
print("    标题      :", c.js("document.title"))
info = c.js("""(function(){
  var g=document.getElementById('platGrid');
  if(!g) return 'NO_PLATGRID';
  var cards=g.querySelectorAll('.platform-card');
  var imgs=g.querySelectorAll('.p-icon img');
  var loaded=0, broken=0;
  for(var i=0;i<imgs.length;i++){ if(imgs[i].naturalWidth>0) loaded++; else broken++; }
  var secs=g.querySelectorAll('div[style*="grid-column"]');
  var h=g.innerHTML;
  return JSON.stringify({
    卡片总数: cards.length,
    分组数: secs.length,
    图标img: imgs.length,
    图标加载成功: loaded,
    图标加载失败: broken,
    已登录保持中: (h.match(/已登录·保持中/g)||[]).length,
    登录态过期: (h.match(/登录态过期/g)||[]).length,
    未绑定: (h.match(/>未绑定</g)||[]).length,
    绑定账号按钮: (h.match(/绑定账号/g)||[]).length,
    重新扫码: (h.match(/重新扫码/g)||[]).length,
    解绑: (h.match(/解绑/g)||[]).length,
    异常串: /undefined|NaN|\\[object/.test(h)
  });
})()""")
print("    页面状态   :", info)
c.shot("_demo48_04_distribute.png")
print("    截图      : _demo48_04_distribute.png")

# 全页截图（更长）
r = c.send("Page.captureScreenshot", {"format": "png", "captureBeyondViewport": True})
open("_demo48_05_full.png", "wb").write(base64.b64decode(r["data"]))
print("    全页截图  : _demo48_05_full.png")

c.close()
print("DONE")
