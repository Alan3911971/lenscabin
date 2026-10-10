# -*- coding: utf-8 -*-
"""梨视频（pearvideo.com）登录入口探测。

要回答三个问题，全部必须实测，不能靠猜：
  1) 用户给的 https://www.pearvideo.com/web/v1/tag_9589 到底是什么页（首页？标签页？）
  2) 页面上有没有「登录」入口，点进去是什么
  3) 登录页有没有**真二维码**（必须 cv2 解码出 URL 才算，DOM 里有 img/canvas 不算——
     大众点评就是被首页 App 下载二维码骗过一次，判成"能扫码"结果根本不是登录码）
"""
import sys
import time

from playwright.sync_api import sync_playwright

URLS = [
    ('user_url', 'https://www.pearvideo.com/web/v1/tag_9589'),
    ('home', 'https://www.pearvideo.com/'),
]
SHOT = '/tmp/_probe_pear_%s.png'


def has_cv2():
    try:
        import cv2  # noqa
        return True
    except Exception:
        return False


def decode(path):
    """离线解码二维码，解不出返回 None（防止把插画/首页大图当二维码）"""
    try:
        import cv2
        img = cv2.imread(path)
        if img is None:
            return None
        data, _, _ = cv2.QRCodeDetector().detectAndDecode(img)
        return data or None
    except Exception as e:
        print('DECODE ERR', str(e)[:80])
        return None


def dump(page, tag):
    try:
        b = page.evaluate("document.body ? document.body.innerText.slice(0, 1500) : ''")
    except Exception:
        b = ''
    print('======== body[%s] ========' % tag)
    print(b)
    print('URL[%s] = %s' % (tag, page.url))
    print('TITLE[%s] = %s' % (tag, page.title()))
    return b


def scan_dom_qr(page, tag):
    """列出页面上所有疑似二维码的容器（只是线索，最终以 cv2 解码为准）"""
    sels = ['canvas', 'img[src*="qr" i]', 'img[src*="QR" i]',
            '[class*="qrcode" i]', '[class*="qr-code" i]', '[class*="qr_" i]',
            '[id*="qr" i]', 'iframe[src*="login" i]']
    for s in sels:
        try:
            c = page.locator(s).count()
        except Exception:
            c = -1
        if c:
            print('DOM[%s] %-28s count=%d' % (tag, s, c))
    # 登录入口
    for s in ['text=登录', 'a[href*="login" i]', '[class*="login" i]', '[id*="login" i]']:
        try:
            c = page.locator(s).count()
        except Exception:
            c = -1
        if c:
            print('LOGIN[%s] %-28s count=%d' % (tag, s, c))


def shot_and_decode(page, tag):
    p = SHOT % tag
    try:
        page.screenshot(path=p)
    except Exception as e:
        print('SHOT FAIL', tag, str(e)[:60])
        return
    d = decode(p) if has_cv2() else None
    print('SHOT[%s] %s  -> cv2 decode = %s' % (tag, p, (d[:80] if d else None)))


def main():
    print('cv2 available =', has_cv2())
    with sync_playwright() as p:
        ctx = p.chromium.launch_persistent_context(
            user_data_dir='/opt/lenscabin-ai-publisher/profiles/_probe_pear_userdata',
            headless=False,
            executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
            args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
            user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
            viewport={'width': 1280, 'height': 900},
        )
        page = ctx.pages[0] if ctx.pages else ctx.new_page()
        for tag, url in URLS:
            try:
                page.goto(url, timeout=45000)
            except Exception as e:
                print('GOTO FAIL[%s] %s' % (tag, str(e)[:100]))
                continue
            time.sleep(10)
            dump(page, tag)
            scan_dom_qr(page, tag)
            shot_and_decode(page, tag)

        # 尝试点「登录」看会不会出登录框
        for sel in ['text=登录', 'a[href*="login" i]', '[class*="login" i]']:
            try:
                loc = page.locator(sel).first
                if loc.count() > 0 and loc.is_visible():
                    loc.click(timeout=4000)
                    time.sleep(6)
                    print('CLICKED login via %s' % sel)
                    dump(page, 'after_login_click')
                    scan_dom_qr(page, 'after_login_click')
                    shot_and_decode(page, 'after_login_click')
                    break
            except Exception as e:
                print('click fail[%s] %s' % (sel, str(e)[:70]))
        ctx.close()
    return 0


if __name__ == '__main__':
    sys.exit(main())
