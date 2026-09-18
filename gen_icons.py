# -*- coding: utf-8 -*-
"""画三个白色线性图标 PNG（深色按钮底上用）：摄像机/购物车/购物袋"""
from PIL import Image, ImageDraw

def new_canvas():
    img = Image.new("RGBA", (96, 96), (0, 0, 0, 0))
    return img, ImageDraw.Draw(img)

WHITE = (255, 255, 255, 255)
W = 7

# 1) 摄像机
img, d = new_canvas()
d.rounded_rectangle([8, 36, 88, 80], radius=14, outline=WHITE, width=W)     # 机身
d.rounded_rectangle([30, 26, 50, 40], radius=6, outline=WHITE, width=W)     # 顶部凸起
d.ellipse([34, 44, 62, 72], outline=WHITE, width=W)                          # 镜头
d.ellipse([42, 52, 54, 64], outline=WHITE, width=W)                          # 内圈
img.save("lenscabin-miniapp/images/icon-cam.png")

# 2) 购物车
img, d = new_canvas()
d.arc([14, 30, 46, 62], 200, 340, fill=WHITE, width=W)                       # 提手
d.rounded_rectangle([10, 40, 60, 66], radius=8, outline=WHITE, width=W)      # 车筐
d.line([26, 40, 32, 22], fill=WHITE, width=W)                                # 竖杆
d.line([32, 22, 46, 26], fill=WHITE, width=W)                                # 横杆
d.ellipse([24, 70, 40, 86], outline=WHITE, width=W)                          # 左轮
d.ellipse([48, 70, 64, 86], outline=WHITE, width=W)                          # 右轮
img.save("lenscabin-miniapp/images/icon-cart.png")

# 3) 购物袋
img, d = new_canvas()
d.rounded_rectangle([18, 32, 78, 84], radius=10, outline=WHITE, width=W)     # 袋身
d.arc([30, 10, 66, 42], 0, 180, fill=WHITE, width=W)                         # 提手
d.line([42, 50, 54, 50], fill=WHITE, width=W)                                # 中间折线
img.save("lenscabin-miniapp/images/icon-bag.png")

print("saved 3 icons")
