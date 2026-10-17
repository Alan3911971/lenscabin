# -*- coding: utf-8 -*-
"""快手主号：关掉「继续编辑」弹窗 -> 上传 -> dump 发布按钮真实选择器。"""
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
UD = '/opt/lenscabin-ai-publisher/profiles/kuaishou_userdata'

pw = sync_playwright().start()
ctx = pw.chromium.launch_persistent_context(
    user_data_dir=UD, headless=False, executable_path=bu.CHROME_PATH, args=ARGS,
    viewport={'width': 1440, 'height': 900},
    user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36')
p = ctx.pages[0] if ctx.pages else ctx.new_page()
try:
    p.goto('https://cp.kuaishou.com/article/publish/video', timeout=60000)
    p.wait_for_timeout(6000)
    print('==== 快手主号 ====')
    print('  URL=%s TITLE=%s' % (p.url[:80], p.title()[:30]))
    # 关掉「还有上次未发布的视频，是否继续编辑？」
    for sel in ['button:has-text("放弃")', 'text=放弃']:
        try:
            loc = p.locator(sel).first
            if loc.count() > 0 and loc.is_visible():
                loc.click(timeout=4000)
                print('  已点「放弃」关闭续编弹窗 (%s)' % sel)
                p.wait_for_timeout(2000)
                break
        except Exception:
            continue
    # 上传
    try:
        fi = p.locator('input[type=file]').first
        fi.wait_for(state='attached', timeout=30000)
        fi.set_input_files(VIDEO, timeout=60000)
        print('  视频已注入')
    except Exception as e:
        print('  注入失败: %s' % str(e)[:120])
    p.wait_for_timeout(70000)
    body = p.evaluate("() => (document.body.innerText||'').slice(0,300)")
    print('  BODY: %s' % repr(body)[:340])
    btns = p.evaluate("() => [...document.querySelectorAll('button')].map((b,n)=>({n,t:(b.innerText||'').trim().slice(0,14),cls:(b.className||'').slice(0,28),vis:!!(b.offsetParent||b.getClientRects().length)})).filter(x=>x.t).slice(0,30)")
    print('  BTNS: %s' % json.dumps(btns, ensure_ascii=False)[:1100])
    hits = p.evaluate("""() => {
        const out = [];
        document.querySelectorAll('button,div,span,a').forEach(e => {
            const t=(e.innerText||'').trim();
            if (t && t.length<=6 && (t.indexOf('发布')>=0)) out.push({tag:e.tagName,t:t,cls:(e.className||'').slice(0,26),vis:!!(e.offsetParent||e.getClientRects().length)});
        });
        return out.slice(0,15);
    }""")
    print('  HITS: %s' % json.dumps(hits, ensure_ascii=False)[:800])
    p.screenshot(path='/tmp/diag_ks_final.png')
    print('  SHOT: /tmp/diag_ks_final.png')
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
