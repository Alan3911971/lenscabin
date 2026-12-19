# -*- coding: utf-8 -*-
"""生成商品占位图 static/merchant/img/no-image.png（400x400 浅灰 + 图片图标 + 暂无图片）"""
import os

from PIL import Image, ImageDraw, ImageFont

OUT = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    'mod-merchant', 'src', 'main', 'resources',
    'static', 'merchant', 'img', 'no-image.png',
)

W = H = 400
BG = (244, 245, 247)
BORDER = (203, 208, 216)
ICON = (150, 158, 172)
TEXT = (120, 128, 142)


def font(candidate, size):
    for c in candidate:
        if os.path.exists(c):
            try:
                return ImageFont.truetype(c, size)
            except Exception:
                pass
    return ImageFont.load_default()


def main():
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    img = Image.new('RGB', (W, H), BG)
    d = ImageDraw.Draw(img)
    d.rectangle([2, 2, W - 3, H - 3], outline=BORDER, width=4)
    # 图片图标：外框 + 顶部挂耳 + 镜头
    d.rectangle([110, 130, 290, 260], outline=ICON, width=10)
    d.line([(180, 130), (218, 90), (240, 130)], fill=ICON, width=10, joint='curve')
    d.ellipse([175, 178, 225, 228], outline=ICON, width=10)
    f = font([
        r'C:\Windows\Fonts\msyh.ttc',
        r'C:\Windows\Fonts\simhei.ttf',
        r'C:\Windows\Fonts\simsun.ttc',
    ], 26)
    label = '暂无图片'
    try:
        box = d.textbbox((0, 0), label, font=f)
        tw = box[2] - box[0]
    except Exception:
        tw = 100
    d.text(((W - tw) / 2, 292), label, font=f, fill=TEXT)
    img.save(OUT, format='PNG', optimize=True)
    print('written:', OUT, os.path.getsize(OUT), 'bytes')


if __name__ == '__main__':
    main()
