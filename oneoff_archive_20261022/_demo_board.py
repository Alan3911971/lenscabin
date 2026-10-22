# -*- coding: utf-8 -*-
"""线上真实操作演示（规矩 30）：登录生产后台 → 打开商家数据大屏 →
① 默认「真实数据」模式截图取证（读接口实际返回值 + KPI 卡文本）
② 点切换按钮 → 「演示数据」模式截图取证（水印 + 角标）
全程只读，不写任何业务表。
"""
import time

from playwright.sync_api import sync_playwright

UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36')
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
BASE = 'http://127.0.0.1:8090'

JS_KPI = """
() => {
  const out = [];
  document.querySelectorAll('.kpi-card').forEach(c => {
    const l = c.querySelector('.kpi-label');
    const v = c.querySelector('.kpi-value');
    if (l && v) out.push(l.innerText.trim() + ' = ' + v.innerText.trim().replace(/\\n/g, ' '));
  });
  const flag = document.getElementById('boardModeFlag');
  const btn  = document.getElementById('boardModeBtn');
  const wm   = document.getElementById('boardDemoWatermark');
  return {
    kpis: out,
    flag: flag ? flag.innerText.trim() + ' [' + flag.className + ']' : 'NONE',
    btn: btn ? btn.innerText.trim() : 'NONE',
    watermarkOn: wm ? wm.className : 'NONE',
    nodata: document.querySelectorAll('.nodata-mask').length,
    rankEmpty: document.querySelectorAll('.rank-empty').length,
    storeRankFirst: (document.getElementById('storeRank') || {}).innerText
      ? document.getElementById('storeRank').innerText.replace(/\\n/g, ' | ').slice(0, 80) : 'NONE'
  };
}
"""


def main():
    with sync_playwright() as pw:
        ctx = pw.chromium.launch_persistent_context(
            user_data_dir='/tmp/demo_board_ud', headless=False, executable_path=CHROME,
            args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
            user_agent=UA, viewport={'width': 1600, 'height': 1000})
        page = ctx.pages[0]

        print('1) 登录生产后台', flush=True)
        page.goto(BASE + '/merchant/login', timeout=45000, wait_until='domcontentloaded')
        time.sleep(4)
        page.fill("input[placeholder='用户名']", 'sjdz')
        page.fill("input[placeholder='密码']", 'admin321')
        try:
            page.click("button:has-text('登录')", timeout=5000)
        except Exception:
            page.keyboard.press('Enter')
        time.sleep(7)
        print('   URL =', page.url[:80], flush=True)

        print('2) 打开商家数据大屏', flush=True)
        page.goto(BASE + '/merchant/board/fullscreen', timeout=60000,
                  wait_until='domcontentloaded')
        time.sleep(12)
        st = page.evaluate(JS_KPI)
        print('--- 真实模式状态 ---', flush=True)
        for k in ('flag', 'btn', 'watermarkOn', 'nodata', 'rankEmpty', 'storeRankFirst'):
            print('   %s = %s' % (k, st.get(k)), flush=True)
        print('   KPI:', flush=True)
        for x in st.get('kpis', []):
            print('     ', x, flush=True)
        page.screenshot(path='/tmp/demo_board_real.png', timeout=30000,
                        animations='disabled', full_page=False)
        print('   截图 /tmp/demo_board_real.png', flush=True)

        print('3) 点切换按钮 -> 演示数据', flush=True)
        page.click('#boardModeBtn', timeout=8000)
        time.sleep(10)
        st2 = page.evaluate(JS_KPI)
        print('--- 演示模式状态 ---', flush=True)
        for k in ('flag', 'btn', 'watermarkOn', 'nodata', 'rankEmpty', 'storeRankFirst'):
            print('   %s = %s' % (k, st2.get(k)), flush=True)
        print('   KPI:', flush=True)
        for x in st2.get('kpis', []):
            print('     ', x, flush=True)
        page.screenshot(path='/tmp/demo_board_demo.png', timeout=30000,
                        animations='disabled', full_page=False)
        print('   截图 /tmp/demo_board_demo.png', flush=True)

        print('4) 切回真实数据（恢复默认）', flush=True)
        page.click('#boardModeBtn', timeout=8000)
        time.sleep(8)
        st3 = page.evaluate(JS_KPI)
        print('   flag =', st3.get('flag'), '| watermark =', st3.get('watermarkOn'), flush=True)

        ctx.close()
    print('DONE', flush=True)


if __name__ == '__main__':
    main()
