# -*- coding: utf-8 -*-
"""按生产 scan_bind.py 完全一致的参数复现美团登录页（规矩 48：环境必须与生产一致）。"""
import os

os.environ['DISPLAY'] = ':55'
from playwright.sync_api import sync_playwright

URL = 'https://czz.meituan.com/new/login'
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
UD = '/opt/lenscabin-ai-publisher/profiles/_probe_mt_userdata'
ARGS = ['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu',
        '--disable-features=ExternalProtocolDialog']
UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0 Safari/537.36')

with sync_playwright() as p:
    ctx = p.chromium.launch_persistent_context(
        user_data_dir=UD, headless=False, executable_path=CHROME,
        args=ARGS, user_agent=UA, viewport={'width': 1280, 'height': 900})
    pg = ctx.pages[0] if ctx.pages else ctx.new_page()
    try:
        r = pg.goto(URL, wait_until='domcontentloaded', timeout=45000)
        print('status =', r.status if r else None)
    except Exception as e:
        print('goto fail =', str(e)[:200])
    pg.wait_for_timeout(6000)
    try:
        print('url =', pg.url)
        print('title =', pg.title())
    except Exception as e:
        print('title fail =', str(e)[:150])
    try:
        print('body =', pg.inner_text('body')[:350].replace('\n', ' | '))
    except Exception as e:
        print('body fail =', str(e)[:150])
    try:
        info = pg.evaluate("""() => ({
            imgs: document.querySelectorAll('img').length,
            qr: Array.from(document.querySelectorAll('img')).filter(i=>(i.src||'').toLowerCase().indexOf('qr')>=0).length,
            inputs: Array.from(document.querySelectorAll('input')).map(i=>i.placeholder||i.type).slice(0,8),
            canvas: document.querySelectorAll('canvas').length,
            buttons: Array.from(document.querySelectorAll('button,div[class*=btn]')).map(b=>(b.textContent||'').trim()).filter(Boolean).slice(0,8)
        })""")
        print('dom =', info)
    except Exception as e:
        print('eval fail =', str(e)[:150])
    try:
        pg.screenshot(path='/tmp/_mt_server2.png')
        print('screenshot OK /tmp/_mt_server2.png')
    except Exception as e:
        print('screenshot fail =', str(e)[:150])
    ctx.close()
    print('PROBE2_DONE')
