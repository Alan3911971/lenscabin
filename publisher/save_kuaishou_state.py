#!/usr/bin/env python3
import time
from playwright.sync_api import sync_playwright

with sync_playwright() as p:
    browser = p.chromium.launch(headless=False, args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = browser.new_context()
    page = ctx.new_page()
    page.goto('https://cp.kuaishou.com/profile', timeout=45000)
    time.sleep(5)
    title = page.title()
    print('Title:', title)
    ctx.storage_state(path='profiles/快手.json')
    print('SAVED')
    browser.close()
