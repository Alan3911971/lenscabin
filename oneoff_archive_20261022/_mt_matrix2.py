# -*- coding: utf-8 -*-
"""补充矩阵：找副作用更小的配置（single-process 是可用解，但有已知副作用）。"""
import os
import shutil

os.environ['DISPLAY'] = ':55'
from playwright.sync_api import sync_playwright

URL = 'https://czz.meituan.com/new/login'
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
BASE = ['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu']
UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0 Safari/537.36')

CASES = [
    ('H site-isolation-off', BASE + ['--disable-site-isolation-trials']),
    ('I disable-IsolateOrigins', BASE + ['--disable-features=IsolateOrigins,site-per-process']),
    ('J no-gpu-compositing', BASE + ['--disable-gpu-compositing']),
    ('K no-zygote-only', BASE + ['--no-zygote']),
    ('L skia-off', BASE + ['--disable-features=UseSkiaRenderer']),
    ('M single-process again', BASE + ['--single-process', '--no-zygote']),
]


def test(name, args):
    ud = '/tmp/_mt2_%s' % name.split()[0]
    shutil.rmtree(ud, ignore_errors=True)
    try:
        with sync_playwright() as p:
            ctx = p.chromium.launch_persistent_context(
                user_data_dir=ud, headless=False, executable_path=CHROME,
                args=args, user_agent=UA, viewport={'width': 1280, 'height': 900})
            pg = ctx.pages[0] if ctx.pages else ctx.new_page()
            r = pg.goto(URL, wait_until='domcontentloaded', timeout=40000)
            pg.wait_for_timeout(5000)
            ph = pg.evaluate("() => Array.from(document.querySelectorAll('input')).map(i=>i.placeholder||i.type)")
            ok = pg.inner_text('body')[:40].replace('\n', ' | ')
            print('[OK]   %-24s status=%s inputs=%s body=%s' % (name, r.status, ph, ok))
            ctx.close()
            return True
    except Exception as e:
        print('[FAIL] %-24s %s' % (name, str(e).split('\n')[0][:100]))
        return False


for name, args in CASES:
    test(name, args)
print('MATRIX2_DONE')
