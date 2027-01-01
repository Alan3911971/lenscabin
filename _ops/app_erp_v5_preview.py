"""在真实生产 DOM 上临时注入 erp-v5.css 预览（只读，不改 goods.html）。"""
import json
import ssl
import urllib.request
from playwright.sync_api import sync_playwright

BASE = 'https://lenscabin.com/storeapp/'
API = 'https://lenscabin.com/merchant/api/app/'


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
    errs = []
    with sync_playwright() as p:
        browser = p.chromium.launch(headless=False, args=['--no-zygote', '--no-sandbox'])
        page = browser.new_page(viewport={'width': 390, 'height': 844})
        page.on('pageerror', lambda e: errs.append(str(e)))
        page.goto(BASE + 'goods.html?v=20270101outboundv5#s-goods', wait_until='domcontentloaded')
        page.evaluate('(t) => localStorage.setItem("lc_app_token", t)', token)
        page.goto(BASE + 'goods.html?v=20270101outboundv5#s-goods', wait_until='domcontentloaded')
        page.wait_for_timeout(900)
        page.add_style_tag(url=BASE + 'erp-v5.css?v=preview')
        page.locator('#s-goods .g5-op', has_text='进销存').click()
        page.wait_for_selector('#s-erp.on', timeout=10000)
        page.wait_for_timeout(900)
        print('ERP', json.dumps(page.evaluate('''() => {
          const s=document.getElementById('s-erp');
          return {barH:s.querySelector('.topbar').getBoundingClientRect().height,
                  tabCols:getComputedStyle(s.querySelector('#erTab')).gridTemplateColumns,
                  overflow:document.documentElement.scrollWidth-document.documentElement.clientWidth};
        }'''), ensure_ascii=False))
        page.screenshot(path='/root/_lc_erp_v5_preview_in.png')
        page.locator('#s-erp #erTab [data-ert="stock"]').click()
        page.wait_for_timeout(500)
        page.screenshot(path='/root/_lc_erp_v5_preview_stock.png')
        page.locator('#s-erp .ai-bar').click()
        page.wait_for_selector('#s-aierp.on', timeout=10000)
        page.wait_for_timeout(900)
        print('AIERP', json.dumps(page.evaluate('''() => {
          const s=document.getElementById('s-aierp');
          return {barH:s.querySelector('.topbar').getBoundingClientRect().height,
                  tabCols:getComputedStyle(s.querySelector('#aipTab')).gridTemplateColumns,
                  parseH:s.querySelector('[data-aipact="parse"]').getBoundingClientRect().height,
                  overflow:document.documentElement.scrollWidth-document.documentElement.clientWidth};
        }'''), ensure_ascii=False))
        page.screenshot(path='/root/_lc_aierp_v5_preview.png')
        print('ERRORS', json.dumps(errs, ensure_ascii=False))
        browser.close()


if __name__ == '__main__':
    main()
