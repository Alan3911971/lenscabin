# -*- coding: utf-8 -*-
"""线上真实操作演示：登录生产后台 → 打开「平台账号绑定」页 → 截图 + 校验卡片渲染。

这是为了验证 DS_PA_API 热补丁后，绑定页的平台卡片列表终于能正常渲染。
用法: python3 _demo_bind.py
"""
import time

from playwright.sync_api import sync_playwright

UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36')
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
BASE = 'http://127.0.0.1:8090'

JS = """
() => {
  const r = {};
  try { r.api = DS_PA_API; } catch (e) { r.api = 'ERR:' + e.message; }
  r.byplatKeys = (typeof DS_PA_BYPLAT !== 'undefined') ? Object.keys(DS_PA_BYPLAT).length : -1;
  r.list = (typeof DS_PA_LIST !== 'undefined') ? DS_PA_LIST.length : -1;
  r.cards = document.querySelectorAll('.platform-card').length;
  r.gridLen = (document.getElementById('platformGrid') || {innerHTML: ''}).innerHTML.length;
  r.blockedCards = Array.from(document.querySelectorAll('.platform-card')).filter(c => c.innerHTML.includes('无扫码入口')).length;
  r.bodyHead = document.body.innerText.slice(0, 160).replace(/\\n/g, ' | ');
  return r;
}
"""


def main():
    with sync_playwright() as pw:
        ctx = pw.chromium.launch_persistent_context(
            user_data_dir='/tmp/demo_bind_ud', headless=False, executable_path=CHROME,
            args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
            user_agent=UA, viewport={'width': 1440, 'height': 1000})
        page = ctx.pages[0]
        print('1) 打开登录页')
        page.goto(BASE + '/merchant/login', timeout=45000, wait_until='domcontentloaded')
        time.sleep(4)
        try:
            page.fill("input[placeholder='用户名']", 'sjdz')
            page.fill("input[placeholder='密码']", 'admin321')
            print('   已填账号')
        except Exception as e:
            print('   FILL_ERR', str(e)[:80])
        try:
            page.click("button:has-text('登录')", timeout=5000)
        except Exception:
            page.keyboard.press('Enter')
        time.sleep(7)
        print('   登录后 URL =', page.url[:90])
        print('2) 打开绑定页')
        page.goto(BASE + '/merchant/platform-accounts', timeout=45000, wait_until='domcontentloaded')
        time.sleep(9)
        print('   URL =', page.url[:90], '| title =', page.title()[:50])
        info = page.evaluate(JS)
        for k, v in info.items():
            print('   %-12s = %s' % (k, str(v)[:150]))
        shot = '/tmp/demo_bind_page.png'
        try:
            page.screenshot(path=shot, timeout=20000, animations='disabled')
            print('   SHOT =', shot)
        except Exception as e:
            print('   SHOT_ERR', str(e)[:70])
        # 再截一张滚动到「无扫码入口」卡片的图
        try:
            r = page.evaluate("""
            () => {
              const c = Array.from(document.querySelectorAll('.platform-card')).find(x => x.innerHTML.includes('无扫码入口'));
              if (c) { c.scrollIntoView({block:'center'}); return c.innerText.slice(0,80).replace(/\\n/g,' '); }
              return null;
            }
            """)
            print('   scroll ->', r)
            time.sleep(2)
            page.screenshot(path='/tmp/demo_bind_blocked.png', timeout=20000, animations='disabled')
            print('   SHOT2 = /tmp/demo_bind_blocked.png')
        except Exception as e:
            print('   SHOT2_ERR', str(e)[:70])
        ctx.close()


if __name__ == '__main__':
    main()
