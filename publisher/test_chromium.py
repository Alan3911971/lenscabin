# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright

with sync_playwright() as p:
    b = p.chromium.launch(headless=True)
    pg = b.new_page()
    pg.goto('https://example.com', timeout=20000)
    print('TITLE:', pg.title())
    b.close()
print('CHROMIUM_OK')
