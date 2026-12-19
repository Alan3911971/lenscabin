# -*- coding: utf-8 -*-
"""处理抖音身份验证：点击接收短信验证码"""
import os
import time

from playwright.sync_api import sync_playwright

QR_PATH = '/opt/lenscabin/uploads/ai/qr/douyin_login.png'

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
    # 检测身份验证弹窗并点击"接收短信验证码"
    clicked = False
    for sel in ['text=接收短信验证码', '.semi-modal button:has-text("短信")', 'text=短信验证码']:
        try:
            loc = page.locator(sel).first
            if loc.count() > 0:
                loc.click(timeout=5000)
                clicked = True
                print('CLICKED:', sel, flush=True)
                break
        except Exception as e:
            print('TRY_FAIL:', sel, str(e)[:60], flush=True)
    time.sleep(3)
    if not clicked:
        # 弹窗可能还没出现，等一会儿再试
        print('VERIFY_DIALOG_NOT_FOUND_YET, waiting...', flush=True)
        for i in range(8):
            time.sleep(3)
            try:
                loc = page.locator('text=接收短信验证码').first
                if loc.count() > 0:
                    loc.click(timeout=5000)
                    print('CLICKED after wait', flush=True)
                    clicked = True
                    break
            except Exception:
                pass
    # 截图看当前状态
    os.makedirs(os.path.dirname(QR_PATH), exist_ok=True)
    page.screenshot(path=QR_PATH)
    print('SCREENSHOT_SAVED', flush=True)
    # 保持页面打开，等待用户提供验证码（长轮询 5 分钟）
    print('WAITING_FOR_CODE (up to 300s)', flush=True)
    for i in range(100):
        time.sleep(3)
        # 页面若有验证码输入框出现则提示
        try:
            inputs = page.evaluate("""
              () => [...document.querySelectorAll('input')].map(i => ({
                ph: (i.getAttribute('placeholder')||''), vis: i.offsetParent !== null
              })).filter(i => i.vis && i.ph)
            """)
            if any('验证码' in (x['ph'] or '') for x in inputs):
                if i % 5 == 0:
                    print('CODE_INPUT_READY', flush=True)
        except Exception:
            pass
    print('LOOP_DONE', flush=True)
    browser.close()
