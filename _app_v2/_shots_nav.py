# -*- coding: utf-8 -*-
import os, time
from playwright.sync_api import sync_playwright
CHROME = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
BASE = "https://lenscabin.com/storeapp"
OUT = "/tmp/_nav_shots"
os.makedirs(OUT, exist_ok=True)
with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME, headless=True,
        args=["--no-sandbox","--disable-gpu","--disable-dev-shm-usage","--no-zygote"])
    pg = b.new_context(viewport={"width":390,"height":844}, device_scale_factor=2).new_page()
    pg.goto(f"{BASE}/login.html", wait_until="load")
    pg.fill("#u","li"); pg.fill("#p","123123"); pg.click("#go"); pg.wait_for_timeout(2500)
    for name in ["chat","ship","order","fission","refunds"]:
        pg.goto(f"{BASE}/{name}.html?v={int(time.time()*1000)}", wait_until="load", timeout=30000)
        pg.wait_for_timeout(2000)
        pg.screenshot(path=f"{OUT}/{name}.png", full_page=False)
        print("shot", name)
    b.close()
