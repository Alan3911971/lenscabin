# -*- coding: utf-8 -*-
import json, time
from playwright.sync_api import sync_playwright
CHROME = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
BASE = "https://lenscabin.com/storeapp"
PAGES = ["chat","order","ship","refunds","fission","todo","records","me","orders","processing","change-password"]
JS = """() => {
  const vh = window.innerHeight;
  const r = el => { if(!el) return null; const b=el.getBoundingClientRect();
    return {top:Math.round(b.top), bottom:Math.round(b.bottom), h:Math.round(b.height)}; };
  const nav = document.querySelector('.appnav');
  const tb  = document.querySelector('.tabbar');
  const abar= document.querySelector('.abar');
  const ib  = document.querySelector('.input-bar');
  let hit=null;
  if(nav){const t=nav.querySelector('.t'); const b=t.getBoundingClientRect();
    const e=document.elementFromPoint(b.left+b.width/2, b.top+b.height/2);
    hit = !!(e && nav.contains(e));}
  return {vh, appnavCount:document.querySelectorAll('.appnav').length,
          tabbarCount:document.querySelectorAll('.tabbar').length,
          nav:r(nav), tabbar:r(tb), abar:r(abar), inputbar:r(ib), navClickable:hit};
}"""
with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME, headless=True,
        args=["--no-sandbox","--disable-gpu","--disable-dev-shm-usage","--no-zygote"])
    pg = b.new_context(viewport={"width":390,"height":844}).new_page()
    errs=[]; pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.goto(f"{BASE}/login.html", wait_until="load"); 
    pg.fill("#u","li"); pg.fill("#p","123123"); pg.click("#go"); pg.wait_for_timeout(2500)
    out={}
    for name in PAGES:
        pg.goto(f"{BASE}/{name}.html?v={int(time.time()*1000)}", wait_until="load", timeout=30000)
        pg.wait_for_timeout(1800)
        out[name]=pg.evaluate(JS)
    print(json.dumps(out, ensure_ascii=False, indent=2))
    print("PAGE ERRORS:", errs or "(none)")
    b.close()
