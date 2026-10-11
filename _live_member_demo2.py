# -*- coding: utf-8 -*-
"""生产后台真实操作演示（第二次部署后）：AI 数字员工中心 → 成员管理。"""
import sys
from playwright.sync_api import sync_playwright

sys.stdout.reconfigure(encoding='utf-8')

CHROME = r"C:\Users\Administrator\.agent-browser\browsers\chrome-154.0.8037.92\chrome.exe"
URL = "https://lenscabin.com/merchant/ai/member"
USER, PWD = "sjdz", "admin321"

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME, headless=True, args=["--no-sandbox"])
    pg = b.new_context(viewport={'width': 1600, 'height': 1100}).new_page()
    errs = []
    pg.on('pageerror', lambda e: errs.append(str(e)[:200]))

    pg.goto("https://lenscabin.com/merchant/login", wait_until='domcontentloaded')
    pg.fill('input[name="username"]', USER)
    pg.fill('input[type="password"]', PWD)
    pg.click('button[type="submit"]')
    pg.wait_for_load_state('networkidle', timeout=60000)

    pg.goto(URL, wait_until='networkidle', timeout=60000)
    pg.wait_for_timeout(3500)
    print('[1] 成员页 URL =', pg.url)

    dom = pg.content()
    real = ['店长张', '王店长', '张验光', '李导购', '导购小王', '门店管理员']
    print('[2] 命中真实员工 =', [x for x in real if x in dom])
    print('[3] 假人张运营是否还在列表 =', '张运营' in pg.inner_text('#panel-members tbody')
          if pg.locator('#panel-members tbody').count() else 'no tbody')
    body = pg.inner_text('body').replace('\n', ' | ')
    print('[4] 顶部计数 =', [x for x in body.split(' | ') if '名成员' in x])
    print('[5] 角标区 =', [x for x in body.split(' | ') if '真实数据' in x or '演示数据' in x][:3])
    print('[6] 页面报错 =', errs)
    pg.screenshot(path='_member_live2.png', full_page=True)
    print('[7] 截图 _member_live2.png')

    # 真实点击微信绑定 Tab
    els = pg.evaluate("""() => Array.from(document.querySelectorAll('button,a,div[onclick],span[onclick]'))
        .filter(e => (e.textContent||'').trim().indexOf('微信绑定') >= 0)
        .slice(0,5).map(e => e.tagName + '#' + (e.id||'') + '.' + (e.className||'') + ' => ' + (e.textContent||'').trim().slice(0,20))""")
    print('[8] 含「微信绑定」的可点元素 =', els)
    clicked = ''
    for sel in ['button:has-text("微信绑定")', 'a:has-text("微信绑定")',
                '[data-tab="wx"]', '#tab-wx', 'li:has-text("微信绑定")']:
        try:
            if pg.locator(sel).count() > 0:
                pg.locator(sel).first.click()
                clicked = sel
                break
        except Exception as e:
            print('    点击失败 %s: %s' % (sel, str(e)[:60]))
    if not clicked and els:
        try:
            pg.evaluate("""() => {
                const e = Array.from(document.querySelectorAll('button,a,div[onclick],span[onclick]'))
                  .find(x => (x.textContent||'').trim().indexOf('微信绑定') >= 0);
                if (e) e.click();
            }""")
            clicked = 'JS click'
        except Exception as e:
            print('    JS 点击失败', str(e)[:80])
    pg.wait_for_timeout(2000)
    print('[9] 点击微信绑定 =', clicked or '未找到')
    if clicked:
        pg.screenshot(path='_member_live2_bind.png', full_page=True)
        txt = pg.inner_text('#panel-wx') if pg.locator('#panel-wx').count() else pg.inner_text('body')
        print('[10] 绑定面板正文 =', txt.replace('\n', ' | ')[:300])
    b.close()
    print('LIVE_DEMO2_DONE')
