#!/usr/bin/env python3
import os
from playwright.sync_api import sync_playwright

PROFILE_DIR = '/opt/lenscabin-ai-publisher/profiles/douyin_userdata'
os.makedirs(PROFILE_DIR, exist_ok=True)

pw = sync_playwright().start()
context = pw.chromium.launch_persistent_context(
    user_data_dir=PROFILE_DIR,
    headless=False,
    executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
    args=['--disable-blink-features=AutomationControlled', '--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
    user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
    viewport={'width': 1440, 'height': 900},
)
page = context.pages[0] if context.pages else context.new_page()
page.goto('https://creator.douyin.com/creator-micro/content/upload', timeout=60000, wait_until='domcontentloaded')
page.wait_for_timeout(15000)
print('URL:', page.url)
print('Title:', page.title())

# 保存登录态到 storage_state
context.storage_state(path='/opt/lenscabin-ai-publisher/profiles/抖音.json')
print('登录态已保存到 storage_state')

context.close()
pw.stop()
print('完成')
