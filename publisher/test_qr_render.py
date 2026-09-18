# -*- coding: utf-8 -*-
"""测试：完整版 chromium headless 能否渲染微信视频号二维码"""
from playwright.sync_api import sync_playwright
import time
import os

pw = sync_playwright().start()
ctx = pw.chromium.launch_persistent_context(
    user_data_dir='/tmp/test-profile-qr',
    executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
    headless=True,
    args=['--disable-blink-features=AutomationControlled', '--no-sandbox'],
)
page = ctx.pages[0] if ctx.pages else ctx.new_page()
page.goto('https://channels.weixin.qq.com/', timeout=30000)
time.sleep(15)
os.makedirs('/opt/lenscabin/uploads/ai/qr', exist_ok=True)
page.screenshot(path='/opt/lenscabin/uploads/ai/qr/test_full_chrome.png')
print('URL:', page.url)
print('QR_EXISTS:', os.path.exists('/opt/lenscabin/uploads/ai/qr/test_full_chrome.png'))
ctx.close()
pw.stop()
