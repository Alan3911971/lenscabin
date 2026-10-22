# -*- coding: utf-8 -*-
import json, time
from playwright.sync_api import sync_playwright
C="/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
B="https://lenscabin.com/storeapp"
with sync_playwright() as p:
    b=p.chromium.launch(executable_path=C,headless=True,args=["--no-sandbox","--disable-gpu","--disable-dev-shm-usage","--no-zygote"])
    ctx=b.new_context(viewport={"width":390,"height":844}); pg=ctx.new_page()
    errs=[]; pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.goto(B+"/login.html",wait_until="load"); pg.fill("#u","li"); pg.fill("#p","123123"); pg.click("#go"); pg.wait_for_timeout(2500)
    def go(n): pg.goto(B+"/%s.html?v=%d"%(n,int(time.time()*1000)),wait_until="load",timeout=30000); pg.wait_for_timeout(1500)
    out={}
    go("ship")
    out["ship_tabbar_onclicks"]=pg.evaluate("()=>[...document.querySelectorAll('.tabbar .t')].map(b=>b.getAttribute('onclick'))")
    go("processing")
    out["processing_has_gear"]=pg.evaluate("()=>!!document.querySelector('.topbar .tt')")
    go("refunds")
    out["refunds_tabbar"]=pg.evaluate("()=>[...document.querySelectorAll('.tabbar .t')].map(b=>(b.getAttribute('onclick')||'')+'|'+(b.textContent||'').trim())")
    out["rejectRefund_type"]=pg.evaluate("()=>typeof window.__rejectRefund")
    out["refunds_rfGo"]=pg.evaluate("()=>{var x=document.getElementById('rfGo');return x?x.getAttribute('onclick'):null}")
    out["page_errors"]=errs or "(none)"
    print(json.dumps(out,ensure_ascii=False,indent=2))
    b.close()
