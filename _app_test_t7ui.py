#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""T7-UI：整单确认层的「选券 / 用余额」交互与实时金额（2026-10-22）

只测前端（后端已由 _app_test_t7.py 覆盖 38 条断言）：
  1. 预览层渲染不报 JS 错（改坏了会变成死按钮，规矩 141/142）
  2. 券单选 → 券抵扣行出现、待扫码金额下降
  3. 勾选余额 → 自动填可用额、待扫码再降
  4. 算不准面额的折扣券必须 disabled（不能选）
用法：DISPLAY=:55 python3 /root/_app_test_t7ui.py
"""
import json
import urllib.request

from playwright.sync_api import sync_playwright

BASE = 'https://lenscabin.com/storeapp/'
API = 'https://lenscabin.com'
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'

R = []


def check(tc, name, cond, detail=''):
    ok = bool(cond)
    R.append({'tc': tc, 'name': name, 'ok': ok, 'detail': str(detail)[:300]})
    print('  %s %-54s %s' % ('PASS' if ok else 'FAIL', name, '' if ok else detail))
    return ok


def login():
    import ssl
    ctx = ssl.create_default_context()
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    data = json.dumps({'username': 'li', 'password': '123123'}).encode()
    req = urllib.request.Request(API + '/merchant/api/app/login', data=data,
                                 headers={'Content-Type': 'application/json'})
    with urllib.request.urlopen(req, context=ctx, timeout=30) as f:
        return json.loads(f.read().decode()).get('token')


MOCK = {
    'missing': [],
    'items': [{'name': '黑金系列复古圆框眼镜', 'qty': 1, 'price': 288, 'discountable': True}],
    'coupons': [
        {'id': 1, 'recordId': 901, 'title': 'T7券-满减50', 'couponType': 'FULL_REDUCTION',
         'discountAmount': 50, 'thresholdAmount': 0, 'deduct': 50},
        {'id': 2, 'recordId': 902, 'title': 'T7折扣券8折', 'couponType': 'DISCOUNT',
         'discountRate': 0.8, 'deduct': None},
    ],
    'balance': {'hasWallet': True, 'cash': 0, 'bonus': 170.5, 'frozen': 0, 'available': 170.5},
    'goodsTotal': 288, 'declaredAmount': 500, 'pickupMethod': 'STORE_PICKUP',
    'customerName': 'T7测试顾客', 'customerPhone': '19587200443'
}


def main():
    token = login()
    check('U0', '登录拿到 token', bool(token), 'len=%d' % len(token or ''))

    with sync_playwright() as p:
        br = p.chromium.launch(executable_path=CHROME, headless=True,
                               args=['--no-sandbox', '--no-zygote', '--disable-dev-shm-usage'])
        pg = br.new_page(viewport={'width': 390, 'height': 844})
        errs = []
        pg.on('console', lambda m: errs.append(m.text) if m.type == 'error' else None)
        pg.on('pageerror', lambda e: errs.append('pageerror: ' + str(e)))

        pg.goto(BASE + 'login.html', wait_until='domcontentloaded', timeout=60000)
        pg.evaluate("tk => localStorage.setItem('lc_app_token', tk)", token)
        pg.goto(BASE + 'chat.html?v=t7ui', wait_until='domcontentloaded', timeout=60000)
        pg.wait_for_timeout(1200)

        # 函数是否真的挂到 window 上（改坏 = TypeError 死按钮）
        check('U1', 'recalcPreview / showPreviewSheet 均为函数',
              pg.evaluate("typeof window.recalcPreview==='function' && "
                          "typeof window.showPreviewSheet==='function'"))

        pg.evaluate("m => window.showPreviewSheet(m)", MOCK)
        pg.wait_for_timeout(400)

        pay0 = pg.inner_text('#pvPay')
        check('U2', '初始待扫码=实收 500.00', '500.00' in pay0 and '待扫码支付' in pay0, pay0)

        # 券单选
        has_radio = pg.evaluate("!!document.querySelector('input[name=\"cpnSel\"][value=\"901\"]')")
        check('U3', '券以单选按钮呈现（有 recordId=901）', has_radio)
        pg.click('input[name="cpnSel"][value="901"]')
        pg.wait_for_timeout(250)
        pay1 = pg.inner_text('#pvPay')
        check('U4', '选券后出现「券抵扣 -¥50.00」', '券抵扣' in pay1 and '50.00' in pay1, pay1)
        check('U5', '待扫码降为 450.00', '450.00' in pay1, pay1)

        # 折扣券必须禁用
        dis = pg.evaluate("(()=>{const el=document.querySelector('input[name=\"cpnSel\"][value=\"902\"]');"
                          "return el ? el.disabled : null})()")
        check('U6', '折扣券不可选（disabled=true）', dis is True, dis)

        # 余额勾选
        pg.check('#useBal')
        pg.wait_for_timeout(250)
        bal_val = pg.input_value('#balAmt')
        check('U7', '勾选余额自动填可用额 170.50', bal_val in ('170.5', '170.50'), bal_val)
        pay2 = pg.inner_text('#pvPay')
        check('U8', '待扫码 = 500 - 50 - 170.50 = 279.50', '279.50' in pay2, pay2)

        # 手改余额超额 → 夹回「可用余额」上限（不是 450，可用只有 170.50）
        pg.fill('#balAmt', '9999')
        pg.dispatch_event('#balAmt', 'input')
        pg.wait_for_timeout(250)
        bal_clamped = pg.input_value('#balAmt')
        pay3 = pg.inner_text('#pvPay')
        check('U9', '余额填 9999 被夹回可用额 170.50，待扫码仍 279.50',
              bal_clamped in ('170.5', '170.50') and '279.50' in pay3,
              'val=%s pay=%s' % (bal_clamped, pay3))

        # 手改余额变小 → 金额同步
        pg.fill('#balAmt', '100')
        pg.dispatch_event('#balAmt', 'input')
        pg.wait_for_timeout(250)
        pay4 = pg.inner_text('#pvPay')
        check('U9b', '余额改 100 → 待扫码 500-50-100=350.00', '350.00' in pay4, pay4)

        pg.screenshot(path='/root/_t7ui.png', full_page=False)
        check('U10', '全程无 console error / pageerror', len(errs) == 0, str(errs[:4]))
        br.close()

    bad = [r for r in R if not r['ok']]
    print('\n===== UI 汇总：%d/%d 通过 =====' % (len(R) - len(bad), len(R)))
    for r in bad:
        print('  FAIL %s %s | %s' % (r['tc'], r['name'], r['detail']))


if __name__ == '__main__':
    main()
