#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""T5 反向验证：refreshGo() 三态是否正确

防止「修成永远放开」：
  A 空购物车 + 空表单   → dis 存在（禁用）
  B 有商品 + 空表单     → dis 存在
  C 有商品 + 姓名 + 11位手机 → dis 移除（可提交）
  D 有商品 + 姓名 + 手机不足11位 → dis 存在
  E 删光商品（表单仍全） → dis 回来
不开单、不写库，纯前端状态验证。
"""
import subprocess, json, sys
import urllib.request
from playwright.sync_api import sync_playwright

BASE = 'https://lenscabin.com/storeapp/'
API = 'http://127.0.0.1:8090'
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'

results = []
def check(name, ok, detail=''):
    results.append({'name': name, 'ok': bool(ok), 'detail': str(detail)[:300]})
    print('  %s %-46s %s' % ('PASS' if ok else 'FAIL', name, str(detail)[:150]))

req = urllib.request.Request(API + '/merchant/api/app/login',
    data=json.dumps({'username': 'li', 'password': '123123'}).encode(),
    headers={'Content-Type': 'application/json', 'Accept': 'application/json'})
with urllib.request.urlopen(req, timeout=30) as r:
    token = json.loads(r.read().decode()).get('token')

print('=' * 70)
print('T5 反向验证：提交按钮可用态三态')
print('=' * 70)

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME,
                          args=['--no-sandbox', '--no-zygote', '--disable-dev-shm-usage'],
                          headless=True)
    ctx = b.new_context(viewport={'width': 390, 'height': 844}, ignore_https_errors=True)
    pg = ctx.new_page()
    pg.goto(BASE + 'login.html', wait_until='domcontentloaded', timeout=40000)
    pg.evaluate("tk => localStorage.setItem('lc_app_token', tk)", token)
    pg.goto(BASE + 'order.html', wait_until='domcontentloaded', timeout=40000)
    pg.wait_for_timeout(2000)

    dis = lambda: pg.evaluate("() => {var g=document.getElementById('go1');return g?g.classList.contains('dis'):null;}")

    # A 空态
    a = dis()
    check('A 空购物车+空表单 → 禁用', a is True, 'dis=%s' % a)

    # B 只加商品
    pg.fill('#q1', 'LC-001')
    pg.click('.srch button.btn-s')
    pg.wait_for_timeout(2200)
    pg.click('#res1 .ri2[data-id="1"]')
    pg.wait_for_timeout(1000)
    b_ = dis()
    check('B 有商品+空表单 → 仍禁用', b_ is True, 'dis=%s' % b_)

    # C 补齐姓名+合规手机
    pg.fill('input.aif[placeholder="顾客姓名"]', '三态验证-临时')
    pg.fill('#fPhone', '13900000003')
    pg.wait_for_timeout(700)
    c = dis()
    check('C 有商品+姓名+11位手机 → 解除禁用', c is False, 'dis=%s' % c)

    # D 手机号不足 11 位
    pg.fill('#fPhone', '139000')
    pg.wait_for_timeout(700)
    d = dis()
    check('D 手机号不足11位 → 重新禁用', d is True, 'dis=%s' % d)

    # 复原手机号
    pg.fill('#fPhone', '13900000003')
    pg.wait_for_timeout(600)

    # E 删光商品
    pg.click('#items1 tr td.del')
    pg.wait_for_timeout(900)
    e = dis()
    check('E 删光商品 → 重新禁用', e is True, 'dis=%s' % e)

    b.close()

print('\nT5 结果: %d/%d 通过' % (sum(1 for r in results if r['ok']), len(results)))
with open('/root/_app_test_t5.json', 'w', encoding='utf-8') as f:
    json.dump({'results': results}, f, ensure_ascii=False, indent=1)
sys.exit(0 if all(r['ok'] for r in results) else 1)
