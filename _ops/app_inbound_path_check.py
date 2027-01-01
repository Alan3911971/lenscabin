#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""店员端 App 入库路径实图复核（生产机运行，不写业务数据）。

路径：login.html → home.html → 底部「商品」→ 四键「入库」#s-erpnew → 进销存 #s-erp
目的：验证 App 端真实导航链路与 v5 视觉生效，不新增入库单/库存。
运行：DISPLAY=:55 python3 /root/_lc_app_inbound_path_check.py
"""
import json
import ssl
import urllib.request
from playwright.sync_api import sync_playwright

API = 'https://lenscabin.com'
APP = 'https://lenscabin.com/storeapp/'
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
ORDER_NO = 'RK202701011513103833'


def login():
    ctx = ssl.create_default_context()
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    data = json.dumps({'username': 'li', 'password': '123123'}).encode()
    req = urllib.request.Request(API + '/merchant/api/app/login', data=data,
                                 headers={'Content-Type': 'application/json'})
    with urllib.request.urlopen(req, context=ctx, timeout=30) as f:
        return json.loads(f.read().decode()).get('token')


def main():
    token = login()
    assert token, '登录失败'
    with sync_playwright() as pw:
        browser = pw.chromium.launch(
            executable_path=CHROME, headless=False,
            args=['--no-sandbox', '--no-zygote', '--disable-dev-shm-usage'])
        ctx = browser.new_context(viewport={'width': 390, 'height': 844}, device_scale_factor=2)
        ctx.add_init_script("localStorage.setItem('lc_app_token', %s);" % json.dumps(token))
        page = ctx.new_page()
        errs = []
        page.on('pageerror', lambda e: errs.append(str(e)))

        # 1. App 入口 login.html
        page.goto(APP + 'login.html', wait_until='domcontentloaded', timeout=60000)
        page.wait_for_timeout(600)
        print('STEP1 login url=', page.url)
        page.screenshot(path='/root/_lc_app_in_1_login.png')

        # 2. 工作台 home.html（App 壳登录后落地页）
        page.goto(APP + 'home.html', wait_until='domcontentloaded', timeout=60000)
        page.wait_for_selector('#tabbar [data-go="goods"]', timeout=20000)
        page.wait_for_timeout(800)
        print('STEP2 home title=', page.title(), 'tiles=', page.locator('#s-home .h5-tile').count())
        page.screenshot(path='/root/_lc_app_in_2_home.png')

        # 3. 底部导航「商品」
        page.locator('#tabbar [data-go="goods"]').click()
        page.wait_for_url('**/goods.html**', timeout=20000)
        page.wait_for_selector('#s-goods .g5-op[data-doc="in"]', timeout=20000)
        page.wait_for_timeout(700)
        print('STEP3 goods url=', page.url, 'ops=', page.locator('#s-goods .g5-op').count())
        page.screenshot(path='/root/_lc_app_in_3_goods.png')

        # 4. 四键「入库」→ 新建入库单页
        page.locator('#s-goods .g5-op[data-doc="in"]').click()
        page.wait_for_selector('#s-erpnew.on', timeout=10000)
        page.wait_for_selector('#newPick option', state='attached', timeout=20000)
        page.wait_for_timeout(400)
        m = page.evaluate("""() => {
          const q = s => document.querySelector(s);
          const r = s => { const e = q(s); return e ? Math.round(e.getBoundingClientRect().height) : -1; };
          const sc = q('#s-erpnew .scroll');
          return {
            title: q('#newTitle')?.textContent,
            bar: r('#s-erpnew .topbar'), seg: r('#s-erpnew .segbar'),
            pick: r('#newPick'), submit: r('#s-erpnew [data-newact="submit"]'),
            overflow: sc ? sc.scrollWidth - sc.clientWidth : -1,
            note: q('#newNote')?.innerText.trim().slice(0, 120),
            cssVersion: [...document.styleSheets].map(s => s.href).filter(h => h && h.includes('erpnew-v5'))
          };
        }""")
        print('STEP4 erpnew metrics=', json.dumps(m, ensure_ascii=False))
        page.screenshot(path='/root/_lc_app_in_4_erpnew.png')

        # 5. 进销存查看上一轮已跑通入库单的终态
        page.locator('#s-erpnew .topbar .back').click()
        page.wait_for_selector('#s-goods.on', timeout=10000)
        page.locator('#s-goods .g5-op[data-go="erp"]').click()
        page.wait_for_selector('#s-erp.on', timeout=10000)
        page.wait_for_timeout(1200)
        card = page.locator('#erPane .block').filter(has_text=ORDER_NO)
        print('STEP5 erp card count=', card.count())
        if card.count():
            print('STEP5 erp card=', card.first.inner_text().replace('\n', ' | ')[:220])
        page.screenshot(path='/root/_lc_app_in_5_erp.png')

        print('PAGE ERRORS', errs)
        browser.close()


if __name__ == '__main__':
    main()
