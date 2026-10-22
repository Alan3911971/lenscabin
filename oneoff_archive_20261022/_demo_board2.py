# -*- coding: utf-8 -*-
"""线上真实操作演示（规矩 30）：单门店大屏 + 商家大屏，真实/演示两种模式截图取证。"""
import time

from playwright.sync_api import sync_playwright

UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36')
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
BASE = 'http://127.0.0.1:8090'

JS_STATE = """
() => {
  const out = [];
  document.querySelectorAll('.kpi-card').forEach(c => {
    const l = c.querySelector('.kpi-label'), v = c.querySelector('.kpi-value');
    if (l && v) out.push(l.innerText.trim() + '=' + v.innerText.trim().replace(/\\n/g, '').slice(0, 14));
  });
  const flag = document.getElementById('boardModeFlag');
  const ranks = {};
  ['storeRank','tryRank','guideRank','contentRank','stockAlert'].forEach(id => {
    const el = document.getElementById(id);
    ranks[id] = el ? (el.querySelectorAll('.rank-item').length + '项' + (el.querySelector('.rank-empty') ? '(空)' : '')) : '无此容器';
  });
  const tables = {};
  ['orderTable','guideTable','inventoryTable','marketingTable','financeTable','agentTable','logTable'].forEach(id => {
    const el = document.getElementById(id);
    tables[id] = el ? el.querySelectorAll('tr').length + '行' : '无此容器';
  });
  const masked = Array.from(document.querySelectorAll('.nodata-mask')).map(x => x.parentElement.id || '?');
  return { url: location.pathname, kpis: out, flag: flag ? flag.innerText.trim() : 'NONE',
           ranks: ranks, tables: tables, maskedCount: masked.length, masked: masked.slice(0, 30),
           title: document.querySelector('.board-title, .header-title, h1') ? '' : '' };
}
"""


def shot(page, name, path):
    st = page.evaluate(JS_STATE)
    print('---', name, '---', flush=True)
    print('  flag =', st['flag'], '| 遮罩图表数 =', st['maskedCount'], flush=True)
    print('  KPI:', ' | '.join(st['kpis']), flush=True)
    print('  排行:', st['ranks'], flush=True)
    print('  表格:', st['tables'], flush=True)
    print('  遮罩:', st['masked'], flush=True)
    page.screenshot(path=path, timeout=30000, animations='disabled')
    print('  截图 =', path, flush=True)


def main():
    with sync_playwright() as pw:
        ctx = pw.chromium.launch_persistent_context(
            user_data_dir='/tmp/demo_board2_ud', headless=False, executable_path=CHROME,
            args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
            user_agent=UA, viewport={'width': 1600, 'height': 1000})
        page = ctx.pages[0]

        print('1) 登录', flush=True)
        page.goto(BASE + '/merchant/login', timeout=45000, wait_until='domcontentloaded')
        time.sleep(4)
        page.fill("input[placeholder='用户名']", 'sjdz')
        page.fill("input[placeholder='密码']", 'admin321')
        try:
            page.click("button:has-text('登录')", timeout=5000)
        except Exception:
            page.keyboard.press('Enter')
        time.sleep(7)
        print('   登录后 URL =', page.url[:80], flush=True)

        print('2) 单门店大屏 /merchant/stores/1/fullscreen', flush=True)
        page.goto(BASE + '/merchant/stores/1/fullscreen', timeout=60000, wait_until='domcontentloaded')
        time.sleep(14)
        shot(page, '单门店-真实', '/tmp/demo_board2_store_real.png')

        print('3) 切到演示数据', flush=True)
        try:
            page.click('#boardModeBtn', timeout=8000)
            time.sleep(10)
            shot(page, '单门店-演示', '/tmp/demo_board2_store_demo.png')
            page.click('#boardModeBtn', timeout=8000)
            time.sleep(8)
        except Exception as e:
            print('   切换失败:', str(e)[:120], flush=True)

        print('4) 商家大屏 /merchant/board/fullscreen', flush=True)
        page.goto(BASE + '/merchant/board/fullscreen', timeout=60000, wait_until='domcontentloaded')
        time.sleep(14)
        shot(page, '商家大屏-真实', '/tmp/demo_board2_m_real.png')

        ctx.close()
    print('DONE', flush=True)


if __name__ == '__main__':
    main()
