# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
import sys

OUT = r'D:/workspace-java/lenscabin-platform/_tmp_cmp'
errors = []

with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1440, 'height': 1000}, ignore_https_errors=True)
    pg = ctx.new_page()
    pg.on('console', lambda m: errors.append('CONSOLE ' + m.type + ': ' + m.text) if m.type == 'error' else None)
    pg.on('pageerror', lambda e: errors.append('PAGEERROR: ' + str(e)))

    r = pg.goto('https://lenscabin.com/merchant/login', wait_until='domcontentloaded', timeout=30000)
    print('login HTTP', r.status)
    pg.wait_for_timeout(1200)
    pg.screenshot(path=OUT + r'\_login.png', full_page=False)

    # 打印登录表单结构，便于确认字段
    fields = pg.eval_on_selector_all('input', 'els => els.map(e => ({name:e.name, type:e.type, id:e.id}))')
    print('登录字段:', fields)
    btns = pg.eval_on_selector_all('button, input[type=submit]', 'els => els.map(e => (e.innerText||e.value||"").trim())')
    print('按钮:', btns)
    b.close()

print('--- console 错误 ---')
print('\n'.join(errors) if errors else 'NONE')
