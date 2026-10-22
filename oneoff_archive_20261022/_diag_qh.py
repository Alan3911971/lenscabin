# -*- coding: utf-8 -*-
import os
import sys
import time

BASE = '/opt/lenscabin-ai-publisher'
sys.path.insert(0, BASE)
import scan_bind as sb  # noqa: E402
from playwright.sync_api import sync_playwright  # noqa: E402

UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0 Safari/537.36')
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'

with sync_playwright() as pw:
    ctx = pw.chromium.launch_persistent_context(
        user_data_dir='/tmp/qh_ud', headless=False, executable_path=CHROME,
        args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
        user_agent=UA, viewport={'width': 1280, 'height': 900})
    page = ctx.pages[0]
    page.goto('https://om.qq.com/userAuth/index', timeout=45000,
              wait_until='domcontentloaded')
    time.sleep(8)
    print('BEFORE url=', page.url)
    print('BEFORE logged=', sb.is_logged_in(page))
    page = sb.pre_platform_click(page, '企鹅号')
    print('AFTER_PRE url=', page.url)
    try:
        page.screenshot(path='/tmp/qh_after_pre.png', timeout=12000,
                        animations='disabled')
        print('SHOT ok (animations=disabled)')
    except Exception as e:
        print('SHOT fail', str(e)[:70])
    try:
        body = page.evaluate('document.body?document.body.innerText.slice(0,700):""')
    except Exception:
        body = ''
    print('BODY=', (body or '').replace(chr(10), ' | ')[:450])
    loc = page.locator('img[src*="qrcode" i], img[src*="qr" i], '
                       'iframe[src*="open.weixin" i], iframe[src*="qrcode" i], '
                       'iframe[src*="ptlogin2" i]')
    print('QRLOC count=', loc.count())
    for i in range(min(loc.count(), 6)):
        el = loc.nth(i)
        try:
            print('  ', i, el.is_visible(), el.bounding_box())
        except Exception as e:
            print('  ', i, 'err', str(e)[:60])
    print('AFTER logged=', sb.is_logged_in(page))
    print('FRAMES=', [f.url[:80] for f in page.frames])
    ctx.close()
