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

PROFILE_DIR = '/opt/lenscabin-ai-publisher/profiles'
os.makedirs(PROFILE_DIR, exist_ok=True)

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

# 杀掉旧的 chrome 进程
subprocess.run(['pkill', '-f', 'chrome'])
time.sleep(2)

# 用 chromium 命令行启动浏览器，显示在 :99 屏幕上
print('启动 chromium...')
chrome_process = subprocess.Popen([
    CHROME_PATH,
    '--no-sandbox',
    '--disable-dev-shm-usage',
    '--window-size=1280,900',
    url
], env={**os.environ, 'DISPLAY': ':99'})
print(f'chromium pid: {chrome_process.pid}')

# 等待用户扫码登录（最多等 5 分钟）
print('等待扫码登录...')
for i in range(60):
    time.sleep(5)
    print(f'等待中 ({i*5}s)...')
    
    # 检测登录成功（简单方式：检测 profiles 目录下是否有新的 cookie 文件）
    # 这里先简单等待，用户扫码后手动保存
    if os.path.exists(f'/tmp/scan_bind/done_{platform}'):
        print('检测到登录成功！')
        os.remove(f'/tmp/scan_bind/done_{platform}')
        notify_java(platform)
        break

chrome_process.terminate()
print('完成')
