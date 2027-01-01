#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""店员端 App 入库 v2 双视图 + 带图选品真实闭环（2027-01-01，LC-APP-INBOUND-V2-0101）

生产机运行：DISPLAY=:55 python3 /root/_lc_app_inbound_v2_e2e.py
路径：login → home → 底部「商品」→ 四键「入库」→ 带图选品卡片 → 提交 → 自动落只读入库单列表 → 去进销存确认入库
VISUAL_ONLY=1 只落图不写库。
"""
import json
import os
import re
import ssl
import urllib.request
from playwright.sync_api import sync_playwright

API = 'https://lenscabin.com'
APP = 'https://lenscabin.com/storeapp/'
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
    before = api_get('/merchant/api/app/products?size=200', token)
    allp = (before.get('frames') or []) + (before.get('lenses') or [])
    p0 = allp[0]
    pid, pname, stock0 = p0['id'], p0['name'], p0.get('stock')
    print('BEFORE product id=%s name=%s stock=%s image=%s' % (pid, pname, stock0, p0.get('image')))

    with sync_playwright() as pw:
        browser = pw.chromium.launch(
            executable_path=CHROME, headless=False,
            args=['--no-sandbox', '--no-zygote', '--disable-dev-shm-usage'])
        ctx = browser.new_context(viewport={'width': 390, 'height': 844}, device_scale_factor=2)
        ctx.add_init_script("localStorage.setItem('lc_app_token', %s);" % json.dumps(token))
        page = ctx.new_page()
        errs = []
        page.on('pageerror', lambda e: errs.append(str(e)))

        # 1. App 路径进入商品页 → 四键「入库」
        page.goto(APP + 'home.html', wait_until='domcontentloaded', timeout=60000)
        page.wait_for_selector('#tabbar [data-go="goods"]', timeout=20000)
        page.locator('#tabbar [data-go="goods"]').click()
        page.wait_for_url('**/goods.html**', timeout=20000)
        page.wait_for_selector('#s-goods .g5-op[data-doc="in"]', timeout=20000)
        page.locator('#s-goods .g5-op[data-doc="in"]').click()
        page.wait_for_selector('#s-erpnew.on', timeout=10000)
        page.wait_for_selector('#newPick [data-e5pick]', timeout=20000)
        page.wait_for_timeout(500)

        m = page.evaluate("""() => {
          const q = s => document.querySelector(s);
          const cards = [...document.querySelectorAll('#newPick [data-e5pick]')];
          const imgs = [...document.querySelectorAll('#newPick .e5-pickimg img')];
          return {
            viewbar: !!q('#newViewBar'),
            viewFormOn: q('#newViewBar [data-e5view="form"]')?.classList.contains('on'),
            cards: cards.length,
            imgs: imgs.length,
            imgLoaded: imgs.filter(i => i.complete && i.naturalWidth > 0).length,
            noSelect: !q('select#newPick'),
            overflow: (() => { const sc = q('#s-erpnew .scroll'); return sc ? sc.scrollWidth - sc.clientWidth : -1; })()
          };
        }""")
        print('STEP1 pick metrics=', json.dumps(m, ensure_ascii=False))
        assert m['viewbar'] and m['viewFormOn'] and m['cards'] > 0 and m['noSelect'], '选品卡片或双视图未生效'
        assert m['imgLoaded'] > 0, '商品主图未加载成功'
        page.screenshot(path='/root/_lc_in2_1_pick.png', full_page=True)

        # 2. 搜索过滤
        page.fill('#newPickKw', '黑金')
        page.wait_for_timeout(300)
        print('STEP2 filtered cards=', page.locator('#newPick [data-e5pick]').count())
        page.screenshot(path='/root/_lc_in2_2_search.png', full_page=True)
        page.fill('#newPickKw', '')
        page.wait_for_timeout(300)

        # 3. 选目标商品加入明细
        page.locator('#newPick [data-e5pick="%s"]' % pid).click()
        page.wait_for_timeout(200)
        page.locator('#s-erpnew [data-newact="add"]').click()
        page.wait_for_selector('#s-erpnew [data-nq="0"]', timeout=10000)
        page.fill('#s-erpnew [data-nq="0"]', '1')
        page.fill('#s-erpnew [data-np="0"]', '0')
        page.screenshot(path='/root/_lc_in2_3_rows.png', full_page=True)
        if os.environ.get('VISUAL_ONLY') == '1':
            print('VISUAL_ONLY=1, 跳过写库提交')
            print('PAGE ERRORS', errs)
            browser.close()
            return

        # 4. 提交 → 自动落「入库单」列表
        page.locator('#s-erpnew [data-newact="submit"]').click()
        page.wait_for_selector('#s-erpnew.e5-list-mode', timeout=30000)
        page.wait_for_selector('#s-erpnew .e5-ord', timeout=20000)
        page.wait_for_timeout(600)
        res = page.locator('#s-erpnew .block[style*="jade-soft"]').inner_text() if page.locator('#s-erpnew .block[style*="jade-soft"]').count() else ''
        print('STEP4 submit=', res.replace('\n', ' | ')[:200])
        m2 = re.search(r'RK\d+', res)
        order_no = m2.group(0) if m2 else ''
        # 若成功提示已不在列表视图，则从列表顶部卡片取单号
        if not order_no:
            txt = page.locator('#s-erpnew .e5-ord').first.inner_text()
            m2 = re.search(r'RK\d+', txt)
            order_no = m2.group(0) if m2 else ''
        print('ORDER_NO', order_no)
        assert order_no, '未按预期落到入库单列表'
        page.screenshot(path='/root/_lc_in2_4_list.png', full_page=True)

        # 5. 新建入库页只读：点「去进销存确认入库 ›」→ 进销存点「确认入库」
        assert page.locator('#s-erpnew [data-e5conf]').count() == 0, '新建入库页不得出现确认入库按钮'
        page.locator('#s-erpnew .e5-ord-foot [data-go="erp"]').click()
        page.wait_for_selector('#s-erp.on', timeout=10000)
        page.wait_for_timeout(1200)
        erp_card = page.locator('#s-erp .block').filter(has_text=order_no)
        assert erp_card.count() >= 1, '进销存未找到新单 ' + order_no
        erp_card.first.locator('[data-inbconf]').click()
        page.wait_for_selector('#_acYes', timeout=10000)
        page.locator('#_acYes').click()
        page.wait_for_timeout(1500)
        erp_card2 = page.locator('#s-erp .block').filter(has_text=order_no)
        txt2 = erp_card2.first.inner_text() if erp_card2.count() else ''
        print('STEP5 after confirm=', txt2.replace('\n', ' | ')[:220])
        assert '已入库' in txt2, '确认入库后未变已入库'
        page.screenshot(path='/root/_lc_in2_5_done.png', full_page=True)
        print('PAGE ERRORS', errs)
        browser.close()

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
