# -*- coding: utf-8 -*-
"""查看 B站稿件管理全部稿件，确认那条稿件/草稿是什么"""
import os
import time

from playwright.sync_api import sync_playwright

BASE = '/opt/lenscabin-ai-publisher'
PROF = os.path.join(BASE, 'profiles')

with sync_playwright() as p:
    browser = p.chromium.launch(headless=True, args=['--no-sandbox'])
    ctx = browser.new_context(
        storage_state=os.path.join(PROF, '哔哩哔哩.json') if os.path.exists(os.path.join(PROF, '哔哩哔哩.json')) else None,
        user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
        viewport={'width': 1440, 'height': 900})
    page = ctx.new_page()
    page.goto('https://member.bilibili.com/platform/upload-manager/article', timeout=45000)
    time.sleep(8)
    # 点"全部稿件"
    try:
        page.locator('text=全部稿件').first.click(timeout=5000)
        print('CLICKED 全部稿件')
    except Exception as e:
        print('err', str(e)[:80])
    time.sleep(5)
    body = page.evaluate("document.body ? document.body.innerText.slice(0, 1200) : ''")
    print('TEXT:', body.replace(chr(10), ' | ')[:700])
    # 稿件列表项
    items = page.evaluate("""
      () => {
        const out = [];
        document.querySelectorAll('[class*="item"], [class*="row"], [class*="card"]').forEach((el) => {
          const t = (el.innerText || '').trim();
          if (t && t.length > 5 && t.length < 300 && /B站Agent|test_bili|眼镜|护眼/.test(t)) {
            out.push({t: t.slice(0, 220), cls: (el.className||'').toString().slice(0, 60)});
          }
        });
        return out.slice(0, 8);
      }
    """)
    for it in items:
        print('ITEM:', it)
    page.screenshot(path='/tmp/verify_bili_all.png')
    browser.close()
