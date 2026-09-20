#!/usr/bin/env python3
"""
所有平台 Agent 统一用 user-data-dir 方式启动浏览器，共享登录态
"""
import os
import sys
from playwright.sync_api import sync_playwright

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

CHROME_PATH = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'

PLATFORM_USERDATA = {
    '抖音': 'douyin_userdata',
    '快手': 'kuaishou_userdata',
    '小红书': 'xiaohongshu_userdata',
    '哔哩哔哩': 'bilibili_userdata',
    '头条号': 'toutiao_userdata',
    '视频号': 'channels_userdata',
}

def launch_browser(platform, headless=False):
    """启动浏览器，用 user-data-dir 方式共享登录态"""
    userdata_dir = PLATFORM_USERDATA.get(platform, 'default_userdata')
    user_data_dir = os.path.join(BASE_DIR, 'profiles', userdata_dir)
    os.makedirs(user_data_dir, exist_ok=True)
    
    pw = sync_playwright().start()
    context = pw.chromium.launch_persistent_context(
        user_data_dir=user_data_dir,
        headless=headless,
        executable_path=CHROME_PATH,
        args=[
            '--disable-blink-features=AutomationControlled',
            '--no-sandbox',
            '--disable-dev-shm-usage',
            '--disable-gpu',
            '--no-first-run',
            '--no-default-browser-check',
            '--disable-sync',
            '--disable-translate',
            '--disable-features=TranslateUI',
            '--disable-background-timer-throttling',
            '--disable-backgrounding-occluded-windows',
            '--disable-renderer-backgrounding',
        ],
        user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
        viewport={'width': 1440, 'height': 900},
    )
    page = context.pages[0] if context.pages else context.new_page()
    return pw, context, page

def close_browser(pw, context):
    """关闭浏览器"""
    try:
        if context:
            context.close()
    except Exception:
        pass
    if pw:
        try:
            pw.stop()
        except Exception:
            pass
