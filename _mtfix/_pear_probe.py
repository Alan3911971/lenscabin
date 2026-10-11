# -*- coding: utf-8 -*-
"""探测梨视频首页登录入口：societylogin 是否存在 / 登录按钮在哪 / qr 图是什么"""
import json
import time
from playwright.sync_api import sync_playwright

UD = '/opt/lenscabin-ai-publisher/profiles/pear_userdata'
ARGS = ['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu',
        '--disable-features=ExternalProtocolDialog', '--no-zygote']

with sync_playwright() as p:
    ctx = p.chromium.launch_persistent_context(
        user_data_dir=UD, headless=False,
        executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
        args=ARGS, viewport={'width': 1280, 'height': 900})
    page = ctx.pages[0] if ctx.pages else ctx.new_page()
    try:
        page.goto('https://www.pearvideo.com/', timeout=60000, wait_until='load')
    except Exception as e:
        print('GOTO_ERR', str(e)[:200])
    time.sleep(8)
    print('URL =', page.url)
    print('TITLE =', page.title())
    out = page.evaluate("""() => {
        const r = {};
        r.hasSocietylogin = (typeof window.societylogin);
        r.loginKeys = Object.keys(window).filter(k => /login|society|passport|user/i.test(k)).slice(0, 20);
        const els = [...document.querySelectorAll('a,div,span,button,li')]
            .filter(e => (e.innerText || '').trim() === '\\u767b\\u5f55' || (e.innerText || '').trim() === '\\u767b\\u5f55/\\u6ce8\\u518c');
        r.loginEls = els.slice(0, 6).map(e => ({tag: e.tagName, cls: (e.className || '').toString().slice(0, 80),
            onclick: (e.getAttribute('onclick') || '').slice(0, 120), href: e.getAttribute('href') || ''}));
        r.qrImgs = [...document.querySelectorAll('img')]
            .filter(i => /qr|code/i.test(i.src || '') || /qr|code/i.test(i.className || ''))
            .slice(0, 8).map(i => ({src: (i.src || '').slice(0, 120), w: i.width, h: i.height,
                                    cls: (i.className || '').toString().slice(0, 60)}));
        r.bodyHead = (document.body ? document.body.innerText : '').slice(0, 400);
        return r;
    }""")
    print(json.dumps(out, ensure_ascii=False, indent=1)[:3000])
    try:
        page.screenshot(path='/tmp/_pear_probe.png')
        print('SHOT /tmp/_pear_probe.png')
    except Exception as e:
        print('SHOT_ERR', str(e)[:120])
    ctx.close()
print('DONE')
