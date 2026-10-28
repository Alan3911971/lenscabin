# -*- coding: utf-8 -*-
"""营销 Agent 演示截图（生产内 Chromium 实跑，真登录真点击）"""
from playwright.sync_api import sync_playwright
import os

BASE = 'http://127.0.0.1:8090'
OUT = '/opt/lenscabin/_verify_shots'
os.makedirs(OUT, exist_ok=True)

with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-zygote', '--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1600, 'height': 1000})
    pg = ctx.new_page()
    errors = []
    pg.on('console', lambda m: errors.append(m.text) if m.type == 'error' else None)
    pg.on('pageerror', lambda e: errors.append('PAGEERROR: ' + str(e)))

    pg.goto(BASE + '/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]', 'sjdz')
    pg.fill('input[name=password]', 'admin321')
    pg.click('button[type=submit]')
    # 不能用 networkidle：登录后的页面有轮询接口在跑，网络永远静不下来，会一直等到超时。
    pg.wait_for_timeout(5000)
    print('login ->', pg.url)

    # 带时间戳绕开模板缓存（生产模板更新后，浏览器仍可能渲染旧版卡片）
    pg.goto(BASE + '/merchant/ai/pipeline?tab=workbench&_t=' + str(int(os.times()[4] * 1000)),
            wait_until='domcontentloaded')
    pg.wait_for_timeout(3500)
    pg.screenshot(path=OUT + '/01_数字员工中心.png')
    print('shot1 数字员工中心')

    # 直接调 showDetail 而不是点卡片：Playwright 的 :has-text 容易匹配到同名父容器，
    # 且浏览器会缓存旧版模板（实测点到过一版已不存在的旧卡片文案）。
    pg.evaluate("showDetail('marketing')")
    pg.wait_for_timeout(2500)
    pg.screenshot(path=OUT + '/02_营销员工详情.png')
    print('shot2 员工详情')

    pg.click('#mEnter')
    pg.wait_for_timeout(2500)
    pg.screenshot(path=OUT + '/03_营销工作台.png')
    print('shot3 工作台')

    pg.fill('#mkGoal', '帮我把配镜满一年的老客叫回来，提醒他们复查度数')
    pg.click('#mkRunBtn')
    shown = False
    for i in range(40):
        pg.wait_for_timeout(3000)
        vis = pg.eval_on_selector('#mkResult', 'el => el.style.display')
        if vis == 'block':
            print('result shown after', (i + 1) * 3, 's')
            shown = True
            break
    pg.wait_for_timeout(2000)
    pg.screenshot(path=OUT + '/04_方案与发送单.png', full_page=True)
    print('shot4 结果, shown=', shown)

    print('CONSOLE_ERRORS:', errors[:10] if errors else 'none')
    b.close()
