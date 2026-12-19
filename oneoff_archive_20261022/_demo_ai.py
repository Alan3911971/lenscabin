# -*- coding: utf-8 -*-
"""线上真机演示：AI 数字员工中心 - 配置页 / 自动化页（真实 + 演示两种模式）。"""
import sys
import time

from playwright.sync_api import sync_playwright

sys.stdout.reconfigure(encoding='utf-8')
BASE = 'http://127.0.0.1:8090'
USER, PWD = 'sjdz', 'admin321'


def shot(page, path):
    page.screenshot(path=path, full_page=False)
    print('   截图 =', path, flush=True)


def read_flag(page):
    try:
        f = page.query_selector('#aiModeFlag')
        return (f.inner_text() if f else '无') + ' | title=' + ((f.get_attribute('title') or '')[:60] if f else '')
    except Exception as e:
        return '读取失败:' + str(e)


with sync_playwright() as p:
    b = p.chromium.launch(headless=False, args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1340, 'height': 900})
    pg = ctx.new_page()
    pg.goto(BASE + '/merchant/login', timeout=60000)
    pg.fill('input[placeholder*="账号"], input[name="username"]', USER)
    pg.fill('input[type="password"]', PWD)
    pg.click('button[type="submit"], button:has-text("登录")')
    pg.wait_for_timeout(3500)
    print('登录后 URL =', pg.url, flush=True)

    for name, url in [('配置页', '/merchant/ai/config'), ('自动化页', '/merchant/ai/automation')]:
        print('--- %s (真实模式) ---' % name, flush=True)
        pg.goto(BASE + url, timeout=60000)
        pg.wait_for_timeout(4200)
        print('   flag =', read_flag(pg), flush=True)
        # 统计回落模块（带 title 标注的）
        n = pg.evaluate("document.querySelectorAll('[title*=\"暂无真实\"], [title*=\"演示数据\"]').length")
        print('   回落标注元素数 =', n, flush=True)
        shot(pg, '/tmp/demo_ai_%s_real.png' % ('config' if name == '配置页' else 'auto'))

        print('--- %s (演示模式) ---' % name, flush=True)
        pg.click('#aiModeBtn')
        pg.wait_for_timeout(3200)
        print('   flag =', read_flag(pg), flush=True)
        shot(pg, '/tmp/demo_ai_%s_demo.png' % ('config' if name == '配置页' else 'auto'))
        pg.click('#aiModeBtn')     # 切回真实，供下一次
        pg.wait_for_timeout(1500)

    b.close()
print('DONE', flush=True)
