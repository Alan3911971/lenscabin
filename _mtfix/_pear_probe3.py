# -*- coding: utf-8 -*-
"""定位：societylogin('WEIXIN') 后微信码到底在哪个 page/frame，为什么 try_qr_shot 拿不到"""
import time
from playwright.sync_api import sync_playwright

UD = '/opt/lenscabin-ai-publisher/profiles/pear_userdata'
ARGS = ['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu',
        '--disable-features=ExternalProtocolDialog', '--no-zygote']
SELS = ['img[src*="open.weixin.qq.com/connect/qrcode"]', 'img[src*="connect/qrcode"]',
        'img[src*="qr" i]', 'img[src*="code" i]', 'canvas']

with sync_playwright() as p:
    ctx = p.chromium.launch_persistent_context(
        user_data_dir=UD, headless=False,
        executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
        args=ARGS, viewport={'width': 1280, 'height': 900})
    page = ctx.pages[0] if ctx.pages else ctx.new_page()
    page.goto('https://www.pearvideo.com/', timeout=60000, wait_until='load')
    for i in range(25):
        try:
            if page.evaluate("typeof societylogin === 'function'"):
                break
        except Exception:
            pass
        time.sleep(1)
    try:
        page.evaluate("showLoginDiv && showLoginDiv()")
    except Exception:
        pass
    time.sleep(2)
    page.evaluate("societylogin('WEIXIN')")
    print('called, url =', page.url)
    time.sleep(10)
    print('after 10s: pages =', len(ctx.pages))
    for i, pg in enumerate(ctx.pages):
        print('  page[%d] url=%s' % (i, pg.url[:110]))
    print('main url =', page.url)
    print('frames =', [f.url[:90] for f in page.frames])
    for sel in SELS:
        try:
            loc = page.locator(sel)
            n = min(loc.count(), 6)
            if n == 0:
                continue
            for k in range(n):
                el = loc.nth(k)
                vis = el.is_visible()
                box = el.bounding_box()
                info = (el.get_attribute('src') or '')[:80]
                dec = ''
                if vis and box and box['width'] >= 80:
                    try:
                        el.screenshot(path='/tmp/_p3.png')
                        import cv2
                        img = cv2.imread('/tmp/_p3.png')
                        if img is not None:
                            d = cv2.QRCodeDetector()
                            ok, pts = d.detect(img)
                            data = ''
                            if ok:
                                data, _, _ = d.detectAndDecode(img)
                            dec = ('DEC=%s' % (data or '')[:80]) if ok else 'detect_fail'
                    except Exception as e:
                        dec = 'shot_err:%s' % str(e)[:40]
                print('  [%s] #%d vis=%s box=%s src=%s %s' % (
                    sel[:38], k, vis, box, info, dec))
        except Exception as e:
            print('  [%s] ERR %s' % (sel[:38], str(e)[:60]))
    ctx.close()
print('DONE')
