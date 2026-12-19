#!/usr/bin/env python3
import json
from playwright.sync_api import sync_playwright

PROFILE_FILE = '/opt/lenscabin-ai-publisher/profiles/抖音.json'
with open(PROFILE_FILE, 'r') as f:
    storage_state = json.load(f)

pw = sync_playwright().start()
browser = pw.chromium.launch(
    headless=False,
    executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
    args=['--disable-blink-features=AutomationControlled', '--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
)
context = browser.new_context(
    storage_state=storage_state,
    user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
    viewport={'width': 1440, 'height': 900},
)
page = context.new_page()
page.goto('https://creator.douyin.com/creator-micro/content/upload')
page.wait_for_timeout(10000)
print('URL:', page.url)
print('Title:', page.title())
browser.close()
pw.stop()
