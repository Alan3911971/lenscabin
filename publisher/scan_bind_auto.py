#!/usr/bin/env python3
import os
os.environ['DISPLAY'] = ':99'
import sys, time, json, urllib.request, subprocess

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

CHROME_PATH = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'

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

# 1. 杀掉旧的 chrome 进程
print('清空旧浏览器...')
subprocess.run(['pkill', '-f', 'chrome'])
time.sleep(2)

# 2. 直接用 chromium 命令行启动浏览器，显示在 :99 屏幕上
print(f'打开 {platform} 登录页...')
chrome_process = subprocess.Popen([
    CHROME_PATH,
    '--no-sandbox',
    '--disable-dev-shm-usage',
    '--disable-gpu',
    '--window-size=1280,900',
    url
], env={**os.environ, 'DISPLAY': ':99'})
print(f'chromium pid: {chrome_process.pid}')

# 3. 等待用户扫码登录（最多等 5 分钟）
# 检测方式：检测 done_平台 标记文件是否存在
# 用户扫码登录成功后，在 noVNC 里点"完成"按钮，或者创建标记文件
print('等待扫码登录...')
for i in range(60):
    time.sleep(5)
    print(f'等待中 ({i*5}s)...')
    
    # 检测登录成功标记文件
    done_file = f'/tmp/scan_bind/done_{platform}'
    if os.path.exists(done_file):
        print('检测到登录成功！')
        os.remove(done_file)
        notify_java(platform)
        break

chrome_process.terminate()
print('完成')
