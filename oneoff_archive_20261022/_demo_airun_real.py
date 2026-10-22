# -*- coding: utf-8 -*-
"""线上真跑演示（服务器端执行）：自动化页「立即执行一次」→ 真实调用 AI 生成第 1 步选题。

★ 用户已明确授权真跑一次（规矩 52 ③ 用户点头才真跑）。
  边界：只跑 STEP_REVIEW 第 1 步，不出视频、不发布；成功/失败都落 1 条 lc_agent_task 执行记录。
"""
import sys
import json

from playwright.sync_api import sync_playwright

sys.stdout.reconfigure(encoding='utf-8')

BASE = 'http://127.0.0.1:8090'
RESULT = {'resp': None}


def on_dialog(d):
    print('DIALOG =', repr(d.message), flush=True)
    d.accept()


def on_response(resp):
    if '/automation/run' in resp.url:
        try:
            j = resp.json()
        except Exception as e:
            j = {'parse_err': str(e)}
        RESULT['resp'] = j
        print('RESP status =', resp.status, flush=True)
        print('RESP json   =', json.dumps(j, ensure_ascii=False)[:900], flush=True)


with sync_playwright() as p:
    b = p.chromium.launch(headless=True, args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1340, 'height': 940})
    pg = ctx.new_page()
    pg.on('dialog', on_dialog)
    pg.on('response', on_response)

    pg.goto(BASE + '/merchant/login', timeout=60000)
    pg.fill('input[placeholder*="账号"], input[name="username"]', 'sjdz')
    pg.fill('input[type="password"]', 'admin321')
    pg.click('button[type="submit"], button:has-text("登录")')
    pg.wait_for_timeout(3200)

    pg.goto(BASE + '/merchant/ai/automation', timeout=60000)
    pg.wait_for_timeout(5000)

    links = pg.query_selector_all('span.link')
    run = [l for l in links if (l.inner_text() or '').strip() == '立即执行']
    print('按钮数 =', len(run), flush=True)
    if not run:
        print('NO_BUTTON', flush=True)
        pg.screenshot(path='/tmp/airun_real_during.png')
        b.close()
        sys.exit(0)

    print('点击 ->', run[0].get_attribute('onclick'), flush=True)
    run[0].click()

    for i in range(90):          # 最多等 270s
        pg.wait_for_timeout(3000)
        if RESULT['resp'] is not None:
            print('第 %d 次轮询后拿到响应' % (i + 1), flush=True)
            break
    print('拿到响应 =', RESULT['resp'] is not None, flush=True)
    pg.screenshot(path='/tmp/airun_real_during.png')

    pg.wait_for_timeout(7000)    # 等前端 2.5s 后 reload
    pg.screenshot(path='/tmp/airun_real_after.png')

    try:
        tabs = pg.query_selector_all('table')
        print('表格数 =', len(tabs), flush=True)
        rows = pg.query_selector_all('table tbody tr')
        print('总行数 =', len(rows), flush=True)
        for r in rows[:9]:
            print('ROW:', r.inner_text().replace('\n', ' | ')[:170], flush=True)
    except Exception as e:
        print('row err', e, flush=True)

    b.close()
print('DONE', flush=True)
