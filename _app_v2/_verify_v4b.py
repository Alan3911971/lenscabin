# -*- coding: utf-8 -*-
"""v4 二次核验：强制新 URL 绕缓存，逐页读计算样式 + 扫描残留橙/紫。"""
import json, time
from playwright.sync_api import sync_playwright
CHROME = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
BASE = "https://lenscabin.com/storeapp"

SCAN = """() => {
  const ORANGE=['rgb(234, 88, 12)','rgb(232, 98, 10)','rgb(245, 158, 11)'];
  const PURPLE=['rgb(124, 58, 237)','rgb(91, 33, 182)','rgb(79, 70, 229)'];
  let o=0,p=0; const els=[...document.querySelectorAll('*')];
  for(const el of els){const c=getComputedStyle(el);
    if(ORANGE.includes(c.backgroundColor)||ORANGE.includes(c.color))o++;
    if(PURPLE.includes(c.backgroundColor)||PURPLE.includes(c.color))p++;}
  return {orange:o, purple:p};
}"""

def gcs(pg, sel, props):
    return pg.evaluate("""(a)=>{const el=document.querySelector(a.sel);if(!el)return{missing:true};
        const cs=getComputedStyle(el);const r={};for(const p of a.props)r[p]=cs.getPropertyValue(p);return r;}""",
        {"sel": sel, "props": props})

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME, headless=True,
        args=["--no-sandbox","--disable-gpu","--disable-dev-shm-usage","--no-zygote"])
    pg = b.new_context(viewport={"width":390,"height":844}, device_scale_factor=2).new_page()
    errs=[]; pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.goto(f"{BASE}/login.html", wait_until="load")
    pg.fill("#u","li"); pg.fill("#p","123123"); pg.click("#go")
    pg.wait_for_timeout(2500)

    res={}
    # AppGo 是否改为时间戳
    res["AppGo_has_DateNow"] = pg.evaluate("()=>/Date\\.now/.test(AppGo.toString())")

    for name in ["order","ship","records","chat"]:
        pg.goto(f"{BASE}/{name}.html?v={int(time.time()*1000)}", wait_until="load", timeout=30000)
        pg.wait_for_timeout(2500)
        r={}
        r["scan"]=pg.evaluate(SCAN)
        if name=="order":
            r["seg_on"]=gcs(pg,".seg .seg-btn.on",["color"])
            r["abar_go"]=gcs(pg,".man .abar .go",["background-color"])
        if name=="ship":
            r["dot"]=gcs(pg,".grp .gh .dot",["background-color"])
            r["shipGo_idle"]=gcs(pg,"#shipGo",["background-color"])
            pg.evaluate("()=>{const g=document.getElementById('shipGo');g.classList.add('ready');}")
            r["shipGo_ready"]=gcs(pg,"#shipGo",["background-color","-webkit-text-fill-color"])
        if name=="records":
            r["tt"]=gcs(pg,".topbar .tt",["border-radius","width"])
            r["rc_ph"]=gcs(pg,".rc .ph",["background-color"])
        if name=="chat":
            r["navbar"]=gcs(pg,".navbar",["background-color","backdrop-filter"])
            r["me_bubble"]=gcs(pg,".msg.me .bubble",["background-color"])
            r["bot_bubble"]=gcs(pg,".bubble",["background-color"])
        res[name]=r
    print(json.dumps(res, ensure_ascii=False, indent=2))
    print("PAGE ERRORS:", errs or "(none)")
    b.close()
