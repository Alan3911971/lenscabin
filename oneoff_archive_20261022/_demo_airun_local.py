# -*- coding: utf-8 -*-
"""线上真机演示（本地执行，走公网 https://lenscabin.com/merchant/）：自动化页「立即执行一次」。

★ 合规要点（规矩 28 + 规矩 52 ④）：
  点击后 dialog 一律 dismiss（= 点「取消」），**不真跑、不产生 token 费用、不写生产业务表**。
  演示目标 = 证明按钮在真实页面上存在、悬停说明正确、确认弹窗文案把费用与边界讲清楚。
"""
import sys

from playwright.sync_api import sync_playwright

sys.stdout.reconfigure(encoding='utf-8')

BASE = 'https://lenscabin.com'
DIALOGS = []


def on_dialog(d):
    DIALOGS.append(d.message)
    d.dismiss()


with sync_playwright() as p:
    CHROME = r'C:\Users\Administrator\.agent-browser\browsers\chrome-154.0.8037.92\chrome.exe'
    b = p.chromium.launch(executable_path=CHROME, headless=True,
                          args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1340, 'height': 940})
    pg = ctx.new_page()
    pg.on('dialog', on_dialog)

    pg.goto(BASE + '/merchant/login', timeout=60000)
    pg.fill('input[placeholder*="账号"], input[name="username"]', 'sjdz')
    pg.fill('input[type="password"]', 'admin321')
    pg.click('button[type="submit"], button:has-text("登录")')
    pg.wait_for_timeout(3500)
    print('登录后 URL =', pg.url, flush=True)

    pg.goto(BASE + '/merchant/ai/automation', timeout=60000)
    pg.wait_for_timeout(5000)

    f = pg.query_selector('#aiModeFlag')
    print('角标 =', (f.inner_text() + ' | ' + (f.get_attribute('title') or '')) if f else '无', flush=True)
    print('任务列表行数 =', len(pg.query_selector_all('table tbody tr')), flush=True)

    links = pg.query_selector_all('span.link')
    run = [l for l in links if (l.inner_text() or '').strip() == '立即执行']
    print('「立即执行」按钮数 =', len(run), flush=True)
    for l in run[:3]:
        print('  onclick =', l.get_attribute('onclick'), flush=True)
        print('  title   =', l.get_attribute('title'), flush=True)

    pg.screenshot(path='_demo_airun_page.png')

    if run:
        run[0].click()
        pg.wait_for_timeout(1500)
    print('dialog 数量 =', len(DIALOGS), flush=True)
    print('dialog 文案 =', repr(DIALOGS[0]) if DIALOGS else '（未弹出）', flush=True)

    pg.screenshot(path='_demo_airun_after.png')
    b.close()
print('DONE')
