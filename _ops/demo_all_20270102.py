"""2027-01-02「全部做完」生产只读演示复核：不写任何业务数据。

用法（生产机）：DISPLAY=:55 python3 /root/_lc_demo_all_20270102.py
产出：/root/_demo_prep_app.png、/root/_demo_inbound_closed.png、/root/_demo_orders_closed.png
"""
import json
import ssl
import subprocess
import urllib.request
from playwright.sync_api import sync_playwright

BASE = 'https://lenscabin.com'
CTX = ssl.create_default_context()
CTX.check_hostname = False
CTX.verify_mode = ssl.CERT_NONE


def app_token():
    body = json.dumps({'username': 'li', 'password': '123123'}).encode()
    req = urllib.request.Request(BASE + '/merchant/api/app/login', data=body,
                                 headers={'Content-Type': 'application/json'})
    return json.loads(urllib.request.urlopen(req, context=CTX, timeout=20).read()).get('token')


def sql(q):
    return subprocess.check_output(
        ['mysql', '--defaults-file=/root/.my.cnf', '-D', 'lenscabin_com', '-N', '-B', '-e', q],
        text=True).strip()


def main():
    print('=== DB STATE ===')
    print(sql("""
      select concat('PENDING_INBOUND=', (select count(*) from lc_inbound_order where status='PENDING'),
                    ' UNFINISHED_STOCKTAKE=', (select count(*) from lc_stocktake where status<>'COMPLETED'),
                    ' PENDING_150_151=', (select count(*) from lc_spectacle_order where id in (150,151) and status='PENDING'),
                    ' PREP_COL=', (select count(*) from information_schema.columns
                                   where table_schema='lenscabin_com' and table_name='lc_spectacle_order'
                                     and column_name='prep_photo_url'));
    """))
    print('APK HTTP:', urllib.request.urlopen(BASE + '/apk/lenscabin-storeapp-1.0.14.apk',
                                               context=CTX, timeout=20).status)
    token = app_token()
    assert token, 'App 登录失败'
    errs = []
    with sync_playwright() as p:
        browser = p.chromium.launch(headless=False, args=['--no-zygote', '--no-sandbox'])
        # 1) App 加工台：备料拍照入口
        page = browser.new_page(viewport={'width': 390, 'height': 844})
        page.on('pageerror', lambda e: errs.append('APP:' + str(e)))
        page.goto(BASE + '/storeapp/processing.html?v=20270102prepphoto', wait_until='domcontentloaded')
        page.evaluate('(t) => localStorage.setItem("lc_app_token", t)', token)
        page.goto(BASE + '/storeapp/processing.html?v=20270102prepphoto', wait_until='domcontentloaded')
        page.wait_for_timeout(1800)
        app = page.evaluate('''() => ({
          prepBtns: Array.from(document.querySelectorAll('button')).filter(b => b.textContent.includes('拍备料照')).length,
          shipBtns: Array.from(document.querySelectorAll('button')).filter(b => b.textContent.includes('派单送厂')).length,
          overflow: document.documentElement.scrollWidth - document.documentElement.clientWidth
        })''')
        print('APP_PROCESSING', json.dumps(app, ensure_ascii=False))
        page.screenshot(path='/root/_demo_prep_app.png', full_page=False)

        # 2) 商家后台：入库管理 / 订单管理（session 登录）
        pc = browser.new_page(viewport={'width': 1366, 'height': 900})
        pc.on('pageerror', lambda e: errs.append('PC:' + str(e)))
        pc.goto(BASE + '/merchant/login', wait_until='domcontentloaded')
        pc.fill('input[name="username"]', 'admin')
        pc.fill('input[name="password"]', 'admin123')
        pc.click('button[type="submit"]')
        pc.wait_for_timeout(1200)
        for path, out in [('/merchant/inventory/inbounds', '/root/_demo_inbound_closed.png'),
                          ('/merchant/orders', '/root/_demo_orders_closed.png')]:
            r = pc.goto(BASE + path, wait_until='domcontentloaded')
            pc.wait_for_timeout(700)
            txt = pc.inner_text('body')
            print('PC', path, 'HTTP=', r.status,
                  'PENDING_COUNT=', txt.count('待确认'),
                  'CANCELLED_COUNT=', txt.count('已取消'))
            pc.screenshot(path=out, full_page=False)
        browser.close()
    print('PAGE_ERRORS', json.dumps(errs, ensure_ascii=False))
    assert app['prepBtns'] > 0, 'App 加工台未渲染拍备料照按钮'
    assert not errs, '页面 JS 报错'


if __name__ == '__main__':
    main()
