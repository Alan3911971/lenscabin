# -*- coding: utf-8 -*-
"""环境诊断：playwright/chromium/登录态/小红书发布页元素探测（只读）"""
import os
import sys
import json
import time

BASE = '/opt/lenscabin-ai-publisher'
PROF = os.path.join(BASE, 'profiles')

print('=== 1. python / playwright ===')
print('python:', sys.version.split()[0])
try:
    import playwright
    print('playwright:', playwright.__version__ if hasattr(playwright, '__version__') else 'installed')
except Exception as e:
    print('playwright MISSING:', e)

print('=== 2. chromium 缓存 ===')
for name in sorted(os.listdir('/root/.cache/ms-playwright/')) if os.path.isdir('/root/.cache/ms-playwright/') else []:
    print(' ', name)

print('=== 3. profiles 登录态 ===')
for f in sorted(os.listdir(PROF)):
    p = os.path.join(PROF, f)
    if f.endswith('.json'):
        try:
            d = json.load(open(p, encoding='utf-8'))
            cookies = d.get('cookies', [])
            origins = d.get('origins', [])
            hosts = sorted(set(c.get('domain', '') for c in cookies))
            print(f'  {f}: cookies={len(cookies)} origins={len(origins)} domains={hosts[:5]}')
        except Exception as e:
            print(f'  {f}: PARSE ERR {e}')

print('=== 4. 小红书创作者页登录态探测 ===')
from playwright.sync_api import sync_playwright

with sync_playwright() as p:
    browser = p.chromium.launch(headless=True, args=['--no-sandbox'])
    ctx = browser.new_context(
        storage_state=os.path.join(PROF, '小红书.json') if os.path.exists(os.path.join(PROF, '小红书.json')) else None,
        user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
        viewport={'width': 1440, 'height': 900})
    page = ctx.new_page()
    try:
        page.goto('https://creator.xiaohongshu.com/new/home', timeout=45000)
    except Exception as e:
        print('  goto ERR:', str(e)[:120])
    time.sleep(10)
    print('  URL:', page.url)
    body = page.evaluate("document.body ? document.body.innerText.slice(0, 500) : ''")
    print('  TEXT:', body.replace(chr(10), ' | ')[:350])
    # 找上传/发布相关按钮
    btns = page.evaluate("""
      () => {
        const out = [];
        document.querySelectorAll('button, a, div[class*="upload"], span').forEach((el) => {
          const t = (el.innerText || '').trim();
          if (t && t.length <= 12 && /上传|发布|创作|发表/.test(t) && el.offsetParent !== null) {
            const r = el.getBoundingClientRect();
            out.push({t, w: Math.round(r.width), h: Math.round(r.height)});
          }
        });
        return out.slice(0, 20);
      }
    """)
    for b in btns:
        print('  BTN:', b)
    page.screenshot(path='/tmp/diag_xhs_home.png')
    print('  screenshot: /tmp/diag_xhs_home.png')
    browser.close()
