# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-sandbox','--disable-dev-shm-usage'])
    ctx = b.new_context(ignore_https_errors=True)
    pg = ctx.new_page()
    pg.goto('https://lenscabin.com/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]','sjdz'); pg.fill('input[name=password]','admin321'); pg.click('button')
    pg.wait_for_timeout(2000)
    for name, url in [('media','https://lenscabin.com/merchant/media'), ('decorations','https://lenscabin.com/merchant/decorations')]:
        r = pg.goto(url, wait_until='domcontentloaded')
        h = r.text()
        print(f'[{name}] body={h.count("<body")} adminSidebar={h.count(chr(34)+"adminSidebar"+chr(34))} merchant-main={h.count("merchant-main") if False else h.count(chr(34)+"merchant-main"+chr(34))} content={h.count(chr(34)+"merchant-content"+chr(34))} </head>={h.count("</head>")}')
    b.close()
