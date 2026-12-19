# -*- coding: utf-8 -*-
"""排查美团创作者中心 czz.meituan.com/new/login 打不开的原因。"""
import sys
from playwright.sync_api import sync_playwright

sys.stdout.reconfigure(encoding='utf-8')

CHROME = r"C:\Users\Administrator\.agent-browser\browsers\chrome-154.0.8037.92\chrome.exe"
URL = "https://czz.meituan.com/new/login"

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME, headless=False, args=["--no-sandbox"])
    pg = b.new_context(viewport={'width': 1400, 'height': 900},
                       user_agent="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/154.0.0.0 Safari/537.36").new_page()
    errs = []
    pg.on('pageerror', lambda e: errs.append(str(e)[:150]))
    try:
        r = pg.goto(URL, wait_until='domcontentloaded', timeout=45000)
        print('[1] HTTP 状态 =', r.status if r else None)
    except Exception as e:
        print('[1] goto 失败 =', str(e)[:200])
    pg.wait_for_timeout(4000)
    print('[2] 最终 URL =', pg.url)
    print('[3] 标题 =', pg.title())
    txt = pg.inner_text('body').replace('\n', ' | ')[:600]
    print('[4] 正文 =', txt)
    print('[5] 报错 =', errs[:3])
    # 二维码探测
    info = pg.evaluate("""() => {
        const imgs = Array.from(document.querySelectorAll('img'));
        const qr = imgs.filter(i => (i.src||'').toLowerCase().indexOf('qr') >= 0
                                 || (i.src||'').indexOf('qrcode') >= 0);
        return {
          imgCount: imgs.length,
          qrCount: qr.length,
          qrSrc: qr.slice(0,3).map(i => (i.src||'').slice(0,120)),
          canvas: document.querySelectorAll('canvas').length,
          iframes: Array.from(document.querySelectorAll('iframe')).map(f => (f.src||'').slice(0,120)).slice(0,3)
        };
    }""")
    print('[6] 二维码探测 =', info)
    pg.screenshot(path='_mt_login.png', full_page=False)
    print('[7] 截图 _mt_login.png')
    b.close()
    print('MT_PROBE_DONE')
