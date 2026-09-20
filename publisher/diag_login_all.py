# -*- coding: utf-8 -*-
"""批量验证 6 平台登录态有效性（只读探测）"""
import os
import time

from playwright.sync_api import sync_playwright

BASE = '/opt/lenscabin-ai-publisher'
PROF = os.path.join(BASE, 'profiles')

PLATFORM_PAGES = {
    '抖音': 'https://creator.douyin.com/creator-micro/content/manage',
    '快手': 'https://cp.kuaishou.com/profile',
    '小红书': 'https://creator.xiaohongshu.com/new/home',
    '哔哩哔哩': 'https://member.bilibili.com/platform/home',
    '头条号': 'https://mp.toutiao.com/profile_v4/',
    '视频号': 'https://channels.weixin.qq.com/',
}
LOGIN_TEXTS = ['扫码登录', '手机号登录', '账号登录', '立即登录', '短信登录', '发送验证码', '登录/注册', '登录后']


def is_login_page(url, body):
    u = url.lower()
    for m in ['login', 'passport', 'sso', 'signin', 'cas/login', 'verify', 'account/login']:
        if m in u:
            return True
    for t in LOGIN_TEXTS:
        if t in body:
            return True
    return False


with sync_playwright() as p:
    browser = p.chromium.launch(headless=True, args=['--no-sandbox'])
    for platform, url in PLATFORM_PAGES.items():
        sf = os.path.join(PROF, platform + '.json')
        ctx = browser.new_context(
            storage_state=sf if os.path.exists(sf) else None,
            user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
            viewport={'width': 1440, 'height': 900})
        page = ctx.new_page()
        try:
            page.goto(url, timeout=40000)
        except Exception as e:
            print(f'[{platform}] goto ERR: {str(e)[:80]}')
            ctx.close()
            continue
        time.sleep(7)
        body = page.evaluate("document.body ? document.body.innerText.slice(0, 800) : ''")
        login = is_login_page(page.url, body)
        print(f'[{platform}] url={page.url[:70]} login_page={login}')
        if not login:
            print(f'    TEXT: {body.replace(chr(10), " | ")[:220]}')
        ctx.close()
    browser.close()
print('DONE')
