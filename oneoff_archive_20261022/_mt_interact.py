# -*- coding: utf-8 -*-
"""验证 --no-zygote 下美团登录页交互是否可用（只填手机号+勾协议，不点发送验证码，避免真发短信）。"""
import os
import shutil

os.environ['DISPLAY'] = ':55'
from playwright.sync_api import sync_playwright

URL = 'https://czz.meituan.com/new/login'
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
ARGS = ['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu',
        '--disable-features=ExternalProtocolDialog', '--no-zygote']
UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0 Safari/537.36')
UD = '/tmp/_mt_interact_ud'
shutil.rmtree(UD, ignore_errors=True)

with sync_playwright() as p:
    ctx = p.chromium.launch_persistent_context(
        user_data_dir=UD, headless=False, executable_path=CHROME,
        args=ARGS, user_agent=UA, viewport={'width': 1280, 'height': 900})
    pg = ctx.pages[0] if ctx.pages else ctx.new_page()
    pg.goto(URL, wait_until='domcontentloaded', timeout=45000)
    pg.wait_for_timeout(5000)
    print('title =', pg.title())

    # 填手机号
    try:
        pg.fill('input[placeholder="请输入手机号"]', '13800000000')
        print('[1] 手机号填入 OK')
    except Exception as e:
        print('[1] 手机号填入 FAIL', str(e)[:120])
    # 勾协议
    try:
        n = pg.locator('input[type="checkbox"]').count()
        if n:
            pg.locator('input[type="checkbox"]').first.check()
            print('[2] 协议勾选 OK (共 %d 个 checkbox)' % n)
        else:
            print('[2] 未找到协议 checkbox')
    except Exception as e:
        print('[2] 协议勾选 FAIL', str(e)[:120])
    # 读回填值
    vals = pg.evaluate("""() => Array.from(document.querySelectorAll('input')).map(
        i => (i.type==='checkbox' ? (i.checked?'checked':'unchecked') : (i.value||'')))""")
    print('[3] 输入框回读 =', vals)
    # 找发送验证码按钮（只探测，不点）
    btns = pg.evaluate("""() => Array.from(document.querySelectorAll('button,div,span,a'))
        .map(b => (b.textContent||'').trim())
        .filter(t => t && t.length <= 8 && (t.indexOf('验证码')>=0 || t.indexOf('登录')>=0))
        .slice(0,6)""")
    print('[4] 相关按钮文案 =', btns)
    pg.screenshot(path='/tmp/_mt_ok.png')
    print('[5] 截图 /tmp/_mt_ok.png')
    ctx.close()
    print('MT_INTERACT_DONE')
