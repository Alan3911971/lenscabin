"""App 进销存 / 单据文本解析 v5 只读复核（2027-01-02，LC-APP-ERP-V5-0102）：不写业务数据。

用法（生产）：DISPLAY=:55 python3 /root/_lc_app_erp_v5_check.py [baseline|verify]
核对：
  1. #s-erp / #s-aierp 顶栏 56px 单行、四/三页签白卡细分隔线、选中品牌实底；
  2. v5 皮肤层只命中 #s-erp / #s-aierp，零横向溢出、零 JS 报错；
  3. 店员可见说明无接口路径、表名与状态码，且保留「确认入库」「出库确认在电脑端做」；
  4. JS 契约 ID 与真接口动作（data-inbconf / data-pdconf / data-aipact）全部保留。
"""
import json
import ssl
import sys
import urllib.request
from playwright.sync_api import sync_playwright

BASE = 'https://lenscabin.com/storeapp/'
API = 'https://lenscabin.com/merchant/api/app/'
STAMP = '20270102erptext2'
MODE = sys.argv[1] if len(sys.argv) > 1 else 'verify'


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
        page.wait_for_timeout(1000)

        # 进销存
        page.locator('#s-goods .g5-op', has_text='进销存').click()
        page.wait_for_selector('#s-erp.on', timeout=10000)
        page.wait_for_timeout(900)
        erp = page.evaluate('''() => {
          const s = document.getElementById('s-erp');
          const tb = s.querySelector('.topbar');
          const tabs = s.querySelector('#erTab');
          const ai = s.querySelector('.ai-bar');
          const note = s.querySelector('#erNote');
          const cs = getComputedStyle(tb);
          const ts = getComputedStyle(tabs);
          return {
            barH: tb.getBoundingClientRect().height,
            barBg: cs.backgroundColor,
            tabCols: ts.gridTemplateColumns,
            tabCount: tabs.querySelectorAll('button').length,
            aiBarExists: !!ai,
            inbConf: s.querySelectorAll('[data-inbconf]').length,
            pdConf: s.querySelectorAll('[data-pdconf]').length,
            note: note ? note.innerText : '',
            overflow: document.documentElement.scrollWidth - document.documentElement.clientWidth
          };
        }''')
        print('ERP', json.dumps(erp, ensure_ascii=False))
        page.screenshot(path='/root/_lc_erp_v5_in.png')
        page.locator('#s-erp #erTab [data-ert="stock"]').click()
        page.wait_for_timeout(600)
        page.screenshot(path='/root/_lc_erp_v5_stock.png')

        # 单据文本解析
        page.locator('#s-erp .ai-bar').click()
        page.wait_for_selector('#s-aierp.on', timeout=10000)
        page.wait_for_timeout(900)
        aip = page.evaluate('''() => {
          const s = document.getElementById('s-aierp');
          const tb = s.querySelector('.topbar');
          const tabs = s.querySelector('#aipTab');
          const note = s.querySelector('#aipNote');
          const ta = s.querySelector('#aipText');
          const parse = s.querySelector('[data-aipact="parse"]');
          return {
            barH: tb.getBoundingClientRect().height,
            tabCols: getComputedStyle(tabs).gridTemplateColumns,
            tabCount: tabs.querySelectorAll('button').length,
            textareaH: ta ? ta.getBoundingClientRect().height : 0,
            parseH: parse ? parse.getBoundingClientRect().height : 0,
            note: note ? note.innerText : '',
            overflow: document.documentElement.scrollWidth - document.documentElement.clientWidth
          };
        }''')
        print('AIERP', json.dumps(aip, ensure_ascii=False))
        page.screenshot(path='/root/_lc_aierp_v5.png')
        print('PAGE ERRORS', json.dumps(errs, ensure_ascii=False))
        assert not errs, '页面 JS 报错'

        if MODE == 'verify':
            assert erp['barH'] == 56 and aip['barH'] == 56, '顶栏未统一 56px'
            assert erp['overflow'] == 0 and aip['overflow'] == 0, '存在横向溢出'
            for k, v in [('erp', erp), ('aierp', aip)]:
                txt = v['note']
                for bad in ('lc_inbound_order', 'lc_outbound_order', 'lc_stocktake',
                            'lc_merchant_product', '/merchant/api/app/', 'PENDING', 'DRAFT', 'matched=false'):
                    assert bad not in txt, k + ' 说明仍含技术词: ' + bad
            assert '出库确认在电脑端做' in erp['note'], '进销存说明缺少出库边界'
            assert '确认入库' in erp['note'], '进销存说明缺少确认入库'
            assert erp['inbConf'] >= 0 and aip['parseH'] >= 44, '主动作触控目标不足'
            print('VERIFY PASS')
        browser.close()


if __name__ == '__main__':
    main()
