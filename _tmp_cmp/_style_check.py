# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright

with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-sandbox','--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width':1500,'height':1100}, ignore_https_errors=True)
    pg = ctx.new_page()
    pg.goto('https://lenscabin.com/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]','sjdz'); pg.fill('input[name=password]','admin321'); pg.click('button')
    pg.wait_for_timeout(2000)
    pg.goto('https://lenscabin.com/merchant/decorations', wait_until='domcontentloaded')
    pg.wait_for_timeout(2000)

    info = pg.evaluate("""() => {
      const row = document.querySelector('.dc-row');
      const thumb = document.querySelector('.dc-thumb');
      const grid = document.querySelector('.dc-grid');
      const cs = el => { if(!el) return null; const s = getComputedStyle(el); return {display:s.display, width:s.width, height:s.height, flexDir:s.flexDirection}; };
      return {
        row: cs(row),
        thumb: cs(thumb),
        grid: cs(grid),
        rowCount: document.querySelectorAll('.dc-row').length,
        bootstrapLoaded: !!window.bootstrap || !!document.querySelector('link[href*=bootstrap]'),
        stylesheets: [...document.querySelectorAll('link[rel=stylesheet]')].map(l=>l.href).slice(0,8),
        styleTagCount: document.querySelectorAll('style').length,
      };
    }""")
    import json
    print(json.dumps(info, ensure_ascii=False, indent=1))
    b.close()
