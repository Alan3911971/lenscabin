# -*- coding: utf-8 -*-
"""LensCabin 试镜舱 · 科技感 Logo 生成器（本轮 _app_brand/tech/ 专属）。

本轮目标（用户原话「带科技感」）：
  * 深色科技底（深蓝 #0b1e3a / 近黑蓝 #071122 / 深空 #0a1628），不是浅底白卡。
  * 青蓝荧光：青蓝 #22d3ee / 电光蓝 #38bdf8 / 天蓝 #60a5fa 作发光描边、光效、焦点。
  * 几何 + 未来感：镜头/取景框/棱镜 + 扫描线、对焦角标、同心光环、切角。
  * 呼应「试镜舱」= 舱/观察窗 + 光；「试镜」= 镜片 + 对焦 + 扫描 + 瞳孔。
  * 做减法但保留科技识别点；24px 仍可辨。

三套候选（同一深空底 + 青蓝荧光的家族语言）：
  A 主推「光瞳对焦舱」：八边舱框 + 同心光圈 + 瞳孔六边形 + 扫描线 + 四角对焦标。
  B 备选「棱镜分光」：三角棱镜把一束白光折射成青/蓝/天三色光谱。
  C 备选「对焦扫描环」：对焦环 + 雷达扫描弧 + 十字准星 + 中心焦点。

技术约束：
  * 108 单位逻辑画布（对齐 Android adaptive icon），Pillow 4x 超采样 → LANCZOS。
  * SVG 与 PNG 几何同源（共用同一套 geometry 函数，逐点一致）。
  * 发光用「多层描边 alpha 叠加」实现（SVG stroke-opacity 与 Pillow alpha 合成等价），
    不用随机器件，可复现。
  * 只写 _app_brand/tech/，不动 _app_v2/android/**、build.gradle、favicon，不打包、不 git。

产物（全部在 _app_brand/tech/）：
  logo_tech_master.svg / candidate_b.svg / candidate_c.svg
  候选对比.png / logo_tech_master.png / logo_tech_512.png / gen_tech_logo.py
"""
from __future__ import annotations

import math
import os
import shutil
import subprocess
import tempfile
from typing import Callable, Final, Sequence

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont, ImageStat

# --------------------------------------------------------------------------- #
# 常量
# --------------------------------------------------------------------------- #
OUT: Final[str] = os.path.dirname(os.path.abspath(__file__))
os.makedirs(OUT, exist_ok=True)

S: Final[float] = 108.0        # 逻辑画布边长（与 Android adaptive icon 108dp 一致）
SS: Final[int] = 4             # 超采样倍率
CX: Final[float] = 54.0        # 中心
CY: Final[float] = 54.0

# --------------------------------------------------------------------------- #
# 色值（本轮科技感色板；hex 与 rgb 一一对应）
# --------------------------------------------------------------------------- #
HEX_BG_TOP: Final[str] = "#0b1e3a"    # 深蓝底（上）
HEX_BG_BOT: Final[str] = "#071122"    # 近黑蓝（下）
HEX_CYAN: Final[str] = "#22d3ee"      # 青蓝荧光（主光/焦点）
HEX_BLUE: Final[str] = "#38bdf8"      # 电光蓝（描边）
HEX_SKY: Final[str] = "#60a5fa"       # 天蓝（角标/准星）
HEX_ICE: Final[str] = "#a5f3fc"       # 冰蓝（高光）
HEX_WHITE: Final[str] = "#e5faff"     # 白青（扫描线/入射光）

BG_TOP: Final[tuple[int, int, int]] = (11, 30, 58)
BG_BOT: Final[tuple[int, int, int]] = (7, 17, 34)
CYAN: Final[tuple[int, int, int]] = (34, 211, 238)
BLUE: Final[tuple[int, int, int]] = (56, 189, 248)
SKY: Final[tuple[int, int, int]] = (96, 165, 250)
ICE: Final[tuple[int, int, int]] = (165, 243, 252)
WHITE: Final[tuple[int, int, int]] = (229, 250, 255)

# 排版用（只用于视觉稿，不入图形）
TXT_TITLE: Final[tuple[int, int, int]] = ICE
TXT_BODY: Final[tuple[int, int, int]] = WHITE
TXT_SUB: Final[tuple[int, int, int]] = (108, 142, 178)
TXT_DIM: Final[tuple[int, int, int]] = (72, 96, 128)
TXT_ACC: Final[tuple[int, int, int]] = CYAN

PALETTE: Final[list[tuple[str, tuple[int, int, int], str]]] = [
    (HEX_BG_TOP, BG_TOP, "深蓝底"),
    (HEX_BG_BOT, BG_BOT, "近黑蓝"),
    (HEX_CYAN, CYAN, "青蓝荧光"),
    (HEX_BLUE, BLUE, "电光蓝"),
    (HEX_SKY, SKY, "天蓝"),
    (HEX_ICE, ICE, "冰蓝高光"),
    (HEX_WHITE, WHITE, "白青扫描线"),
]

# 发光分层：宽→窄、透明→实心（SVG 与 Pillow 用同一组参数，保证等价）
GLOW_SPECS: Final[list[tuple[float, float]]] = [
    (3.4, 0.10),
    (2.3, 0.20),
    (1.55, 0.42),
    (1.0, 1.0),
]

# --------------------------------------------------------------------------- #
# 几何（108 单位；SVG 与 Pillow 共用同一来源，保证同源）
# --------------------------------------------------------------------------- #


def octagon(cx: float, cy: float, r: float) -> list[tuple[float, float]]:
    """平顶八边形（舱/取景框），顶点在 22.5° + 45°k。"""
    pts: list[tuple[float, float]] = []
    for k in range(8):
        a = math.radians(22.5 + 45.0 * k)
        pts.append((cx + r * math.cos(a), cy - r * math.sin(a)))
    return pts


def hexagon(cx: float, cy: float, r: float) -> list[tuple[float, float]]:
    """平顶六边形（光圈/瞳孔开口），顶点在 90° 起逆时针。"""
    pts: list[tuple[float, float]] = []
    for deg in (90, 150, 210, 270, 330, 30):
        a = math.radians(deg)
        pts.append((cx + r * math.cos(a), cy - r * math.sin(a)))
    return pts


def screen_pt(cx: float, cy: float, r: float, deg: float) -> tuple[float, float]:
    """屏幕坐标系（y 向下）上、以 3 点钟为 0°、顺时针为正向的角度取点。

    仅用于圆弧端点（与 Pillow ellipse.arc / SVG path A 的角度约定一致）。
    """
    a = math.radians(deg)
    return (cx + r * math.cos(a), cy + r * math.sin(a))


def seams() -> list[tuple[tuple[float, float], tuple[float, float]]]:
    """光圈叶片缝：内六边形(r=13)顶点 → 外环(r=21)同角度点，共 6 条。"""
    out: list[tuple[tuple[float, float], tuple[float, float]]] = []
    for deg in (30, 90, 150, 210, 270, 330):
        a = math.radians(deg)
        p_in = (CX + 13.0 * math.cos(a), CY - 13.0 * math.sin(a))
        p_out = (CX + 21.0 * math.cos(a), CY - 21.0 * math.sin(a))
        out.append((p_in, p_out))
    return out


BRACKETS: Final[list[tuple[tuple[float, float], tuple[float, float]]]] = [
    ((9, 9), (22, 9)), ((9, 9), (9, 22)),
    ((99, 9), (86, 9)), ((99, 9), (99, 22)),
    ((9, 99), (22, 99)), ((9, 99), (9, 86)),
    ((99, 99), (86, 99)), ((99, 99), (99, 86)),
]


def fmt(pts: Sequence[tuple[float, float]]) -> str:
    """把点序列格式化为 SVG points 属性。"""
    return " ".join(f"{x:.2f},{y:.2f}" for x, y in pts)


# --------------------------------------------------------------------------- #
# Pillow 绘制原语（RGBA alpha 合成，与 SVG alpha 叠加等价）
# --------------------------------------------------------------------------- #


def layer(canvas: Image.Image, mask: Image.Image, rgb: tuple[int, int, int],
          alpha: int) -> Image.Image:
    """把 mask 转成指定颜色的半透明层，alpha 合成到画布上。"""
    if alpha != 255:
        mask = mask.point(lambda v, a=alpha: v * a // 255)
    lay: Image.Image = Image.new("RGBA", canvas.size, rgb + (0,))
    lay.putalpha(mask)
    return Image.alpha_composite(canvas, lay)


def new_mask(n: int) -> tuple[Image.Image, ImageDraw.ImageDraw]:
    m: Image.Image = Image.new("L", (n, n), 0)
    return m, ImageDraw.Draw(m)


def _polyline(md: ImageDraw.ImageDraw, pts: Sequence[tuple[float, float]],
              w: int) -> None:
    if w > 1:
        md.line(list(pts), fill=255, width=w, joint="curve")
    else:
        md.line(list(pts), fill=255, width=w)


def _round_caps(md: ImageDraw.ImageDraw, pts: Sequence[tuple[float, float]],
                w: int) -> None:
    r: float = w / 2.0
    for x, y in pts:
        md.ellipse((x - r, y - r, x + r, y + r), fill=255)


def sh_line(p1: tuple[float, float], p2: tuple[float, float],
            k: float) -> Callable[[ImageDraw.ImageDraw, int], None]:
    a = (p1[0] * k, p1[1] * k)
    b = (p2[0] * k, p2[1] * k)

    def f(md: ImageDraw.ImageDraw, w: int) -> None:
        _polyline(md, (a, b), w)
        _round_caps(md, (a, b), w)

    return f


def sh_poly_outline(pts: Sequence[tuple[float, float]],
                    k: float) -> Callable[[ImageDraw.ImageDraw, int], None]:
    P = [(x * k, y * k) for x, y in pts]

    def f(md: ImageDraw.ImageDraw, w: int) -> None:
        _polyline(md, P + [P[0]], w)

    return f


def sh_poly_fill(pts: Sequence[tuple[float, float]],
                 k: float) -> Callable[[ImageDraw.ImageDraw, int], None]:
    P = [(x * k, y * k) for x, y in pts]

    def f(md: ImageDraw.ImageDraw, w: int) -> None:
        md.polygon(P, fill=255)

    return f


def sh_circle(cx: float, cy: float, r: float,
              k: float) -> Callable[[ImageDraw.ImageDraw, int], None]:
    box = ((cx - r) * k, (cy - r) * k, (cx + r) * k, (cy + r) * k)

    def f(md: ImageDraw.ImageDraw, w: int) -> None:
        md.ellipse(box, outline=255, width=w)

    return f


def sh_arc(cx: float, cy: float, r: float, start: float, end: float,
           k: float) -> Callable[[ImageDraw.ImageDraw, int], None]:
    box = ((cx - r) * k, (cy - r) * k, (cx + r) * k, (cy + r) * k)

    def f(md: ImageDraw.ImageDraw, w: int) -> None:
        md.arc(box, start, end, fill=255, width=w)

    return f


def stroke(canvas: Image.Image,
           shape_fn: Callable[[ImageDraw.ImageDraw, int], None],
           width: float, rgb: tuple[int, int, int], k: float,
           specs: Sequence[tuple[float, float]] = GLOW_SPECS) -> Image.Image:
    """多层描边（发光）：先画宽而透明的，再画窄而实心的。"""
    n: int = canvas.size[0]
    for mult, op in specs:
        wpx: int = max(1, int(round(width * mult * k)))
        m, md = new_mask(n)
        shape_fn(md, wpx)
        canvas = layer(canvas, m, rgb, int(round(op * 255)))
    return canvas


def fill(canvas: Image.Image,
         shape_fn: Callable[[ImageDraw.ImageDraw, int], None],
         rgb: tuple[int, int, int], k: float, alpha: int = 255) -> Image.Image:
    n: int = canvas.size[0]
    m, md = new_mask(n)
    shape_fn(md, 1)
    return layer(canvas, m, rgb, alpha)


def dot(canvas: Image.Image, cx: float, cy: float, r: float,
        rgb: tuple[int, int, int], k: float) -> Image.Image:
    """带发光的小圆点（同心实心圆 alpha 叠加）。"""
    n: int = canvas.size[0]
    for mult, op in GLOW_SPECS:
        rr: float = r * mult
        box = ((cx - rr) * k, (cy - rr) * k, (cx + rr) * k, (cy + rr) * k)
        m, md = new_mask(n)
        md.ellipse(box, fill=255)
        canvas = layer(canvas, m, rgb, int(round(op * 255)))
    return canvas


def add_linear_bg(canvas: Image.Image,
                  top: tuple[int, int, int],
                  bottom: tuple[int, int, int]) -> Image.Image:
    n: int = canvas.size[0]
    md = ImageDraw.Draw(canvas)
    for y in range(n):
        t: float = y / (n - 1)
        c: tuple[int, int, int] = tuple(
            int(round(a + (b - a) * t)) for a, b in zip(top, bottom))
        md.line(((0, y), (n, y)), fill=c)
    return canvas


def add_radial_glow(canvas: Image.Image, cx: float, cy: float, radius: float,
                    rgb: tuple[int, int, int], peak: float,
                    k: float) -> Image.Image:
    """径向光晕（中心亮 → 边缘透明，线性衰减 + 轻微模糊去色带）。"""
    n: int = canvas.size[0]
    m, md = new_mask(n)
    steps: int = 64
    for i in range(steps, 0, -1):
        rr: float = radius * k * i / steps
        gray: int = int(255 * (1.0 - i / steps))
        if gray <= 0:
            continue
        md.ellipse((cx * k - rr, cy * k - rr, cx * k + rr, cy * k + rr),
                   fill=gray)
    m = m.filter(ImageFilter.GaussianBlur(max(1, int(k * 1.2))))
    return layer(canvas, m, rgb, int(round(peak * 255)))


# --------------------------------------------------------------------------- #
# 三套候选
# --------------------------------------------------------------------------- #


def draw_master(canvas: Image.Image, k: float) -> Image.Image:
    """A 主推「光瞳对焦舱」。"""
    # 四角对焦标
    for p1, p2 in BRACKETS:
        canvas = stroke(canvas, sh_line(p1, p2, k), 2.2, SKY, k)
    # 八边舱框
    canvas = stroke(canvas, sh_poly_outline(octagon(CX, CY, 36.0), k), 3.0, CYAN, k)
    # 同心光圈外环
    canvas = stroke(canvas, sh_circle(CX, CY, 21.0, k), 2.5, BLUE, k)
    # 光圈叶片六边形
    canvas = stroke(canvas, sh_poly_outline(hexagon(CX, CY, 13.0), k), 1.6, ICE, k,
                    specs=[(1.0, 0.9)])
    # 叶片缝
    for p1, p2 in seams():
        canvas = stroke(canvas, sh_line(p1, p2, k), 1.2, ICE, k, specs=[(1.0, 0.55)])
    # 瞳孔开口（青蓝实心 + 冰蓝内芯）
    canvas = fill(canvas, sh_poly_fill(hexagon(CX, CY, 7.5), k), CYAN, k)
    canvas = fill(canvas, sh_poly_fill(hexagon(CX, CY, 4.2), k), ICE, k)
    # 扫描线 + 上下细线
    canvas = stroke(canvas, sh_line((44, 54), (64, 54), k), 1.8, WHITE, k)
    canvas = stroke(canvas, sh_line((47, 50), (61, 50), k), 1.0, CYAN, k,
                    specs=[(1.0, 0.5)])
    canvas = stroke(canvas, sh_line((47, 58), (61, 58), k), 1.0, CYAN, k,
                    specs=[(1.0, 0.5)])
    return canvas


def draw_b(canvas: Image.Image, k: float) -> Image.Image:
    """B 备选「棱镜分光」。"""
    for p1, p2 in BRACKETS:
        canvas = stroke(canvas, sh_line(p1, p2, k), 2.2, SKY, k)
    prism: list[tuple[float, float]] = [(54, 27), (36, 63), (72, 63)]
    canvas = fill(canvas, sh_poly_fill(prism, k), CYAN, k, alpha=40)
    canvas = stroke(canvas, sh_poly_outline(prism, k), 2.5, CYAN, k)
    canvas = stroke(canvas, sh_line((16, 45), (45, 45), k), 2.0, WHITE, k)
    canvas = stroke(canvas, sh_line((63, 45), (88, 33), k), 2.0, CYAN, k)
    canvas = stroke(canvas, sh_line((63, 45), (92, 45), k), 2.0, BLUE, k)
    canvas = stroke(canvas, sh_line((63, 45), (88, 57), k), 2.0, SKY, k)
    return canvas


def draw_c(canvas: Image.Image, k: float) -> Image.Image:
    """C 备选「对焦扫描环」。"""
    for p1, p2 in BRACKETS:
        canvas = stroke(canvas, sh_line(p1, p2, k), 2.2, SKY, k)
    canvas = stroke(canvas, sh_circle(CX, CY, 31.0, k), 3.0, BLUE, k)
    canvas = stroke(canvas, sh_arc(CX, CY, 31.0, -90.0, 30.0, k), 3.0, CYAN, k)
    lead: tuple[float, float] = screen_pt(CX, CY, 31.0, 30.0)
    canvas = dot(canvas, lead[0], lead[1], 3.2, ICE, k)
    for p1, p2 in (((24, 54), (42, 54)), ((66, 54), (84, 54)),
                   ((54, 24), (54, 42)), ((54, 66), (54, 84))):
        canvas = stroke(canvas, sh_line(p1, p2, k), 2.0, SKY, k)
    canvas = dot(canvas, CX, CY, 3.0, CYAN, k)
    return canvas


DRAW: Final[dict[str, Callable[[Image.Image, float], Image.Image]]] = {
    "A": draw_master,
    "B": draw_b,
    "C": draw_c,
}


def render(key: str, size: int) -> Image.Image:
    """按候选 key 渲染指定边长位图（4x 超采样 → LANCZOS）。"""
    n: int = size * SS
    canvas: Image.Image = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    k: float = n / S
    canvas = add_linear_bg(canvas, BG_TOP, BG_BOT)
    canvas = add_radial_glow(canvas, CX, CY, 42.0, CYAN, 0.20, k)
    if key == "A":
        canvas = add_radial_glow(canvas, CX, CY, 13.0, CYAN, 0.50, k)
    canvas = DRAW[key](canvas, k)
    return canvas.convert("RGB").resize((size, size), Image.Resampling.LANCZOS)


# --------------------------------------------------------------------------- #
# SVG 源（与 Pillow 共用 geometry，发光 = 同参数 stroke-opacity 多层）
# --------------------------------------------------------------------------- #


def svg_layers(shapes: str, width: float, color: str, cap: bool = True) -> str:
    cap_attr: str = (' stroke-linecap="round" stroke-linejoin="round"'
                     if cap else ' stroke-linejoin="round"')
    parts: list[str] = []
    for mult, op in GLOW_SPECS:
        w: float = round(width * mult, 3)
        o: float = round(op, 3)
        parts.append(
            f'  <g fill="none" stroke="{color}" stroke-width="{w}" '
            f'stroke-opacity="{o}"{cap_attr}>')
        parts.append(shapes)
        parts.append('  </g>')
    return "\n".join(parts)


def svg_lines(pairs: Sequence[tuple[tuple[float, float], tuple[float, float]]]) -> str:
    return "\n".join(
        f'    <line x1="{a[0]:.2f}" y1="{a[1]:.2f}" '
        f'x2="{b[0]:.2f}" y2="{b[1]:.2f}"/>' for a, b in pairs)


SVG_HEAD_A: Final[str] = """<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="0 0 108 108">
  <defs>
    <linearGradient id="bg" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="0" y2="108">
      <stop offset="0%" stop-color="{bg_top}"/>
      <stop offset="100%" stop-color="{bg_bot}"/>
    </linearGradient>
    <radialGradient id="glowFull" gradientUnits="userSpaceOnUse" cx="54" cy="54" r="42">
      <stop offset="0%" stop-color="{cyan}" stop-opacity="0.20"/>
      <stop offset="100%" stop-color="{cyan}" stop-opacity="0"/>
    </radialGradient>
    <radialGradient id="glowCore" gradientUnits="userSpaceOnUse" cx="54" cy="54" r="13">
      <stop offset="0%" stop-color="{cyan}" stop-opacity="0.50"/>
      <stop offset="100%" stop-color="{cyan}" stop-opacity="0"/>
    </radialGradient>
  </defs>
  <rect width="108" height="108" fill="url(#bg)"/>
  <rect width="108" height="108" fill="url(#glowFull)"/>
  <rect width="108" height="108" fill="url(#glowCore)"/>
"""

SVG_HEAD_BC: Final[str] = """<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="0 0 108 108">
  <defs>
    <linearGradient id="bg" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="0" y2="108">
      <stop offset="0%" stop-color="{bg_top}"/>
      <stop offset="100%" stop-color="{bg_bot}"/>
    </linearGradient>
    <radialGradient id="glowFull" gradientUnits="userSpaceOnUse" cx="54" cy="54" r="42">
      <stop offset="0%" stop-color="{cyan}" stop-opacity="0.20"/>
      <stop offset="100%" stop-color="{cyan}" stop-opacity="0"/>
    </radialGradient>
  </defs>
  <rect width="108" height="108" fill="url(#bg)"/>
  <rect width="108" height="108" fill="url(#glowFull)"/>
"""

SVG_TAIL: Final[str] = "</svg>\n"


def svg_master() -> str:
    colors: dict[str, str] = {
        "bg_top": HEX_BG_TOP, "bg_bot": HEX_BG_BOT, "cyan": HEX_CYAN,
    }
    oct_pts: str = fmt(octagon(CX, CY, 36.0))
    iris_pts: str = fmt(hexagon(CX, CY, 13.0))
    ap_pts: str = fmt(hexagon(CX, CY, 7.5))
    ap_core: str = fmt(hexagon(CX, CY, 4.2))

    body: list[str] = []
    body.append(svg_layers(svg_lines(BRACKETS), 2.2, HEX_SKY))
    body.append(svg_layers(f'    <polygon points="{oct_pts}"/>', 3.0, HEX_CYAN))
    body.append(svg_layers(f'    <circle cx="54" cy="54" r="21"/>', 2.5, HEX_BLUE))
    body.append(
        f'  <polygon points="{iris_pts}" fill="none" stroke="{HEX_ICE}" '
        f'stroke-width="1.6" stroke-opacity="0.9" stroke-linejoin="round"/>')
    body.append(
        f'  <g fill="none" stroke="{HEX_ICE}" stroke-width="1.2" '
        f'stroke-opacity="0.55" stroke-linecap="round">\n'
        f'{svg_lines(seams())}\n  </g>')
    body.append(f'  <polygon points="{ap_pts}" fill="{HEX_CYAN}"/>')
    body.append(f'  <polygon points="{ap_core}" fill="{HEX_ICE}"/>')
    body.append(svg_layers(
        f'    <line x1="44" y1="54" x2="64" y2="54"/>', 1.8, HEX_WHITE))
    body.append(
        f'  <g fill="none" stroke="{HEX_CYAN}" stroke-width="1" '
        f'stroke-opacity="0.5" stroke-linecap="round">\n'
        f'    <line x1="47" y1="50" x2="61" y2="50"/>\n'
        f'    <line x1="47" y1="58" x2="61" y2="58"/>\n  </g>')
    return SVG_HEAD_A.format(**colors) + "\n".join(body) + "\n" + SVG_TAIL


def svg_b() -> str:
    colors: dict[str, str] = {
        "bg_top": HEX_BG_TOP, "bg_bot": HEX_BG_BOT, "cyan": HEX_CYAN,
    }
    prism: str = fmt([(54, 27), (36, 63), (72, 63)])
    body: list[str] = []
    body.append(svg_layers(svg_lines(BRACKETS), 2.2, HEX_SKY))
    body.append(f'  <polygon points="{prism}" fill="{HEX_CYAN}" fill-opacity="0.16"/>')
    body.append(svg_layers(f'    <polygon points="{prism}"/>', 2.5, HEX_CYAN))
    body.append(svg_layers(
        f'    <line x1="16" y1="45" x2="45" y2="45"/>', 2.0, HEX_WHITE))
    body.append(svg_layers(
        f'    <line x1="63" y1="45" x2="88" y2="33"/>', 2.0, HEX_CYAN))
    body.append(svg_layers(
        f'    <line x1="63" y1="45" x2="92" y2="45"/>', 2.0, HEX_BLUE))
    body.append(svg_layers(
        f'    <line x1="63" y1="45" x2="88" y2="57"/>', 2.0, HEX_SKY))
    return SVG_HEAD_BC.format(**colors) + "\n".join(body) + "\n" + SVG_TAIL


def svg_c() -> str:
    colors: dict[str, str] = {
        "bg_top": HEX_BG_TOP, "bg_bot": HEX_BG_BOT, "cyan": HEX_CYAN,
    }
    lead: tuple[float, float] = screen_pt(CX, CY, 31.0, 30.0)
    body: list[str] = []
    body.append(svg_layers(svg_lines(BRACKETS), 2.2, HEX_SKY))
    body.append(svg_layers(f'    <circle cx="54" cy="54" r="31"/>', 3.0, HEX_BLUE))
    body.append(svg_layers(
        f'    <path d="M 54 23 A 31 31 0 0 1 {lead[0]:.2f} {lead[1]:.2f}"/>',
        3.0, HEX_CYAN))
    # 扫描头亮点（同心实心圆）
    for mult, op in GLOW_SPECS:
        rr: float = round(3.2 * mult, 3)
        o: float = round(op, 3)
        body.append(
            f'  <circle cx="{lead[0]:.2f}" cy="{lead[1]:.2f}" r="{rr}" '
            f'fill="{HEX_ICE}" fill-opacity="{o}"/>')
    body.append(svg_layers(svg_lines([
        ((24, 54), (42, 54)), ((66, 54), (84, 54)),
        ((54, 24), (54, 42)), ((54, 66), (54, 84)),
    ]), 2.0, HEX_SKY))
    for mult, op in GLOW_SPECS:
        rr: float = round(3.0 * mult, 3)
        o: float = round(op, 3)
        body.append(
            f'  <circle cx="54" cy="54" r="{rr}" fill="{HEX_CYAN}" '
            f'fill-opacity="{o}"/>')
    return SVG_HEAD_BC.format(**colors) + "\n".join(body) + "\n" + SVG_TAIL


def write_svgs() -> list[str]:
    made: list[str] = []
    for name, text in (("logo_tech_master.svg", svg_master()),
                       ("candidate_b.svg", svg_b()),
                       ("candidate_c.svg", svg_c())):
        path: str = os.path.join(OUT, name)
        with open(path, "w", encoding="utf-8") as f:
            f.write(text)
        made.append(path)
    return made


# --------------------------------------------------------------------------- #
# 排版辅助（深色主题）
# --------------------------------------------------------------------------- #


def font_of(sz: int, bold: bool = False) -> ImageFont.FreeTypeFont | ImageFont.ImageFont:
    candidates: list[str] = [
        "C:/Windows/Fonts/msyhbd.ttc" if bold else "C:/Windows/Fonts/msyh.ttc",
        "C:/Windows/Fonts/NotoSansSC-VF.ttf",
        "C:/Windows/Fonts/simhei.ttf",
    ]
    for path in candidates:
        if os.path.exists(path):
            try:
                return ImageFont.truetype(path, sz)
            except OSError:
                continue
    return ImageFont.load_default()


def text(d: ImageDraw.ImageDraw, xy: tuple[int, int], value: str, sz: int,
         color: tuple[int, int, int], bold: bool = False) -> None:
    d.text(xy, value, font=font_of(sz, bold), fill=color)


def text_block(d: ImageDraw.ImageDraw, xy: tuple[int, int], value: str, sz: int,
               color: tuple[int, int, int], line_h: int,
               bold: bool = False) -> None:
    x, y = xy
    for line in value.split("\n"):
        text(d, (x, y), line, sz, color, bold)
        y += line_h


def hairline(d: ImageDraw.ImageDraw, x1: int, y1: int, x2: int, y2: int) -> None:
    d.line((x1, y1, x2, y2), fill=(30, 58, 92), width=1)


def swatch(d: ImageDraw.ImageDraw, x: int, y: int, rgb: tuple[int, int, int],
           hx: str, label: str) -> None:
    d.rounded_rectangle((x, y, x + 40, y + 40), radius=8, fill=rgb,
                        outline=(30, 58, 92), width=1)
    text(d, (x + 52, y + 2), label, 15, TXT_BODY)
    text(d, (x + 52, y + 24), hx, 13, TXT_SUB)


# --------------------------------------------------------------------------- #
# 交付图 1：候选对比
# --------------------------------------------------------------------------- #
NAMES: Final[dict[str, str]] = {
    "A": "A · 光瞳对焦舱（主推）",
    "B": "B · 棱镜分光（备选）",
    "C": "C · 对焦扫描环（备选）",
}
DESCS: Final[dict[str, str]] = {
    "A": "八边舱框 + 同心光圈 + 瞳孔 + 扫描线，四角对焦标",
    "B": "三角棱镜把一束白光折射成青/蓝/天三色光谱",
    "C": "对焦环 + 雷达扫描弧 + 十字准星 + 中心焦点",
}


def build_compare() -> str:
    w, h = 1560, 700
    im: Image.Image = Image.new("RGB", (w, h), BG_BOT)
    d: ImageDraw.ImageDraw = ImageDraw.Draw(im)
    text(d, (48, 32), "LensCabin 试镜舱 · 科技感 Logo 候选", 34, TXT_TITLE, True)
    text(d, (48, 80), "深空底 + 青蓝荧光 · 几何克制 · 发光/扫描/对焦角标", 16, TXT_SUB)
    hairline(d, 48, 112, w - 48, 112)

    xs: tuple[int, int, int] = (48, 560, 1072)
    tile: int = 440
    y: int = 140
    for key, x in zip(("A", "B", "C"), xs):
        im.paste(render(key, tile), (x, y))
        text(d, (x, 596), NAMES[key], 20, TXT_TITLE, key == "A")
        text(d, (x, 628), DESCS[key], 14, TXT_SUB)
        if key == "A":
            d.rounded_rectangle((x + tile - 96, y + 16, x + tile - 16, y + 52),
                                radius=10, fill=CYAN)
            text(d, (x + tile - 90, y + 24), "主推", 15, BG_BOT, True)

    path: str = os.path.join(OUT, "候选对比.png")
    im.save(path)
    return path


# --------------------------------------------------------------------------- #
# 交付图 2：主推视觉稿（大图 + 尺寸阶梯 + 配色说明）
# --------------------------------------------------------------------------- #
def build_master() -> str:
    w, h = 1440, 940
    im: Image.Image = Image.new("RGB", (w, h), BG_BOT)
    d: ImageDraw.ImageDraw = ImageDraw.Draw(im)
    text(d, (48, 32), "主推 A · 光瞳对焦舱", 34, TXT_TITLE, True)
    text(d, (48, 82),
         "八边舱框 + 同心光圈 + 瞳孔六边形 + 扫描线 + 四角对焦标", 16, TXT_BODY)
    text(d, (48, 112),
         "深空底（#0b1e3a → #071122）+ 青蓝荧光（#22d3ee / #38bdf8 / #60a5fa）"
         "· 已规避上一版「纯圆白卡」与「深靛蓝 + 暖金」", 14, TXT_SUB)
    hairline(d, 48, 140, w - 48, 140)

    # 左侧大图
    big: int = 460
    im.paste(render("A", big), (48, 168))
    text(d, (48, 644), "512px 主视觉（科技感 · 深色底 + 荧光）", 13, TXT_SUB)

    # 右侧小尺寸阶梯
    text(d, (560, 168), "小尺寸阶梯 · 24px 仍可辨", 22, TXT_TITLE, True)
    slots: list[tuple[int, int, str]] = [
        (560, 96, "96px 桌面"),
        (700, 48, "48px 启动器"),
        (800, 32, "32px 通知栏"),
        (880, 24, "24px 最小"),
    ]
    for x, sz, caption in slots:
        im.paste(render("A", sz), (x, 210))
        text(d, (x, 322), caption, 13, TXT_SUB)
    text_block(d, (560, 366),
               "24px 下：八边舱框、同心光圈与瞳孔六边形仍清晰；\n"
               "发光与扫描线自动收窄，不产生噪点；图形做减法、\n"
               "靠「舱框 + 光圈 + 扫描」三个识别点传达科技感。",
               14, TXT_SUB, 24)
    text(d, (560, 448), "主推理由", 16, TXT_ACC, True)
    text_block(d, (560, 478),
               "① 最贴「试镜舱」：舱/观察窗外框 + 镜头光圈 + 瞳孔 + 扫描线，一图四义；\n"
               "② 科技感最强：切角八边 + 同心环 + 对焦角标 + 发光，克制但有未来感；\n"
               "③ 可扩展：八边舱框与光圈可拆成 adaptive 前景层，24px 不失识别。",
               14, TXT_BODY, 24)

    # 配色说明面板
    px, py, pw, ph = 48, 706, w - 96, 208
    d.rounded_rectangle((px, py, px + pw, py + ph), radius=20,
                        fill=(9, 22, 42))
    text(d, (px + 24, py + 18), "配色说明 · 深色科技底 + 青蓝荧光（本轮科技感色板）",
         16, TXT_TITLE, True)
    row_y: int = py + 58
    for i, (hx, rgb, label) in enumerate(PALETTE):
        xx: int = px + 24 + i * 182
        swatch(d, xx, row_y, rgb, hx, label)
    hairline(d, px + 24, py + 172, px + pw - 24, py + 172)
    text(d, (px + 24, py + 178),
         "注：允许深色底 + 荧光（本轮为科技感），不再沿用浅色 token；"
         "上一版 #182B63 深靛蓝 / #F2C879 暖金已弃用。",
         12, TXT_DIM)

    path: str = os.path.join(OUT, "logo_tech_master.png")
    im.save(path)
    return path


# --------------------------------------------------------------------------- #
# 交付图 3：512px 展示图
# --------------------------------------------------------------------------- #
def build_512() -> str:
    path: str = os.path.join(OUT, "logo_tech_512.png")
    render("A", 512).save(path)
    return path


# --------------------------------------------------------------------------- #
# Edge 无头渲染 SVG / PNG 一致性自查
# --------------------------------------------------------------------------- #
def edge_selfcheck() -> dict[str, object]:
    edge: str = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
    svg: str = os.path.join(OUT, "logo_tech_master.svg")
    png: str = os.path.join(OUT, "logo_tech_512.png")
    tmp: str = tempfile.mkdtemp(prefix="lenscabin_techcheck_")
    result: dict[str, object] = {"ok": False, "note": ""}
    try:
        if not os.path.exists(edge):
            result["note"] = "未找到 msedge.exe"
            return result
        shot: str = os.path.join(tmp, "edge_render.png")
        url: str = "file:///" + svg.replace("\\", "/")
        cmd: list[str] = [
            edge, "--headless", "--disable-gpu", "--no-sandbox",
            "--no-first-run", "--no-default-browser-check",
            "--force-device-scale-factor=1", "--hide-scrollbars",
            "--user-data-dir=" + os.path.join(tmp, "profile"),
            "--window-size=512,512",
            "--screenshot=" + shot,
            url,
        ]
        proc = subprocess.run(cmd, capture_output=True, timeout=120)
        if not os.path.exists(shot):
            result["note"] = "Edge 未产出截图：" + proc.stderr.decode("utf-8", "ignore")[-300:]
            return result

        a: Image.Image = Image.open(shot).convert("RGB")
        b: Image.Image = Image.open(png).convert("RGB")
        if a.size != b.size:
            result["note"] = f"尺寸不一致：Edge {a.size} vs Pillow {b.size}"
            return result

        diff: Image.Image = ImageChops.difference(a, b)
        mean: list[float] = [round(v, 3) for v in ImageStat.Stat(diff).mean]
        r, g, bl = diff.split()
        maxc: Image.Image = ImageChops.lighter(ImageChops.lighter(r, g), bl)
        hist: list[int] = maxc.histogram()
        total: int = a.size[0] * a.size[1]
        bad16: int = sum(hist[17:])
        bad32: int = sum(hist[33:])
        result = {
            "ok": True,
            "size": a.size,
            "mean_diff_rgb": mean,
            "pixels_gt_16": bad16,
            "pixels_gt_32": bad32,
            "ratio_gt_16": round(bad16 / total, 6),
            "ratio_gt_32": round(bad32 / total, 6),
            "note": ("几何/发光一致（差异集中在抗锯齿边缘）"
                     if bad32 / total < 0.05 else "差异偏大，需复核"),
        }
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    return result


# --------------------------------------------------------------------------- #
# main
# --------------------------------------------------------------------------- #
def main() -> None:
    made: list[str] = []
    made.extend(write_svgs())
    made.append(build_compare())
    made.append(build_master())
    made.append(build_512())

    print("== 交付文件（_app_brand/tech/）==")
    for path in made:
        print("  " + os.path.relpath(path, OUT))

    print("\n== 色值清单 ==")
    for hx, _rgb, label in PALETTE:
        print(f"  {hx}  {label}")

    print("\n== Edge 无头渲染 SVG/PNG 一致性自查 ==")
    check: dict[str, object] = edge_selfcheck()
    for k, v in check.items():
        print(f"  {k}: {v}")


if __name__ == "__main__":
    main()
