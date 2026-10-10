# -*- coding: utf-8 -*-
import time, sys, base64
sys.path.insert(0, '.')
import _cdp
url = "file:///D:/workspace-java/lenscabin-platform/_preview_distribute.html"
c, tid = _cdp.open_tab(url)
time.sleep(2)
c.send("Emulation.setDeviceMetricsOverride", {"width":1500,"height":1250,"deviceScaleFactor":1,"mobile":False})
c.js("var h=document.querySelector('.page-header'); if(h) h.style.display='none';")
c.js("window.scrollTo(0,0)")
time.sleep(0.8)
info = c.js("""(function(){
  var cards=document.querySelectorAll('#platGrid .platform-card');
  var out=['卡片总数='+cards.length];
  for(var i=0;i<3;i++){var cd=cards[i];var ic=cd.querySelector('.p-icon');var img=cd.querySelector('img');
    var r=ic?ic.getBoundingClientRect():null;
    out.push((cd.querySelector('.p-name')||{}).textContent+' | box='+(r?Math.round(r.width):'-')+' | img='+(img?img.naturalWidth+'x'+img.naturalHeight:'色块'));}
  var secs=document.querySelectorAll('#platGrid > div[style*=grid-column]');
  out.push('分组='+secs.length);
  return out.join('\\n');
})()""")
print(info)
r = c.send("Page.captureScreenshot", {"format":"png","clip":{"x":0,"y":0,"width":1500,"height":1250,"scale":1}})
open("_shot_pa.png","wb").write(base64.b64decode(r.get("data")))
print("截图 OK")
c.close()
