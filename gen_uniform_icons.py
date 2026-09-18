# -*- coding: utf-8 -*-
"""三个统一风格的白色线性图标：摄像机/购物车/购物袋（同尺寸96px, 同线宽）"""
from PIL import Image, ImageDraw

def canvas():
    img = Image.new("RGBA", (96, 96), (0, 0, 0, 0))
    return img, ImageDraw.Draw(img)

W = 7
C = (255, 255, 255, 255)

# 摄像机
img, d = canvas()
d.rounded_rectangle([8, 36, 88, 80], radius=14, outline=C, width=W)
d.rounded_rectangle([30, 26, 50, 40], radius=6, outline=C, width=W)
d.ellipse([34, 44, 62, 72], outline=C, width=W)
d.ellipse([42, 52, 54, 64], outline=C, width=W)
img.save("lenscabin-miniapp/images/icon-cam.png")

# 购物车
img, d = canvas()
d.arc([14, 30, 46, 62], 200, 340, fill=C, width=W)
d.rounded_rectangle([10, 40, 60, 66], radius=8, outline=C, width=W)
d.line([26, 40, 32, 22], fill=C, width=W)
d.line([32, 22, 46, 26], fill=C, width=W)
d.ellipse([24, 70, 40, 86], outline=C, width=W)
d.ellipse([48, 70, 64, 86], outline=C, width=W)
img.save("lenscabin-miniapp/images/icon-cart.png")

# 购物袋
img, d = canvas()
d.rounded_rectangle([18, 32, 78, 84], radius=10, outline=C, width=W)
d.arc([30, 10, 66, 42], 0, 180, fill=C, width=W)
d.line([42, 50, 54, 50], fill=C, width=W)
img.save("lenscabin-miniapp/images/icon-bag.png")

print("3 white icons regenerated (uniform style)")
