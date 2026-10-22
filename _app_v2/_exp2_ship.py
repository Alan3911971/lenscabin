# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
import json
CHROME = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
BASE = "https://lenscabin.com/storeapp"
with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME, headless=True,
        args=["--no-sandbox","--disable-gpu","--disable-dev-shm-usage","--no-zygote"])
    pg = b.new_context(viewport={"width":390,"height":844}).new_page()
    pg.goto(f"{BASE}/login.html", wait_until="load")
    pg.fill("#u","li"); pg.fill("#p","123123"); pg.click("#go")
    pg.wait_for_timeout(2000)
    pg.goto(f"{BASE}/ship.html", wait_until="load")
    pg.wait_for_timeout(2000)
    out = pg.evaluate("""() => {
        const go = document.getElementById('shipGo');
        const r = {};
        go.classList.add('ready');
        r.cssText_before = go.style.cssText;
        r.comp_before = getComputedStyle(go).color;
        go.style.setProperty('color','rgb(255,0,0)','important');
        r.cssText_after_set = go.style.cssText;
        r.comp_after_set = getComputedStyle(go).color;
        // 直接改 attribute style
        go.setAttribute('style', go.getAttribute('style') + ';color:rgb(0,255,0)!important');
        r.comp_after_attr = getComputedStyle(go).color;
        // 试试用 .style.color 普通赋值
        go.style.color = 'rgb(0,0,255)';
        r.cssText_after_normal = go.style.cssText;
        r.comp_after_normal = getComputedStyle(go).color;
        return r;
    }""")
    print(json.dumps(out, ensure_ascii=False, indent=2))
    b.close()
