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
    '抖音': 'https://creator.douyin.com/creator-micro/content/upload',
    '快手': 'https://cp.kuaishou.com/profile',
    '小红书': 'https://creator.xiaohongshu.com/new/home',
    '哔哩哔哩': 'https://member.bilibili.com/platform/home',
    '头条号': 'https://mp.toutiao.com/profile_v4/',
    '视频号': 'https://channels.weixin.qq.com/',
}

# 平台二维码区域裁剪（x1,y1,x2,y2 千分比；元素定位失败时按区域裁出二维码特写）
PLATFORM_CROP = {
    '视频号': (0.60, 0.35, 0.94, 0.72),
    '抖音': (0.77, 0.45, 0.99, 0.88),
    '快手': (0.38, 0.28, 0.66, 0.60),
    '小红书': (0.38, 0.32, 0.66, 0.64),
    '哔哩哔哩': (0.38, 0.30, 0.66, 0.62),
    '头条号': (0.38, 0.32, 0.66, 0.64),
}
LOGIN_MARKERS = ['login', 'passport', 'sso', 'signin', 'account/login', 'cas/login', 'verify']
# 2026-09-18 修复：补充小红书"短信登录/发送验证码"、抖音"创作者登录"等文案，避免宣传落地页被误判为已登录
LOGIN_TEXTS = ['扫码登录', '手机号登录', '账号登录', '立即登录', '短信登录',
               '发送验证码', '创作者登录', '登录/注册', '登 录', '账号密码登录']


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
        # 登录表单特征：手机号/验证码/邮箱/账号输入框出现即视为登录页（小红书/抖音等）
        try:
            login_inputs = page.locator(
                'input[placeholder*="手机" i], input[placeholder*="验证码" i], '
                'input[placeholder*="邮箱" i], input[placeholder*="账号" i], '
                'input[placeholder*="password" i], input[type="password"]'
            ).count()
        except Exception:
            login_inputs = 0
        if login_inputs > 0:
            return False
        for t in LOGIN_TEXTS:
            if t in body:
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
        crop = crop.resize((crop.width * 4, crop.height * 4), Image.LANCZOS)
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
    # 用 user-data-dir 方式启动浏览器，和抖音 Agent 共享登录态
    userdata_dir_map = {
        '抖音': 'douyin_userdata',
        '快手': 'kuaishou_userdata',
        '小红书': 'xiaohongshu_userdata',
        '哔哩哔哩': 'bilibili_userdata',
        '头条号': 'toutiao_userdata',
        '视频号': 'channels_userdata',
    }
    userdata_dir = os.path.join(PROFILE_ROOT, userdata_dir_map.get(platform, 'default_userdata'))
    os.makedirs(userdata_dir, exist_ok=True)

    with sync_playwright() as p:
        ctx = p.chromium.launch_persistent_context(
            user_data_dir=userdata_dir,
            headless=False,
            executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
            args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
            user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
            viewport={'width': 1280, 'height': 900},
        )
        page = ctx.pages[0] if ctx.pages else ctx.new_page()
        page.goto(page_url, timeout=45000)
        time.sleep(15)
        # 抖音：先切到"扫码登录"tab（默认可能显示验证码登录，等页面完全加载再点）
        if platform == '抖音':
            try:
                page.locator('text=扫码登录').first.click(timeout=5000)
                time.sleep(3)
                log.info('douyin switched to scan tab')
            except Exception as e:
                log.warning('douyin scan tab click fail: %s', str(e)[:80])

        # 若已登录则直接成功
        if is_logged_in(page):
            try:
                ctx.storage_state(path=os.path.join(PROFILE_ROOT, platform + '.json'))
            except Exception:
                pass
            mark('state_%s' % platform, 'done')
            notify_java(platform)
            ctx.close()
            print('ALREADY_LOGGED')
            return 0

        # 截图二维码（抖音有装饰 canvas 干扰，跳过元素截图直接裁剪；其他平台优先元素特写）
        qr_path = os.path.join(QR_DIR, 'scan_%s.png' % platform)
        if platform != '抖音':
            if not try_qr_shot(page, qr_path):
                crop_qr(page, qr_path, platform)
        else:
            crop_qr(page, qr_path, platform)
        mark('qr_%s' % platform, '/merchant/ai-files/qr/scan_%s.png' % platform)
        mark('state_%s' % platform, 'waiting_scan')
        print('QR_READY', qr_path)

        # 抖音身份验证交互：检测到"身份验证"弹窗 → 点"接收短信验证码" →
        # 轮询读取外部验证码文件（前端/用户后台写入）→ 填入 → 点确认
        sms_file = os.path.join(MARK_DIR, 'sms_code_%s.txt' % platform)
        sms_sent = False
        code_filled = False
        if os.path.exists(sms_file):
            os.remove(sms_file)

        def douyin_verify(page, sms_file, sms_sent, code_filled):
            try:
                b = page.evaluate("document.body ? document.body.innerText.slice(0, 1500) : ''")
            except Exception:
                b = ''
            # 阶段1：点接收短信验证码
            if not sms_sent and '身份验证' in b and '短信验证码' in b:
                try:
                    page.locator('text=接收短信验证码').first.click(timeout=5000)
                    sms_sent = True
                    log.info('douyin sms sent')
                    time.sleep(2)
                except Exception as e:
                    log.warning('douyin sms click fail: %s', str(e)[:80])
            # 阶段2：读外部验证码文件填入
            if sms_sent and not code_filled and os.path.exists(sms_file):
                try:
                    code = open(sms_file, encoding='utf-8').read().strip()
                    if code:
                        log.info('douyin got code %s', code)
                        page.evaluate("""(val) => {
                            const ins = [...document.querySelectorAll('input')].filter(i => i.offsetParent !== null);
                            const t = ins.find(i => (i.getAttribute('placeholder')||'').includes('验证码')) || ins[0];
                            if (!t) return;
                            const s = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
                            s.call(t, val);
                            t.dispatchEvent(new Event('input', {bubbles: true}));
                            t.dispatchEvent(new Event('change', {bubbles: true}));
                        }""", code)
                        time.sleep(1)
                        for sel in ['text=确认', 'text=完成', 'button:has-text("验证")', 'text=提交']:
                            try:
                                loc = page.locator(sel).first
                                if loc.count() > 0:
                                    loc.click(timeout=4000)
                                    break
                            except Exception:
                                continue
                        code_filled = True
                        os.remove(sms_file)
                except Exception as e:
                    log.warning('douyin code fill err: %s', str(e)[:100])
            return sms_sent, code_filled

        # 轮询检测登录（最长 10 分钟，含短信验证等待）
        deadline = time.time() + 600
        last_qr_refresh = 0
        while time.time() < deadline:
            time.sleep(3)
            sms_sent, code_filled = douyin_verify(page, sms_file, sms_sent, code_filled)
            try:
                if is_logged_in(page):
                    try:
                        ctx.storage_state(path=os.path.join(PROFILE_ROOT, platform + '.json'))
                    except Exception:
                        pass
                    mark('state_%s' % platform, 'done')
                    notify_java(platform)
                    print('SCAN_OK')
                    ctx.close()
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
