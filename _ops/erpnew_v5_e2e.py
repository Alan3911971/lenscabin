#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""店员端 App 建单页 v5 视觉复核 + 入库真实闭环（2027-01-01，LC-APP-ERPNEW-V5-0101）

在生产机运行：DISPLAY=:55 python3 /root/_lc_erpnew_v5_e2e.py
链路：商品页「入库」→ 新建入库单 → 进销存「确认上架」→ 库存增加 / 单据 APPROVED。
"""
import json
import os
import ssl
import urllib.request
from playwright.sync_api import sync_playwright

API = 'https://lenscabin.com'
APP = 'https://lenscabin.com/storeapp/goods.html?v=20270101erpnewv5b#s-goods'
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'


def login():
    ctx = ssl.create_default_context()
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    data = json.dumps({'username': 'li', 'password': '123123'}).encode()
    req = urllib.request.Request(API + '/merchant/api/app/login', data=data,
                                 headers={'Content-Type': 'application/json'})
    with urllib.request.urlopen(req, context=ctx, timeout=30) as f:
        return json.loads(f.read().decode()).get('token')


def api_get(path, token):
    ctx = ssl.create_default_context()
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    req = urllib.request.Request(API + path, headers={'Authorization': 'Bearer ' + token})
    with urllib.request.urlopen(req, context=ctx, timeout=30) as f:
        return json.loads(f.read().decode())


def main():
    token = login()
    assert token, '登录失败'
    print('TOKEN len=%d' % len(token))

    # 记录初始库存
    before = api_get('/merchant/api/app/products?size=200', token)
    allp = (before.get('frames') or []) + (before.get('lenses') or [])
    p0 = allp[0]
    pid, pname, stock0 = p0['id'], p0['name'], p0.get('stock')
    print('BEFORE product id=%s name=%s stock=%s' % (pid, pname, stock0))

    with sync_playwright() as pw:
        browser = pw.chromium.launch(
            executable_path=CHROME, headless=False,
            args=['--no-sandbox', '--no-zygote', '--disable-dev-shm-usage'])
        ctx = browser.new_context(viewport={'width': 390, 'height': 844}, device_scale_factor=2)
        ctx.add_init_script("localStorage.setItem('lc_app_token', %s);" % json.dumps(token))
        page = ctx.new_page()
        errs = []
        page.on('pageerror', lambda e: errs.append(str(e)))
        page.goto(APP, wait_until='domcontentloaded', timeout=60000)
        page.wait_for_selector('#gdList .entry', timeout=30000)
        print('GOODS loaded, entries=%d' % page.locator('#gdList .entry').count())

        # 从商品页点「入库」
        page.locator('.g5-op[data-doc="in"]').click()
        page.wait_for_selector('#s-erpnew.on', timeout=10000)
        page.wait_for_selector('#newPick option', state='attached', timeout=20000)
        page.wait_for_timeout(400)
        metrics = page.evaluate("""() => {
          const q = s => document.querySelector(s);
          const r = s => { const e = q(s); return e ? Math.round(e.getBoundingClientRect().height) : -1; };
          const sc = q('#s-erpnew .scroll');
          return {
            title: q('#newTitle')?.textContent,
            bar: r('#s-erpnew .topbar'), seg: r('#s-erpnew .segbar'),
            pick: r('#newPick'), nf: r('#s-erpnew [data-nf]'),
            submit: r('#s-erpnew [data-newact="submit"]'),
            overflow: sc ? sc.scrollWidth - sc.clientWidth : -1,
            note: q('#newNote')?.innerText.trim().slice(0, 120)
          };
        }""")
        print('METRICS', json.dumps(metrics, ensure_ascii=False))
        page.screenshot(path='/root/_lc_erpnew_v5_in.png', full_page=True)

        # 选第一个商品 + 添加行 + 数量 1
        page.select_option('#newPick', value=str(pid))
        page.locator('#s-erpnew [data-newact="add"]').click()
        page.wait_for_selector('#s-erpnew [data-nq="0"]', timeout=10000)
        page.fill('#s-erpnew [data-nq="0"]', '1')
        page.fill('#s-erpnew [data-np="0"]', '0')
        page.screenshot(path='/root/_lc_erpnew_v5_rows.png', full_page=True)
        if os.environ.get('VISUAL_ONLY') == '1':
            print('VISUAL_ONLY=1, 跳过写库提交')
            print('PAGE ERRORS', errs)
            browser.close()
            return

        # 提交入库单
        page.locator('#s-erpnew [data-newact="submit"]').click()
        page.wait_for_selector('#s-erpnew .block[style*="jade-soft"]', timeout=30000)
        res = page.locator('#s-erpnew .block[style*="jade-soft"]').inner_text()
        print('SUBMIT RESULT', res.replace('\n', ' | '))
        assert '入库单已创建，待确认上架' in res, '提交结果非预期'
        import re
        m = re.search(r'RK\d+', res)
        assert m, '未找到入库单号'
        order_no = m.group(0)
        print('ORDER_NO', order_no)

        # 提交后自动落到本页入库单列表
        page.wait_for_selector('#s-erpnew.e5-list-mode', timeout=10000)
        page.wait_for_selector('#s-erpnew .e5-ord', timeout=20000)
        page.wait_for_timeout(800)
        card = page.locator('#s-erpnew .e5-ord').filter(has_text=order_no)
        assert card.count() >= 1, '进销存列表未找到新单 ' + order_no
        print('ERP CARD', card.first.inner_text().replace('\n', ' | ')[:220])
        page.screenshot(path='/root/_lc_erpnew_v5_pending.png', full_page=True)

        # 点「确认上架」→ 站内确认 → 已入库
        card.first.locator('button:has-text("确认上架")').click()
        page.wait_for_selector('#_acYes', timeout=10000)
        page.locator('#_acYes').click()
        page.wait_for_timeout(1800)
        card2 = page.locator('#s-erpnew .e5-ord').filter(has_text=order_no)
        txt2 = card2.first.inner_text() if card2.count() else ''
        print('ERP AFTER CONFIRM', txt2.replace('\n', ' | ')[:220])
        assert '已入库' in txt2, '确认上架后状态未变已入库'
        page.screenshot(path='/root/_lc_erpnew_v5_done.png', full_page=True)
        print('PAGE ERRORS', errs)
        browser.close()

    # 服务端复核库存与单据状态
    after = api_get('/merchant/api/app/products?size=200', token)
    allp2 = (after.get('frames') or []) + (after.get('lenses') or [])
    p1 = next((x for x in allp2 if str(x['id']) == str(pid)), None)
    stock1 = p1.get('stock') if p1 else None
    orders = api_get('/merchant/api/app/inventory/orders?type=IN&size=30', token)
    row = next((x for x in (orders.get('list') or []) if x.get('no') == order_no), None)
    print('AFTER product id=%s stock=%s (delta=%s)' % (pid, stock1, (stock1 - stock0) if stock1 is not None else '?'))
    print('ORDER ROW', json.dumps(row, ensure_ascii=False)[:400] if row else 'NOT FOUND')
    assert stock1 == stock0 + 1, '账面库存未按入库数量 +1'
    assert row and row.get('status') == 'APPROVED', '入库单状态非 APPROVED'
    print('E2E PASS')


if __name__ == '__main__':
    main()
