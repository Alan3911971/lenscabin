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
        const r = {};
        r.tf_before = getComputedStyle(go).getPropertyValue('-webkit-text-fill-color');
        // 注入更高特异性选择器 (body .tabbar #shipGo.ready => 1,2,1)
        const st = document.createElement('style');
        st.textContent = 'body .tabbar #shipGo.ready{color:#fff!important}';
        document.head.appendChild(st);
        r.after_inject = getComputedStyle(go).color;
        // 直接给 -webkit-text-fill-color 赋值（WebView 常靠它控字色）
        go.style.setProperty('-webkit-text-fill-color','rgb(0,255,0)','important');
        r.tf_inline = getComputedStyle(go).getPropertyValue('-webkit-text-fill-color');
        r.comp_tf_inline = getComputedStyle(go).color;
        return r;
    }""")
    print(json.dumps(out, ensure_ascii=False, indent=2))
    b.close()
