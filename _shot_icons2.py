# -*- coding: utf-8 -*-
import time, sys, base64
sys.path.insert(0, '.')
import _cdp

url = "file:///D:/workspace-java/lenscabin-platform/_preview_distribute.html"
c, tid = _cdp.open_tab(url)
time.sleep(2)
# 固定视口，避免超长页面截图超时
c.send("Emulation.setDeviceMetricsOverride", {"width":1500,"height":1180,"deviceScaleFactor":1,"mobile":False})
c.js("var h=document.querySelector('.page-header'); if(h) h.style.display='none';")
c.js("window.scrollTo(0,0)")
time.sleep(0.6)
r = c.send("Page.captureScreenshot", {"format":"png","clip":{"x":0,"y":0,"width":1500,"height":1180,"scale":1}})
data = r.get("data")
open("_shot_icons.png","wb").write(base64.b64decode(data))
print("OK", len(data))
c.close()
