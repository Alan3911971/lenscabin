# -*- coding: utf-8 -*-
"""离线扫描多多视频号二维码裁剪区参数：遍历候选 (x1,y1,x2,y2)，
用 cv2 解码验证。只在服务器本地跑，不改线上配置。"""
from PIL import Image
import cv2

SRC = '/tmp/pdd2/我是达人.png'
im = Image.open(SRC)
w, h = im.size
print('source size =', w, h)

det = cv2.QRCodeDetector()


def dec(path):
    img = cv2.imread(path)
    if img is None:
        return None
    try:
        d, _, _ = det.detectAndDecode(img)
        return d or None
    except Exception:
        return None


best = None
hits = 0
for x1 in [0.50, 0.54, 0.57, 0.60]:
    for y1 in [0.16, 0.20, 0.25, 0.30]:
        for x2 in [0.74, 0.78, 0.82, 0.88, 0.94]:
            for y2 in [0.46, 0.50, 0.55, 0.60, 0.66]:
                if x2 - x1 < 0.15 or y2 - y1 < 0.15:
                    continue
                box = (int(w * x1), int(h * y1), int(w * x2), int(h * y2))
                c = im.crop(box)
                c = c.resize((c.width * 3, c.height * 3), Image.LANCZOS)
                p = '/tmp/_crop_t.png'
                c.save(p)
                d = dec(p)
                if d:
                    hits += 1
                    if best is None:
                        best = (x1, y1, x2, y2, d)
                    print('HIT (%.2f,%.2f,%.2f,%.2f) -> %s' % (x1, y1, x2, y2, d[:70]))
if hits == 0:
    print('NO HIT —— 所有候选都解不出，需要用元素截图或调更大范围')
print('hits =', hits)
print('first best =', best)
