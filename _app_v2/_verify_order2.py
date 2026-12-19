# -*- coding: utf-8 -*-
import json, time
from playwright.sync_api import sync_playwright
CHROME = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
BASE = "https://lenscabin.com/storeapp"
with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME, headless=True,
        args=["--no-sandbox","--disable-gpu","--disable-dev-shm-usage","--no-zygote"])
    pg = b.new_context(viewport={"width":390,"height":844}, device_scale_factor=2).new_page()
    errs=[]; pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.goto(f"{BASE}/login.html", wait_until="load")
    pg.fill("#u","li"); pg.fill("#p","123123"); pg.click("#go"); pg.wait_for_timeout(2500)
    pg.goto(f"{BASE}/order.html?v={int(time.time()*1000)}", wait_until="load", timeout=30000)
    pg.wait_for_timeout(1500)
    out = pg.evaluate("""() => {
      const sec=document.querySelector('.man .sec');
      const rows=[...sec.querySelectorAll('.sb > .row')].map(r=>{
        const l=r.querySelector('label'); return l?l.textContent.replace(/\\s+/g,' ').trim():'(无label)'; });
      const mq=document.getElementById('mbrQ');
      const ml=document.getElementById('mbrLookup');
      return {
        rows,
        mbrQ_children: mq?[...mq.children].map(e=>e.id||e.tagName):null,
        mbrLookup_children: ml?[...ml.children].map(e=>e.id||e.className):null,
        fPhone_in_mbrQ: !!(mq&&mq.querySelector('#fPhone')),
        btn_in_lookup: !!(ml&&ml.querySelector('.btn-s')),
        list_in_lookup: !!(ml&&ml.querySelector('#mbrList')),
        list_in_mbrQ: !!(mq&&mq.querySelector('#mbrList'))
      };
    }""")
    print(json.dumps(out, ensure_ascii=False, indent=2))
    print("PAGE ERRORS:", errs or "(none)")
    pg.screenshot(path="/tmp/_nav_shots/order_lookup.png", full_page=False)
    b.close()
