# -*- coding: utf-8 -*-
"""诊断：生产成员页为什么没渲染真实数据（抓 console / pageerror / 网络请求）。"""
import sys
from playwright.sync_api import sync_playwright

sys.stdout.reconfigure(encoding='utf-8')

CHROME = r"C:\Users\Administrator\.agent-browser\browsers\chrome-154.0.8037.92\chrome.exe"
URL = "https://lenscabin.com/merchant/ai/member"
USER, PWD = "sjdz", "admin321"

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME, headless=True, args=["--no-sandbox"])
    ctx = b.new_context(viewport={'width': 1600, 'height': 1100})
    pg = ctx.new_page()
    logs, errs, reqs = [], [], []
    pg.on('console', lambda m: logs.append(m.type + ': ' + m.text[:300]))
    pg.on('pageerror', lambda e: errs.append(str(e)[:300]))
    pg.on('response', lambda r: reqs.append('%s %s' % (r.status, r.url))
          if '/api/' in r.url else None)

    pg.goto("https://lenscabin.com/merchant/login", wait_until='domcontentloaded')
    pg.fill('input[name="username"]', USER)
    pg.fill('input[type="password"]', PWD)
    pg.click('button[type="submit"]')
    pg.wait_for_load_state('networkidle', timeout=60000)

    pg.goto(URL, wait_until='networkidle', timeout=60000)
    pg.wait_for_timeout(4000)

    print('--- 页面 JS 报错 (pageerror):')
    for e in errs:
        print('   ', e)
    print('--- console:')
    for l in logs[:25]:
        print('   ', l)
    print('--- /api/ 请求:')
    for r in reqs:
        print('   ', r)

    print('--- 注入函数是否存在:')
    for fn in ['renderMembers', 'loadMembers', 'restoreDemo', 'MB_API', 'API']:
        try:
            v = pg.evaluate('typeof window["%s"]' % fn)
        except Exception as ex:
            v = 'ERR ' + str(ex)[:60]
        print('    window.%s = %s' % (fn, v))
    try:
        api = pg.evaluate("(function(){try{return API}catch(e){return 'no API: '+e}})()")
        print('    页面内 API 常量 =', api)
    except Exception as ex:
        print('    取 API 失败', str(ex)[:80])

    # 手动在页面里调一次接口看看返回
    try:
        r = pg.evaluate("fetch('/merchant/api/ai/member').then(function(r){return r.status+' '+r.text().then(function(t){return t.slice(0,300)})})")
        print('    页面内 fetch 结果 =', r)
    except Exception as ex:
        print('    页面内 fetch 失败 =', str(ex)[:200])

    b.close()
    print('DIAG_DONE')
