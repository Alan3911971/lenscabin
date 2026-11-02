# -*- coding: utf-8 -*-
"""核查两个活大屏：store-board-fullscreen 与 merchant-board-fullscreen。

统计：演示开关、示例数据徽标、仍在显示演示数字的模块、board/stats 接口返回摘要。
只读。
"""
import json
import os
from playwright.sync_api import sync_playwright

BASE = 'http://127.0.0.1:8090'
OUT = '/opt/lenscabin/_verify_shots'
os.makedirs(OUT, exist_ok=True)

TARGETS = [
    ('store', '/merchant/stores/1/fullscreen'),
    ('board', '/merchant/board/fullscreen'),
]

JS = r"""() => {
  const clean = s => (s || '').replace(/\s+/g, ' ').trim();
  const fb = [];
  document.querySelectorAll('[title]').forEach(el => {
    const t = el.getAttribute('title') || '';
    if (t.indexOf('暂无真实数据来源') >= 0) {
      fb.push({ tag: el.tagName, id: el.id, cls: String(el.className).slice(0, 30),
                text: clean(el.innerText).slice(0, 70) });
    }
  });
  const badge = [...document.querySelectorAll('.demo-badge')].map(e => clean(e.innerText));
  const flag = document.getElementById('boardModeFlag');
  return {
    badge,
    modeFlag: flag ? { text: clean(flag.textContent), cls: flag.className } : null,
    hasBtn: !!document.getElementById('boardModeBtn'),
    watermark: (() => { const w = document.getElementById('boardDemoWatermark');
      return w ? (getComputedStyle(w).display + '/' + w.className) : 'none'; })(),
    fallback: fb,
    textLen: clean(document.body.innerText).length,
    kpiSample: [...document.querySelectorAll('.kpi-card,.stat-card,.kpi')].slice(0, 8).map(c => clean(c.innerText).slice(0, 36)),
    canvases: document.querySelectorAll('canvas').length
  };
}"""

for tag, path in TARGETS:
    with sync_playwright() as p:
        b = p.chromium.launch(args=['--no-zygote', '--no-sandbox', '--disable-dev-shm-usage'])
        ctx = b.new_context(viewport={'width': 1920, 'height': 1080})
        pg = ctx.new_page()
        errs, api = [], []
        pg.on('pageerror', lambda e: errs.append(str(e)))

        def onresp(r):
            if '/api/board/stats' in r.url:
                try:
                    j = r.json()
                except Exception:
                    return
                d = j.get('data') or j
                keys = [k for k in d.keys() if k not in ('success', 'generatedAt')]
                api.append({'status': r.status, 'keys': keys[:20],
                            'kpi': json.dumps(d.get('kpi') or d.get('summary') or {})[:200]})
        pg.on('response', onresp)

        pg.goto(BASE + '/merchant/login', wait_until='domcontentloaded')
        pg.fill('input[name=username]', 'sjdz')
        pg.fill('input[name=password]', 'admin321')
        pg.click('button[type=submit]')
        pg.wait_for_timeout(6000)

        if path not in pg.url:
            pg.goto(BASE + path, wait_until='commit')
        pg.wait_for_timeout(12000)

        r = pg.evaluate(JS)
        pg.screenshot(path='%s/board2_%s.png' % (OUT, tag), full_page=False)
        print('\n===== %s  %s  (实际 url=%s)' % (tag, path, pg.url))
        print('  徽标: %s | 状态标记: %s | 演示按钮: %s | 水印: %s'
              % (r['badge'], r['modeFlag'], r['hasBtn'], r['watermark']))
        print('  canvas=%d  textLen=%d' % (r['canvases'], r['textLen']))
        if r['kpiSample']:
            print('  KPI: ' + ' | '.join(r['kpiSample']))
        print('  仍在显示演示数据的模块 %d 个:' % len(r['fallback']))
        for f in r['fallback']:
            print('    - [%s#%s] %s' % (f['tag'], f['id'] or f['cls'], f['text'] or '(空)'))
        print('  board/stats 响应: %s' % (api[:2] if api else '未捕获'))
        print('  JS ERRORS: %s' % (errs[:3] if errs else 'none'))
        b.close()
