# -*- coding: utf-8 -*-
"""深灰色线性摄像机图标（白底按钮上用）"""
from PIL import Image, ImageDraw
img = Image.new("RGBA", (96, 96), (0, 0, 0, 0))
d = ImageDraw.Draw(img)
c = (26, 26, 26, 255)
W = 7
d.rounded_rectangle([8, 36, 88, 80], radius=14, outline=c, width=W)
d.rounded_rectangle([30, 26, 50, 40], radius=6, outline=c, width=W)
d.ellipse([34, 44, 62, 72], outline=c, width=W)
d.ellipse([42, 52, 54, 64], outline=c, width=W)
img.save("lenscabin-miniapp/images/icon-cam-dark.png")
print("saved icon-cam-dark.png")
