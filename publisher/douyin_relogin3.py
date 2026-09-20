# -*- coding: utf-8 -*-
"""抖音登录交互会话 v3：
扫码 → 身份验证弹窗 → 点接收短信验证码 → 读取 /tmp/douyin_sms_code.txt → 填入 → 保存 storage_state
"""
import os
import time

from playwright.sync_api import sync_playwright

BASE = '/opt/lenscabin-ai-publisher'
PROF = os.path.join(BASE, 'profiles', '抖音.json')
QR_PATH = '/opt/lenscabin/uploads/ai/qr/douyin_login.png'
CODE_FILE = '/tmp/douyin_sms_code.txt'

CREATOR_MARKS = ['上传视频', '发布作品', '作品管理', '内容管理', '创作者服务中心', '数据概览', '创作灵感']


def is_login_page(page):
    try:
        b = page.evaluate("document.body ? document.body.innerText.slice(0, 1200) : ''")
    except Exception:
        b = ''
    return any(k in b for k in ['扫码登录', '验证码登录', '密码登录', '身份验证'])


def screenshot(page):
    try:
        page.screenshot(path=QR_PATH)
    except Exception:
        pass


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
    # 强制扫码 tab
    try:
        page.locator('text=扫码登录').first.click(timeout=6000)
        print('SWITCHED_SCAN_TAB', flush=True)
        time.sleep(3)
    except Exception as e:
        print('SCAN_TAB_FAIL:', str(e)[:80], flush=True)

    sms_sent = False
    code_entered = False
    saved = False
    if os.path.exists(CODE_FILE):
        os.remove(CODE_FILE)

    for i in range(1000):  # 最长 50 分钟
        page.wait_for_timeout(3000)
        try:
            b = page.evaluate("document.body ? document.body.innerText.slice(0, 1500) : ''")
            u = page.url
        except Exception:
            b, u = '', ''
        screenshot(page)

        # 阶段1：检测身份验证弹窗 → 点接收短信验证码
        if not sms_sent and '身份验证' in b and '短信验证码' in b:
            try:
                page.locator('text=接收短信验证码').first.click(timeout=5000)
                sms_sent = True
                print('SMS_SENT (已点接收短信验证码)', flush=True)
                time.sleep(2)
            except Exception as e:
                print('SMS_SEND_FAIL:', str(e)[:80], flush=True)

        # 阶段2：等待外部验证码文件
        if sms_sent and not code_entered and os.path.exists(CODE_FILE):
            try:
                code = open(CODE_FILE).read().strip()
                if code:
                    print('GOT_CODE:', code, flush=True)
                    # 找验证码输入框填入
                    ok = page.evaluate("""(val) => {
                        const ins = [...document.querySelectorAll('input')].filter(i => i.offsetParent !== null);
                        const target = ins.find(i => (i.getAttribute('placeholder')||'').includes('验证码')) || ins[0];
                        if (!target) return 'no-input';
                        const proto = HTMLInputElement.prototype;
                        const setter = Object.getOwnPropertyDescriptor(proto, 'value').set;
                        setter.call(target, val);
                        target.dispatchEvent(new Event('input', {bubbles: true}));
                        target.dispatchEvent(new Event('change', {bubbles: true}));
                        target.dispatchEvent(new Event('blur', {bubbles: true}));
                        return 'filled';
                    }""", code)
                    print('FILL_RESULT:', ok, flush=True)
                    code_entered = True
                    time.sleep(2)
                    # 点确认/登录按钮
                    for sel in ['text=确认', 'text=完成', 'button:has-text("验证")', 'text=提交']:
                        try:
                            loc = page.locator(sel).first
                            if loc.count() > 0:
                                loc.click(timeout=5000)
                                print('CLICKED:', sel, flush=True)
                                break
                        except Exception:
                            continue
                    os.remove(CODE_FILE)
            except Exception as e:
                print('CODE_PROCESS_ERR:', str(e)[:100], flush=True)

        # 阶段3：检测登录成功（创作中心特征）
        if not saved and not is_login_page(page) and any(m in b for m in CREATOR_MARKS):
            time.sleep(6)
            try:
                ctx.storage_state(path=PROF)
                print('STORAGE_SAVED:', os.path.getsize(PROF), flush=True)
            except Exception as e:
                print('SAVE_ERR:', str(e)[:100], flush=True)
            print('LOGIN_SUCCESS url=', u, flush=True)
            screenshot(page)
            saved = True
            break

        if i % 3 == 0:
            print(f'[t+{(i+1)*3}s] waiting sms_sent={sms_sent} code_entered={code_entered}', flush=True)

    print('SESSION_END saved=', saved, flush=True)
    browser.close()
