# -*- coding: utf-8 -*-
"""定位右下角「未自动」浮层的来源元素。只读。"""
from playwright.sync_api import sync_playwright

BASE = 'http://127.0.0.1:8090'

JS = r"""() => {
  const out = [];
  document.querySelectorAll('body *').forEach(el => {
    const st = getComputedStyle(el);
    if (st.position === 'fixed' || st.position === 'sticky') {
      const r = el.getBoundingClientRect();
      if (r.width > 0 && r.height > 0 && r.bottom > window.innerHeight - 120
          && r.right > window.innerWidth - 300) {
        out.push({
          tag: el.tagName, id: el.id, cls: String(el.className).slice(0, 60),
          text: (el.innerText || '').slice(0, 60).replace(/\n/g, ' '),
          pos: st.position, z: st.zIndex,
          html: el.outerHTML.slice(0, 300)
        });
      }
    }
  });
  return out;
}"""

with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-zygote', '--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1500, 'height': 1000})
    pg = ctx.new_page()
    pg.goto(BASE + '/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]', 'sjdz')
    pg.fill('input[name=password]', 'admin321')
    pg.click('button[type=submit]')
    pg.wait_for_timeout(5000)
    pg.goto(BASE + '/merchant/ai/launch', wait_until='commit')
    pg.wait_for_timeout(6000)
    if 'fullscreen' in pg.url:
        pg.goto(BASE + '/merchant/ai/launch', wait_until='commit')
        pg.wait_for_timeout(6000)
    for e in pg.evaluate(JS):
        print(e['tag'], '#%s' % e['id'], e['cls'], '| pos=%s z=%s' % (e['pos'], e['z']))
        print('   text:', e['text'])
        print('   html:', e['html'])
        print()
    b.close()
