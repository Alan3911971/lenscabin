# -*- coding: utf-8 -*-
"""把预览 HTML 里 404 的假商品/分类图替换为内联 SVG 占位图（data-URI），banner 真实图保留。"""
import re, urllib.parse

HTML = "D:/workspace-java/lenscabin-platform/_miniapp_redesign_preview.html"

# 6 种镜框形态线稿（统一米底 + 暖灰描边），按图片编号取模
FRAMES = [
    # 0 方框（p1 轻量钛合金方框）
    "<rect x='42' y='78' width='52' height='42' rx='8'/><rect x='106' y='78' width='52' height='42' rx='8'/><path d='M94 92q6 -6 12 0'/><path d='M42 88L24 80M158 88l18 -8'/>",
    # 1 圆框（p2 复古圆框）
    "<circle cx='70' cy='98' r='27'/><circle cx='130' cy='98' r='27'/><path d='M97 96q6 -6 12 0'/><path d='M43 90L26 82M157 90l17 -8'/>",
    # 2 商务方框（p3）
    "<rect x='40' y='76' width='56' height='44' rx='6'/><rect x='104' y='76' width='56' height='44' rx='6'/><path d='M96 90q4 -6 8 0'/><path d='M40 86L22 78M160 86l18 -8'/>",
    # 3 运动泳镜（p4）
    "<path d='M38 84q62 -22 124 0q10 26 -10 40q-52 16 -104 0q-20 -14 -10 -40z'/><path d='M100 66v18'/><path d='M46 78q54 -16 108 0'/>",
    # 4 猫眼（p5）
    "<path d='M44 92q10 -26 44 -18q34 -8 44 18q-6 30 -44 30q-38 0 -44 -30z'/><path d='M96 84q4 -5 8 0'/><path d='M46 84L28 76M154 84l18 -8'/>",
    # 5 细边圆（p6）
    "<circle cx='70' cy='98' r='26'/><circle cx='130' cy='98' r='26'/><path d='M97 96q6 -6 12 0'/><path d='M44 90L28 84M156 90l16 -6'/>",
]

def svg_uri(idx):
    body = FRAMES[idx % len(FRAMES)]
    svg = ("<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 200 200'>"
           "<rect width='200' height='200' fill='#efece5'/>"
           "<g fill='none' stroke='#a8a093' stroke-width='5' stroke-linecap='round' stroke-linejoin='round'>"
           + body + "</g></svg>")
    return "data:image/svg+xml," + urllib.parse.quote(svg)

src = open(HTML, encoding="utf-8").read()

def repl(m):
    n = int(m.group(1))
    return svg_uri(n - 1)

# products/pN.jpg 与 categories/cN.jpg 均按编号选形态
new = re.sub(r"https://lenscabin\.com/uploads/(?:products|categories)/(?:p|c)(\d)\.jpg", repl, src)

# 校验：不应再有 404 外链（banner 除外）
leftover = re.findall(r"https://lenscabin\.com/uploads/(?!banners)[^\"]+", new)
print("replaced count:", len(re.findall(r"data:image/svg\+xml", new)))
print("non-banner leftover urls:", leftover or "NONE")
open(HTML, "w", encoding="utf-8").write(new)
print("written.")
