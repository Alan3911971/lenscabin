# -*- coding: utf-8 -*-
"""诊断：小红书创作者登录页二维码元素结构"""
import os
import time
from playwright.sync_api import sync_playwright

BASE = os.path.dirname(os.path.abspath(__file__))
PROF = os.path.join(BASE, 'profiles')

with sync_playwright() as p:
    browser = p.chromium.launch(headless=True, args=['--no-sandbox'])
    ctx = browser.new_context(
        storage_state=os.path.join(PROF, '小红书.json') if os.path.exists(os.path.join(PROF, '小红书.json')) else None,
        user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
        viewport={'width': 1280, 'height': 900})
    page = ctx.new_page()
    page.goto('https://creator.xiaohongshu.com/new/home', timeout=45000)
    time.sleep(8)
    print('URL:', page.url)
    # 页面文字片段
    body = page.evaluate("document.body ? document.body.innerText.slice(0, 600) : ''")
    print('TEXT:', body.replace(chr(10), ' | ')[:400])
    # 找 img/canvas
    items = page.evaluate("""
      () => {
        const out = [];
        document.querySelectorAll('img,canvas').forEach((el, i) => {
          const r = el.getBoundingClientRect();
          if (r.width > 60 && r.height > 60) {
            out.push({tag: el.tagName, i, w: Math.round(r.width), h: Math.round(r.height),
                      cls: (el.className||'').toString().slice(0,50),
                      src: (el.src||'').slice(0,100)});
          }
        });
        return out;
      }
    """)
    for it in items:
        print(it)
    page.screenshot(path='/tmp/diag_xhs.png')
    browser.close()
