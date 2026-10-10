# -*- coding: utf-8 -*-
"""在服务端实测美团登录页「填手机号 → 勾协议 → 点发送验证码」之后会发生什么。

关键风险：如果点完发送弹出滑块 / 图形验证码，那「后台填手机号」这条路就不成立，
          得改回远程桌面人工操作。这一步必须实测，不能靠猜。
用一个格式合法的非真实号（13800138000，运营商保留测试号段）触发，观察页面反应。
"""
import os
import sys
import time

from playwright.sync_api import sync_playwright

URL = 'https://czz.meituan.com/new/login'
PHONE = os.environ.get('MT_PHONE', '13800138000')
PROFILE = '/opt/lenscabin-ai-publisher/profiles/_probe_mt_userdata'
SHOT = '/tmp/_probe_mt_%s.png'


def snap(page, tag):
    p = SHOT % tag
    try:
        page.screenshot(path=p)
        print('SHOT', tag, p)
    except Exception as e:
        print('SHOT FAIL', tag, str(e)[:80])


def dump(page, tag):
    try:
        b = page.evaluate("document.body ? document.body.innerText.slice(0, 1200) : ''")
    except Exception:
        b = ''
    print('---- body[%s] ----' % tag)
    print(b)
    # 风控特征词扫描
    hits = [w for w in ('滑块', '拼图', '图形验证码', '请完成', '拖动', '安全验证', '验证码已发送',
                        '已发送', '输入不正确', '频繁', '稍后再试', '风险')
            if w in (b or '')]
    print('RISK_HITS[%s] = %s' % (tag, hits))
    print('URL[%s] = %s' % (tag, page.url))
    return b


def main():
    with sync_playwright() as p:
        ctx = p.chromium.launch_persistent_context(
            user_data_dir=PROFILE,
            headless=False,
            executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
            args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
            user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
            viewport={'width': 1280, 'height': 900},
        )
        page = ctx.pages[0] if ctx.pages else ctx.new_page()
        page.goto(URL, timeout=45000)
        time.sleep(12)
        dump(page, 'init')
        snap(page, 'init')

        # 1) 填手机号
        try:
            inp = page.locator('input[placeholder*="手机号"]').first
            print('phone input count =', page.locator('input[placeholder*="手机号"]').count())
            inp.click(timeout=4000)
            inp.fill(PHONE, timeout=4000)
            print('filled phone', PHONE)
        except Exception as e:
            print('FILL PHONE FAIL', str(e)[:120])
        time.sleep(1)

        # 2) 勾协议（实测：不勾能不能发？先勾上，按真实用户流程走）
        try:
            cb = page.locator('#inputChecked').first
            print('checkbox count =', page.locator('#inputChecked').count())
            try:
                checked = cb.evaluate('el => el.checked')
            except Exception:
                checked = None
            print('checkbox checked before =', checked)
            if not checked:
                # 真实 checkbox 被自定义样式盖住，直接点 label 更稳
                try:
                    page.locator('#iloginUserConfirm').first.click(timeout=3000)
                except Exception as e:
                    print('click label fail', str(e)[:80])
                    cb.evaluate('el => el.click()')
            time.sleep(1)
            try:
                print('checkbox checked after =', cb.evaluate('el => el.checked'))
            except Exception:
                pass
        except Exception as e:
            print('CHECKBOX FAIL', str(e)[:120])

        # 3) 点发送验证码
        try:
            btn = page.locator('#sendCodeBtnText').first
            print('send btn count =', page.locator('#sendCodeBtnText').count())
            btn.click(timeout=5000)
            print('clicked send code')
        except Exception as e:
            print('CLICK SEND FAIL', str(e)[:120])
        time.sleep(5)
        dump(page, 'after_send')
        snap(page, 'after_send')

        # 4) 观察是否有验证码输入框 / 倒计时出现（说明短信真发了）
        try:
            code_in = page.locator('input[placeholder*="验证码"]').first
            print('code input count =', page.locator('input[placeholder*="验证码"]').count())
            print('code input visible =', code_in.is_visible())
        except Exception as e:
            print('CODE INPUT FAIL', str(e)[:120])
        try:
            print('send btn text now =', page.locator('#sendCodeBtnText').first.inner_text())
        except Exception as e:
            print('btn text fail', str(e)[:80])

        # 5) 再等 8 秒看有没有二次弹窗（滑块/图形码常常延迟出现）
        time.sleep(8)
        dump(page, 'final')
        snap(page, 'final')
        ctx.close()
    return 0


if __name__ == '__main__':
    sys.exit(main())
