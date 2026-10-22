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
        const r = {};
        // 新建一个裸 button，测 UA/默认颜色
        const fresh = document.createElement('button');
        fresh.textContent='x'; fresh.id='zz';
        fresh.style.color='rgb(255,0,0)';
        document.body.appendChild(fresh);
        r.fresh_button_color = getComputedStyle(fresh).color;  // 期望红
        // #shipGo 去掉全部类与内联，裸测
        const go = document.getElementById('shipGo');
        go.removeAttribute('class'); go.removeAttribute('style');
        r.bare_shipGo_color = getComputedStyle(go).color;       // 若仍灰=有更高来源
        // 新建 button 用 !important 内联
        const f2 = document.createElement('button'); f2.id='zz2';
        f2.style.setProperty('color','rgb(0,128,0)','important');
        document.body.appendChild(f2);
        r.fresh_button_imp = getComputedStyle(f2).color;
        return r;
    }""")
    print(json.dumps(out, ensure_ascii=False, indent=2))
    b.close()
