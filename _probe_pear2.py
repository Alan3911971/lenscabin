# -*- coding: utf-8 -*-
"""梨视频第二轮：先把首页所有登录相关链接的 href 抠出来，再逐个进登录页实测有没有真二维码。"""
import sys
import time

from playwright.sync_api import sync_playwright

HOME = 'https://www.pearvideo.com/'
USER_URL = 'https://www.pearvideo.com/web/v1/tag_9589'


def decode(path):
    try:
        import cv2
        img = cv2.imread(path)
        if img is None:
            return None
        d, _, _ = cv2.QRCodeDetector().detectAndDecode(img)
        return d or None
    except Exception:
        return None


def main():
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

        # ---- 用户给的入口到底是什么 ----
        try:
            page.goto(USER_URL, timeout=45000)
            time.sleep(8)
            print('USER_URL_TITLE =', page.title())
            print('USER_URL_NOW   =', page.url)
            b = page.evaluate("document.body ? document.body.innerText.slice(0,300) : ''")
            print('USER_URL_BODY  =', b)
        except Exception as e:
            print('USER_URL FAIL', str(e)[:100])

        # ---- 首页登录链接 ----
        page.goto(HOME, timeout=45000)
        time.sleep(8)
        links = page.evaluate("""() => {
            const out = [];
            document.querySelectorAll('a').forEach(a => {
                const t = (a.innerText||'').trim();
                const h = a.getAttribute('href')||'';
                if (/登录|注册|login|signin|passport/i.test(t + ' ' + h)) {
                    out.push({text: t.slice(0,20), href: h});
                }
            });
            return out;
        }""")
        print('LOGIN_LINKS =', links)

        cands = []
        for it in links:
            h = it.get('href') or ''
            if h.startswith('http'):
                cands.append(h)
            elif h.startswith('/'):
                cands.append('https://www.pearvideo.com' + h)
        # 去重保序
        seen = set()
        cands = [c for c in cands if not (c in seen or seen.add(c))]
        if not cands:
            cands = ['https://www.pearvideo.com/user/login',
                     'https://www.pearvideo.com/login',
                     'https://passport.pearvideo.com/']
        print('CANDIDATES =', cands)

        for i, u in enumerate(cands[:4]):
            tag = 'login%d' % i
            try:
                page.goto(u, timeout=30000)
            except Exception as e:
                print('GOTO FAIL[%s] %s %s' % (tag, u, str(e)[:80]))
                continue
            time.sleep(7)
            try:
                b = page.evaluate("document.body ? document.body.innerText.slice(0,900) : ''")
            except Exception:
                b = ''
            print('==== [%s] %s' % (tag, u))
            print('URL_NOW =', page.url)
            print('TITLE   =', page.title())
            print('BODY    =', b)
            # DOM 线索
            for s in ['canvas', 'img[src*="qr" i]', '[class*="qrcode" i]', '[class*="qr" i]',
                      'input[placeholder*="手机号"]', 'input[placeholder*="验证"]',
                      'text=扫码登录', 'text=短信登录', 'text=密码登录']:
                try:
                    c = page.locator(s).count()
                except Exception:
                    c = -1
                if c:
                    print('  DOM[%s] %-32s count=%d' % (tag, s, c))
            # 整页 cv2 解码（唯一可信判据）
            sp = '/tmp/_probe_pear_%s.png' % tag
            try:
                page.screenshot(path=sp)
                d = decode(sp)
                print('  DECODE[%s] = %s' % (tag, (d[:100] if d else None)))
            except Exception as e:
                print('  SHOT FAIL', str(e)[:60])
        ctx.close()
    return 0


if __name__ == '__main__':
    sys.exit(main())
