# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
import pathlib
url = pathlib.Path('_miniapp_redesign_preview.html').resolve().as_uri()
with sync_playwright() as p:
    b = p.chromium.launch()
    pg = b.new_page(viewport={'width': 1400, 'height': 1600}, device_scale_factor=1)
    pg.goto(url)
    pg.eval_on_selector_all('#tabbar .t', "els=>els.forEach(e=>e.classList.remove('on'))")
    pg.eval_on_selector('#tabbar .t[data-pg="tryon"]', "e=>e.classList.add('on')")
    pg.eval_on_selector_all('.pg', "els=>els.forEach(e=>e.classList.remove('on'))")
    pg.eval_on_selector('#pg-tryon', "e=>e.classList.add('on')")
    pg.wait_for_timeout(300)
    scr = pg.eval_on_selector('.screen', "e=>{const r=e.getBoundingClientRect();return {top:r.top,bottom:r.bottom,h:r.height}}")
    for sel in ['.thead','.steps','.paramcard','.capture','.phint','.tips']:
        r = pg.eval_on_selector('#pg-tryon '+sel, "e=>{const r=e.getBoundingClientRect();return {top:Math.round(r.top-scr.top),bottom:Math.round(r.bottom-scr.top),h:Math.round(r.height)}}".replace('scr','({top:0})') if False else "e=>{const s=document.querySelector('.screen').getBoundingClientRect();const r=e.getBoundingClientRect();return {top:Math.round(r.top-s.top),bottom:Math.round(r.bottom-s.top),h:Math.round(r.height)}}")
        print(sel, r)
    b.close()
print('done')
