# -*- coding: utf-8 -*-
"""生产后台真实操作演示：AI 数字员工中心 → 成员管理（规矩 30：静态页不算演示，必须线上真实点）。"""
import sys
from playwright.sync_api import sync_playwright

sys.stdout.reconfigure(encoding='utf-8')

CHROME = r"C:\Users\Administrator\.agent-browser\browsers\chrome-154.0.8037.92\chrome.exe"
URL = "https://lenscabin.com/merchant/ai/member"
USER, PWD = "sjdz", "admin321"

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME, headless=True, args=["--no-sandbox"])
    ctx = b.new_context(viewport={'width': 1600, 'height': 1100})
    pg = ctx.new_page()
    pg.goto(URL, wait_until='domcontentloaded', timeout=60000)
    print('[1] 首次 goto 后 URL =', pg.url)

    if 'login' in pg.url.lower():
        print('[2] 跳转登录页，开始真实登录')
        names = pg.eval_on_selector_all(
            'input', 'els => els.map(e => e.type + ":" + (e.name||e.id||""))')
        print('    表单元素 =', names)
        try:
            pg.fill('input[name="username"]', USER)
        except Exception:
            pg.fill('input[type="text"]', USER)
        pg.fill('input[type="password"]', PWD)
        try:
            pg.click('button[type="submit"]')
        except Exception:
            pg.press('input[type="password"]', 'Enter')
        pg.wait_for_load_state('networkidle', timeout=60000)
        pg.wait_for_timeout(1500)
        print('[3] 登录后 URL =', pg.url)

    pg.goto(URL, wait_until='networkidle', timeout=60000)
    pg.wait_for_timeout(3500)
    print('[4] 成员页 URL =', pg.url)

    dom = pg.content()
    real = ['店长张', '王店长', '张验光', '李导购', '导购小王', '门店管理员']
    hit = [x for x in real if x in dom]
    print('[5] 页面命中的真实员工 =', hit)
    print('[6] 假人「张运营」是否还在 =', '张运营' in dom)
    print('[7] 角标「真实数据」=', '真实' in dom)

    txt = pg.inner_text('body')[:1200].replace('\n', ' | ')
    print('[8] 页面正文片段 =', txt[:600])

    pg.screenshot(path='_member_live.png', full_page=True)
    print('[9] 已截图 _member_live.png')

    # ---- 真实点击：微信绑定 Tab ----
    clicked = ''
    for sel in ['button:has-text("微信绑定")', 'a:has-text("微信绑定")',
                '.tab:has-text("微信绑定")', '[data-tab="bind"]']:
        try:
            if pg.locator(sel).count() > 0:
                pg.locator(sel).first.click()
                clicked = sel
                break
        except Exception as e:
            print('    点击 %s 失败: %s' % (sel, str(e)[:80]))
    pg.wait_for_timeout(2000)
    print('[10] 点击微信绑定 Tab =', clicked or '未找到')
    if clicked:
        pg.screenshot(path='_member_live_bind.png', full_page=True)
        print('     已截图 _member_live_bind.png')
        print('     绑定页正文 =', pg.inner_text('body')[:400].replace('\n', ' | '))

    b.close()
    print('LIVE_DEMO_DONE')
