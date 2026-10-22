# -*- coding: utf-8 -*-
"""线上验收截图（服务器端）：自动化页调度状态条 + 投放页/监测页演示标注。只读，不点按钮、不真跑。"""
import sys

from playwright.sync_api import sync_playwright

sys.stdout.reconfigure(encoding='utf-8')

BASE = 'http://127.0.0.1:8090'


def run():
    with sync_playwright() as p:
        b = p.chromium.launch(headless=True, args=[
            '--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu', '--no-zygote'])
        ctx = b.new_context(viewport={'width': 1340, 'height': 940})
        pg = ctx.new_page()
        pg.on('dialog', lambda d: d.dismiss())
        pg.set_default_timeout(60000)

        pg.goto(BASE + '/merchant/login', timeout=60000, wait_until='domcontentloaded')
        pg.wait_for_timeout(1500)
        pg.fill('input[placeholder*="账号"], input[name="username"]', 'sjdz')
        pg.fill('input[type="password"]', 'admin321')
        pg.click('button[type="submit"], button:has-text("登录")')
        pg.wait_for_timeout(3500)

        pg.goto(BASE + '/merchant/ai/automation', timeout=60000, wait_until='domcontentloaded')
        pg.wait_for_timeout(6000)
        f = pg.query_selector('#aiModeFlag')
        print('[自动化] 角标 =', (f.inner_text() + ' | ' + (f.get_attribute('title') or '')) if f else '无', flush=True)
        bar = pg.query_selector('#aiSchedBar')
        print('[自动化] 调度状态条 =', bar.inner_text().replace('\n', ' ') if bar else '【未渲染】', flush=True)
        rows = pg.query_selector_all('table tbody tr')
        for r in rows[:3]:
            print('[自动化] ROW:', r.inner_text().replace('\n', ' | ')[:140], flush=True)
        pg.screenshot(path='/tmp/shot_auto.png')

        for slug, name in (('launch', '广告投放'), ('monitor', 'GEO监测')):
            pg.goto(BASE + '/merchant/ai/' + slug, timeout=60000, wait_until='domcontentloaded')
            pg.wait_for_timeout(4000)
            fl = pg.query_selector('#aiModeFlag')
            print('[%s] 角标 =' % name, fl.inner_text() if fl else '无', flush=True)
            bt = pg.query_selector('#aiModeBtn')
            print('[%s] 切换按钮 =' % name, bt.inner_text() if bt else '无', flush=True)
            pg.screenshot(path='/tmp/shot_%s.png' % slug)

        b.close()
    print('DONE', flush=True)


try:
    run()
except Exception as e:
    print('FAILED:', type(e).__name__, str(e)[:200], flush=True)
