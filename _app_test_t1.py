#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""店员端 App 完整测试 T1：页面渲染层 + 登录链路 + 登录态逐页回归

判定口径（确定性，无估算）：
- doc_status 必须 200
- console_errors / page_errors 必须为 0
- 静态资源失败请求必须为 0
- 必存选择器必须全部存在
- 登录必须成功（localStorage 有 token + 跳转非 login）

用法: python3 _app_test_t1.py
"""
import json
import sys
import time

from playwright.sync_api import sync_playwright

BASE = 'https://lenscabin.com/storeapp/'
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
STATE_FILE = '/root/_app_test_state.json'

# (文件, 必存选择器, 中文名)
PAGES = [
    ('login.html',           ['#u', '#p', '#go'],  '登录页'),
    ('todo.html',            ['.t'],               '待办'),
    ('chat.html',            ['#ta1', '#send1', '#stage1'], 'AI 开单'),
    ('order.html',           ['body'],             '手动开单'),
    ('orders.html',          ['body'],             '订单列表'),
    ('ship.html',            ['body'],             '发货'),
    ('records.html',         ['body'],             '记录'),
    ('refunds.html',         ['body'],             '退款'),
    ('processing.html',      ['body'],             '加工'),
    ('fission.html',         ['body'],             '裂变'),
    ('me.html',              ['body'],             '我的'),
    ('change-password.html', ['body'],             '改密码'),
]

IGNORE_CONSOLE = (
    'favicon',
    'Failed to load resource: the server responded with a status of 401',
    'Failed to load resource: the server responded with a status of 403',
)


def open_page(ctx, name):
    """打开单页并收集渲染/网络证据。返回 dict。"""
    page = ctx.new_page()
    console_errors = []
    page_errors = []
    failed_requests = []
    bad_api = []

    def on_console(msg):
        if msg.type == 'error':
            txt = msg.text
            if any(k in txt for k in IGNORE_CONSOLE):
                return
            console_errors.append(txt[:300])

    def on_pageerror(err):
        page_errors.append(str(err)[:300])

    def on_requestfailed(req):
        url = req.url
        if 'favicon' in url:
            return
        failed_requests.append('%s %s' % (req.method, url[:200]))

    def on_response(resp):
        url = resp.url
        if '/merchant/api/' in url and resp.status >= 500:
            bad_api.append('%d %s' % (resp.status, url[:200]))

    page.on('console', on_console)
    page.on('pageerror', on_pageerror)
    page.on('requestfailed', on_requestfailed)
    page.on('response', on_response)

    t0 = time.time()
    try:
        resp = page.goto(BASE + name, wait_until='domcontentloaded', timeout=30000)
        doc_status = resp.status if resp else 0
    except Exception as e:
        doc_status = 0
        page_errors.append('goto failed: %s' % str(e)[:200])

    # 等 XHR 首屏数据回来；不用 networkidle（部分页有轮询会一直不 idle）
    page.wait_for_timeout(2600)

    missing = []
    for sel in PAGES_BY_NAME[name][0]:
        try:
            if page.locator(sel).count() == 0:
                missing.append(sel)
        except Exception:
            missing.append(sel + '(err)')

    elapsed = round(time.time() - t0, 2)
    title = ''
    try:
        title = page.title()
    except Exception:
        pass

    shot = '/root/_app_shots/%s.png' % name.replace('.html', '')
    try:
        page.screenshot(path=shot, full_page=False)
    except Exception:
        shot = ''

    page.close()
    return {
        'page': name,
        'doc_status': doc_status,
        'console_errors': console_errors,
        'page_errors': page_errors,
        'failed_requests': failed_requests,
        'api_5xx': bad_api,
        'missing_selectors': missing,
        'title': title,
        'elapsed': elapsed,
        'shot': shot,
    }


PAGES_BY_NAME = {p[0]: (p[1], p[2]) for p in PAGES}


def main():
    results = []
    login_result = {}
    with sync_playwright() as p:
        browser = p.chromium.launch(
            executable_path=CHROME,
            args=['--no-sandbox', '--no-zygote', '--disable-dev-shm-usage',
                  '--disable-gpu', '--disable-extensions'],
            headless=True,
        )
        ctx = browser.new_context(
            viewport={'width': 375, 'height': 812},
            device_scale_factor=2,
            user_agent=('Mozilla/5.0 (iPhone; CPU iPhone OS 16_0 like Mac OS X) '
                        'AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.0 '
                        'Mobile/15E148 Safari/604.1'),
            ignore_https_errors=True,
        )

        # ---------- 阶段 1：未登录态 12 页渲染基线 ----------
        for name, sels, zh in PAGES:
            r = open_page(ctx, name)
            r['zh'] = zh
            results.append(r)
            print('[anon] %-22s status=%s console=%d pageerr=%d failed=%d api5xx=%d missing=%s %.2fs'
                  % (name, r['doc_status'], len(r['console_errors']), len(r['page_errors']),
                     len(r['failed_requests']), len(r['api_5xx']), r['missing_selectors'], r['elapsed']))

        # ---------- 阶段 2：登录链路 ----------
        page = ctx.new_page()
        login_console = []
        page.on('console', lambda m: login_console.append(m.text[:200]) if m.type == 'error' else None)
        page.on('pageerror', lambda e: login_result.setdefault('page_errors', []).append(str(e)[:200]))
        page.goto(BASE + 'login.html', wait_until='domcontentloaded', timeout=30000)
        page.wait_for_timeout(800)
        page.fill('#u', 'li')
        page.fill('#p', '123123')
        page.click('#go')
        page.wait_for_timeout(3500)
        try:
            url_after = page.url
        except Exception:
            url_after = ''
        err_text = ''
        try:
            if page.locator('#err').count() and page.locator('#err').is_visible():
                err_text = page.locator('#err').inner_text()
        except Exception:
            pass
        storage = page.evaluate("""() => {
            const o = {};
            for (let i = 0; i < localStorage.length; i++) {
                const k = localStorage.key(i);
                o[k] = (localStorage.getItem(k) || '').slice(0, 40);
            }
            return o;
        }""")
        login_result.update({
            'url_after': url_after,
            'err_visible_text': err_text,
            'localStorage_keys': sorted(storage.keys()),
            'console_errors': login_console,
            'ok': ('login' not in url_after) and ('token' in ' '.join(storage.keys()).lower()),
        })
        print('[login] url_after=%s err=%r keys=%s ok=%s'
              % (url_after, err_text, sorted(storage.keys()), login_result['ok']))

        # 保存 storageState 供 T2 复用
        try:
            ctx.storage_state(path=STATE_FILE)
        except Exception as e:
            print('[login] storage_state save failed:', e)

        page.close()

        # ---------- 阶段 3：已登录态逐页回归（除 login/change-password 本身）----------
        authed = []
        for name, sels, zh in PAGES:
            if name == 'login.html':
                continue
            r = open_page(ctx, name)
            r['zh'] = zh
            r['phase'] = 'authed'
            authed.append(r)
            print('[auth] %-22s status=%s console=%d pageerr=%d failed=%d api5xx=%d missing=%s %.2fs'
                  % (name, r['doc_status'], len(r['console_errors']), len(r['page_errors']),
                     len(r['failed_requests']), len(r['api_5xx']), r['missing_selectors'], r['elapsed']))

        browser.close()

    # ---------- 汇总判定 ----------
    def bad(rows):
        out = []
        for r in rows:
            reasons = []
            if r['doc_status'] != 200:
                reasons.append('doc_status=%s' % r['doc_status'])
            if r['console_errors']:
                reasons.append('console_err=%d' % len(r['console_errors']))
            if r['page_errors']:
                reasons.append('page_err=%d' % len(r['page_errors']))
            if r['failed_requests']:
                reasons.append('failed_req=%d' % len(r['failed_requests']))
            if r['api_5xx']:
                reasons.append('api_5xx=%d' % len(r['api_5xx']))
            if r['missing_selectors']:
                reasons.append('missing=%s' % r['missing_selectors'])
            if reasons:
                out.append((r['page'], reasons, r))
        return out

    anon_bad = bad(results)
    auth_bad = bad(authed)
    total = len(results) + len(authed)
    print('\n===== 汇总 =====')
    print('未登录页 %d 个，异常 %d 个' % (len(results), len(anon_bad)))
    print('已登录页 %d 个，异常 %d 个' % (len(authed), len(auth_bad)))
    print('登录链路: %s' % ('PASS' if login_result.get('ok') else 'FAIL'))
    for name, reasons, r in (anon_bad + auth_bad):
        print('  ✗ %s: %s' % (name, '; '.join(reasons)))
        for k in ('console_errors', 'page_errors', 'failed_requests', 'api_5xx'):
            for item in r[k][:3]:
                print('      %s: %s' % (k, item))

    with open('/root/_app_test_t1.json', 'w', encoding='utf-8') as f:
        json.dump({'anon': results, 'authed': authed, 'login': login_result}, f,
                  ensure_ascii=False, indent=1)

    passed = total - len(anon_bad) - len(auth_bad)
    print('\n结果: %d/%d 页通过, 登录 %s' % (passed, total, 'PASS' if login_result.get('ok') else 'FAIL'))
    return 0 if (not anon_bad and not auth_bad and login_result.get('ok')) else 1


if __name__ == '__main__':
    sys.exit(main())
