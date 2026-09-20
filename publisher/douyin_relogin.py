# -*- coding: utf-8 -*-
"""抖音登录态恢复：打开登录页→出二维码→等扫码→保存 storage_state"""
import os
import time

from playwright.sync_api import sync_playwright

BASE = '/opt/lenscabin-ai-publisher'
PROF = os.path.join(BASE, 'profiles', '抖音.json')
QR_DIR = '/opt/lenscabin/uploads/ai/qr'
QR_PATH = os.path.join(QR_DIR, 'douyin_login.png')
QR_URL = '/merchant/ai-files/qr/douyin_login.png'

with sync_playwright() as p:
    browser = p.chromium.launch(
        headless=False,
        executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
        args=['--disable-blink-features=AutomationControlled', '--no-sandbox', '--disable-dev-shm-usage'])
    ctx = browser.new_context(
        user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
        viewport={'width': 1440, 'height': 900})
    page = ctx.new_page()
    page.goto('https://creator.douyin.com/creator-micro/content/upload', timeout=60000)
    time.sleep(12)
    os.makedirs(QR_DIR, exist_ok=True)
    for i in range(240):  # 最长 20 分钟
        page.wait_for_timeout(3000)
        try:
            page.screenshot(path=QR_PATH)
        except Exception:
            pass
        if i % 2 == 0:
            print(f'[t+{(i+1)*3}s] 等待扫码，二维码已更新 {QR_PATH}', flush=True)
        try:
            u = page.url
            b = page.evaluate("document.body ? document.body.innerText.slice(0, 400) : ''")
        except Exception:
            u, b = '', ''
        # 登录成功信号：回到 creator 且出现创作中心元素（上传页/内容管理）
        if 'creator.douyin.com' in u and '扫码登录' not in b:
            # 等页面稳定
            page.wait_for_timeout(5000)
            try:
                ctx.storage_state(path=PROF)
                print('STORAGE_SAVED:', PROF, os.path.getsize(PROF), flush=True)
            except Exception as e:
                print('SAVE_ERR:', str(e)[:100], flush=True)
            print('LOGIN_SUCCESS url=', u, flush=True)
            page.screenshot(path=QR_PATH.replace('douyin_login.png', 'douyin_logged.png'))
            break
        if i == 239:
            print('LOGIN_TIMEOUT', flush=True)
    browser.close()
