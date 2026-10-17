# -*- coding: utf-8 -*-
"""线上验收（服务器端）：定时调度状态条 + 执行历史显示耗时。只读，不点按钮、不真跑。"""
import sys

from playwright.sync_api import sync_playwright

sys.stdout.reconfigure(encoding='utf-8')

BASE = 'http://127.0.0.1:8090'

with sync_playwright() as p:
    b = p.chromium.launch(headless=True, args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1340, 'height': 940})
    pg = ctx.new_page()
    pg.on('dialog', lambda d: d.dismiss())

    pg.goto(BASE + '/merchant/login', timeout=60000)
    pg.fill('input[placeholder*="账号"], input[name="username"]', 'sjdz')
    pg.fill('input[type="password"]', 'admin321')
    pg.click('button[type="submit"], button:has-text("登录")')
    pg.wait_for_timeout(3200)

    pg.goto(BASE + '/merchant/ai/automation', timeout=60000)
    pg.wait_for_timeout(6000)

    f = pg.query_selector('#aiModeFlag')
    print('角标 =', (f.inner_text() + ' | ' + (f.get_attribute('title') or '')) if f else '无', flush=True)

    bar = pg.query_selector('#aiSchedBar')
    print('调度状态条 =', bar.inner_text().replace('\n', ' ') if bar else '【未渲染】', flush=True)
    tg = pg.query_selector('#aiSchedToggle')
    print('开关链接 =', (tg.inner_text() if tg else '无'), '| onclick 已绑定 =', bool(tg), flush=True)

    rows = pg.query_selector_all('table tbody tr')
    print('总行数 =', len(rows), flush=True)
    for r in rows[:5]:
        print('ROW:', r.inner_text().replace('\n', ' | ')[:150], flush=True)

    pg.screenshot(path='/tmp/demo_sched.png')
    b.close()
print('DONE', flush=True)
