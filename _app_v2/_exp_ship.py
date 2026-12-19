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
        go.classList.add('ready');
        const res = {};
        res.after_ready = getComputedStyle(go).color;
        // 强制内联 important 红，验证内联能否压过级联（确认级联里确有 !important 灰在抢）
        go.style.setProperty('color','rgb(255,0,0)','important');
        res.inline_important_red = getComputedStyle(go).color;
        // 去掉内联，看回退到什么
        go.style.removeProperty('color');
        res.fallback_after_inline = getComputedStyle(go).color;
        // 去掉 .ready 看 idle
        go.classList.remove('ready');
        res.idle = getComputedStyle(go).color;
        return res;
    }""")
    print(json.dumps(out, ensure_ascii=False, indent=2))
    b.close()
