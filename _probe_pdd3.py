# -*- coding: utf-8 -*-
"""按扫码脚本真实 viewport(1280x900) 复现多多视频号登录流程：
goto creator/index -> 点「我是达人」-> 截图 -> 离线扫裁剪参数。
只做验证，不改线上配置。"""
import os
import re

import cv2
from PIL import Image
from playwright.sync_api import sync_playwright

LOGIN = 'https://live.pinduoduo.com/creator/index'
SHOT = '/tmp/pdd3'
os.makedirs(SHOT, exist_ok=True)
shot = os.path.join(SHOT, 'anchor_1280.png')

with sync_playwright() as p:
    b = p.chromium.launch(headless=True, args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1280, 'height': 900})
    pg = ctx.new_page()
    pg.goto(LOGIN, timeout=45000)
    pg.wait_for_timeout(5000)
    print('after goto url =', pg.url)
    loc = pg.locator('text=我是达人').first
    print('我是达人 count =', loc.count())
    if loc.count():
        loc.click(timeout=6000)
        pg.wait_for_timeout(9000)
    print('after click url =', pg.url)
    pg.screenshot(path=shot)
    print('shot saved', shot)
    # 元素法能否直接拿到二维码
    imgs = pg.evaluate("""() => {
        const r = [];
        document.querySelectorAll('img,canvas').forEach(e => {
            const s = e.tagName + ' | ' + (e.src || 'canvas');
            const w = e.clientWidth, h = e.clientHeight;
            if (w > 100 && h > 100) r.push(s.slice(0,70) + ' [' + w + 'x' + h + ']');
        });
        return r;
    }""")
    print('big imgs/canvas:')
    for x in imgs:
        print('   ', x)
    b.close()

im = Image.open(shot)
w, h = im.size
print('shot size =', w, h)
det = cv2.QRCodeDetector()


def dec(path):
    img = cv2.imread(path)
    if img is None:
        return None
    d, _, _ = det.detectAndDecode(img)
    return d or None


best = None
for x1 in [0.50, 0.54, 0.58, 0.62]:
    for y1 in [0.16, 0.20, 0.24, 0.30]:
        for x2 in [0.78, 0.84, 0.90, 0.96]:
            for y2 in [0.52, 0.58, 0.64, 0.70]:
                if x2 - x1 < 0.16 or y2 - y1 < 0.18:
                    continue
                c = im.crop((int(w * x1), int(h * y1), int(w * x2), int(h * y2)))
                c = c.resize((c.width * 3, c.height * 3), Image.LANCZOS)
                tp = '/tmp/_c1280.png'
                c.save(tp)
                d = dec(tp)
                if d and best is None:
                    best = (x1, y1, x2, y2, d)
                    print('FIRST HIT (%.2f,%.2f,%.2f,%.2f) -> %s' % (x1, y1, x2, y2, d[:70]))
print('best =', best)
