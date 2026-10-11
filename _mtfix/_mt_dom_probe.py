# -*- coding: utf-8 -*-
"""把美团登录/核实页的 DOM 结构扒下来，确认要填的输入框与按钮（供脚本 page.fill 用，绕开中文键盘）"""
import os, json, time
os.environ['DISPLAY'] = ':55'
from playwright.sync_api import sync_playwright

UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36'

with sync_playwright() as p:
    ctx = p.chromium.launch_persistent_context(
        user_data_dir='/opt/lenscabin-ai-publisher/profiles/meituan_userdata__domprobe',
        headless=False,
        executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
        args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu',
              '--disable-features=ExternalProtocolDialog', '--no-zygote'],
        user_agent=UA,
        viewport={'width': 1280, 'height': 900})
    page = ctx.pages[0] if ctx.pages else ctx.new_page()
    try:
        page.goto('https://czz.meituan.com/new/login', timeout=45000, wait_until='domcontentloaded')
    except Exception as e:
        print('goto warn', str(e)[:120])
    time.sleep(12)
    print('URL =', page.url)
    print('TITLE =', page.title())
    print('FRAMES =', [f.url for f in page.frames])
    js = """() => {
      const all=(s)=>Array.from(document.querySelectorAll(s));
      const info=(e)=>({tag:e.tagName, type:e.type||'', name:e.name||'', id:e.id||'',
        ph:e.placeholder||'', val:(e.value||'').slice(0,40), readOnly:e.readOnly,
        cls:(e.className||'').toString().slice(0,70), txt:(e.innerText||'').trim().slice(0,30)});
      const dump=(root)=>({
        inputs: Array.from(root.querySelectorAll('input,textarea')).map(info),
        buttons: Array.from(root.querySelectorAll('button,a[role=button],[class*=btn],[class*=Btn]')).map(info)
      });
      const res={body:(document.body?document.body.innerText:'').slice(0,700), top:dump(document)};
      res.frames=(window.frames? [] : []);
      return res;
    }"""
    out = page.evaluate(js)
    print(json.dumps(out, ensure_ascii=False, indent=1)[:4500])
    # 也看看 iframe 内部
    for f in page.frames:
        if f == page.main_frame:
            continue
        try:
            o = f.evaluate(js)
            print('--- FRAME', f.url)
            print(json.dumps(o, ensure_ascii=False, indent=1)[:2500])
        except Exception as e:
            print('frame err', str(e)[:100])
    page.screenshot(path='/tmp/_mt_dom.png')
    ctx.close()
