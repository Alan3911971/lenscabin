#!/usr/bin/env python3
import os
os.environ['DISPLAY'] = ':99'
import sys, time, json, urllib.request
from playwright.sync_api import sync_playwright

platform = sys.argv[1] if len(sys.argv) > 1 else '抖音'
PAGES = {
    '抖音': 'https://creator.douyin.com/creator-micro/content/upload',
    '快手': 'https://cp.kuaishou.com/profile',
    '小红书': 'https://creator.xiaohongshu.com/new/home',
    '哔哩哔哩': 'https://member.bilibili.com/platform/home',
    '头条号': 'https://mp.toutiao.com/profile_v4/',
    '视频号': 'https://channels.weixin.qq.com/',
}
url = PAGES.get(platform, PAGES['抖音'])
print(f'打开 {platform}: {url}')

# 确保 profiles 目录存在
PROFILE_DIR = '/opt/lenscabin-ai-publisher/profiles'
os.makedirs(PROFILE_DIR, exist_ok=True)

def notify_java(platform):
    try:
        req = urllib.request.Request(
            'http://127.0.0.1:8090/merchant/api/platform-accounts/bind-scan',
            data=json.dumps({'platform': platform}).encode('utf-8'),
            headers={'Content-Type': 'application/json'},
            method='POST')
        with urllib.request.urlopen(req, timeout=15) as resp:
            body = resp.read().decode('utf-8', 'ignore')
            print(f'notify_java resp: {body[:200]}')
    except Exception as e:
        print(f'notify_java err: {e}')

with sync_playwright() as p:
    browser = p.chromium.launch(headless=False, args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = browser.new_context(viewport={'width': 1280, 'height': 900})
    page = ctx.new_page()
    page.goto(url, timeout=45000)
    print(f'页面标题: {page.title()}')
    print(f'页面URL: {page.url}')
    
    # 轮询检测是否登录成功（最多等 5 分钟）
    # 登录成功的标志：URL 不再是 login/passport 等登录页，且页面内容包含登录成功的特征
    for i in range(60):
        time.sleep(5)
        current_url = page.url
        title = page.title()
        print(f'等待中 ({i*5}s): {title} | {current_url}')
        
        # 检测是否在登录页（URL 包含 login/passport 等关键词）
        login_markers = ['login', 'passport', 'sso', 'signin', 'account/login', 'cas/login', 'verify']
        on_login_page = any(m in current_url.lower() for m in login_markers)
        
        if not on_login_page:
            # 不在登录页了，说明登录成功
            print('检测到登录成功！')
            # 保存登录态
            profile_path = os.path.join(PROFILE_DIR, f'{platform}.json')
            ctx.storage_state(path=profile_path)
            print(f'登录态已保存: {profile_path}')
            # 通知 Java 更新数据库
            notify_java(platform)
            break
    
    browser.close()
