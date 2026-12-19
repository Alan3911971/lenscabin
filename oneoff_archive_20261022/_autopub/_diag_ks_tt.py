# -*- coding: utf-8 -*-
"""诊断头条 502（重试 + 首页）与快手投稿页。"""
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

BASE = '/opt/lenscabin-ai-publisher/profiles'


def diag(tag, ud, url, wait=8000):
    pw = sync_playwright().start()
    try:
        ctx = pw.chromium.launch_persistent_context(
            user_data_dir=ud, headless=False, executable_path=bu.CHROME_PATH, args=ARGS,
            viewport={'width': 1440, 'height': 900},
            user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36')
        p = ctx.pages[0] if ctx.pages else ctx.new_page()
        resp = p.goto(url, timeout=60000)
        p.wait_for_timeout(wait)
        print('==== %s ====' % tag)
        print('  HTTP  : %s' % (resp.status if resp else '?'))
        print('  URL   : %s' % p.url[:100])
        print('  TITLE : %s' % p.title()[:60])
        body = p.evaluate("() => document.body ? document.body.innerText.slice(0,300) : ''")
        print('  BODY  : %s' % repr(body)[:400])
        ins = p.evaluate("() => [...document.querySelectorAll('input')].map((i,n)=>({n,type:i.type,accept:i.getAttribute('accept'),vis:!!(i.offsetParent||i.getClientRects().length)}))")
        print('  INPUTS: %s' % json.dumps(ins, ensure_ascii=False)[:600])
        btns = p.evaluate("() => [...document.querySelectorAll('button')].map(b=>(b.innerText||'').trim().slice(0,18)).filter(Boolean).slice(0,20)")
        print('  BTNS  : %s' % json.dumps(btns, ensure_ascii=False)[:500])
        p.screenshot(path='/tmp/diag_%s.png' % tag)
        print('  SHOT  : /tmp/diag_%s.png' % tag)
        ctx.close()
    except Exception as e:
        print('==== %s ==== FAIL %s %s' % (tag, type(e).__name__, str(e)[:170]))
    try:
        pw.stop()
    except Exception:
        pass


diag('tt_upload', os.path.join(BASE, 'toutiao_userdata'), 'https://mp.toutiao.com/upload_media')
diag('tt_home', os.path.join(BASE, 'toutiao_userdata'), 'https://mp.toutiao.com/')
diag('kuaishou', os.path.join(BASE, 'kuaishou_userdata'), 'https://cp.kuaishou.com/article/publish/video')
