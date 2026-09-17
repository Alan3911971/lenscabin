from PIL import Image, ImageDraw
img = Image.new("RGB", (720, 1280), (245, 247, 255))
d = ImageDraw.Draw(img)
# 简单封面：渐变感+圆角镜框图形
for i in range(720):
    shade = int(240 - i * 0.1)
    d.line([(i, 0), (i, 1280)], fill=(shade, shade, 255))
# 眼镜图形
d.ellipse([190, 480, 360, 700], outline=(40, 60, 120), width=18)
d.ellipse([360, 480, 530, 700], outline=(40, 60, 120), width=18)
d.line([360, 585, 360, 585], fill=(40, 60, 120), width=18)
d.line([185, 585, 100, 550], fill=(40, 60, 120), width=18)
d.line([535, 585, 620, 550], fill=(40, 60, 120), width=18)
img.save("/tmp/cover_real.png")
print("saved 720x1280")
