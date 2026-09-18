# -*- coding: utf-8 -*-
"""验证：视频号草稿箱有 Agent 上传的草稿"""
import sys
sys.path.insert(0, '/opt/lenscabin-ai-publisher')
from playwright.sync_api import sync_playwright
import time

pw = sync_playwright().start()
ctx = pw.chromium.launch_persistent_context(
    user_data_dir='/opt/lenscabin-ai-publisher/profiles/video_account',
    executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
    headless=True, args=['--no-sandbox'])
page = ctx.pages[0] if ctx.pages else ctx.new_page()
page.goto('https://channels.weixin.qq.com/platform/post/list', timeout=30000)
time.sleep(8)
try:
    page.locator('text=草稿箱').first.click(timeout=8000)
    time.sleep(4)
except Exception as e:
    print('DRAFT_TAB_ERR:', e)
try:
    n = page.locator('text=高级感').count()
    print('DRAFT_MATCH:', n)
except Exception as e:
    print('COUNT_ERR:', e)
page.screenshot(path='/opt/lenscabin/uploads/ai/qr/draft_check.png')
print('URL:', page.url)
ctx.close()
pw.stop()
