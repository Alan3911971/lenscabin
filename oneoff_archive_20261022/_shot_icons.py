# -*- coding: utf-8 -*-
import time, sys
sys.path.insert(0, '.')
import _cdp

url = "file:///D:/workspace-java/lenscabin-platform/_preview_distribute.html"
c, tid = _cdp.open_tab(url)
time.sleep(2)
print("URL:", c.js("location.href"))
# 确认平台面板可见
print("当前tab:", c.js("(function(){var t=document.querySelector('.tab.active');return t?t.textContent:'';})()"))
# 取第一组卡片信息
info = c.js("""(function(){
  var cards=document.querySelectorAll('#platGrid .platform-card');
  var out=[];
  for(var i=0;i<Math.min(cards.length,6);i++){
    var ic=cards[i].querySelector('.p-icon');
    var img=cards[i].querySelector('img');
    var r=ic?ic.getBoundingClientRect():null;
    var ir=img?img.getBoundingClientRect():null;
    out.push((cards[i].querySelector('.p-name')||{}).textContent+' | iconBox='+(r?Math.round(r.width)+'x'+Math.round(r.height):'-')+' | img='+(ir?Math.round(ir.width)+'x'+Math.round(ir.height):(img?'0':'-'))+' | natural='+(img?img.naturalWidth+'x'+img.naturalHeight:'-'));
  }
  return out.join('\\n');
})()""")
print(info)
# 截取平台面板区域
c.js("document.querySelector('.page-header') && (document.querySelector('.page-header').style.display='none')")
c.js("window.scrollTo(0,0)")
time.sleep(0.5)
n = c.shot("_shot_icons.png")
print("截图:", n, "字节")
c.close()
