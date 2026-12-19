# -*- coding: utf-8 -*-
"""大屏 KPI 补数实测：逐个读出 .kpi-card 的标签/值/副标题，统计仍为「—」的项。

只读，不改任何数据。用于 deploy 后验收（对比 board/stats 返回与页面渲染是否一致）。
"""
import os
from playwright.sync_api import sync_playwright

BASE = 'http://127.0.0.1:8090'
OUT = '/opt/lenscabin/_verify_shots'
os.makedirs(OUT, exist_ok=True)

JS = r"""() => {
  const clean = s => (s || '').replace(/\s+/g, ' ').trim();
  const cards = [...document.querySelectorAll('.kpi-card')].map(c => {
    const lab = c.querySelector('.kpi-label');
    const val = c.querySelector('.kpi-value');
    const sub = c.querySelector('.kpi-sub');
    return { lab: clean(lab && lab.textContent), val: clean(val && val.textContent), sub: clean(sub && sub.textContent) };
  });
  const flag = document.getElementById('boardModeFlag');
  return { flag: flag ? clean(flag.textContent) : null, total: cards.length, cards };
}"""

with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-zygote', '--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1920, 'height': 1080})
    pg = ctx.new_page()
    errs = []
    pg.on('pageerror', lambda e: errs.append(str(e)))
    pg.goto(BASE + '/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]', 'sjdz')
    pg.fill('input[name=password]', 'admin321')
    pg.click('button[type=submit]')
    pg.wait_for_timeout(6000)

    for tag, path in (('store', '/merchant/stores/1/fullscreen'), ('board', '/merchant/board/fullscreen')):
        if path not in pg.url:
            pg.goto(BASE + path, wait_until='commit')
        pg.wait_for_timeout(20000)
        r = pg.evaluate(JS)
        dash = [c for c in r['cards'] if c['val'] in ('', '\u2014')]
        print('\n===== %s  cards=%d  仍为「\u2014」=%d  flag=%s' % (tag, r['total'], len(dash), r['flag']))
        for c in r['cards']:
            mark = '  \u2713' if c['val'] not in ('', '\u2014') else '  \u2717'
            print('%s %-14s | %-18s | %s' % (mark, c['lab'], c['val'], c['sub']))
        print('JS ERRORS: %s' % (errs[:3] if errs else 'none'))
    b.close()
