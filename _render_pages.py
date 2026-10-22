# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
import pathlib
here = pathlib.Path('.').resolve()
url = 'file://' + str(here / '_miniapp_redesign_preview.html')
pages = ['index','products','tryon','cart','user']
with sync_playwright() as p:
    b = p.chromium.launch()
    pg = b.new_page(viewport={'width':430,'height':880}, device_scale_factor=2)
    pg.goto(url)
    pg.wait_for_timeout(1200)
    for name in pages:
        pg.evaluate("show('%s')" % name)
        pg.wait_for_timeout(700)
        el = pg.query_selector('.phone')
        el.screenshot(path='_shot_%s.png' % name)
        failed = pg.evaluate("""()=>{let n=0;document.querySelectorAll('.phone img').forEach(i=>{if(i.complete&&i.naturalWidth===0)n++});return n}""")
        print(name, 'done, broken img:', failed)
    b.close()
print('done')
