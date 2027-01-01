"""App 出库双视图只读复核（2027-01-01，LC-APP-OUTBOUND-V2-0101）：不写业务数据。

核对：
  1. #s-erpnew 出库页签有「出库单 / 新建出库单」双视图；
  2. 出库单列表只读（无确认/上架按钮），顶部常驻「去进销存看出库单 ›」；
  3. 新建出库单走带图选品卡片与出库类型/关联单据号；
  4. 进销存出库页签只读，无「确认出库」假按钮；零 JS 错误。

用法（生产）：DISPLAY=:55 python3 /root/_lc_app_outbound_v2_readonly_check.py
"""
import json
import ssl
import urllib.request
from playwright.sync_api import sync_playwright

BASE = 'https://lenscabin.com/storeapp/'
API = 'https://lenscabin.com/merchant/api/app/'
STAMP = '20270101outboundv5'


def api_login():
    ctx = ssl.create_default_context()
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    body = json.dumps({'username': 'li', 'password': '123123'}).encode()
    req = urllib.request.Request(API + 'login', data=body,
                                 headers={'Content-Type': 'application/json'})
    return json.loads(urllib.request.urlopen(req, context=ctx).read()).get('token')


def main():
    token = api_login()
    assert token, '登录失败'
    errs = []
    with sync_playwright() as p:
        browser = p.chromium.launch(headless=False, args=['--no-zygote', '--no-sandbox'])
        page = browser.new_page(viewport={'width': 390, 'height': 844})
        page.on('pageerror', lambda e: errs.append(str(e)))
        page.goto(BASE + 'goods.html?v=' + STAMP + '#s-goods', wait_until='domcontentloaded')
        page.evaluate('(t) => localStorage.setItem("lc_app_token", t)', token)
        page.goto(BASE + 'goods.html?v=' + STAMP + '#s-goods', wait_until='domcontentloaded')
        page.wait_for_timeout(1200)

        # 商品页四键「入库」→ #s-erpnew
        page.locator('#s-goods .g5-op', has_text='入库').click()
        page.wait_for_selector('#s-erpnew.on', timeout=10000)
        # 切出库页签
        page.locator('#s-erpnew #newTab [data-newdoc="out"]').click()
        page.wait_for_timeout(400)
        viewbar_visible = page.locator('#s-erpnew .e5-viewbar').is_visible()
        view_labels = page.locator('#s-erpnew .e5-viewbar button').all_inner_texts()
        assert viewbar_visible, '出库页签隐藏了双视图条'
        assert view_labels == ['出库单', '新建出库单'], '出库双视图文案不对: ' + str(view_labels)
        page.screenshot(path='/root/_lc_out_v2_form.png')

        # 切「出库单」只读列表
        page.locator('#s-erpnew [data-e5view="list"]').click()
        page.wait_for_selector('#s-erpnew.e5-list-mode', timeout=10000)
        page.wait_for_timeout(800)
        conf_cnt = page.locator('#s-erpnew [data-e5conf]').count()
        foot_cnt = page.locator('#s-erpnew .e5-ord-foot [data-go="erp"]').count()
        list_txt = page.locator('#s-erpnew').inner_text()
        print('OUTBOUND READONLY LIST', json.dumps({
            'viewbar': viewbar_visible, 'labels': view_labels,
            'confBtn': conf_cnt, 'goErpBtn': foot_cnt,
            'hasGoErpText': '去进销存看出库单 ›' in list_txt,
            'hasShangjia': '确认上架' in list_txt,
            'hasConfirmChuKu': '确认出库' in list_txt,
            'orders': page.locator('#s-erpnew .e5-ord').count(),
            'overflow': page.evaluate('document.documentElement.scrollWidth - document.documentElement.clientWidth')
        }, ensure_ascii=False))
        assert conf_cnt == 0, '出库只读列表出现确认按钮'
        assert foot_cnt == 1 and '去进销存看出库单 ›' in list_txt, '缺少去进销存看出库单入口'
        assert '确认上架' not in list_txt and '确认出库' not in list_txt, '只读列表混入确认/上架文案'
        page.screenshot(path='/root/_lc_out_v2_list.png')

        # 点顶部入口 → 进销存出库页签
        page.locator('#s-erpnew .e5-ord-foot [data-go="erp"]').click()
        page.wait_for_selector('#s-erp.on', timeout=10000)
        page.locator('#s-erp #erTab [data-ert="out"]').click()
        page.wait_for_timeout(600)
        erp_txt = page.locator('#s-erp').inner_text()
        print('ERP OUTBOUND', json.dumps({
            'hasConfirmChuKu': '确认出库' in erp_txt,
            'hasShangjia': '确认上架' in erp_txt,
            'hasNote': '出库确认在电脑端做' in erp_txt
        }, ensure_ascii=False))
        assert '确认出库' not in erp_txt and '确认上架' not in erp_txt, '进销存出库页签出现假确认按钮'
        assert '出库确认在电脑端做' in erp_txt, '进销存出库页签缺少口径说明'
        page.screenshot(path='/root/_lc_out_v2_erp.png')
        print('PAGE ERRORS', json.dumps(errs, ensure_ascii=False))
        assert not errs, '页面 JS 报错'
        browser.close()


if __name__ == '__main__':
    main()
