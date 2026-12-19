# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
import pathlib
url = pathlib.Path('_miniapp_redesign_preview.html').resolve().as_uri()
with sync_playwright() as p:
    b = p.chromium.launch()
    pg = b.new_page(viewport={'width': 1400, 'height': 1600}, device_scale_factor=2)
    pg.goto(url)
    # 切到试戴页
    pg.eval_on_selector_all('#tabbar .t', "els=>els.forEach(e=>e.classList.remove('on'))")
    pg.eval_on_selector('#tabbar .t[data-pg="tryon"]', "e=>e.classList.add('on')")
    pg.eval_on_selector_all('.pg', "els=>els.forEach(e=>e.classList.remove('on'))")
    pg.eval_on_selector('#pg-tryon', "e=>e.classList.add('on')")
    pg.wait_for_timeout(300)
    screen = pg.eval_on_selector('.screen', "e=>({h:e.clientHeight, sh:e.scrollHeight})")
    tr = pg.eval_on_selector('#pg-tryon', "e=>({h:e.getBoundingClientRect().height, sh:e.scrollHeight})")
    print('screen clientHeight:', screen['h'], 'scrollHeight:', screen['sh'])
    print('tryon pg rect height:', tr['h'], 'scrollHeight:', tr['sh'])
    print('gap (screen - tryon content):', screen['h'] - tr['sh'])
    # 各区块高度
    for sel in ['.thead','.steps','.paramcard','.capture','.phint','.tips']:
        r = pg.eval_on_selector('#pg-tryon '+sel, "e=>({h:Math.round(e.getBoundingClientRect().height)})")
        print(sel, r['h'])
    b.close()
print('done')
