# -*- coding: utf-8 -*-
"""部署后深度验证：等数据真正渲染完，取表格行数 / 真实字段 / KPI，不看"正在加载"。

只读，不改任何东西。
"""
import os
from playwright.sync_api import sync_playwright

BASE = 'http://127.0.0.1:8090'
OUT = '/opt/lenscabin/_verify_shots'
os.makedirs(OUT, exist_ok=True)

PAGES = [
    ('monitor', '/merchant/ai/monitor'),
    ('member', '/merchant/ai/member'),
    ('automation', '/merchant/ai/automation'),
    ('config', '/merchant/ai/config'),
    ('launch', '/merchant/ai/launch'),
]

JS_PROBE = r"""() => {
  const clean = s => (s || '').replace(/\s+/g, ' ').trim();
  const tbs = [...document.querySelectorAll('tbody')].map((tb, i) => ({
    i,
    rows: tb.querySelectorAll('tr').length,
    first: clean((tb.querySelector('tr') || {}).innerText).slice(0, 90)
  }));
  const kpis = [...document.querySelectorAll('.stat-card')].map(c => clean(c.innerText).slice(0, 40));
  return {
    len: clean(document.body.innerText).length,
    tbs,
    kpis,
    loading: /正在加载/.test(document.body.innerText),
    tail: clean(document.body.innerText).slice(0, 320)
  };
}"""

with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-zygote', '--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1500, 'height': 1200})
    pg = ctx.new_page()
    errs = []
    pg.on('pageerror', lambda e: errs.append(str(e)))

    pg.goto(BASE + '/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]', 'sjdz')
    pg.fill('input[name=password]', 'admin321')
    pg.click('button[type=submit]')
    pg.wait_for_timeout(5000)

    for name, path in PAGES:
        url = BASE + path
        pg.goto(url, wait_until='commit')
        # 轮询到"不再显示正在加载"或最多 25s
        r = None
        for _ in range(25):
            pg.wait_for_timeout(1000)
            if 'fullscreen' in pg.url:
                pg.goto(url, wait_until='commit')
                pg.wait_for_timeout(2000)
                continue
            r = pg.evaluate(JS_PROBE)
            if not r['loading'] and r['len'] > 200:
                break
        pg.screenshot(path='%s/deep_%s.png' % (OUT, name), full_page=True)
        print('===== %s  url_ok=%s  textlen=%d  loading=%s' % (name, path in pg.url, r['len'], r['loading']))
        for t in r['tbs']:
            print('   tbody#%d rows=%d  first=%s' % (t['i'], t['rows'], t['first']))
        if r['kpis']:
            print('   KPI: ' + ' | '.join(r['kpis']))
        print('   tail: ' + r['tail'][:260])

    print('JS ERRORS:', errs[:8] if errs else 'none')
    b.close()
