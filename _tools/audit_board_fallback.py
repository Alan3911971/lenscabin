# -*- coding: utf-8 -*-
"""核查数据大屏：哪些模块仍在显示原版演示数据（title 带回落标记）。只读。"""
import os
from playwright.sync_api import sync_playwright

BASE = 'http://127.0.0.1:8090'
OUT = '/opt/lenscabin/_verify_shots'
os.makedirs(OUT, exist_ok=True)

JS = r"""() => {
  const clean = s => (s || '').replace(/\s+/g, ' ').trim();
  const fb = [];
  document.querySelectorAll('[title]').forEach(el => {
    const t = el.getAttribute('title') || '';
    if (t.indexOf('暂无真实数据来源') >= 0 || t.indexOf('暂无数据') >= 0) {
      fb.push({
        tag: el.tagName,
        id: el.id,
        cls: String(el.className).slice(0, 40),
        title: t.slice(0, 60),
        text: clean(el.innerText).slice(0, 80)
      });
    }
  });
  return {
    mode: (document.getElementById('boardModeFlag') || {}).textContent || '(无)',
    hasBtn: !!document.getElementById('boardModeBtn'),
    watermark: (() => {
      const w = document.getElementById('boardDemoWatermark');
      return w ? getComputedStyle(w).display + '/' + w.className : 'none';
    })(),
    fallback: fb,
    nodataMasked: document.querySelectorAll('[data-nodata="1"]').length,
    kpi: [...document.querySelectorAll('.kpi-card, .stat-card')].map(c => clean(c.innerText).slice(0, 40)),
    textLen: clean(document.body.innerText).length
  };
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
    pg.wait_for_timeout(7000)
    print('landed:', pg.url)

    for path in ('/merchant/stores/1/fullscreen', '/merchant/board/fullscreen'):
        try:
            pg.goto(BASE + path, wait_until='commit')
        except Exception as e:
            print('goto fail', path, e)
            continue
        pg.wait_for_timeout(9000)
        if 'fullscreen' not in pg.url:
            print('== %s  被重定向到 %s，跳过' % (path, pg.url))
            continue
        r = pg.evaluate(JS)
        tag = 'store1' if 'stores/1' in path else 'board'
        pg.screenshot(path='%s/board_%s.png' % (OUT, tag), full_page=True)
        print('\n== %s  mode=%s  hasBtn=%s  watermark=%s  masked=%d  textLen=%d'
              % (path, r['mode'], r['hasBtn'], r['watermark'], r['nodataMasked'], r['textLen']))
        print('   KPI: ' + ' | '.join(r['kpi'][:12]))
        print('   仍在显示演示数据的模块 %d 个:' % len(r['fallback']))
        for f in r['fallback']:
            print('     - [%s#%s] %s' % (f['tag'], f['id'] or f['cls'], f['text'] or f['title']))

    print('\nJS ERRORS:', errs[:5] if errs else 'none')
    b.close()
