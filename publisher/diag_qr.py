# -*- coding: utf-8 -*-
"""诊断：视频号登录页二维码元素结构"""
import os
import time
from playwright.sync_api import sync_playwright

BASE = os.path.dirname(os.path.abspath(__file__))
PROF = os.path.join(BASE, 'profiles')

with sync_playwright() as p:
    browser = p.chromium.launch(headless=True, args=['--no-sandbox'])
    ctx = browser.new_context(
        storage_state=os.path.join(PROF, '视频号.json') if os.path.exists(os.path.join(PROF, '视频号.json')) else None,
        user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
        viewport={'width': 1280, 'height': 900})
    page = ctx.new_page()
    page.goto('https://channels.weixin.qq.com/', timeout=45000)
    time.sleep(8)
    print('URL:', page.url)
    # 找所有 img / canvas
    items = page.evaluate("""
      () => {
        const out = [];
        document.querySelectorAll('img,canvas').forEach((el, i) => {
          const r = el.getBoundingClientRect();
          if (r.width > 40 && r.height > 40) {
            out.push({tag: el.tagName, i, w: Math.round(r.width), h: Math.round(r.height),
                      cls: (el.className||'').toString().slice(0,60),
                      src: (el.src||'').slice(0,120)});
          }
        });
        return out;
      }
    """)
    for it in items:
        print(it)
    # 截图整页供参考
    page.screenshot(path='/tmp/diag_wechat.png')
    browser.close()
