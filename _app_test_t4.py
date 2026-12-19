#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""T4 真实浏览器端到端：order.html 选镜架开单，断言提交报文 itemType=FRAME

背景（踩坑 2026-10-22-27）：/app/products 曾把 type='' 的镜架归进 lenses，
前端 order.html:618 用分组派生 itemType，导致镜架被写成 LENS。
接口层已修（T1/T2 验证通过），本脚本验证**真实页面链路**同样正确：
  搜索 → 点结果加入 → 抓 POST /app/orders 报文 → 断言 items[0].itemType === 'FRAME'
  再从数据库核对 lc_order_item.item_type
"""
import subprocess, json, sys
from playwright.sync_api import sync_playwright

BASE = 'https://lenscabin.com/storeapp/'
API = 'http://127.0.0.1:8090'
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
DBUSER, DB = 'lenscabin_com', 'lenscabin_com'
PWQ = subprocess.run(['bash', '-c', 'sed -n "1p" /root/mysql_pw_20261022.txt | sed "s/.*: //"'],
                     capture_output=True, text=True).stdout.strip()

results = []
def check(name, ok, detail=''):
    results.append({'name': name, 'ok': bool(ok), 'detail': str(detail)[:400]})
    print('  %s %-50s %s' % ('PASS' if ok else 'FAIL', name, str(detail)[:180]))

def sql(q):
    p = subprocess.run(['mysql', '-u' + DBUSER, '-p' + PWQ, '-h', '127.0.0.1', DB, '-N', '-B', '-e', q],
                       capture_output=True, text=True)
    return p.stdout.strip()

import urllib.request
def login():
    req = urllib.request.Request(API + '/merchant/api/app/login',
        data=json.dumps({'username': 'li', 'password': '123123'}).encode(),
        headers={'Content-Type': 'application/json', 'Accept': 'application/json'})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read().decode()).get('token')

print('=' * 78)
print('T4 真实浏览器端到端：选镜架开单 → 提交报文 itemType')
print('=' * 78)

base = {
    'so_max': int(sql('SELECT IFNULL(MAX(id),0) FROM lc_spectacle_order') or 0),
    'o_max': int(sql('SELECT IFNULL(MAX(id),0) FROM lc_order') or 0),
    'pay_max': int(sql('SELECT IFNULL(MAX(id),0) FROM lc_payment_record') or 0),
    'items': int(sql('SELECT COUNT(*) FROM lc_order_item') or 0),
    'items_max': int(sql('SELECT IFNULL(MAX(id),0) FROM lc_order_item') or 0),
}
print('\n[基线] so_max=%d o_max=%d items=%d items_max=%d' % (
    base['so_max'], base['o_max'], base['items'], base['items_max']))

token = login()
check('T4 登录并拿到 token', bool(token), 'len=%d' % len(token or ''))

captured = []
console_errors = []
page_errors = []

try:
    with sync_playwright() as p:
        b = p.chromium.launch(executable_path=CHROME,
                              args=['--no-sandbox', '--no-zygote', '--disable-dev-shm-usage'],
                              headless=True)
        ctx = b.new_context(viewport={'width': 390, 'height': 844}, ignore_https_errors=True)
        pg = ctx.new_page()
        pg.on('console', lambda m: console_errors.append(m.text) if m.type == 'error' else None)
        pg.on('pageerror', lambda e: page_errors.append(str(e)))
        pg.on('request', lambda r: captured.append({'url': r.url, 'method': r.method,
                                                    'body': r.post_data}) if '/app/orders' in r.url and r.method == 'POST' else None)

        # 注入登录态（与 login.html 写的是同一个 key）
        pg.goto(BASE + 'login.html', wait_until='domcontentloaded', timeout=40000)
        pg.evaluate("tk => localStorage.setItem('lc_app_token', tk)", token)
        pg.goto(BASE + 'order.html', wait_until='domcontentloaded', timeout=40000)
        pg.wait_for_timeout(2500)
        check('T4 order.html 打开且已登录（未跳登录页）',
              'order.html' in pg.url, 'url=%s' % pg.url)

        # ---- 搜索 LC-001 ----
        pg.fill('#q1', 'LC-001')
        pg.click('.srch button.btn-s')
        pg.wait_for_timeout(2500)
        res_html = pg.evaluate("() => (document.getElementById('res1')||{}).innerHTML || ''")
        rows = pg.evaluate("""() => Array.from(document.querySelectorAll('#res1 .ri2')).map(el => ({
            id: el.getAttribute('data-id'), fr: el.getAttribute('data-fr'), nm: el.getAttribute('data-nm')}))""")
        print('  搜索结果行:', rows)
        check('T4 搜索返回商品行', len(rows) >= 1, 'rows=%d' % len(rows))

        target = next((r for r in rows if r.get('id') == '1'), None)
        check('T4 ★ 黑金(id=1) 出现在搜索结果', target is not None, 'rows=%s' % rows)
        check('T4 ★ 黑金行 data-fr=1（判为镜架，修复前为 0）',
              bool(target) and target.get('fr') == '1',
              'data-fr=%s' % (target.get('fr') if target else 'N/A'))

        # ---- 点击加入 ----
        pg.click('#res1 .ri2[data-id="1"]')
        pg.wait_for_timeout(1200)
        picked = pg.evaluate("() => Array.from(document.querySelectorAll('#items1 tr')).length")
        check('T4 点击后已加入已选商品表', picked >= 1, 'rows=%d' % picked)

        # ---- 填顾客 ----
        pg.fill('input.aif[placeholder="顾客姓名"]', '端到端验证-临时')
        pg.fill('#fPhone', '13900000002')
        pg.wait_for_timeout(600)

        # ---- 提交 ----
        btn_disabled = pg.evaluate("() => { var g=document.getElementById('go1'); return g ? g.className : 'NO_BTN'; }")
        print('  #go1 class =', btn_disabled)
        try:
            pg.click('#go1', timeout=5000)
        except Exception as e:
            print('  click 失败，改调 submit1():', str(e)[:120])
            pg.evaluate("() => { if (window.submit1) window.submit1(); }")
        pg.wait_for_timeout(4500)

        print('  抓到提交报文数:', len(captured))
        if captured:
            body = json.loads(captured[0]['body'] or '{}')
            print('  payload.items =', json.dumps(body.get('items'), ensure_ascii=False))
            items = body.get('items') or []
            check('T4 ★ 提交报文 items[0].itemType === FRAME',
                  bool(items) and items[0].get('itemType') == 'FRAME',
                  'itemType=%s' % (items[0].get('itemType') if items else 'N/A'))
            check('T4 提交报文商品为黑金(id=1)',
                  bool(items) and str(items[0].get('id')) == '1',
                  'id=%s' % (items[0].get('id') if items else 'N/A'))
        else:
            check('T4 ★ 提交报文 items[0].itemType === FRAME', False, '未抓到 POST /app/orders')

        check('T4 页面无 JS 报错', not page_errors, 'pageerror=%s' % page_errors[:2])
        check('T4 console 无 error', not console_errors, 'console=%s' % console_errors[:2])
        pg.screenshot(path='/root/_app_shots/t4_order_frame.png', full_page=False)
        b.close()
except Exception as e:
    check('T4 浏览器流程未抛异常', False, repr(e)[:300])

# ---- 数据库核对 ----
print('\n[DB] 核对本次明细')
items_db = sql('SELECT id,order_id,item_type,frame_name,lens_name,quantity,price '
               'FROM lc_order_item WHERE id > %d ORDER BY id' % base['items_max'])
print('  新增明细:', repr(items_db))
if items_db:
    cols = items_db.splitlines()[0].split('\t')
    check('DB ★ lc_order_item.item_type = FRAME', len(cols) >= 3 and cols[2] == 'FRAME', 'cols=%s' % cols)
    check('DB ★ frame_name 有值 / lens_name 为空',
          len(cols) >= 5 and cols[3] not in ('', 'NULL') and cols[4] in ('NULL', ''), 'cols=%s' % cols)
else:
    check('DB ★ lc_order_item.item_type = FRAME', False, '无新增明细')

# ---- 清理 ----
print('\n[清理] 精确删除本次新增')
sql('DELETE FROM lc_order_item WHERE id > %d' % base['items_max'])
sql('DELETE FROM lc_order WHERE id > %d' % base['o_max'])
sql('DELETE FROM lc_spectacle_order WHERE id > %d' % base['so_max'])
sql('DELETE FROM lc_payment_record WHERE id > %d' % base['pay_max'])
now = {
    'so_max': int(sql('SELECT IFNULL(MAX(id),0) FROM lc_spectacle_order') or 0),
    'o_max': int(sql('SELECT IFNULL(MAX(id),0) FROM lc_order') or 0),
    'items': int(sql('SELECT COUNT(*) FROM lc_order_item') or 0),
    'items_max': int(sql('SELECT IFNULL(MAX(id),0) FROM lc_order_item') or 0),
}
print('  清理后 %r' % now)
check('清理 明细数复原', now['items'] == base['items'], 'items=%d(基线%d)' % (now['items'], base['items']))
check('清理 明细MAX(id)复原', now['items_max'] == base['items_max'], 'items_max=%d' % now['items_max'])
check('清理 配镜单/前台单复原',
      now['so_max'] == base['so_max'] and now['o_max'] == base['o_max'],
      'so=%d o=%d' % (now['so_max'], now['o_max']))

print('\n' + '=' * 78)
passed = sum(1 for r in results if r['ok'])
print('T4 结果: %d/%d 通过' % (passed, len(results)))
for r in results:
    if not r['ok']:
        print('  FAIL: %s | %s' % (r['name'], r['detail']))
with open('/root/_app_test_t4.json', 'w', encoding='utf-8') as f:
    json.dump({'results': results, 'passed': passed, 'total': len(results)}, f, ensure_ascii=False, indent=1)
sys.exit(0 if passed == len(results) else 1)
