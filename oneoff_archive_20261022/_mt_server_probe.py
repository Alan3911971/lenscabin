# -*- coding: utf-8 -*-
"""在服务器上复现美团登录页打开动作（同款 Chromium + DISPLAY=:55 + headless=False）。"""
import os

os.environ['DISPLAY'] = ':55'
from playwright.sync_api import sync_playwright

URL = 'https://czz.meituan.com/new/login'
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'

with sync_playwright() as p:
    b = p.chromium.launch(headless=False, executable_path=CHROME,
                          args=['--no-sandbox', '--disable-dev-shm-usage'])
    pg = b.new_context(viewport={'width': 1440, 'height': 900}).new_page()
    errs = []
    pg.on('pageerror', lambda e: errs.append(str(e)[:150]))
    try:
        r = pg.goto(URL, wait_until='domcontentloaded', timeout=45000)
        print('status =', r.status if r else None)
    except Exception as e:
        print('goto fail =', str(e)[:250])
    pg.wait_for_timeout(8000)
    print('url =', pg.url)
    print('title =', pg.title())
    try:
        print('body =', pg.inner_text('body')[:400].replace('\n', ' | '))
    except Exception as e:
        print('body fail =', str(e)[:120])
    try:
        info = pg.evaluate("""() => ({
            imgs: document.querySelectorAll('img').length,
            qr: Array.from(document.querySelectorAll('img')).filter(i=>(i.src||'').toLowerCase().indexOf('qr')>=0).length,
            inputs: Array.from(document.querySelectorAll('input')).map(i=>i.placeholder||i.type).slice(0,8),
            canvas: document.querySelectorAll('canvas').length
        })""")
        print('dom =', info)
    except Exception as e:
        print('eval fail =', str(e)[:120])
    print('errs =', errs[:3])
    pg.screenshot(path='/tmp/_mt_server.png')
    print('screenshot /tmp/_mt_server.png')
    b.close()
    print('SERVER_PROBE_DONE')
