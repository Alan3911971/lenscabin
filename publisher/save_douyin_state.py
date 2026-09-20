#!/usr/bin/env python3
import time
from playwright.sync_api import sync_playwright

with sync_playwright() as p:
    browser = p.chromium.launch(headless=False)
    ctx = browser.new_context()
    page = ctx.new_page()
    page.goto('https://creator.douyin.com/creator-micro/content/manage')
    time.sleep(5)
    title = page.title()
    print('Title:', title)
    if '登录' not in title:
        ctx.storage_state(path='profiles/抖音.json')
        print('SAVED')
    else:
        print('NOT_LOGGED_IN')
    browser.close()
