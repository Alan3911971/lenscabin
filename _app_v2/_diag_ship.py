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
        const matches = [];
        for (const sheet of document.styleSheets) {
            let rules; try { rules = sheet.cssRules; } catch(e){ continue; }
            for (const r of rules) {
                if (!r.selectorText) continue;
                try { if (go.matches(r.selectorText)) {
                    if (r.style.color || r.style.backgroundColor)
                        matches.push({sel:r.selectorText, color:r.style.color, bg:r.style.backgroundColor,
                                      imp:(r.style.getPropertyPriority('color')||'')+(r.style.getPropertyPriority('background-color')||'')});
                } } catch(e){}
            }
        }
        const cs = getComputedStyle(go);
        return {className:go.className,
                computedColor:cs.color, computedBg:cs.backgroundColor,
                matched:matches};
    }""")
    print(json.dumps(out, ensure_ascii=False, indent=2))
    b.close()
