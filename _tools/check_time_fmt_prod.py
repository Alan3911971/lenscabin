# -*- coding: utf-8 -*-
"""核实「最近活跃」时间是否已从 2026,10,16,16,59 变成 2026-10-16 16:59（只读）"""
from playwright.sync_api import sync_playwright
import os, re

BASE = 'http://127.0.0.1:8090'
with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-zygote', '--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1600, 'height': 1200})
    pg = ctx.new_page()
    errs = []
    pg.on('pageerror', lambda e: errs.append(str(e)))
    pg.goto(BASE + '/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]', 'sjdz')
    pg.fill('input[name=password]', 'admin321')
    pg.click('button[type=submit]')
    pg.wait_for_timeout(5000)

    for path, label in [('/merchant/platform-accounts', '平台账号绑定页'),
                        ('/merchant/ai/distribute', '内容分发页')]:
        pg.goto(BASE + path + '?_t=' + str(int(os.times()[4] * 1000)), wait_until='commit')
        pg.wait_for_timeout(6000)
        txt = pg.evaluate("document.body.innerText")
        act = re.findall(r'最近活跃 [^\n·]{0,30}', txt)
        bad = [a for a in act if re.search(r'\d{4},\d{1,2},', a)]
        good = [a for a in act if re.search(r'\d{4}-\d{2}-\d{2} \d{2}:\d{2}', a)]
        print('==', label, pg.url)
        print('   samples:', act[:4])
        print('   逗号串(坏):', len(bad), '| 正常格式:', len(good))
    print('ERRORS:', errs[:5] if errs else 'none')
    b.close()
