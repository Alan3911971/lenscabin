"""App 入库只读复核（2027-01-01，LC-APP-INBOUND-V3-0101）：不写业务数据。

核对用户纠正后的边界：
  1. 新建入库页 #s-erpnew 的「入库单」视图只读，无确认入库按钮、无「确认上架」字样；
  2. 列表底部有「去进销存确认入库 ›」入口；
  3. 确认入库动作只在进销存 #s-erp，且按钮文案为「确认入库」。

用法：DISPLAY=:55 python3 /root/_lc_app_inbound_readonly_check.py
"""
import json
import ssl
import urllib.request
from playwright.sync_api import sync_playwright

BASE = 'https://lenscabin.com/storeapp/'
API = 'https://lenscabin.com/merchant/api/app/'
STAMP = '20270101inboundv4'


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

        # 商品页四键「入库」
        page.locator('#s-goods .g5-op', has_text='入库').click()
        page.wait_for_selector('#s-erpnew.on', timeout=10000)
        # 切「入库单」只读视图
        page.locator('#s-erpnew [data-e5view="list"]').click()
        page.wait_for_selector('#s-erpnew.e5-list-mode', timeout=10000)
        page.wait_for_selector('#s-erpnew .e5-ord', timeout=20000)
        page.wait_for_timeout(600)
        conf_cnt = page.locator('#s-erpnew [data-e5conf]').count()
        foot_cnt = page.locator('#s-erpnew .e5-ord-foot [data-go="erp"]').count()
        list_txt = page.locator('#s-erpnew').inner_text()
        print('READONLY LIST', json.dumps({
            'confBtn': conf_cnt, 'goErpBtn': foot_cnt,
            'hasShangjia': '确认上架' in list_txt, 'orders': page.locator('#s-erpnew .e5-ord').count(),
            'overflow': page.evaluate('document.documentElement.scrollWidth - document.documentElement.clientWidth')
        }, ensure_ascii=False))
        assert conf_cnt == 0, '新建入库页仍出现确认入库按钮'
        assert foot_cnt == 1, '缺少去进销存确认入库入口'
        assert '确认上架' not in list_txt, '新建入库页仍残留「确认上架」'
        page.screenshot(path='/root/_lc_in3_readonly_list.png', full_page=True)

        # 跳进销存确认入库
        page.locator('#s-erpnew .e5-ord-foot [data-go="erp"]').click()
        page.wait_for_selector('#s-erp.on', timeout=10000)
        page.wait_for_selector('#s-erp [data-inbconf]', timeout=20000)
        page.wait_for_timeout(500)
        erp_txt = page.locator('#s-erp').inner_text()
        btn_txt = page.locator('#s-erp [data-inbconf]').first.inner_text()
        print('ERP CONFIRM', json.dumps({
            'btn': btn_txt, 'hasShangjia': '确认上架' in erp_txt,
            'confirmBtns': page.locator('#s-erp [data-inbconf]').count()
        }, ensure_ascii=False))
        assert btn_txt.strip() == '确认入库', '进销存确认按钮文案不是「确认入库」'
        assert '确认上架' not in erp_txt, '进销存仍残留「确认上架」'
        page.screenshot(path='/root/_lc_in3_readonly_erp.png', full_page=True)
        print('PAGE ERRORS', errs)
        assert not errs, '页面有 JS 错误'
        browser.close()
    print('READONLY CHECK PASS')


if __name__ == '__main__':
    main()
