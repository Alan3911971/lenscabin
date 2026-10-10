# -*- coding: utf-8 -*-
"""规矩30 演示续：真实点击「绑定账号」-> 扫码弹窗；切发布台账页签看真实数据"""
import os, sys, time, base64
os.environ.setdefault("CDP_PORT", "9223")
sys.path.insert(0, '.')
import _cdp

BASE = "https://lenscabin.com"
# 复用已有登录会话：直接开新标签（同浏览器同 cookie）
c, tid = _cdp.open_tab(BASE + "/merchant/ai/distribute?v=demo48b")
time.sleep(5)
print("[1] 分发页 :", c.js("location.href"), "|", c.js("document.title"))
print("    卡片数 :", c.js("document.querySelectorAll('#platGrid .platform-card').length"))

# 真实点击第一个「绑定账号」按钮
btn = c.js("""(function(){
  var a=Array.from(document.querySelectorAll('#platGrid .platform-card'));
  for(var i=0;i<a.length;i++){
    var bs=a[i].querySelectorAll('button');
    for(var j=0;j<bs.length;j++){
      if((bs[j].textContent||'').indexOf('绑定账号')>=0){
        var nm=(a[i].querySelector('.p-name')||{}).textContent||'?';
        bs[j].scrollIntoView({block:'center'});
        return {idx:i, name:nm.trim(), x:0};
      }
    }
  }
  return null;
})()""")
print("[2] 找到绑定按钮:", btn)
time.sleep(1.5)
# 用真实鼠标点击（先重取坐标，避免滚动容器旧坐标）
p = c.js("""(function(){
  var a=Array.from(document.querySelectorAll('#platGrid .platform-card'));
  var cd=a[%d];
  var bs=cd.querySelectorAll('button');
  for(var j=0;j<bs.length;j++){
    if((bs[j].textContent||'').indexOf('绑定账号')>=0){
      var r=bs[j].getBoundingClientRect();
      return {x:r.left+r.width/2, y:r.top+r.height/2, txt:bs[j].textContent.trim(),
              hit:(document.elementFromPoint(r.left+r.width/2,r.top+r.height/2)||{}).tagName};
    }
  }
  return null;
})()""" % btn["idx"])
print("    按钮坐标:", p)
for t in ("mousePressed", "mouseReleased"):
    c.send("Input.dispatchMouseEvent", {"type": t, "x": p["x"], "y": p["y"],
                                        "button": "left", "clickCount": 1,
                                        "buttons": 1 if t == "mousePressed" else 0}, wait=False)
time.sleep(6)
print("[3] 点击后弹窗状态:", c.js("""(function(){
  var m=document.getElementById('paScanModal');
  if(!m) return 'NO_SCAN_MODAL';
  var st=getComputedStyle(m);
  return JSON.stringify({display:st.display, 文本长度:(m.textContent||'').length,
    含二维码:(m.querySelectorAll('img').length),
    标题:(m.querySelector('h3')||m.querySelector('div')||{}).textContent});
})()"""))
c.shot("_demo48_06_bindscan.png")
print("    截图: _demo48_06_bindscan.png")

# 关闭弹窗
c.js("(function(){var b=document.querySelector('#paScanModal .close')||document.querySelector('#paScanModal button');if(b)b.click();return 1;})()")
time.sleep(1)

# 发布台账：读真实数据
ledger = c.js("""(function(){
  var tb=document.getElementById('taskTbody');
  if(!tb) return 'NO_TBODY';
  var rows=tb.querySelectorAll('tr');
  var out=[];
  for(var i=0;i<Math.min(rows.length,6);i++){
    out.push((rows[i].textContent||'').replace(/\\s+/g,' ').trim().slice(0,90));
  }
  return JSON.stringify({总行数:rows.length, 前几行:out});
})()""")
print("[4] 发布台账:", ledger)
print("    统计卡:", c.js("(function(){var b=document.getElementById('pubStats');return b?b.textContent.replace(/\\s+/g,' ').trim().slice(0,200):'NO_STATS';})()"))

r = c.send("Page.captureScreenshot", {"format": "png", "captureBeyondViewport": True})
open("_demo48_07_ledger.png", "wb").write(base64.b64decode(r["data"]))
print("    全页截图: _demo48_07_ledger.png")
c.close()
print("DONE")
