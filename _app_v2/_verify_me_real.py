# -*- coding: utf-8 -*-
import json, time
from playwright.sync_api import sync_playwright
C="/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
B="https://lenscabin.com/storeapp"
with sync_playwright() as p:
    b=p.chromium.launch(executable_path=C,headless=True,args=["--no-sandbox","--disable-gpu","--disable-dev-shm-usage","--no-zygote"])
    ctx=b.new_context(viewport={"width":390,"height":844}); pg=ctx.new_page()
    errs=[]; pg.on("pageerror", lambda e: errs.append(str(e)))
    reqs=[]; pg.on("request", lambda r: reqs.append(r.url) if '/merchant/api/app/' in r.url else None)
    pg.on("dialog", lambda d: d.accept("镜"))
    pg.goto(B+"/login.html",wait_until="load"); pg.fill("#u","li"); pg.fill("#p","123123"); pg.click("#go"); pg.wait_for_timeout(2500)
    pg.goto(B+"/me.html?v=%d"%int(time.time()*1000),wait_until="load",timeout=30000); pg.wait_for_timeout(2500)
    out={}
    out["todoCnt"]=pg.evaluate("()=>{var e=document.getElementById('todoCnt');return e?e.textContent:null}")
    out["tryonCnt"]=pg.evaluate("()=>{var e=document.getElementById('tryonCnt');return e?e.textContent:null}")
    # 库存速查
    pg.evaluate("()=>{var r=[...document.querySelectorAll('.rowitem')].find(x=>x.textContent.indexOf('库存速查')>=0); if(r) r.click();}")
    pg.wait_for_timeout(2500)
    out["inv_sheet_on"]=pg.evaluate("()=>!!(document.querySelector('.sheet')&&document.querySelector('.sheet').classList.contains('on'))")
    out["inv_sheet_head"]=pg.evaluate("()=>{var t=document.querySelector('.sheet .sh .t');return t?t.textContent:null}")
    out["inv_rows"]=pg.evaluate("()=>document.querySelectorAll('.sheet .rowitem').length")
    # 待办提醒
    pg.evaluate("()=>{var x=document.querySelector('.mask');if(x)x.click();}")
    pg.evaluate("()=>{var r=[...document.querySelectorAll('.rowitem')].find(x=>x.textContent.indexOf('待办提醒')>=0); if(r) r.click();}")
    pg.wait_for_timeout(1500)
    out["todo_sheet_head"]=pg.evaluate("()=>{var t=document.querySelector('.sheet .sh .t');return t?t.textContent:null}")
    out["todo_rows"]=pg.evaluate("()=>document.querySelectorAll('.sheet .rowitem').length")
    out["api_calls"]=[u.split('/merchant/api/app/')[-1].split('?')[0] for u in reqs]
    out["page_errors"]=errs or "(none)"
    print(json.dumps(out,ensure_ascii=False,indent=2))
    b.close()
