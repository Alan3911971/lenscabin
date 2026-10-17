# -*- coding: utf-8 -*-
"""B站：上传成功后 dump 完整表单（标题框/简介/声明/存草稿/投稿按钮）。
头条：验证新入口 /profile_v4/xigua/upload-video 是否有 file input。"""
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
BASE = '/opt/lenscabin-ai-publisher/profiles'


def ctx_of(pw, ud):
    return pw.chromium.launch_persistent_context(
        user_data_dir=ud, headless=False, executable_path=bu.CHROME_PATH, args=ARGS,
        viewport={'width': 1440, 'height': 900},
        user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36')


def bili():
    pw = sync_playwright().start()
    try:
        ctx = ctx_of(pw, os.path.join(BASE, 'bilibili_userdata'))
        p = ctx.pages[0] if ctx.pages else ctx.new_page()
        p.goto('https://member.bilibili.com/platform/upload/video/frame', timeout=60000)
        p.wait_for_timeout(9000)
        p.locator('input[type=file]').nth(0).set_input_files(VIDEO, timeout=60000)
        p.wait_for_timeout(32000)
        print('==== bili 表单 ====')
        ins = p.evaluate("() => [...document.querySelectorAll('input')].map((i,n)=>({n,type:i.type,ph:i.getAttribute('placeholder'),cls:(i.className||'').slice(0,30),vis:!!(i.offsetParent||i.getClientRects().length)}))")
        print('  INPUTS: %s' % json.dumps([x for x in ins if x['type'] != 'file'], ensure_ascii=False)[:900])
        tas = p.evaluate("() => [...document.querySelectorAll('textarea')].map((t,n)=>({n,ph:t.getAttribute('placeholder'),cls:(t.className||'').slice(0,26)}))")
        print('  TEXTAREA: %s' % json.dumps(tas, ensure_ascii=False)[:400])
        ce = p.evaluate("() => [...document.querySelectorAll('[contenteditable]')].map((e,n)=>({n,tag:e.tagName,cls:(e.className||'').slice(0,26),dp:e.getAttribute('data-placeholder')||''})).slice(0,8)")
        print('  EDITABLE: %s' % json.dumps(ce, ensure_ascii=False)[:500])
        # 关键按钮/文本
        hits = p.evaluate("""() => {
            const want = ['存草稿','立即投稿','发布','一键填写','创作声明','自制','转载'];
            const out = [];
            document.querySelectorAll('button,span,div,a').forEach(e => {
                const t = (e.innerText||'').trim();
                if (t && t.length <= 8 && want.some(w => t === w)) {
                    out.push({tag:e.tagName, t:t, cls:(e.className||'').slice(0,26), vis:!!(e.offsetParent||e.getClientRects().length)});
                }
            });
            return out.slice(0, 25);
        }""")
        print('  BTNHITS: %s' % json.dumps(hits, ensure_ascii=False)[:900])
        p.screenshot(path='/tmp/diag_bili_form.png', full_page=False)
        print('  SHOT: /tmp/diag_bili_form.png')
        ctx.close()
    except Exception as e:
        print('==== bili ==== FAIL %s %s' % (type(e).__name__, str(e)[:170]))
    try:
        pw.stop()
    except Exception:
        pass


def tt():
    pw = sync_playwright().start()
    try:
        ctx = ctx_of(pw, os.path.join(BASE, 'toutiao_userdata'))
        p = ctx.pages[0] if ctx.pages else ctx.new_page()
        r = p.goto('https://mp.toutiao.com/profile_v4/xigua/upload-video', timeout=60000)
        p.wait_for_timeout(12000)
        print('==== toutiao 新入口 ====')
        print('  HTTP=%s URL=%s' % ((r.status if r else '?'), p.url[:90]))
        body = p.evaluate("() => (document.body.innerText||'').slice(0,200)")
        print('  BODY: %s' % repr(body)[:240])
        ins = p.evaluate("() => [...document.querySelectorAll('input')].map((i,n)=>({n,type:i.type,accept:(i.getAttribute('accept')||'').slice(0,22),ph:i.getAttribute('placeholder'),vis:!!(i.offsetParent||i.getClientRects().length)}))")
        print('  INPUTS: %s' % json.dumps(ins, ensure_ascii=False)[:900])
        p.screenshot(path='/tmp/diag_tt_new.png')
        print('  SHOT: /tmp/diag_tt_new.png')
        ctx.close()
    except Exception as e:
        print('==== toutiao ==== FAIL %s %s' % (type(e).__name__, str(e)[:170]))
    try:
        pw.stop()
    except Exception:
        pass


bili()
tt()
