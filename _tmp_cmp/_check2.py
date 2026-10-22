# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
import json, sys

LOG = ['console 错误: ']
with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1500, 'height': 1100}, ignore_https_errors=True)
    pg = ctx.new_page()
    pg.on('console', lambda m: LOG.append(m.type + ': ' + m.text) if m.type == 'error' else None)
    pg.goto('https://lenscabin.com/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]', 'sjdz')
    pg.fill('input[name=password]', 'admin321')
    pg.click('button')
    pg.wait_for_timeout(2500)
    resp = pg.goto('https://lenscabin.com/merchant/decorations', wait_until='domcontentloaded')
    pg.wait_for_timeout(2000)
    print('HTTP', resp.status if resp else 'n/a')

    html = pg.evaluate("() => document.documentElement.outerHTML")
    for tag in ['<body', '</head>', 'merchant-sidebar', 'merchant-main"', 'merchant-content"', 'id="dcForm"', '<style']:
        print('%-20s %d' % (tag, html.count(tag)))

    info = pg.evaluate("""() => {
      const rows = document.querySelectorAll('.dc-row');
      const thumbs = [...document.querySelectorAll('.dc-thumb')].map(t=>{
        const r=t.getBoundingClientRect(); return Math.round(r.width)+'x'+Math.round(r.height);
      });
      const cv = document.querySelector('#cvBox img');
      const cvR = cv ? cv.getBoundingClientRect() : null;
      return {
        rows: rows.length,
        thumbSizes: thumbs,
        grid: (()=>{const g=document.querySelector('.dc-grid'); if(!g) return null; const s=getComputedStyle(g); return s.display+' / '+s.gridTemplateColumns;})(),
        coverImg: cv ? cv.getAttribute('src') : null,
        coverSize: cvR ? Math.round(cvR.width)+'x'+Math.round(cvR.height) : null,
        inputVal: (()=>{const i=document.querySelector('#cvInput'); return i? i.value : null;})(),
        enabledChecked: (()=>{const r=document.querySelector('input[name=shareCoverEnabled]:checked'); return r? r.value : null;})(),
        sidebarCount: document.querySelectorAll('.merchant-sidebar').length,
        contentCount: document.querySelectorAll('.merchant-content').length,
        h4: [...document.querySelectorAll('h4')].map(h=>h.textContent.trim())
      };
    }""")
    print(json.dumps(info, ensure_ascii=False, indent=2))
    pg.screenshot(path='_tmp_cmp/_fixed.png', full_page=False)
    print('\n'.join(LOG[:12]))
    b.close()
