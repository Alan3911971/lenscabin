#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""GEO 页面浏览器实测（生产环境内跑，与生产同一套 Chromium/DISPLAY）
目的：抓 console error / pageerror + 截图，验证「按钮出现 ≠ 脚本正常」（规矩51①）
"""
import os, re, subprocess, sys, time

def pick_display():
    try:
        out = subprocess.run(['ps', '-eo', 'args'], capture_output=True, text=True).stdout
    except Exception:
        return ':99'
    m = re.findall(r'Xvfb\s+(:\d+)', out)
    return m[0] if m else ':99'

DISP = pick_display()
os.environ['DISPLAY'] = DISP
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'

PAGES = [
    ('geo', '/merchant/ai/geo'),
    ('diagnose', '/merchant/ai/geo-diagnose'),
    ('questions', '/merchant/ai/geo-questions'),
    ('sources', '/merchant/ai/geo-sources'),
    ('knowledge', '/merchant/ai/geo-knowledge'),
    ('inspect', '/merchant/ai/geo-inspect'),
    ('leads', '/merchant/ai/geo-leads'),
    ('monitor', '/merchant/ai/monitor'),
]

from playwright.sync_api import sync_playwright

# 登录拿 cookie（走 127.0.0.1:8090，与生产同一实例）
import urllib.request, http.cookiejar
cj = http.cookiejar.CookieJar()
op = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))
data = urllib.parse.urlencode({'username': 'admin', 'password': 'admin123'}).encode()
class NoRedir(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *a, **k): return None
op2 = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj), NoRedir)
try:
    op2.open('http://127.0.0.1:8090/merchant/login', data, timeout=20)
except Exception as e:
    pass
JSESSION = None
for c in cj:
    if c.name == 'JSESSIONID':
        JSESSION = c.value
print('DISPLAY=%s JSESSIONID=%s' % (DISP, (JSESSION or 'NONE')[:8]))
if not JSESSION:
    print('!! 拿不到会话，改用表单登录')

results = []
with sync_playwright() as p:
    try:
        b = p.chromium.launch(headless=False, executable_path=CHROME,
                              args=['--no-zygote', '--deny-permission-prompts', '--no-sandbox'])
    except Exception as e:
        print('!! 有头启动失败，退回 headless: %s' % str(e)[:120])
        b = p.chromium.launch(headless=True, executable_path=CHROME, args=['--no-sandbox'])
    ctx = b.new_context(viewport={'width': 1440, 'height': 900})
    if JSESSION:
        ctx.add_cookies([{'name': 'JSESSIONID', 'value': JSESSION, 'domain': '127.0.0.1', 'path': '/'}])
    pg = ctx.new_page()
    errs = []
    pg.on('console', lambda m: errs.append('console.%s: %s' % (m.type, m.text[:160])) if m.type == 'error' else None)
    pg.on('pageerror', lambda e: errs.append('pageerror: %s' % str(e)[:160]))

    if not JSESSION:
        pg.goto('http://127.0.0.1:8090/merchant/login', timeout=60000)
        pg.fill("input[name='username']", 'admin')
        pg.fill("input[name='password']", 'admin123')
        pg.click("button[type='submit']")
        pg.wait_for_timeout(2500)

    for name, url in PAGES:
        errs.clear()
        try:
            pg.goto('http://127.0.0.1:8090' + url, timeout=60000, wait_until='domcontentloaded')
            pg.wait_for_timeout(3500)
        except Exception as e:
            results.append((name, 'GOTO_FAIL', str(e)[:120], '', 0))
            continue
        shot = '/tmp/geo_shot_%s.png' % name
        try:
            pg.screenshot(path=shot)
        except Exception as e:
            shot = 'screenshot失败:%s' % str(e)[:60]
        body = pg.inner_text('body')[:400].replace('\n', ' | ')
        # 判定：是否有「加载失败/暂无数据/错误」等
        flag = 'OK'
        if '加载失败' in body or '请求失败' in body:
            flag = 'PAGE_ERROR_TEXT'
        results.append((name, flag, '; '.join(errs) if errs else 'no-console-error', body[:180], len(body)))
    b.close()

print('\n===== 结果 =====')
for name, flag, err, body, blen in results:
    print('%-10s %-16s console=%s' % (name, flag, err if err else '-'))
print('BROWSER_TEST_DONE')
