# -*- coding: utf-8 -*-
import json, time
from playwright.sync_api import sync_playwright
CHROME = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
BASE = "https://lenscabin.com/storeapp"
with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME, headless=True,
        args=["--no-sandbox","--disable-gpu","--disable-dev-shm-usage","--no-zygote"])
    pg = b.new_context(viewport={"width":390,"height":844}, device_scale_factor=2).new_page()
    pg.goto(f"{BASE}/login.html", wait_until="load")
    pg.fill("#u","li"); pg.fill("#p","123123"); pg.click("#go"); pg.wait_for_timeout(2500)
    pg.goto(f"{BASE}/order.html?v={int(time.time()*1000)}", wait_until="load", timeout=30000)
    pg.wait_for_timeout(1500)
    out = pg.evaluate("""() => {
      const R=el=>{if(!el)return null;const b=el.getBoundingClientRect();return{top:Math.round(b.top),bottom:Math.round(b.bottom),h:Math.round(b.height)};};
      const sec=document.querySelector('.man .sec');
      const rows=[...sec.querySelectorAll('.sb > .row')].map(r=>{
        const l=r.querySelector('label');
        return {label: l?l.textContent.replace(/\\s+/g,' ').trim():'(无label)', ...R(r)};
      });
      const btn=document.querySelector('#mbrLookup .btn-s');
      return {section:R(sec), rows, btn:R(btn), vh:window.innerHeight,
              secText: (sec.querySelector('.sh')||{}).textContent};
    }""")
    print(json.dumps(out, ensure_ascii=False, indent=2))
    b.close()
