# -*- coding: utf-8 -*-
"""平台账号扫码绑定服务（服务端模拟人工浏览器）
用法：python3 scan_bind.py <platform>
流程：打开平台创作者登录页 → 截图二维码(供前端展示) → 轮询检测登录成功
     → 写 done 标记 + 调商家后台 API 保存绑定；超时写 timeout 标记
平台: 抖音/快手/小红书/哔哩哔哩/头条号/视频号
"""
import os
import sys
import time
import json
import logging
import urllib.request

logging.basicConfig(level=logging.INFO, format='%(asctime)s %(message)s')
log = logging.getLogger('scan_bind')

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
PROFILE_ROOT = os.path.join(BASE_DIR, 'profiles')
QR_DIR = '/opt/lenscabin/uploads/ai/qr'
MARK_DIR = '/tmp/scan_bind'

# 平台 -> 登录/创作者页（未登录会显示二维码/登录框）
PLATFORM_PAGES = {
    '抖音': 'https://creator.douyin.com/creator-micro/content/manage',
    '快手': 'https://cp.kuaishou.com/profile',
    '小红书': 'https://creator.xiaohongshu.com/new/home',
    '哔哩哔哩': 'https://member.bilibili.com/platform/home',
    '头条号': 'https://mp.toutiao.com/profile_v4/',
    '视频号': 'https://channels.weixin.qq.com/',
}

# 平台二维码区域裁剪（x1,y1,x2,y2 千分比；元素定位失败时按区域裁出二维码特写）
PLATFORM_CROP = {
    '视频号': (0.60, 0.35, 0.94, 0.72),
    '抖音': (0.38, 0.30, 0.66, 0.62),
    '快手': (0.38, 0.28, 0.66, 0.60),
    '小红书': (0.38, 0.32, 0.66, 0.64),
    '哔哩哔哩': (0.38, 0.30, 0.66, 0.62),
    '头条号': (0.38, 0.32, 0.66, 0.64),
}
LOGIN_MARKERS = ['login', 'passport', 'sso', 'signin', 'account/login', 'cas/login', 'verify']
LOGIN_TEXTS = ['扫码登录', '手机号登录', '账号登录', '立即登录']


def mark(name, value):
    os.makedirs(MARK_DIR, exist_ok=True)
    with open(os.path.join(MARK_DIR, name), 'w', encoding='utf-8') as f:
        f.write(str(value))


def notify_java(platform):
    """调商家后台 API 保存绑定（Java 侧将绑定写入 lc_platform_account）"""
    try:
        req = urllib.request.Request(
            'http://127.0.0.1:8090/merchant/api/platform-accounts/bind-scan',
            data=json.dumps({'platform': platform}).encode('utf-8'),
            headers={'Content-Type': 'application/json'},
            method='POST')
        with urllib.request.urlopen(req, timeout=15) as resp:
            body = resp.read().decode('utf-8', 'ignore')
            log.info('notify_java resp=%s', body[:200])
            return 'true' in body.lower() or '"success":true' in body
    except Exception as e:
        log.warning('notify_java err: %s', str(e)[:150])
        return False


def is_logged_in(page):
    url = page.url.lower()
    for m in LOGIN_MARKERS:
        if m in url:
            return False
    try:
        body = page.evaluate('document.body ? document.body.innerText.slice(0,2000) : ""') or ''
        for t in LOGIN_TEXTS:
            if t in body and page.locator('button:has-text("%s")' % t).count() > 0:
                return False
    except Exception:
        pass
    return True


def try_qr_shot(page, path):
    """尽量截图二维码元素特写；失败返回 False 由调用方整页截图"""
    selectors = [
        'canvas',
        'img[src*="qr" i]', 'img[src*="QR" i]',
        'img[class*="qr" i]', 'div[class*="qrcode" i] img', 'div[class*="QrCode" i] img',
        'img[class*="code" i]', 'div[class*="scan" i] img',
    ]
    for sel in selectors:
        try:
            loc = page.locator(sel).first
            if loc.count() > 0 and loc.is_visible():
                box = loc.bounding_box()
                if box and box['width'] > 80 and box['height'] > 80:
                    loc.screenshot(path=path)
                    return True
        except Exception:
            continue
    return False


def crop_qr(page, path, platform):
    """整页截图后按平台区域裁剪二维码，并放大2倍提高可扫性"""
    region = PLATFORM_CROP.get(platform)
    if not region:
        return False
    try:
        tmp = path + '.full.png'
        page.screenshot(path=tmp)
        from PIL import Image
        im = Image.open(tmp)
        w, h = im.size
        x1, y1, x2, y2 = region
        box = (int(w * x1), int(h * y1), int(w * x2), int(h * y2))
        crop = im.crop(box)
        crop = crop.resize((crop.width * 2, crop.height * 2), Image.LANCZOS)
        crop.save(path)
        os.remove(tmp)
        log.info('crop_qr ok %s %s', platform, crop.size)
        return True
    except Exception as e:
        log.warning('crop_qr err %s', str(e)[:100])
        return False


def refresh_expired_qr(page):
    """检测二维码失效/刷新提示并点击刷新，返回是否刷新了"""
    try:
        for txt in ['点击刷新', '刷新二维码', '二维码失效', '刷新', 'reload']:
            loc = page.get_by_text(txt, exact=False).first
            if loc.count() > 0 and loc.is_visible():
                try:
                    loc.click(timeout=3000)
                    return True
                except Exception:
                    continue
    except Exception:
        pass
    return False


def main():
    platform = sys.argv[1] if len(sys.argv) > 1 else ''
    page_url = PLATFORM_PAGES.get(platform)
    if not page_url:
        mark('err_%s' % platform, 'unknown platform')
        print('ERR unknown platform')
        return 1

    os.makedirs(PROFILE_ROOT, exist_ok=True)
    os.makedirs(QR_DIR, exist_ok=True)
    mark('state_%s' % platform, 'starting')

    from playwright.sync_api import sync_playwright
    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True, args=['--no-sandbox'])
        ctx = browser.new_context(
            storage_state=os.path.join(PROFILE_ROOT, platform + '.json')
            if os.path.exists(os.path.join(PROFILE_ROOT, platform + '.json')) else None,
            user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
            viewport={'width': 1280, 'height': 900},
        )
        page = ctx.new_page()
        page.goto(page_url, timeout=45000)
        time.sleep(6)

        # 若已登录则直接成功
        if is_logged_in(page):
            try:
                ctx.storage_state(path=os.path.join(PROFILE_ROOT, platform + '.json'))
            except Exception:
                pass
            mark('state_%s' % platform, 'done')
            notify_java(platform)
            browser.close()
            print('ALREADY_LOGGED')
            return 0

        # 截图二维码（优先特写二维码元素，失败则按平台区域裁剪，最后整页）
        qr_path = os.path.join(QR_DIR, 'scan_%s.png' % platform)
        if not try_qr_shot(page, qr_path):
            if not crop_qr(page, qr_path, platform):
                log.warning('qr element not found, full page shot')
        mark('qr_%s' % platform, '/merchant/ai-files/qr/scan_%s.png' % platform)
        mark('state_%s' % platform, 'waiting_scan')
        print('QR_READY', qr_path)

        # 轮询检测登录（最长 5 分钟）
        deadline = time.time() + 300
        last_qr_refresh = 0
        while time.time() < deadline:
            time.sleep(3)
            try:
                if is_logged_in(page):
                    try:
                        ctx.storage_state(path=os.path.join(PROFILE_ROOT, platform + '.json'))
                    except Exception:
                        pass
                    mark('state_%s' % platform, 'done')
                    notify_java(platform)
                    print('SCAN_OK')
                    browser.close()
                    return 0
            except Exception as e:
                log.warning('poll err %s', str(e)[:80])
            # 每 10 秒刷新二维码截图（二维码会过期，截图需反映最新状态）
            if time.time() - last_qr_refresh > 10:
                last_qr_refresh = time.time()
                try:
                    refresh_expired_qr(page)
                    time.sleep(2)
                    if not try_qr_shot(page, qr_path):
                        crop_qr(page, qr_path, platform)
                except Exception:
                    pass

        mark('state_%s' % platform, 'timeout')
        print('SCAN_TIMEOUT')
        browser.close()
        return 1


if __name__ == '__main__':
    sys.exit(main())
