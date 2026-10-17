# -*- coding: utf-8 -*-
"""深度诊断：
1) B站：真实注入视频后 dump 标题框/简介/按钮的真实选择器；
2) 头条：dump 首页所有链接，定位新的「发布视频」入口。
"""
import os, sys, json, glob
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
VIDEO = '/opt/lenscabin/uploads/ai/videos/1/20261008/65d3b89d86c146dc953ec75a157134c0.mp4'


def open_ctx(pw, ud):
    return pw.chromium.launch_persistent_context(
        user_data_dir=ud, headless=False, executable_path=bu.CHROME_PATH, args=ARGS,
        viewport={'width': 1440, 'height': 900},
        user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36')


def bili_deep():
    pw = sync_playwright().start()
    try:
        ctx = open_ctx(pw, os.path.join(BASE, 'bilibili_userdata'))
        p = ctx.pages[0] if ctx.pages else ctx.new_page()
        p.goto('https://member.bilibili.com/platform/upload/video/frame', timeout=60000)
        p.wait_for_timeout(6000)
        finputs = p.locator('input[type=file][accept*="mp4"]')
        target = None
        for i in range(finputs.count()):
            try:
                if finputs.nth(i).is_visible():
                    target = finputs.nth(i)
                    break
            except Exception:
                continue
        if target is None:
            target = finputs.first
        print('==== bili: 注入视频 ====')
        if not os.path.exists(VIDEO):
            cands = glob.glob('/opt/lenscabin/uploads/ai/videos/**/*.mp4', recursive=True)
            print('  VIDEO 不存在，候选:', cands[:3])
            raise RuntimeError('no video')
        target.set_input_files(VIDEO, timeout=60000)
        print('  injected OK')
        p.wait_for_timeout(25000)
        print('  URL   : %s' % p.url[:90])
        ins = p.evaluate("() => [...document.querySelectorAll('input')].map((i,n)=>({n,type:i.type,ph:i.getAttribute('placeholder'),id:i.id,cls:(i.className||'').slice(0,28),vis:!!(i.offsetParent||i.getClientRects().length)}))")
        print('  INPUTS: %s' % json.dumps(ins, ensure_ascii=False)[:1200])
        tas = p.evaluate("() => [...document.querySelectorAll('textarea')].map((i,n)=>({n,ph:i.getAttribute('placeholder'),cls:(i.className||'').slice(0,28)}))")
        print('  TEXTAREA: %s' % json.dumps(tas, ensure_ascii=False)[:400])
        ce = p.evaluate("() => [...document.querySelectorAll('[contenteditable]')].map((e,n)=>({n,tag:e.tagName,cls:(e.className||'').slice(0,30),ph:e.getAttribute('data-placeholder')||''})).slice(0,8)")
        print('  EDITABLE: %s' % json.dumps(ce, ensure_ascii=False)[:500])
        btns = p.evaluate("() => [...document.querySelectorAll('button')].map(b=>(b.innerText||'').trim().slice(0,20)).filter(Boolean).slice(0,30)")
        print('  BTNS  : %s' % json.dumps(btns, ensure_ascii=False)[:700])
        p.screenshot(path='/tmp/diag_bili_deep.png')
        print('  SHOT  : /tmp/diag_bili_deep.png')
        ctx.close()
    except Exception as e:
        print('==== bili ==== FAIL %s %s' % (type(e).__name__, str(e)[:170]))
    try:
        pw.stop()
    except Exception:
        pass


def toutiao_links():
    pw = sync_playwright().start()
    try:
        ctx = open_ctx(pw, os.path.join(BASE, 'toutiao_userdata'))
        p = ctx.pages[0] if ctx.pages else ctx.new_page()
        p.goto('https://mp.toutiao.com/', timeout=60000)
        p.wait_for_timeout(8000)
        print('==== toutiao 首页链接 ====')
        print('  URL   : %s' % p.url[:90])
        links = p.evaluate("""() => [...document.querySelectorAll('a')].map(a=>({t:(a.innerText||'').trim().slice(0,16),h:a.getAttribute('href')})).filter(x=>x.h && (x.h.indexOf('upload')>=0 || x.h.indexOf('creation')>=0 || x.h.indexOf('publish')>=0 || x.t.indexOf('发布')>=0 || x.t.indexOf('视频')>=0)).slice(0,25)""")
        print('  LINKS : %s' % json.dumps(links, ensure_ascii=False)[:1200])
        # 尝试常见新入口
        for u in ['https://mp.toutiao.com/profile_v4/creation/video',
                  'https://mp.toutiao.com/profile_v4/creation',
                  'https://mp.toutiao.com/creation/video']:
            try:
                r = p.goto(u, timeout=30000)
                p.wait_for_timeout(4000)
                n_in = p.evaluate("() => document.querySelectorAll('input[type=file]').length")
                print('  TRY %s -> HTTP=%s nfile=%s url=%s' % (u.split('/')[-1], (r.status if r else '?'), n_in, p.url[:70]))
            except Exception as e:
                print('  TRY %s -> FAIL %s' % (u.split('/')[-1], str(e)[:60]))
        p.screenshot(path='/tmp/diag_tt_links.png')
        ctx.close()
    except Exception as e:
        print('==== toutiao ==== FAIL %s %s' % (type(e).__name__, str(e)[:170]))
    try:
        pw.stop()
    except Exception:
        pass


bili_deep()
toutiao_links()
