# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
import json
errors = []
with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-sandbox','--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width':1500,'height':1100}, ignore_https_errors=True)
    pg = ctx.new_page()
    pg.on('console', lambda m: errors.append('CONSOLE '+m.type+': '+m.text) if m.type=='error' else None)
    pg.on('pageerror', lambda e: errors.append('PAGEERROR: '+str(e)))
    pg.goto('https://lenscabin.com/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]','sjdz'); pg.fill('input[name=password]','admin321'); pg.click('button')
    pg.wait_for_timeout(2000)
    r = pg.goto('https://lenscabin.com/merchant/decorations', wait_until='domcontentloaded')
    pg.wait_for_timeout(2500)
    info = pg.evaluate("""() => {
      const cs = s => { const el=document.querySelector(s); if(!el) return null; const c=getComputedStyle(el); return {display:c.display,w:c.width,h:c.height}; };
      return {
        styleTags: document.querySelectorAll('style').length,
        grid: cs('.dc-grid'), thumb: cs('.dc-thumb'), row: cs('.dc-row'),
        rows: document.querySelectorAll('.dc-row').length,
        thumbs: document.querySelectorAll('.dc-thumb img').length,
        coverImg: !!document.querySelector('#cvBox img'),
        coverVal: document.querySelector('#cvInput')?.value,
      };
    }""")
    print(json.dumps(info, ensure_ascii=False, indent=1))
    pg.screenshot(path=r'D:/workspace-java/lenscabin-platform/_tmp_cmp/_final.png', full_page=True)
    b.close()
print('--- console 错误 ---')
print('\n'.join(errors) if errors else 'NONE')
