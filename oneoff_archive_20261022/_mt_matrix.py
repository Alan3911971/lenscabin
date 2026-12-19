# -*- coding: utf-8 -*-
"""美团登录页崩溃 → 参数矩阵测试：找出服务端能正常打开的启动配置。"""
import os
import shutil

os.environ['DISPLAY'] = ':55'
from playwright.sync_api import sync_playwright

URL = 'https://czz.meituan.com/new/login'
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
BASE = ['--no-sandbox', '--disable-dev-shm-usage']
UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0 Safari/537.36')

CASES = [
    ('A headless(gpu off)', True, BASE + ['--disable-gpu']),
    ('B no-disable-gpu', False, BASE),
    ('C +software-rasterizer', False, BASE + ['--disable-gpu', '--disable-software-rasterizer']),
    ('D +swiftshader', False, BASE + ['--disable-gpu', '--use-gl=swiftshader']),
    ('E +single-process', False, BASE + ['--disable-gpu', '--single-process', '--no-zygote']),
    ('F +disable-viz', False, BASE + ['--disable-gpu',
                                      '--disable-features=VizDisplayCompositor,CanvasOopRasterization,PaintHolding']),
    ('G +angle-swiftshader', False, BASE + ['--disable-gpu', '--use-angle=swiftshader',
                                            '--disable-accelerated-2d-canvas']),
]


def test(name, headless, args):
    ud = '/tmp/_mt_matrix_%s' % name.split()[0]
    shutil.rmtree(ud, ignore_errors=True)
    try:
        with sync_playwright() as p:
            ctx = p.chromium.launch_persistent_context(
                user_data_dir=ud, headless=headless, executable_path=CHROME,
                args=args, user_agent=UA, viewport={'width': 1280, 'height': 900})
            pg = ctx.pages[0] if ctx.pages else ctx.new_page()
            r = pg.goto(URL, wait_until='domcontentloaded', timeout=40000)
            pg.wait_for_timeout(5000)
            txt = pg.inner_text('body')[:80].replace('\n', ' | ')
            n = pg.evaluate("() => document.querySelectorAll('input').length")
            print('[OK]   %-26s status=%s inputs=%s body=%s' % (name, r.status, n, txt))
            ctx.close()
            return True
    except Exception as e:
        print('[FAIL] %-26s %s' % (name, str(e).split('\n')[0][:110]))
        return False


with sync_playwright():
    pass
for name, hl, args in CASES:
    test(name, hl, args)
print('MATRIX_DONE')
