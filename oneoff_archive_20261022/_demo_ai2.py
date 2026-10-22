# -*- coding: utf-8 -*-
"""线上真机演示 v2：AI 数字员工中心 配置页（三个 tab）/ 自动化页。"""
import sys

from playwright.sync_api import sync_playwright

sys.stdout.reconfigure(encoding='utf-8')
BASE = 'http://127.0.0.1:8090'


def flag(pg):
    f = pg.query_selector('#aiModeFlag')
    return (f.inner_text() + ' | ' + (f.get_attribute('title') or '')) if f else '无'


with sync_playwright() as p:
    b = p.chromium.launch(headless=False, args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1340, 'height': 940})
    pg = ctx.new_page()
    pg.goto(BASE + '/merchant/login', timeout=60000)
    pg.fill('input[placeholder*="账号"], input[name="username"]', 'sjdz')
    pg.fill('input[type="password"]', 'admin321')
    pg.click('button[type="submit"], button:has-text("登录")')
    pg.wait_for_timeout(3200)

    pg.goto(BASE + '/merchant/ai/config', timeout=60000)
    pg.wait_for_timeout(4500)
    print('配置页 flag =', flag(pg), flush=True)
    pg.screenshot(path='/tmp/demo_ai2_cfg_brand.png')
    # 提示词模板 tab
    pg.click('.tab:has-text("提示词模板")')
    pg.wait_for_timeout(1200)
    pg.screenshot(path='/tmp/demo_ai2_cfg_prompt.png')
    # AI 模型配置 tab
    pg.click('.tab:has-text("AI 模型配置")')
    pg.wait_for_timeout(1200)
    print('  模型配置输入框值 =', pg.evaluate("""() => {
      const gs = Array.prototype.slice.call(document.querySelectorAll('#cfg-ai .form-group'));
      return gs.map(g => (g.querySelector('label').textContent.trim() + '=' +
        (g.querySelector('input,select')||{}).value)).join(' | ');
    }"""), flush=True)
    pg.screenshot(path='/tmp/demo_ai2_cfg_model.png')
    # 演示模式
    pg.click('#aiModeBtn')
    pg.wait_for_timeout(3000)
    print('配置页(演示) flag =', flag(pg), flush=True)
    pg.screenshot(path='/tmp/demo_ai2_cfg_demo.png')

    pg.evaluate("localStorage.setItem('lenscabinAiMode','real')")
    pg.goto(BASE + '/merchant/ai/automation', timeout=60000)
    pg.wait_for_timeout(4200)
    print('自动化页 flag =', flag(pg), flush=True)
    pg.screenshot(path='/tmp/demo_ai2_auto_real.png')
    b.close()
print('DONE', flush=True)
