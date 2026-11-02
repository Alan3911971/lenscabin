# -*- coding: utf-8 -*-
"""看大屏页真实渲染内容（排查为什么 textLen 只有 118）。只读。"""
from playwright.sync_api import sync_playwright

BASE = 'http://127.0.0.1:8090'

with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-zygote', '--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1920, 'height': 1080})
    pg = ctx.new_page()
    reqs = []
    pg.on('request', lambda r: reqs.append(r.url.replace(BASE, '')))
    errs = []
    pg.on('pageerror', lambda e: errs.append(str(e)))
    resp = []
    pg.on('response', lambda r: resp.append((r.status, r.url.replace(BASE, ''))))

    pg.goto(BASE + '/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]', 'sjdz')
    pg.fill('input[name=password]', 'admin321')
    pg.click('button[type=submit]')
    pg.wait_for_timeout(8000)
    print('landed:', pg.url)
    print('title:', pg.title())
    print('innerText:', repr(pg.evaluate('document.body.innerText')[:400]))
    print('html len:', pg.evaluate('document.documentElement.outerHTML.length'))
    print('chains:', pg.evaluate("document.querySelectorAll('canvas').length"), 'canvas')
    print('--- 请求 ---')
    for u in reqs[-25:]:
        print('   ', u[:120])
    print('--- 非 200 响应 ---')
    for s, u in resp[-30:]:
        if s >= 400:
            print('   ', s, u[:120])
    print('JS ERRORS:', errs[:5] if errs else 'none')
    b.close()
