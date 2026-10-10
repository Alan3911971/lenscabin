# -*- coding: utf-8 -*-
"""梨视频第三轮：点开首页登录浮层，看里面有哪些登录方式；
   重点实测微信/QQ 第三方授权会不会跳到带二维码的授权页（跳过去就说明扫码绑定可行）。"""
import sys
import time

from playwright.sync_api import sync_playwright

HOME = 'https://www.pearvideo.com/'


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


def dump_float(page, tag):
    """把登录浮层的可见结构抠出来（浮层常在 #loginDiv / .loginBox 之类的容器里）"""
    info = page.evaluate("""() => {
        const vis = el => { const r = el.getBoundingClientRect();
            return r.width > 40 && r.height > 40 && getComputedStyle(el).display !== 'none'; };
        const boxes = [...document.querySelectorAll('div,section,aside')].filter(vis)
            .filter(el => /login|loginBox|pop|modal|mask/i.test(el.className || '') || /login/i.test(el.id || ''));
        const out = [];
        boxes.slice(0, 6).forEach(el => {
            out.push({ cls: (el.className||'').slice(0,60), id: el.id,
                       text: (el.innerText||'').slice(0,300) });
        });
        return out;
    }""")
    print('---- FLOAT[%s] ----' % tag)
    for it in info:
        print('  cls=%s id=%s' % (it.get('cls'), it.get('id')))
        print('  text=%s' % (it.get('text') or '').replace('\n', ' | '))
    # 浮层里的输入控件
    ins = page.evaluate("""() => [...document.querySelectorAll('input')]
        .filter(i => i.offsetParent !== null)
        .map(i => ({ph: i.getAttribute('placeholder')||'', type: i.type,
                    name: i.getAttribute('name')||'', max: i.maxLength}))""")
    print('  INPUTS[%s] = %s' % (tag, ins))
    # 社会团体登录入口
    soc = page.evaluate("""() => [...document.querySelectorAll('[onclick*="societylogin"]')]
        .map(el => ({onclick: el.getAttribute('onclick'), tag: el.tagName,
                     cls: (el.className||'').slice(0,50)}))""")
    print('  SOCIAL[%s] = %s' % (tag, soc))


def shot(page, tag):
    sp = '/tmp/_probe_pear3_%s.png' % tag
    try:
        page.screenshot(path=sp)
        print('  DECODE[%s] = %s' % (tag, (decode(sp) or None)))
    except Exception as e:
        print('  SHOT FAIL', str(e)[:60])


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
        page.goto(HOME, timeout=45000)
        time.sleep(8)

        # 1) 点首页「登录」
        clicked = False
        for sel in ['text=登录', 'a:has-text("登录")', '[onclick*="showLogin"]']:
            try:
                loc = page.locator(sel).first
                if loc.count() > 0 and loc.is_visible():
                    loc.click(timeout=4000)
                    clicked = True
                    print('CLICKED login via %s' % sel)
                    break
            except Exception as e:
                print('click fail[%s] %s' % (sel, str(e)[:60]))
        if not clicked:
            try:
                page.evaluate("if (typeof showLoginDiv === 'function') showLoginDiv();")
                print('called showLoginDiv()')
            except Exception as e:
                print('showLoginDiv fail', str(e)[:60])
        time.sleep(4)
        dump_float(page, 'after_login_click')
        shot(page, 'after_login_click')

        # 2) 走微信第三方登录
        try:
            page.evaluate("if (typeof societylogin === 'function') societylogin('WEIXIN');")
            print('called societylogin(WEIXIN)')
        except Exception as e:
            print('societylogin fail', str(e)[:80])
        time.sleep(8)
        print('URL_AFTER_WEIXIN =', page.url)
        print('TITLE_AFTER_WEIXIN =', page.title())
        try:
            b = page.evaluate("document.body ? document.body.innerText.slice(0,600) : ''")
            print('BODY_AFTER_WEIXIN =', b)
        except Exception:
            pass
        for s in ['canvas', 'img[src*="qr" i]', '[class*="qrcode" i]', 'iframe']:
            try:
                c = page.locator(s).count()
            except Exception:
                c = -1
            if c:
                print('  DOM[wx] %-24s count=%d' % (s, c))
        shot(page, 'after_weixin')

        # 3) 如果没跳走，换个思路：直接找浮层里的微信图标点
        if 'weixin' not in page.url and 'qq.com' not in page.url:
            try:
                loc = page.locator('[onclick*="societylogin(\'WEIXIN\')"]').first
                if loc.count() > 0:
                    loc.click(timeout=4000)
                    time.sleep(8)
                    print('URL_AFTER_WEIXIN2 =', page.url)
                    shot(page, 'after_weixin2')
            except Exception as e:
                print('weixin icon click fail', str(e)[:80])
        ctx.close()
    return 0


if __name__ == '__main__':
    sys.exit(main())
