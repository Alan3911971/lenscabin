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
    
    # 轮询检测是否登录成功（最多等 5 分钟）
    for i in range(60):
        time.sleep(5)
        title = page.title()
        print(f'等待中 ({i*5}s): {title}')
        # 检测是否登录成功（页面标题不含"登录"等关键词）
        if '登录' not in title and 'login' not in title.lower():
            print('检测到登录成功！')
            # 保存登录态
            ctx.storage_state(path=f'profiles/{platform}.json')
            print(f'登录态已保存: profiles/{platform}.json')
            # 通知 Java 更新数据库
            notify_java(platform)
            break
    
    browser.close()
