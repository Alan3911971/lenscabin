# -*- coding: utf-8 -*-
"""画一个简洁线性摄像机图标 PNG（透明底，深灰色 #1a1a1a）"""
from PIL import Image, ImageDraw

size = 96
img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
d = ImageDraw.Draw(img)
c = (26, 26, 26, 255)  # 深灰 #1a1a1a
w = 7  # 线宽

# 机身: 圆角矩形 (8, 30) - (88, 78)
d.rounded_rectangle([8, 34, 88, 78], radius=14, outline=c, width=w)
# 顶部凸起: 小矩形 (30, 22) - (48, 36) 圆角
d.rounded_rectangle([30, 24, 50, 38], radius=6, outline=c, width=w)
# 镜头: 圆 (48, 56) r=14
d.ellipse([34, 42, 62, 70], outline=c, width=w)
# 镜头内圈: 圆 r=6
d.ellipse([42, 50, 54, 62], outline=c, width=w)

img.save("lenscabin-miniapp/images/tryon-cam.png")
print("saved tryon-cam.png", img.size)
