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

PROFILE_DIR = '/opt/lenscabin-ai-publisher/profiles'
os.makedirs(PROFILE_DIR, exist_ok=True)
SMS_CODE_FILE = f'/tmp/scan_bind/sms_code_{platform}.txt'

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
    
    # 等待页面完全加载
    time.sleep(10)
    
    # 抖音：切到"扫码登录"tab
    if platform == '抖音':
        try:
            page.locator('text=扫码登录').first.click(timeout=5000)
            time.sleep(3)
            print('已切到扫码登录tab')
        except Exception as e:
            print(f'切扫码tab失败: {e}')
    
    # 轮询检测是否登录成功（最多等 5 分钟）
    login_markers = ['login', 'passport', 'sso', 'signin', 'account/login', 'cas/login', 'verify']
    
    for i in range(60):
        time.sleep(5)
        current_url = page.url
        title = page.title()
        print(f'等待中 ({i*5}s): {title} | {current_url}')
        
        # 检测是否需要身份验证（短信验证码）
        try:
            if page.locator('text=接收短信验证码').count() > 0:
                print('检测到身份验证弹窗，点接收短信验证码')
                page.locator('text=接收短信验证码').first.click(timeout=3000)
                time.sleep(2)
                
                # 等用户输入验证码（从文件读取）
                print('等待用户输入短信验证码...')
                for j in range(20):
                    if os.path.exists(SMS_CODE_FILE):
                        with open(SMS_CODE_FILE, 'r') as f:
                            code = f.read().strip()
                        if code:
                            print(f'读到验证码: {code}')
                            # 填入验证码
                            page.locator('input[type="text"]').last.fill(code)
                            time.sleep(1)
                            page.locator('text=确认').click(timeout=3000)
                            time.sleep(3)
                            os.remove(SMS_CODE_FILE)
                            break
                    time.sleep(3)
        except Exception as e:
            print(f'身份验证处理: {e}')
        
        # 检测是否在登录页
        on_login_page = any(m in current_url.lower() for m in login_markers)
        
        if not on_login_page:
            print('检测到登录成功！')
            profile_path = os.path.join(PROFILE_DIR, f'{platform}.json')
            ctx.storage_state(path=profile_path)
            print(f'登录态已保存: {profile_path}')
            notify_java(platform)
            break
    
    browser.close()
