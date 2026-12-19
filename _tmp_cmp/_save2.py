# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
import json

with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1500, 'height': 1100}, ignore_https_errors=True)
    pg = ctx.new_page()
    pg.goto('https://lenscabin.com/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]', 'sjdz')
    pg.fill('input[name=password]', 'admin321')
    pg.click('button')
    pg.wait_for_timeout(2500)
    pg.goto('https://lenscabin.com/merchant/decorations', wait_until='domcontentloaded')
    pg.wait_for_timeout(2000)
    pg.click('#dcForm button[type=submit]')
    pg.wait_for_timeout(3000)
    print('URL after save:', pg.url)
    alert = pg.evaluate("() => { const e=document.querySelector('.alert-success,.alert-danger'); return e? e.textContent.trim():null; }")
    print('alert:', alert)
    b.close()
