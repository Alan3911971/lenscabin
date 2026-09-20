# -*- coding: utf-8 -*-
"""验证 B站草稿：打开稿件管理，检查草稿卡片内容"""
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
    # 点"草稿" tab
    for sel in ['text=草稿', 'text=草稿箱']:
        try:
            loc = page.locator(sel).first
            if loc.count() > 0:
                loc.click(timeout=5000)
                print('CLICKED TAB:', sel)
                break
        except Exception as e:
            print('tab err', sel, str(e)[:60])
    time.sleep(5)
    body = page.evaluate("document.body ? document.body.innerText.slice(0, 800) : ''")
    print('TEXT:', body.replace(chr(10), ' | ')[:500])
    # 找草稿卡片
    cards = page.evaluate("""
      () => {
        const out = [];
        document.querySelectorAll('[class*="card"], [class*="item"]').forEach((el) => {
          const t = (el.innerText || '').trim();
          if (t && (t.includes('B站Agent') || t.includes('眼镜好物')) && t.length < 300) {
            out.push({t: t.slice(0, 250), cls: (el.className||'').toString().slice(0, 60)});
          }
        });
        return out;
      }
    """)
    for c in cards:
        print('CARD:', c)
    page.screenshot(path='/tmp/verify_bili_draft.png')
    print('screenshot saved')
    browser.close()
