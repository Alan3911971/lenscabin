# -*- coding: utf-8 -*-
"""验证 B站稿件已发布（稿件管理-已通过）"""
import os
import time

from playwright.sync_api import sync_playwright

BASE = '/opt/lenscabin-ai-publisher'
PROF = os.path.join(BASE, 'profiles')

with sync_playwright() as p:
    browser = p.chromium.launch(
        headless=False,
        executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
        args=['--disable-blink-features=AutomationControlled', '--no-sandbox', '--disable-dev-shm-usage'])
    ctx = browser.new_context(
        storage_state=os.path.join(PROF, '哔哩哔哩.json') if os.path.exists(os.path.join(PROF, '哔哩哔哩.json')) else None,
        user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
        viewport={'width': 1440, 'height': 900})
    page = ctx.new_page()
    page.goto('https://member.bilibili.com/platform/upload-manager/article', timeout=45000)
    time.sleep(8)
    body = page.evaluate("document.body ? document.body.innerText.slice(0, 1000) : ''")
    print('TEXT:', body.replace(chr(10), ' | ')[:600])
    page.screenshot(path='/tmp/verify_bili_published.png')
    browser.close()
