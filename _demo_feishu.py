# -*- coding: utf-8 -*-
"""线上真实操作演示（规矩 30）：登录生产后台 → 平台账号绑定页 → 点「飞书」扫码绑定
→ 等真实二维码出现 → cv2 解码取证 → 关闭弹窗并清理会话进程。

只读业务数据；扫码停在 waiting_scan 不落库（规矩 28：不写生产业务表）。
"""
import glob
import os
import subprocess
import time

from playwright.sync_api import sync_playwright

UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36')
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
BASE = 'http://127.0.0.1:8090'
QR_DIR = '/opt/lenscabin/uploads/ai/qr'

JS_FIND = """
() => {
  const cards = Array.from(document.querySelectorAll('.platform-card'));
  const c = cards.find(x => (x.innerText || '').includes('飞书'));
  if (!c) return { found: false, cards: cards.length };
  const btns = Array.from(c.querySelectorAll('button, a, .link, [onclick]'))
    .map(b => ({ tag: b.tagName, text: (b.innerText || '').trim().slice(0, 30),
                 onclick: (b.getAttribute('onclick') || '').slice(0, 60),
                 cls: (b.getAttribute('class') || '').slice(0, 40) }));
  return { found: true, text: (c.innerText || '').replace(/\\n/g, ' | ').slice(0, 120), btns: btns };
}
"""

JS_CLICK = """
() => {
  const cards = Array.from(document.querySelectorAll('.platform-card'));
  const c = cards.find(x => (x.innerText || '').includes('飞书'));
  if (!c) return 'no-card';
  // 已登录账号点「重新扫码」会被 alreadyLogged 跳过（正确行为，不出码），
  // 演示出码必须走「新增账号」= 全新 slot 的全新会话。
  const all = Array.from(c.querySelectorAll('button, a, .link, [onclick]'));
  const b = all.find(x => /新增账号/.test(x.innerText || ''))
        || all.find(x => /绑定|添加|扫码/.test(x.innerText || ''));
  if (!b) return 'no-btn';
  b.click();
  return 'clicked:' + (b.innerText || '').trim().slice(0, 20);
}
"""


def decode(path):
    import cv2
    img = cv2.imread(path)
    if img is None:
        return None
    det = cv2.QRCodeDetector()
    g = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    for pn, im in (('raw', g),
                   ('otsu', cv2.threshold(g, 0, 255, cv2.THRESH_BINARY + cv2.THRESH_OTSU)[1])):
        for s in (1, 2, 3, 4, 6, 8):
            x = im if s == 1 else cv2.resize(im, None, fx=s, fy=s, interpolation=cv2.INTER_CUBIC)
            try:
                t, _, _ = det.detectAndDecode(x)
                if t:
                    return '%s x%d %s' % (pn, s, t[:90])
            except Exception:
                pass
    return None


def main():
    with sync_playwright() as pw:
        ctx = pw.chromium.launch_persistent_context(
            user_data_dir='/tmp/demo_fs_ud', headless=False, executable_path=CHROME,
            args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
            user_agent=UA, viewport={'width': 1440, 'height': 1000})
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
        print('   URL =', page.url[:90], flush=True)

        print('2) 打开平台账号绑定页', flush=True)
        page.goto(BASE + '/merchant/platform-accounts', timeout=45000,
                  wait_until='domcontentloaded')
        time.sleep(9)
        info = page.evaluate(JS_FIND)
        print('   飞书卡片 =', info, flush=True)
        page.screenshot(path='/tmp/demo_fs_1_list.png', timeout=25000, animations='disabled')
        print('   截图 = /tmp/demo_fs_1_list.png', flush=True)

        before = set(glob.glob(QR_DIR + '/*.png'))
        print('   已存在二维码文件 =', len(before), flush=True)
        r = page.evaluate(JS_CLICK)
        print('3) 点击飞书绑定按钮 ->', r, flush=True)
        # 「新增账号」弹窗：需填备注名 → 点「生成二维码」才真正开会话
        time.sleep(2)
        try:
            page.fill("input[placeholder*='备注']", '飞书-演示')
            print('   已填备注名', flush=True)
        except Exception as e:
            print('   FILL_ERR', str(e)[:80])
        try:
            page.screenshot(path='/tmp/demo_fs_1b_modal.png', timeout=20000,
                            animations='disabled')
            page.click("button:has-text('生成二维码')", timeout=8000)
            print('   已点「生成二维码」', flush=True)
        except Exception as e:
            print('   GEN_ERR', str(e)[:90])

        got = None
        for i in range(40):
            time.sleep(3)
            new = set(glob.glob(QR_DIR + '/*.png')) - before
            if new:
                p = sorted(new, key=lambda f: os.path.getmtime(f))[-1]
                if os.path.getmtime(p) > time.time() - 300:
                    d = decode(p)
                    if d:
                        got = (p, d)
                        break
            if i % 4 == 0:
                print('   ...等待二维码 %ds' % (i * 3), flush=True)
        print('4) 二维码结果 =', got, flush=True)
        time.sleep(2)
        try:
            page.screenshot(path='/tmp/demo_fs_2_qr.png', timeout=25000, animations='disabled')
            print('   截图 = /tmp/demo_fs_2_qr.png', flush=True)
        except Exception as e:
            print('   SHOT_ERR', str(e)[:70])

        # 关闭弹窗 + 清理本次会话进程（不留悬挂进程）
        print('5) 关闭弹窗并清理会话', flush=True)
        try:
            page.evaluate("""
            () => {
              const b = Array.from(document.querySelectorAll('button, .modal-close, .close'))
                .find(x => /关闭|取消|×|x/.test((x.innerText || '').trim()));
              if (b) { b.click(); return 'closed'; }
              return 'no-close-btn';
            }
            """)
        except Exception as e:
            print('   CLOSE_ERR', str(e)[:70])
        time.sleep(2)
        subprocess.run("pgrep -f 'scan_bind.py' | xargs -r kill", shell=True)
        time.sleep(1)
        out = subprocess.run("pgrep -af 'scan_bind.py' | grep -v pgrep | wc -l",
                             shell=True, capture_output=True, text=True)
        print('   残留扫码进程 =', out.stdout.strip(), flush=True)
        ctx.close()


if __name__ == '__main__':
    main()
