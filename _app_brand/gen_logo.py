# -*- coding: utf-8 -*-
"""LensCabin 店员端 App 全新 logo 生成器（纯几何、可复现）。

输出：
  _app_brand/候选对比.png / 旧新对比.png / logo_master.png / logo_512.png / logo_master.svg
  _app_v2/android/.../mipmap-*/ic_launcher*.png + adaptive icon 资源
  _app_v2/favicon.svg
"""
import os, math
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "_app_brand")
RES = os.path.join(ROOT, "_app_v2", "android", "app", "src", "main", "res")
os.makedirs(OUT, exist_ok=True)

# 108 单位逻辑画布（与 Android adaptive icon 一致），安全区 21..87
S = 108.0
NAVY = (24, 43, 99, 255)      # #182B63 深靛蓝 —— 主推底色
BLUE = (37, 99, 235, 255)     # #2563EB 品牌蓝
TEAL = (14, 59, 69, 255)      # #0E3B45 深墨青
WHITE = (255, 255, 255, 255)
GOLD = (242, 200, 121, 255)   # #F2C879 暖金
GOLD_DEEP = (200, 169, 90, 255)


def rr(d, box, r, fill):
    d.rounded_rectangle(box, radius=r, fill=fill)


def circle(d, cx, cy, rad, fill):
    d.ellipse((cx - rad, cy - rad, cx + rad, cy + rad), fill=fill)


def canvas(size, bg=None, ss=4):
    """size 为目标边长，ss 为超采样倍率"""
    n = size * ss
    im = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    k = n / S
    if bg:
        rr(d, (0, 0, n - 1, n - 1), n * 0.225, bg)
    return im, d, k


def finish(im, size, ss=4):
    return im.resize((size, size), Image.LANCZOS)


def lens_path_mask(n, k):
    """两外圆交叠的透镜（杏仁）掩码"""
    m = Image.new("L", (n, n), 0)
    dm = ImageDraw.Draw(m)
    a = Image.new("L", (n, n), 0)
    da = ImageDraw.Draw(a)
    circle(da, 42 * k, 54 * k, 21 * k, 255)
    b = Image.new("L", (n, n), 0)
    db = ImageDraw.Draw(b)
    circle(db, 66 * k, 54 * k, 21 * k, 255)
    # 交集 = 相乘近似（用 darker / min）
    import PIL.ImageChops as C
    m = C.darker(a, b)
    return m


def draw_scheme_A(d, k, bg=NAVY, ring=WHITE, lens=GOLD):
    """A 双环透镜：两个白环交叠，中心金色透镜（Lens / 视觉 / 光）"""
    for cx in (42, 66):
        circle(d, cx * k, 54 * k, 21 * k, ring)          # 外圆
        circle(d, cx * k, 54 * k, 12 * k, (0, 0, 0, 0))  # 挖空成环
    # 透镜盖在交叠区（用单独图层填色，避免覆盖到非交叠区域）
    return lens_path_mask(int(round(S * k)), k)


def make_A(size, bg=NAVY, transparent=False, ss=4):
    im, d, k = canvas(size, None if transparent else bg, ss)
    n = size * ss
    for cx in (42, 66):
        circle(d, cx * k, 54 * k, 21 * k, WHITE)
    # 挖空内圆：用底色（透明模式用 alpha 擦除）
    erase = (0, 0, 0, 0) if transparent else bg
    # 透明模式下需要真正擦除 alpha，用蒙版处理
    if transparent:
        inner = Image.new("L", (n, n), 0)
        di = ImageDraw.Draw(inner)
        for cx in (42, 66):
            circle(di, cx * k, 54 * k, 12 * k, 255)
        base = im
        white = Image.new("RGBA", (n, n), WHITE)
        outer_m = Image.new("L", (n, n), 0)
        do = ImageDraw.Draw(outer_m)
        for cx in (42, 66):
            circle(do, cx * k, 54 * k, 21 * k, 255)
        ring_m = Image.new("L", (n, n), 0)
        dr = ImageDraw.Draw(ring_m)
        for cx in (42, 66):
            circle(dr, cx * k, 54 * k, 21 * k, 255)
            circle(dr, cx * k, 54 * k, 12 * k, 0)
        im = Image.composite(white, Image.new("RGBA", (n, n), (0, 0, 0, 0)), ring_m)
        d = ImageDraw.Draw(im)
    else:
        for cx in (42, 66):
            circle(d, cx * k, 54 * k, 12 * k, bg)
    # 金色透镜
    lm = lens_path_mask(n, k)
    gold = Image.new("RGBA", (n, n), GOLD)
    im.paste(gold, (0, 0), lm)
    return finish(im, size, ss)


def make_B(size, ss=4):
    """B LC 字标：几何 L + 开口圆弧 C"""
    im, d, k = canvas(size, BLUE, ss)
    n = size * ss
    # L：竖 + 横（圆角）
    rr(d, (31 * k, 30 * k, 42 * k, 78 * k), 5 * k, WHITE)
    rr(d, (31 * k, 67 * k, 60 * k, 78 * k), 5 * k, WHITE)
    # C：粗圆弧，开口朝右
    box = (45 * k, 33 * k, 87 * k, 75 * k)
    d.arc(box, start=48, end=312, fill=WHITE, width=int(11 * k))
    return finish(im, size, ss)


def make_C(size, ss=4):
    """C 光棱镜片：两片圆角镜片 + 斜向金色光带"""
    im, d, k = canvas(size, TEAL, ss)
    n = size * ss
    rr(d, (23 * k, 37 * k, 51 * k, 71 * k), 9 * k, WHITE)
    rr(d, (57 * k, 37 * k, 85 * k, 71 * k), 9 * k, WHITE)
    rr(d, (51 * k, 51 * k, 57 * k, 57 * k), 2 * k, WHITE)
    # 斜光带：半透明金，跨过两片镜片
    band = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    bd = ImageDraw.Draw(band)
    bd.polygon([(24 * k, 82 * k), (34 * k, 82 * k), (84 * k, 26 * k),
                (74 * k, 26 * k)], fill=GOLD)
    band = band.filter(ImageFilter.GaussianBlur(0.6 * k))
    im = Image.alpha_composite(im, band)
    # 光带只保留在图标圆角内（画布已裁）
    return finish(im, size, ss)


SCHEMES = {"A 双环透镜": make_A, "B LC 字标": make_B, "C 光棱镜片": make_C}


def font(sz):
    for p in ("C:/Windows/Fonts/msyh.ttc", "C:/Windows/Fonts/simhei.ttf",
              "C:/Windows/Fonts/msyhbd.ttc"):
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, sz)
            except Exception:
                pass
    return ImageFont.load_default()


def label(d, xy, text, sz, color):
    d.text(xy, text, font=font(sz), fill=color)


def build_compare():
    tile, gap, pad = 240, 34, 40
    W = pad * 2 + tile * 3 + gap * 2
    H = 400
    im = Image.new("RGB", (W, H), (247, 249, 252))
    d = ImageDraw.Draw(im)
    label(d, (pad, 22), "LensCabin 店员端 · 全新 App Logo 候选", 24, (17, 24, 39))
    label(d, (pad, 58), "旧版为紫底白色描边眼镜；三套新方案均为纯色几何、无外框、小尺寸可辨", 14, (100, 116, 139))
    names = list(SCHEMES)
    for i, name in enumerate(names):
        x = pad + i * (tile + gap)
        ico = SCHEMES[name](tile)
        # 阴影
        sh = Image.new("RGBA", (tile + 24, tile + 24), (0, 0, 0, 0))
        ds = ImageDraw.Draw(sh)
        rr(ds, (12, 14, tile + 12, tile + 14), 54, (15, 23, 42, 42))
        sh = sh.filter(ImageFilter.GaussianBlur(12))
        im.paste(sh, (x - 12, 100 - 12), sh)
        im.paste(ico, (x, 100), ico)
        label(d, (x, 356), name, 18, (17, 24, 39))
        if i == 0:
            d.rounded_rectangle((x, 100, x + tile, 100 + tile), radius=54,
                                outline=(242, 200, 121), width=4)
            label(d, (x + 118, 356), "★ 主推", 14, (180, 130, 30))
    im.save(os.path.join(OUT, "候选对比.png"))


def build_old_new():
    tile, gap, pad = 220, 60, 44
    W = pad * 2 + tile * 2 + gap
    H = 350
    im = Image.new("RGB", (W, H), (247, 249, 252))
    d = ImageDraw.Draw(im)
    label(d, (pad, 22), "旧版 → 新版", 24, (17, 24, 39))
    old = Image.open(os.path.join(OUT, "_old_icon_zoom.png")).convert("RGBA").resize((tile, tile), Image.LANCZOS)
    new = make_A(tile)
    im.paste(old, (pad, 96), old)
    im.paste(new, (pad + tile + gap, 96), new)
    label(d, (pad, 322), "旧：紫底 + 白色线稿眼镜（具象）", 14, (100, 116, 139))
    label(d, (pad + tile + gap, 322), "新：深靛蓝 + 双环透镜（抽象几何）", 14, (100, 116, 139))
    # 箭头
    d.line((pad + tile + 12, 206, pad + tile + gap - 12, 206), fill=(148, 163, 184), width=3)
    d.polygon([(pad + tile + gap - 12, 206), (pad + tile + gap - 22, 200),
               (pad + tile + gap - 22, 212)], fill=(148, 163, 184))
    im.save(os.path.join(OUT, "旧新对比.png"))


def build_master():
    """主视觉：大图 + 三档小尺寸展示，验证 48/32/24px 可辨性"""
    W, H = 980, 460
    im = Image.new("RGB", (W, H), (247, 249, 252))
    d = ImageDraw.Draw(im)
    label(d, (40, 26), "主推方案 A · 双环透镜", 26, (17, 24, 39))
    label(d, (40, 66), "两片镜环交叠，交叠处形成金色透镜 —— 既是 Lens（镜片），也是 Cabin（观察窗）", 15, (100, 116, 139))
    big = make_A(320)
    im.paste(big, (40, 116), big)
    label(d, (40, 444 - 18), "512px 主视觉", 13, (100, 116, 139))
    x = 420
    for sz, cap in ((96, "96px 桌面"), (48, "48px 启动器"), (32, "32px 通知栏"), (24, "24px 最小")):
        ico = make_A(sz)
        im.paste(ico, (x, 150), ico)
        label(d, (x, 150 + sz + 14), cap, 13, (100, 116, 139))
        x += 132
    # 色卡
    y = 300
    label(d, (420, y - 26), "配色", 15, (17, 24, 39))
    for i, (c, txt) in enumerate(((NAVY, "#182B63 底色"), (WHITE, "#FFFFFF 镜环"), (GOLD, "#F2C879 透镜"))):
        xx = 420 + i * 180
        d.rounded_rectangle((xx, y, xx + 46, y + 46), radius=10, fill=c, outline=(203, 213, 225), width=1)
        label(d, (xx + 56, y + 14), txt, 13, (71, 85, 105))
    im.save(os.path.join(OUT, "logo_master.png"))
    make_A(512).save(os.path.join(OUT, "logo_512.png"))


SVG = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="512" height="512">
  <defs>
    <clipPath id="sq"><rect width="108" height="108" rx="24" ry="24"/></clipPath>
    <clipPath id="ca"><circle cx="42" cy="54" r="21"/></clipPath>
    <clipPath id="cb"><circle cx="66" cy="54" r="21"/></clipPath>
  </defs>
  <g clip-path="url(#sq)">
    <rect width="108" height="108" fill="#182B63"/>
    <g fill="none" stroke="#FFFFFF" stroke-width="9">
      <circle cx="42" cy="54" r="16.5"/>
      <circle cx="66" cy="54" r="16.5"/>
    </g>
    <!-- 金色透镜 = 两外圆的交集；嵌套 clipPath 求交，与 PNG 位图完全一致 -->
    <g clip-path="url(#ca)"><g clip-path="url(#cb)">
      <rect x="21" y="33" width="66" height="42" fill="#F2C879"/>
    </g></g>
  </g>
</svg>
'''

ADAPTIVE_XML = '''<?xml version="1.0" encoding="utf-8"?>
<!-- 全新 logo（2026-11-11）：foreground 为 108dp 透明图层，图形落在 21..87 安全区内 -->
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background"/>
    <foreground android:drawable="@mipmap/ic_launcher_foreground"/>
</adaptive-icon>
'''

BG_XML = '''<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="#182B63"/>
</shape>
'''

FAVICON = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108">
<defs>
<clipPath id="sq"><rect width="108" height="108" rx="24" ry="24"/></clipPath>
<clipPath id="ca"><circle cx="42" cy="54" r="21"/></clipPath>
<clipPath id="cb"><circle cx="66" cy="54" r="21"/></clipPath>
</defs>
<g clip-path="url(#sq)">
<rect width="108" height="108" fill="#182B63"/>
<g fill="none" stroke="#fff" stroke-width="9">
<circle cx="42" cy="54" r="16.5"/><circle cx="66" cy="54" r="16.5"/>
</g>
<g clip-path="url(#ca)"><g clip-path="url(#cb)">
<rect x="21" y="33" width="66" height="42" fill="#F2C879"/>
</g></g>
</g>
</svg>
'''


def write_android():
    sizes = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    made = []
    for q, sz in sizes.items():
        p = os.path.join(RES, "mipmap-" + q, "ic_launcher.png")
        os.makedirs(os.path.dirname(p), exist_ok=True)
        make_A(sz).save(p)
        made.append(p)
        rp = os.path.join(RES, "mipmap-" + q, "ic_launcher_round.png")
        make_A(sz).save(rp)
    # adaptive foreground：108dp 画布、透明底、图形居中安全区
    fg = os.path.join(RES, "mipmap-xxxhdpi", "ic_launcher_foreground.png")
    make_A(432, transparent=True).save(fg)
    made.append(fg)
    with open(os.path.join(RES, "drawable", "ic_launcher_background.xml"), "w", encoding="utf-8") as f:
        f.write(BG_XML)
    with open(os.path.join(RES, "mipmap-anydpi-v26", "ic_launcher.xml"), "w", encoding="utf-8") as f:
        f.write(ADAPTIVE_XML)
    with open(os.path.join(RES, "mipmap-anydpi-v26", "ic_launcher_round.xml"), "w", encoding="utf-8") as f:
        f.write(ADAPTIVE_XML)
    with open(os.path.join(OUT, "logo_master.svg"), "w", encoding="utf-8") as f:
        f.write(SVG)
    with open(os.path.join(ROOT, "_app_v2", "favicon.svg"), "w", encoding="utf-8") as f:
        f.write(FAVICON)
    with open(os.path.join(RES, "values", "colors.xml"), "w", encoding="utf-8") as f:
        f.write('''<?xml version="1.0" encoding="utf-8"?>
<resources>
    <!-- 全新 logo 品牌色（2026-11-11），与 _app_brand/logo_master.svg 一致 -->
    <color name="brand">#182B63</color>
    <color name="ic_bg">#182B63</color>
    <color name="lens_gold">#F2C879</color>
</resources>
''')
    return made


if __name__ == "__main__":
    build_compare()
    build_old_new()
    build_master()
    made = write_android()
    print("视觉稿:", [f for f in ("候选对比.png", "旧新对比.png", "logo_master.png", "logo_512.png", "logo_master.svg")])
    print("Android 资源写入:", len(made), "个 PNG + 4 个 XML")
