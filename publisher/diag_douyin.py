# -*- coding: utf-8 -*-
"""抖音登录态精确探测：查账号头像/用户名/作品管理入口"""
import os
import time
import json

from playwright.sync_api import sync_playwright

BASE = '/opt/lenscabin-ai-publisher'
PROF = os.path.join(BASE, 'profiles')

with sync_playwright() as p:
    browser = p.chromium.launch(headless=True, args=['--no-sandbox'])
    ctx = browser.new_context(
        storage_state=os.path.join(PROF, '抖音.json') if os.path.exists(os.path.join(PROF, '抖音.json')) else None,
        user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
        viewport={'width': 1440, 'height': 900})
    page = ctx.new_page()
    page.goto('https://creator.douyin.com/creator-micro/content/manage', timeout=45000)
    time.sleep(10)
    print('URL:', page.url)
    # 找头像/用户名相关元素
    info = page.evaluate("""
      () => {
        const out = {};
        // 头像 img
        const imgs = [...document.querySelectorAll('img')].filter(i => i.offsetParent !== null);
        out.avatar_count = imgs.length;
        const avatars = imgs.filter(i => { const r = i.getBoundingClientRect(); return r.width >= 28 && r.width <= 80 && r.height >= 28 && r.height <= 80; });
        out.avatar_candidates = avatars.length;
        if (avatars.length) out.avatar_src = (avatars[0].src || '').slice(0, 120);
        // 页面文字里找账号特征
        const body = document.body ? document.body.innerText : '';
        out.has_manage_text = /作品管理|数据概览|发布作品|创作者中心/.test(body);
        out.text_head = body.slice(0, 300).replace(/\\n/g, ' | ');
        // 常见登录态元素
        out.has_nick = /nickname|user-name|userName/i.test(document.documentElement.outerHTML.slice(0, 20000));
        return out;
      }
    """)
    for k, v in info.items():
        print(f'  {k}: {v}')
    page.screenshot(path='/tmp/diag_douyin.png')
    print('  screenshot: /tmp/diag_douyin.png')
    browser.close()
