# -*- coding: utf-8 -*-
"""B站上传：验证 file_chooser 方式（点「上传视频」按钮 -> 接管文件框）。"""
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
    p.wait_for_timeout(7000)
    # 先关掉可能挡住页面的「知道了」提示
    for sel in ['text=知道了', 'text=我知道了']:
        try:
            loc = p.locator(sel).first
            if loc.count() > 0 and loc.is_visible():
                loc.click(timeout=3000)
                print('  已关闭提示: %s' % sel)
                p.wait_for_timeout(1000)
                break
        except Exception:
            pass

    ok = False
    # 方式1：捕获文件选择框（点「上传视频」按钮）
    try:
        with p.expect_file_chooser(timeout=20000) as fc:
            p.locator('button:has-text("上传视频")').first.click(timeout=8000)
        fc.value.set_files(VIDEO)
        ok = True
        print('  file_chooser 方式 OK')
    except Exception as e:
        print('  file_chooser FAIL: %s' % str(e)[:150])
        # 方式2：点上传区域
        try:
            with p.expect_file_chooser(timeout=15000) as fc:
                p.locator('text=点击上传或将视频拖拽到此区域').first.click(timeout=8000)
            fc.value.set_files(VIDEO)
            ok = True
            print('  file_chooser(区域) 方式 OK')
        except Exception as e2:
            print('  file_chooser(区域) FAIL: %s' % str(e2)[:150])

    p.wait_for_timeout(30000)
    print('  injected=%s URL=%s' % (ok, p.url[:90]))
    ins = p.evaluate("() => [...document.querySelectorAll('input')].map((i,n)=>({n,type:i.type,accept:(i.getAttribute('accept')||'').slice(0,25),ph:i.getAttribute('placeholder'),vis:!!(i.offsetParent||i.getClientRects().length)}))")
    print('  INPUTS: %s' % json.dumps(ins, ensure_ascii=False)[:800])
    tas = p.evaluate("() => [...document.querySelectorAll('textarea')].map((i,n)=>({n,ph:i.getAttribute('placeholder')}))")
    print('  TEXTAREA: %s' % json.dumps(tas, ensure_ascii=False)[:300])
    ce = p.evaluate("() => [...document.querySelectorAll('[contenteditable]')].map((e,n)=>({n,tag:e.tagName,cls:(e.className||'').slice(0,26),ph:e.getAttribute('data-placeholder')||''})).slice(0,6)")
    print('  EDITABLE: %s' % json.dumps(ce, ensure_ascii=False)[:400])
    btns = p.evaluate("() => [...document.querySelectorAll('button')].map(b=>(b.innerText||'').trim().slice(0,18)).filter(Boolean).slice(0,30)")
    print('  BTNS  : %s' % json.dumps(btns, ensure_ascii=False)[:700])
    p.screenshot(path='/tmp/diag_bili_chooser.png')
    print('  SHOT  : /tmp/diag_bili_chooser.png')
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
