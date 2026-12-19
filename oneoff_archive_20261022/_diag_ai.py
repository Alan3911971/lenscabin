# -*- coding: utf-8 -*-
"""诊断：AI 配置页注入脚本为何未生效（抓 console / pageerror / DOM 标记）。"""
import sys

from playwright.sync_api import sync_playwright

sys.stdout.reconfigure(encoding='utf-8')
BASE = 'http://127.0.0.1:8090'

with sync_playwright() as p:
    b = p.chromium.launch(headless=False, args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1340, 'height': 900})
    pg = ctx.new_page()
    pg.on('console', lambda m: print('  CONSOLE[%s] %s' % (m.type, m.text[:220]), flush=True))
    pg.on('pageerror', lambda e: print('  PAGEERROR %s' % str(e)[:300], flush=True))
    pg.on('requestfailed', lambda r: print('  REQFAIL %s %s' % (r.url[:90], r.failure), flush=True))

    pg.goto(BASE + '/merchant/login', timeout=60000)
    pg.fill('input[placeholder*="账号"], input[name="username"]', 'sjdz')
    pg.fill('input[type="password"]', 'admin321')
    pg.click('button[type="submit"], button:has-text("登录")')
    pg.wait_for_timeout(3000)

    pg.goto(BASE + '/merchant/ai/config', timeout=60000)
    pg.wait_for_timeout(5000)

    info = pg.evaluate("""() => {
      return {
        modeBox: !!document.getElementById('aiModeBox'),
        scripts: document.querySelectorAll('script').length,
        hasSnapshot: !!window.__aiCfg,
        flagText: (document.getElementById('aiModeFlag')||{}).textContent,
        flagTitle: (document.getElementById('aiModeFlag')||{}).title,
        bodyLen: document.body.innerHTML.length,
        tailHasSentinel: document.body.innerHTML.indexOf('AI_CENTER_TOGGLE_START') >= 0,
        scriptsText: Array.prototype.slice.call(document.querySelectorAll('script'))
            .map(function(s){return (s.textContent||'').slice(0,40);}).filter(function(t){return t.indexOf('ai')>=0;})
      };
    }""")
    for k, v in info.items():
        print('  %s = %s' % (k, v), flush=True)

    # 直接手工触发一次 fetch，看接口在页面上下文里是否可用
    r = pg.evaluate("""async () => {
      try {
        const r = await fetch('/merchant/api/ai/config', {credentials:'same-origin'});
        const j = await r.json();
        return {status: r.status, success: j.success, total: j.productStat && j.productStat.total};
      } catch (e) { return {err: String(e)}; }
    }""")
    print('  页面内 fetch =', r, flush=True)
    b.close()
