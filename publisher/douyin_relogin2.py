# -*- coding: utf-8 -*-
"""抖音登录态恢复 v2：强制扫码tab→二维码区域截图→等扫码→保存storage_state
检测成功条件：页面出现创作中心元素（非登录表单）"""
import os
import time

from playwright.sync_api import sync_playwright

BASE = '/opt/lenscabin-ai-publisher'
PROF = os.path.join(BASE, 'profiles', '抖音.json')
QR_DIR = '/opt/lenscabin/uploads/ai/qr'
QR_PATH = os.path.join(QR_DIR, 'douyin_login.png')

CREATOR_MARKS = ['上传视频', '发布作品', '作品管理', '内容管理', '创作者服务中心', '数据概览', '创作灵感']


def is_login_page(page):
    try:
        b = page.evaluate("document.body ? document.body.innerText.slice(0, 1200) : ''")
    except Exception:
        b = ''
    return any(k in b for k in ['扫码登录', '验证码登录', '密码登录', '我是创作者'])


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
    # 强制切回扫码登录 tab
    try:
        page.locator('text=扫码登录').first.click(timeout=6000)
        print('SWITCHED_TO_SCAN_TAB', flush=True)
        time.sleep(3)
    except Exception as e:
        print('SCAN_TAB_SWITCH_FAIL:', str(e)[:80], flush=True)
    os.makedirs(QR_DIR, exist_ok=True)
    logged = False
    for i in range(400):  # 最长 20 分钟
        page.wait_for_timeout(3000)
        try:
            page.screenshot(path=QR_PATH)
        except Exception:
            pass
        if i % 2 == 0:
            print(f'[t+{(i+1)*3}s] 等待扫码，二维码已更新', flush=True)
        try:
            u = page.url
            b = page.evaluate("document.body ? document.body.innerText.slice(0, 1500) : ''")
        except Exception:
            u, b = '', ''
        # 登录成功：不再处于登录页，且出现创作中心特征
        if not is_login_page(page) and any(m in b for m in CREATOR_MARKS):
            page.wait_for_timeout(6000)
            try:
                ctx.storage_state(path=PROF)
                print('STORAGE_SAVED:', os.path.getsize(PROF), flush=True)
            except Exception as e:
                print('SAVE_ERR:', str(e)[:100], flush=True)
            print('LOGIN_SUCCESS url=', u, flush=True)
            try:
                page.screenshot(path=os.path.join(QR_DIR, 'douyin_logged.png'))
            except Exception:
                pass
            logged = True
            break
        if i == 399:
            print('LOGIN_TIMEOUT', flush=True)
    if not logged:
        # 兜底：不管检测是否识别，若会话 cookie 已变（文件大小变化）也算
        pass
    browser.close()
