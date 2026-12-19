# -*- coding: utf-8 -*-
"""梨视频正确出码流程验证：等 societylogin 就绪 -> showLoginDiv() -> societylogin('WEIXIN') -> 找码"""
import json
import time
from playwright.sync_api import sync_playwright

UD = '/opt/lenscabin-ai-publisher/profiles/pear_userdata'
ARGS = ['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu',
        '--disable-features=ExternalProtocolDialog', '--no-zygote']


def dump_qr(page, tag):
    try:
        r = page.evaluate("""() => {
            const out = {iframes: [], imgs: [], text: (document.body?document.body.innerText:'').slice(0,200)};
            document.querySelectorAll('iframe').forEach(f => out.iframes.push((f.src||'').slice(0,140)));
            document.querySelectorAll('img').forEach(i => {
                const s = i.src || '';
                if ((i.width >= 100 && i.height >= 100) || /qr|code/i.test(s))
                    out.imgs.push({src: s.slice(0,120), w: i.width, h: i.height});
            });
            return out;
        }""")
        print('[%s] iframes=%s' % (tag, r['iframes'][:6]))
        print('[%s] imgs=%s' % (tag, json.dumps(r['imgs'][:8], ensure_ascii=False)))
        print('[%s] text=%s' % (tag, r['text'].replace('\n', ' | ')[:150]))
    except Exception as e:
        print('[%s] DUMP_ERR %s' % (tag, str(e)[:120]))


with sync_playwright() as p:
    ctx = p.chromium.launch_persistent_context(
        user_data_dir=UD, headless=False,
        executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
        args=ARGS, viewport={'width': 1280, 'height': 900})
    page = ctx.pages[0] if ctx.pages else ctx.new_page()
    page.goto('https://www.pearvideo.com/', timeout=60000, wait_until='load')
    # 等 societylogin 就绪（最多 25s）
    ready = False
    for i in range(25):
        try:
            if page.evaluate("typeof societylogin === 'function'"):
                ready = True
                print('societylogin ready after %ds' % i)
                break
        except Exception:
            pass
        time.sleep(1)
    print('ready =', ready)
    # 点「登录」弹层
    try:
        page.evaluate("showLoginDiv && showLoginDiv()")
        print('showLoginDiv called')
    except Exception as e:
        print('showLoginDiv err', str(e)[:100])
    time.sleep(3)
    dump_qr(page, 'after-showLoginDiv')
    # 选微信登录
    try:
        print('societylogin ->', page.evaluate("societylogin('WEIXIN')"))
    except Exception as e:
        print('societylogin err', str(e)[:160])
    time.sleep(10)
    dump_qr(page, 'after-wechat')
    try:
        page.screenshot(path='/tmp/_pear_probe2.png')
        print('SHOT /tmp/_pear_probe2.png')
    except Exception as e:
        print('SHOT_ERR', str(e)[:120])
    ctx.close()
print('DONE')
