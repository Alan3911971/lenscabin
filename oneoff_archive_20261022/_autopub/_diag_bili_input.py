# -*- coding: utf-8 -*-
"""B站上传：逐个尝试 3 个 file input，找出真正触发上传的那一个。"""
import os, sys, json
sys.path.insert(0, '/opt/lenscabin-ai-publisher')
os.environ['DISPLAY'] = ':99'
from playwright.sync_api import sync_playwright
import agents.browser_utils as bu

ARGS = ['--disable-blink-features=AutomationControlled', '--no-sandbox', '--disable-dev-shm-usage',
        '--disable-gpu', '--no-first-run', '--no-default-browser-check', '--disable-sync',
        '--disable-translate', '--disable-features=TranslateUI', '--disable-background-timer-throttling',
        '--disable-backgrounding-occluded-windows', '--disable-renderer-backgrounding',
        '--no-zygote', '--deny-permission-prompts']

VIDEO = '/opt/lenscabin/uploads/ai/videos/1/20261008/65d3b89d86c146dc953ec75a157134c0.mp4'
UD = '/opt/lenscabin-ai-publisher/profiles/bilibili_userdata'

pw = sync_playwright().start()
ctx = pw.chromium.launch_persistent_context(
    user_data_dir=UD, headless=False, executable_path=bu.CHROME_PATH, args=ARGS,
    viewport={'width': 1440, 'height': 900},
    user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36')
p = ctx.pages[0] if ctx.pages else ctx.new_page()
try:
    p.goto('https://member.bilibili.com/platform/upload/video/frame', timeout=60000)
    p.wait_for_timeout(9000)
    ins = p.locator('input[type=file]')
    n = ins.count()
    print('file input count = %d' % n)
    for i in range(n):
        try:
            el = ins.nth(i)
            info = el.evaluate("e => ({accept:(e.getAttribute('accept')||'').slice(0,30), style:(e.getAttribute('style')||'').slice(0,60), cls:(e.className||'').slice(0,30), outer:e.outerHTML.slice(0,120)})")
            print('  [%d] %s' % (i, json.dumps(info, ensure_ascii=False)[:300]))
        except Exception as e:
            print('  [%d] info fail %s' % (i, str(e)[:60]))

    # 逐个尝试（只试前两个，第 3 个是 .txt）
    for i in [0, 1]:
        try:
            p.locator('input[type=file]').nth(i).set_input_files(VIDEO, timeout=20000)
            print('  inject nth(%d) -> OK, 等待 25s 观察' % i)
            p.wait_for_timeout(25000)
            body = p.evaluate("() => (document.body.innerText||'').slice(0,220)")
            tas = p.evaluate("() => [...document.querySelectorAll('textarea')].map(t=>t.getAttribute('placeholder'))")
            print('    body=%s' % repr(body)[:260])
            print('    textarea=%s' % json.dumps(tas, ensure_ascii=False)[:200])
            if tas and any(tas):
                print('  >>> nth(%d) 是有效控件（标题框已出现）' % i)
                break
        except Exception as e:
            print('  inject nth(%d) FAIL %s' % (i, str(e)[:110]))
    p.screenshot(path='/tmp/diag_bili_input.png')
    print('SHOT /tmp/diag_bili_input.png')
except Exception as e:
    print('FAIL %s %s' % (type(e).__name__, str(e)[:180]))
try:
    ctx.close()
except Exception:
    pass
try:
    pw.stop()
except Exception:
    pass
