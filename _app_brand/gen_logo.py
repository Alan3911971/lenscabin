# -*- coding: utf-8 -*-
"""LensCabin 店员端 App · 全新 Logo 视觉稿生成器（v2）。

设计依据（全部取自线上真源 _app_v2/split/，非臆造）：
  * 设计系统 v4 token：_app_v2/split/app.css（--brand / --brand-l / --surface / --bg …）
  * 暖纸体系 token：_app_v2/split/app-split.css
  * 登录页品牌资产：login.html 的 48x48 白色细线眼镜（stroke-width 2.6）
    + app.css .login .brand .lg 的 72px / radius 24px / 半透明白色圆角方块
  * 线上主界面：浅底、白卡、极细描边、细线性图标、墨黑文字、主色仅作强调、无投影
  * 官方旧 favicon：viewBox 64 / rx 14 / stroke-width 4 的细线眼镜（细线感的基准）

本版硬性约束：
  * 108 单位逻辑画布（与 Android adaptive icon 一致），Pillow 4x 超采样。
  * 线宽 6/108，等效官方 4/64 的细线感；不使用粗描边或实心色块。
  * 所有色值 100% 取自项目设计 token，禁止自造任何色值。
  * 无外框、无文字、无投影、无深色大色块、无金色、无标签徽章。
  * 主推 A 的「透镜」：SVG 用嵌套 clipPath 求交，与 Pillow 位图交集完全一致。

产物：
  _app_brand/：logo_master.svg / candidate_b.svg / candidate_c.svg
              候选对比.png / 旧新对比.png / logo_master.png / logo_512.png / 桌面效果预览.png
  _app_v2/android/app/src/main/res/：5 档 mipmap PNG、ic_launcher_foreground.png、
              colors.xml、ic_launcher_background.xml、mipmap-anydpi-v26/*.xml
  _app_v2/favicon.svg、_app_preview/favicon.svg（仅本地源，不上传生产）

视觉稿定稿后新增 write_android()：全部从主推 A 的 geometry_a() 直接栅格化，
与 logo_master.svg 同源。本脚本不打包 APK，不执行任何 git 操作。
"""
from __future__ import annotations

import os
import shutil
import subprocess
import tempfile
from typing import Callable, Final, Sequence

from PIL import Image, ImageChops, ImageDraw, ImageFont, ImageStat

ROOT: Final[str] = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT: Final[str] = os.path.join(ROOT, "_app_brand")
RES: Final[str] = os.path.join(ROOT, "_app_v2", "android", "app", "src", "main", "res")
os.makedirs(OUT, exist_ok=True)

# ---- 逻辑画布 / 线宽 / 圆角 -------------------------------------------------
S: Final[float] = 108.0          # 逻辑画布边长，对齐 Android adaptive icon 108dp
SS: Final[int] = 4               # 超采样倍率
STROKE: Final[float] = 6.0       # 细线宽度（108 画布），≈ 官方 4/64 = 6.25%
CARD_R: Final[float] = 24.0      # 白卡圆角（旧 favicon rx=14/64 → 23.6/108）

# ---- 色值白名单：hex -> (token 名, 来源文件, 用途) --------------------------
# 仅列出本项目设计 token；任何新增色值都必须先在此登记并注明来源。
TOKENS: Final[dict[str, tuple[str, str, str, str]]] = {
    "bg":       ("#f6f6f8", "--bg",       "app.css (v4)",       "页面底 / 留白"),
    "surface":  ("#ffffff", "--surface",  "app.css (v4)",       "白卡载具（--r-xl 大圆角）"),
    "brand":    ("#3056d3", "--brand",    "app.css (v4)",       "细线主色 / 焦点强调"),
    "brand_l":  ("#eef2fe", "--brand-l",  "app.css (v4)",       "透镜软底"),
    "brand_d":  ("#2647b8", "--brand-d",  "app.css (v4)",       "候选 B 内环"),
    "ink":      ("#14161a", "--ink",      "app.css (v4)",       "候选 C 开放角标"),
    "sub":      ("#6d7480", "--sub",      "app.css (v4)",       "视觉稿次级文字（不入图形）"),
    "sub2":     ("#a0a6b0", "--sub-2",   "app.css (v4)",       "视觉稿弱化文字（不入图形）"),
    "line":     ("#e8e9ee", "--line",    "app.css (v4)",       "视觉稿极细分隔线（不入图形）"),
    "brand_bd": ("#c7d5f8", "--brand-bd", "app.css (v4)",      "白卡色卡描边（不入图形）"),
}


def hex_of(key: str) -> str:
    """返回登记色值的 hex 字符串。"""
    return TOKENS[key][0]


def rgb_of(key: str) -> tuple[int, int, int]:
    """把登记色值的 hex 转成 Pillow 的 RGB 三元组。"""
    h: str = TOKENS[key][0]
    return (int(h[1:3], 16), int(h[3:5], 16), int(h[5:7], 16))


# ---- 位图绘制原语 -----------------------------------------------------------
def new_canvas(size: int) -> tuple[Image.Image, ImageDraw.ImageDraw, float]:
    """创建 4x 超采样画布：--bg 页面底 + --surface 白卡（无描边、无投影）。"""
    n: int = size * SS
    im: Image.Image = Image.new("RGB", (n, n), rgb_of("bg"))
    d: ImageDraw.ImageDraw = ImageDraw.Draw(im)
    k: float = n / S
    d.rounded_rectangle((0, 0, n - 1, n - 1), radius=CARD_R * k, fill=rgb_of("surface"))
    return im, d, k


class CanvasGeo:
    """108 单位逻辑画布 → 4x 超采样像素的坐标映射。

    scale 以 (54,54) 为中心整体缩放：adaptive foreground 用 66/72 把图形
    从 18..90 收进 21..87 的安全区，而位图 / SVG / 前景共用同一套几何常量。
    """

    def __init__(self, n: int, k: float, scale: float = 1.0) -> None:
        self.n: int = n
        self.k: float = k * scale
        self.offset: float = 54.0 * k * (1.0 - scale)

    def x(self, v: float) -> float:
        """逻辑坐标 → 像素坐标（正方形画布，横纵偏移相同）。"""
        return v * self.k + self.offset

    def disk(self, cx: float, cy: float, r: float) -> Image.Image:
        """圆盘（L 模式）掩码，半径 r 为 108 画布单位。"""
        m: Image.Image = Image.new("L", (self.n, self.n), 0)
        ImageDraw.Draw(m).ellipse(
            (int(round(self.x(cx - r))), int(round(self.x(cy - r))),
             int(round(self.x(cx + r))), int(round(self.x(cy + r)))),
            fill=255,
        )
        return m

    def annulus(self, cx: float, cy: float,
                r_out: float, r_in: float) -> Image.Image:
        """圆环掩码：SVG circle r=(r_out+r_in)/2 + stroke=(r_out-r_in) 的精确等价物。

        SVG 描边沿路径居中（外 r+3 / 内 r-3），故用「外圆盘 - 内圆盘」求环，
        避免 Pillow ellipse(outline, width) 只向内扩张带来的 1/2 线宽偏差。
        """
        return ImageChops.subtract(
            self.disk(cx, cy, r_out),
            self.disk(cx, cy, r_in),
        )


def disk_mask(n: int, k: float, cx: float, cy: float, r: float) -> Image.Image:
    """圆盘掩码（108 单位逻辑坐标）。"""
    return CanvasGeo(n, k).disk(cx, cy, r)


def annulus_mask(n: int, k: float, cx: float, cy: float,
                 r_out: float, r_in: float) -> Image.Image:
    """圆环掩码（108 单位逻辑坐标）。"""
    return CanvasGeo(n, k).annulus(cx, cy, r_out, r_in)


def geometry_a(geo: CanvasGeo) -> list[tuple[str, Image.Image]]:
    """主推 A 的唯一几何来源：透镜交集 + 双细线环。

    返回 [(色值 key, 掩码)]，按绘制顺序排列；位图、SVG、Android foreground
    全部从这里派生，避免任何一处几何被复制或走样。
    """
    lens: Image.Image = ImageChops.darker(
        geo.disk(42.0, 54.0, 21.0),
        geo.disk(66.0, 54.0, 21.0),
    )
    rings: Image.Image = ImageChops.lighter(
        geo.annulus(42.0, 54.0, 24.0, 18.0),
        geo.annulus(66.0, 54.0, 24.0, 18.0),
    )
    return [("brand_l", lens), ("brand", rings)]


def fill_through_mask(im: Image.Image, key: str, mask: Image.Image) -> None:
    """以掩码把某个 token 纯色铺到画布上（无渐变、无透明叠加）。"""
    layer: Image.Image = Image.new("RGB", im.size, rgb_of(key))
    im.paste(layer, (0, 0), mask)


def round_polyline(d: ImageDraw.ImageDraw, pts: Sequence[tuple[float, float]],
                   key: str, width_px: float) -> None:
    """绘制带 round cap / round join 的折线，与 SVG stroke-linecap=round 一致。"""
    w: int = max(1, int(round(width_px)))
    d.line(list(pts), fill=rgb_of(key), width=w, joint="curve")
    rad: float = w / 2.0
    for x, y in pts:
        d.ellipse((x - rad, y - rad, x + rad, y + rad), fill=rgb_of(key))


# ---- 三套候选（仅画图形，不含底 / 卡 / 文字 / 外框）------------------------
def mark_a(im: Image.Image, d: ImageDraw.ImageDraw, k: float, n: int) -> None:
    """A 透镜·双环：两片细线圆环交叠，交集透镜用 --brand-l 软底。

    「透镜」= 两个 r=21 圆盘的交集（ImageChops.darker 求 min），
    与 SVG 里嵌套 clipPath 求交的几何区域逐点一致。
    """
    for key, mask in geometry_a(CanvasGeo(n, k)):
        fill_through_mask(im, key, mask)


def mark_b(im: Image.Image, d: ImageDraw.ImageDraw, k: float, n: int) -> None:
    """B 光圈·同心：内外两道细线环 + 一枚状态小圆点（呼应线上状态圆点）。"""
    fill_through_mask(im, "brand", annulus_mask(n, k, 54.0, 54.0, 27.0, 21.0))
    fill_through_mask(im, "brand_d", annulus_mask(n, k, 54.0, 54.0, 15.0, 9.0))
    fill_through_mask(im, "brand", disk_mask(n, k, 54.0, 54.0, 4.5))


def mark_c(im: Image.Image, d: ImageDraw.ImageDraw, k: float, n: int) -> None:
    """C 对焦·观察窗：四枚开放 L 角标（非闭合外框）+ 品牌蓝焦点。"""
    w: float = STROKE * k
    paths: list[list[tuple[float, float]]] = [
        [(24.0, 42.0), (24.0, 24.0), (42.0, 24.0)],
        [(66.0, 24.0), (84.0, 24.0), (84.0, 42.0)],
        [(84.0, 66.0), (84.0, 84.0), (66.0, 84.0)],
        [(42.0, 84.0), (24.0, 84.0), (24.0, 66.0)],
    ]
    for path in paths:
        round_polyline(d, [(x * k, y * k) for x, y in path], "ink", w)
    fill_through_mask(im, "brand", disk_mask(n, k, 54.0, 54.0, 5.0))


SCHEMES: Final[dict[str, Callable[[Image.Image, ImageDraw.ImageDraw, float, int], None]]] = {
    "A": mark_a,
    "B": mark_b,
    "C": mark_c,
}

NAMES: Final[dict[str, str]] = {
    "A": "透镜 · 双环",
    "B": "光圈 · 同心",
    "C": "对焦 · 观察窗",
}

DESCS: Final[dict[str, str]] = {
    "A": "两片细线圆环交叠，留白处自然生成透镜\n—— Lens 镜片 / Cabin 观察窗",
    "B": "内外两道同心细线环 + 一枚状态小圆点\n—— 光圈 / 精准 / 克制",
    "C": "四枚开放角标（非闭合外框）+ 品牌蓝焦点\n—— 对焦 / 试镜 / 墨色细线图标",
}

MAIN: Final[str] = "A"


def render(key: str, size: int = 512) -> Image.Image:
    """按候选 key 渲染指定边长的位图（4x 超采样 → LANCZOS 收缩）。"""
    im, d, k = new_canvas(size)
    n: int = size * SS
    SCHEMES[key](im, d, k, n)
    return im.resize((size, size), Image.Resampling.LANCZOS)


def render_foreground(size: int = 432) -> Image.Image:
    """Android adaptive icon 前景：108dp 透明图层，A 几何收进 21..87 安全区。

    与 logo_master.svg 共用 geometry_a()，整体按 64/72 缩放：主推图形原占
    18..90，缩放后核心落在 22..86，给 LANCZOS 抗锯齿留出约 0.75 单位余量，
    非透明包围盒仍严格落在 21..87 内。四角 alpha=0。
    """
    n: int = size * SS
    geo: CanvasGeo = CanvasGeo(n, n / S, 64.0 / 72.0)
    im: Image.Image = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    for key, mask in geometry_a(geo):
        layer: Image.Image = Image.new("RGBA", (n, n), rgb_of(key) + (0,))
        layer.putalpha(mask)
        im = Image.alpha_composite(im, layer)

    out: Image.Image = im.resize((size, size), Image.Resampling.LANCZOS)
    alpha: Image.Image = out.getchannel("A")
    # 全透明像素的 RGB 置为 --surface，避免扫描时出现白名单外的 #000000；
    # alpha>0 的像素保持 straight alpha 原色，不预先与白色混合。
    solid: Image.Image = alpha.point(lambda p: 255 if p > 0 else 0)
    rgb: Image.Image = Image.composite(
        out.convert("RGB"), Image.new("RGB", out.size, rgb_of("surface")), solid)
    return Image.merge("RGBA", (*rgb.split(), alpha))


# ---- SVG 源文件（与位图同一几何、同一色值）--------------------------------
SVG_HEAD: Final[str] = """<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 108 108">
  <defs>
    <clipPath id="card"><rect x="0" y="0" width="108" height="108" rx="24" ry="24"/></clipPath>
    <clipPath id="diskA"><circle cx="42" cy="54" r="21"/></clipPath>
    <clipPath id="diskB"><circle cx="66" cy="54" r="21"/></clipPath>
  </defs>
  <!-- 页面底：token bg #f6f6f8（注释内不出现双连字符，保证 XML 合法） -->
  <rect x="0" y="0" width="108" height="108" fill="{bg}"/>
  <!-- 白卡：token surface #ffffff，无描边、无投影、无文字、无外框 -->
  <rect x="0" y="0" width="108" height="108" rx="24" ry="24" fill="{surface}"/>
  <g clip-path="url(#card)">
"""

SVG_TAIL: Final[str] = """  </g>
</svg>
"""

SVG_BODY: Final[dict[str, str]] = {
    # 透镜 = 两个 r=21 圆盘的交集：嵌套 clipPath 求交，与 PNG 的 ImageChops.darker 完全一致
    "A": """    <g clip-path="url(#diskA)"><g clip-path="url(#diskB)">
      <rect x="0" y="0" width="108" height="108" fill="{brand_l}"/>
    </g></g>
    <g fill="none" stroke="{brand}" stroke-width="6">
      <circle cx="42" cy="54" r="21"/>
      <circle cx="66" cy="54" r="21"/>
    </g>
""",
    "B": """    <g fill="none" stroke-width="6">
      <circle cx="54" cy="54" r="24" stroke="{brand}"/>
      <circle cx="54" cy="54" r="12" stroke="{brand_d}"/>
    </g>
    <circle cx="54" cy="54" r="4.5" fill="{brand}"/>
""",
    "C": """    <g fill="none" stroke="{ink}" stroke-width="6" stroke-linecap="round" stroke-linejoin="round">
      <path d="M24 42 V24 H42"/>
      <path d="M66 24 H84 V42"/>
      <path d="M84 66 V84 H66"/>
      <path d="M42 84 H24 V66"/>
    </g>
    <circle cx="54" cy="54" r="5" fill="{brand}"/>
""",
}


def svg_source(key: str, size: int = 512) -> str:
    """生成候选的 SVG 源文本；颜色全部由 TOKENS 注入，杜绝硬编码色值。"""
    colors: dict[str, str] = {name: hex_of(name) for name in TOKENS}
    head: str = SVG_HEAD.format(w=size, h=size, **colors)
    body: str = SVG_BODY[key].format(**colors)
    return head + body + SVG_TAIL


def write_svgs() -> list[str]:
    """写出 3 个候选的 SVG 源文件；主推为 logo_master.svg。"""
    made: list[str] = []
    targets: dict[str, str] = {
        "A": "logo_master.svg",
        "B": "candidate_b.svg",
        "C": "candidate_c.svg",
    }
    for key, filename in targets.items():
        path: str = os.path.join(OUT, filename)
        with open(path, "w", encoding="utf-8") as f:
            f.write(svg_source(key))
        made.append(path)
    return made


def favicon_source() -> str:
    """favicon 源：与 logo_master.svg 同几何同色，但不固定 512 尺寸。"""
    return svg_source(MAIN, 512).replace(' width="512" height="512"', "", 1)


# ---- 排版辅助 ---------------------------------------------------------------
def font_of(sz: int, bold: bool = False) -> ImageFont.FreeTypeFont | ImageFont.ImageFont:
    """加载中文字体（优先微软雅黑，回退 Noto Sans SC / 黑体）。"""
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
         key: str, bold: bool = False) -> None:
    """在画布上绘制单行文字。"""
    d.text(xy, value, font=font_of(sz, bold), fill=rgb_of(key))


def text_block(d: ImageDraw.ImageDraw, xy: tuple[int, int], value: str, sz: int,
               key: str, line_h: int, bold: bool = False) -> None:
    """按换行符绘制多行文字。"""
    x, y = xy
    for line in value.split("\n"):
        text(d, (x, y), line, sz, key, bold)
        y += line_h


def hairline(d: ImageDraw.ImageDraw, x1: int, y1: int, x2: int, y2: int) -> None:
    """1px 极细分隔线（--line），仅用于视觉稿排版，不进入图形。"""
    d.line((x1, y1, x2, y2), fill=rgb_of("line"), width=1)


def dot(d: ImageDraw.ImageDraw, cx: int, cy: int, r: int, key: str) -> None:
    """小圆点（呼应线上状态圆点），用于「主推」标记。"""
    d.ellipse((cx - r, cy - r, cx + r, cy + r), fill=rgb_of(key))


# ---- 交付图 1：候选对比 -----------------------------------------------------
def build_compare() -> str:
    """三套候选并排对比：白卡直接置于 --bg 底色上，无外框 / 无投影 / 无徽章。"""
    w, h = 1120, 560
    im: Image.Image = Image.new("RGB", (w, h), rgb_of("bg"))
    d: ImageDraw.ImageDraw = ImageDraw.Draw(im)
    text(d, (56, 36), "LensCabin 店员端 · 全新 Logo 候选", 30, "ink", True)
    text(d, (56, 82), "细线 · 克制 · 留白 · 几何  |  色值 100% 取自项目设计 token  |  无外框 / 无文字 / 无投影", 15, "sub")
    hairline(d, 56, 118, w - 56, 118)

    xs: tuple[int, int, int] = (56, 420, 784)
    tile: int = 260
    y: int = 146
    for key, x in zip(("A", "B", "C"), xs):
        icon: Image.Image = render(key, tile)
        im.paste(icon, (x, y))
        text(d, (x, 426), f"{key}  {NAMES[key]}", 20, "ink", True)
        text_block(d, (x, 458), DESCS[key], 13, "sub", 20)
        if key == MAIN:
            dot(d, x + 4, 518, 4, "brand")
            text(d, (x + 16, 508), "主推 · 最贴项目设计语言", 14, "brand", True)
        else:
            text(d, (x, 508), "备选", 14, "sub")

    path: str = os.path.join(OUT, "候选对比.png")
    im.save(path)
    return path


# ---- 交付图 2：旧版 vs 新版 -------------------------------------------------
def build_old_new() -> str:
    """线上旧 favicon 与本版主推对照，并列出上一版被否的四点。"""
    w, h = 1000, 640
    im: Image.Image = Image.new("RGB", (w, h), rgb_of("bg"))
    d: ImageDraw.ImageDraw = ImageDraw.Draw(im)
    text(d, (56, 34), "旧版  →  新版", 30, "ink", True)
    text(d, (56, 80), "具象眼镜 → 抽象透镜  |  紫底粗描边 → 白卡细线、克制留白  |  做减法", 15, "sub")
    hairline(d, 56, 114, w - 56, 114)

    tile: int = 240
    old_path: str = os.path.join(OUT, "_old_icon_zoom.png")
    # 旧 favicon 圆角外是透明像素，须先合成到 --bg 页面底，避免出现黑色三角
    old_rgba: Image.Image = Image.open(old_path).convert("RGBA")
    old_flat: Image.Image = Image.new("RGB", old_rgba.size, rgb_of("bg"))
    old_flat.paste(old_rgba, (0, 0), old_rgba.getchannel("A"))
    old: Image.Image = old_flat.resize((tile, tile), Image.Resampling.LANCZOS)
    x_old, x_new, y = 80, 680, 146
    im.paste(old, (x_old, y))
    im.paste(render(MAIN, tile), (x_new, y))

    # 极细箭头（--sub-2），无任何装饰框
    ay: int = y + tile // 2
    hairline(d, x_old + tile + 24, ay, x_new - 24, ay)
    d.line((x_new - 24, ay, x_new - 36, ay - 7), fill=rgb_of("sub2"), width=2)
    d.line((x_new - 24, ay, x_new - 36, ay + 7), fill=rgb_of("sub2"), width=2)

    text(d, (x_old, 400), "线上旧 favicon（参考）", 18, "ink", True)
    text_block(d, (x_old, 430),
               "#7c3aed 紫底（v2 老品牌色，非现行 token）\n白色粗描边眼镜 · 具象插画 · 64 viewBox",
               13, "sub", 20)
    text(d, (x_new, 400), "本版主推 A · 透镜 · 双环", 18, "ink", True)
    text_block(d, (x_new, 430),
               "#ffffff 白卡 + #3056d3 细线双环 + #eef2fe 透镜\n108 viewBox · 线宽 6 · 抽象几何 · 无外框",
               13, "sub", 20)

    hairline(d, 56, 488, w - 56, 488)
    text(d, (56, 500), "上一版被否的四点（本版已全部规避）", 15, "ink", True)
    notes: list[str] = [
        "①  自造 #182B63 深靛蓝底      → 改用 token 白卡 #ffffff / 页面底 #f6f6f8",
        "②  自造 #F2C879 暖金          → 取消金色，改用 --brand-l #eef2fe 软底",
        "③  9 单位粗白环 + 实心色块   → 改为 6/108 细线环，无实心色块",
        "④  通体深色大色块 + 投影/外框/标签 → 全部去掉，只留纯色细线图形",
    ]
    for i, line in enumerate(notes):
        text(d, (56, 530 + i * 20), line, 13, "sub")

    path: str = os.path.join(OUT, "旧新对比.png")
    im.save(path)
    return path


# ---- 交付图 3：主推视觉稿（含尺寸阶梯 + 配色说明）---------------------------
def build_master() -> str:
    """主推视觉稿：大图、96/48/32/24px 阶梯、完整配色说明。"""
    w, h = 1160, 800
    im: Image.Image = Image.new("RGB", (w, h), rgb_of("bg"))
    d: ImageDraw.ImageDraw = ImageDraw.Draw(im)

    text(d, (48, 30), "主推方案 A · 透镜 · 双环", 30, "ink", True)
    text(d, (48, 74), "两片细线圆环交叠，留白自然生成透镜 —— 既是 Lens（镜片），也是 Cabin（观察窗）", 15, "sub")
    text(d, (48, 100), "线宽 6/108（≈ 官方 4/64 细线感）· 白卡 + 底色差分层 · 无外框 / 无文字 / 无投影 / 无深色大色块", 13, "sub")
    hairline(d, 48, 128, w - 48, 128)

    # 左侧大图
    big: int = 300
    im.paste(render(MAIN, big), (48, 156))
    text(d, (48, 470), "512px 主视觉（下方按原尺寸展示）", 13, "sub")

    # 右侧小尺寸阶梯：全部按原尺寸贴出，验证 24px 可辨
    text(d, (400, 156), "小尺寸阶梯 · 24px 仍可辨", 17, "ink", True)
    slots: list[tuple[int, int, str]] = [
        (400, 96, "96px 桌面"),
        (536, 48, "48px 启动器"),
        (664, 32, "32px 通知栏"),
        (792, 24, "24px 最小"),
    ]
    for x, sz, caption in slots:
        im.paste(render(MAIN, sz), (x, 210))
        text(d, (x, 322), caption, 13, "sub")
    text_block(d, (400, 360),
               "24px 下：双环轮廓与中央透镜仍清晰；\n细线宽度约 1.3px，透镜软底几乎与白卡融合，\n图形自动「做减法」，不产生噪点。",
               13, "sub", 21)
    dot(d, 404, 444, 4, "brand")
    text(d, (416, 434), "为什么最贴项目语言：品牌识别保留「镜片 / 双环 / 观察窗」，但抽象化；", 13, "ink")
    text(d, (416, 456), "用色最少（仅 --brand 细线 + --brand-l 软底 + 白/底）；细线、留白、无投影、无外框；", 13, "ink")
    text(d, (416, 478), "与登录页白色细线眼镜、主界面「墨色细线图标 + 品牌蓝强调」同源。", 13, "ink")

    # 配色说明面板
    px, py, pw, ph = 48, 512, w - 96, 262
    d.rounded_rectangle((px, py, px + pw, py + ph), radius=20, fill=rgb_of("surface"))
    text(d, (px + 24, py + 18), "配色说明 · 全部色值 100% 来自项目设计 token（未自造任何色值）", 16, "ink", True)

    swatch_keys: list[str] = [
        "bg", "surface", "brand", "brand_l", "brand_d",
        "ink", "sub", "sub2", "line", "brand_bd",
    ]
    col_x: tuple[int, int] = (px + 24, px + 552)
    row_y0: int = py + 54
    row_h: int = 38
    for idx, key in enumerate(swatch_keys):
        cx: int = col_x[idx % 2]
        cy: int = row_y0 + (idx // 2) * row_h
        hx, token, src, usage = TOKENS[key]
        d.rounded_rectangle((cx, cy, cx + 24, cy + 24), radius=6,
                            fill=rgb_of(key), outline=rgb_of("brand_bd"), width=1)
        text(d, (cx + 36, cy + 3), f"{hx}  {token} · {src} · {usage}", 12, "sub")

    hairline(d, px + 24, py + 236, px + pw - 24, py + 236)
    text(d, (px + 24, py + 242),
         "注：#7c3aed 紫底仅出现在「旧新对比」的旧版参考图中（v2 老品牌色），不用于本版设计；上一版 #182B63 / #F2C879 已完全弃用。",
         11, "sub2")

    path: str = os.path.join(OUT, "logo_master.png")
    im.save(path)
    return path


# ---- 交付图 4：512px 展示图 -------------------------------------------------
def build_512() -> str:
    """主推方案 512px 展示图（同时作为 SVG/PNG 一致性自查的位图基准）。"""
    path: str = os.path.join(OUT, "logo_512.png")
    render(MAIN, 512).save(path)
    return path


# ---- Android 资源：从主推 A 的几何直接栅格化 --------------------------------
ANDROID_DENSITIES: Final[dict[str, int]] = {
    "mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192,
}

BG_XML: Final[str] = """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="#ffffff"/>
</shape>
"""

COLORS_XML: Final[str] = """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <!-- 全新 logo 品牌色（2026-11-11，token 合规版）；与 _app_brand/logo_master.svg 一致 -->
    <color name="brand">#3056d3</color>
    <color name="ic_bg">#ffffff</color>
</resources>
"""

ADAPTIVE_XML: Final[str] = """<?xml version="1.0" encoding="utf-8"?>
<!-- v1.0.5 正式包：foreground 为 108dp 透明图层，图形落在 21..87 安全区内 -->
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background"/>
    <foreground android:drawable="@mipmap/ic_launcher_foreground"/>
</adaptive-icon>
"""


def write_text(path: str, value: str) -> str:
    """以 UTF-8 写出文本资源，并自动创建父目录。"""
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(value)
    return path


def write_android() -> list[str]:
    """重写全套 launcher 资源：5 档 PNG + adaptive 前景 + 资源 XML + 两处 favicon。

    全部由 render(MAIN, ...) / render_foreground() 从主推 A 的几何栅格化，
    与 logo_master.svg 同源；不手工贴图、不引入任何白名单外的色值。
    """
    made: list[str] = []
    for density, size in ANDROID_DENSITIES.items():
        for name in ("ic_launcher.png", "ic_launcher_round.png"):
            path: str = os.path.join(RES, "mipmap-" + density, name)
            os.makedirs(os.path.dirname(path), exist_ok=True)
            render(MAIN, size).save(path)
            made.append(path)

    fg: str = os.path.join(RES, "mipmap-xxxhdpi", "ic_launcher_foreground.png")
    render_foreground(432).save(fg)
    made.append(fg)

    made.append(write_text(os.path.join(RES, "drawable", "ic_launcher_background.xml"), BG_XML))
    made.append(write_text(os.path.join(RES, "values", "colors.xml"), COLORS_XML))
    for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        made.append(write_text(os.path.join(RES, "mipmap-anydpi-v26", name), ADAPTIVE_XML))

    for rel in (os.path.join("_app_v2", "favicon.svg"),
                os.path.join("_app_preview", "favicon.svg")):
        made.append(write_text(os.path.join(ROOT, rel), favicon_source()))
    return made


# ---- 交付图 5：桌面效果预览（用新稿重生成）---------------------------------
def build_desktop_preview() -> str:
    """桌面效果预览：正式桌面名「试镜舱店员端」+ 新稿 + 启动器尺寸阶梯 + token 配色。"""
    w, h = 900, 560
    im: Image.Image = Image.new("RGB", (w, h), rgb_of("brand_l"))
    d: ImageDraw.ImageDraw = ImageDraw.Draw(im)
    text(d, (40, 20), "9:41", 15, "ink", True)
    text(d, (w - 92, 20), "100%", 15, "ink", True)
    text(d, (40, 56), "桌面效果预览 · 全新 Logo", 24, "ink", True)
    text(d, (40, 94), "正式包名 com.lenscabin.storeapp · v1.0.5 · 桌面名「试镜舱店员端」", 13, "sub")
    hairline(d, 40, 124, w - 40, 124)

    big: int = 150
    im.paste(render(MAIN, big), (48, 152))
    text(d, (48, 312), "试镜舱店员端", 15, "ink", True)
    text(d, (48, 336), "白卡 + 细线双环 + 透镜软底", 12, "sub")

    text(d, (300, 152), "实际启动器尺寸", 16, "ink", True)
    for i, (sz, cap) in enumerate(((72, "72px"), (48, "48px"), (32, "32px"))):
        x: int = 300 + i * 130
        im.paste(render(MAIN, sz), (x, 200))
        text(d, (x, 282), cap, 12, "sub")

    px, py, pw, ph = 40, 370, w - 80, 150
    d.rounded_rectangle((px, py, px + pw, py + ph), radius=20, fill=rgb_of("surface"))
    text(d, (px + 24, py + 14), "配色 · 全部取自 app.css 设计系统 v4 token", 15, "ink", True)
    for i, key in enumerate(("surface", "bg", "brand", "brand_l")):
        xx: int = px + 24 + i * 205
        d.rounded_rectangle((xx, py + 46, xx + 26, py + 72), radius=6,
                             fill=rgb_of(key), outline=rgb_of("brand_bd"), width=1)
        text(d, (xx + 36, py + 51), "%s  %s" % (hex_of(key), TOKENS[key][1]), 12, "sub")
    text(d, (px + 24, py + 92),
         "含义  两片细线镜环交叠 = Lens（镜片）+ Cabin（观察窗）；无外框、无文字、无投影。", 12, "ink")
    text(d, (px + 24, py + 116),
         "全部色值 100% 来自设计 token，未自造任何色值；上一版深靛蓝 / 暖金已完全弃用。", 12, "sub")

    path: str = os.path.join(OUT, "桌面效果预览.png")
    im.save(path)
    return path


# ---- Edge 无头渲染 SVG / PNG 一致性自查 -------------------------------------
def edge_selfcheck() -> dict[str, object]:
    """用 Edge 无头渲染 logo_master.svg，与 logo_512.png 逐像素比对。

    所有中间文件放在系统临时目录，检查完立即删除，_app_brand/ 内不留临时文件。
    """
    edge: str = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
    svg: str = os.path.join(OUT, "logo_master.svg")
    png: str = os.path.join(OUT, "logo_512.png")
    tmp: str = tempfile.mkdtemp(prefix="lenscabin_svgcheck_")
    result: dict[str, object] = {"ok": False, "note": ""}
    try:
        if not os.path.exists(edge):
            result["note"] = "未找到 msedge.exe"
            return result
        shot: str = os.path.join(tmp, "edge_render.png")
        url: str = "file:///" + svg.replace("\\", "/")
        cmd: list[str] = [
            edge,
            "--headless", "--disable-gpu", "--no-sandbox",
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
            "edge_png": shot,
            "note": "一致" if bad32 / total < 0.01 else "边缘抗锯齿差异偏大，需复核",
        }
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    return result


def main() -> None:
    """生成全部交付物并打印自查结论。"""
    made: list[str] = []
    made.extend(write_svgs())
    made.append(build_compare())
    made.append(build_old_new())
    made.append(build_master())
    made.append(build_512())
    made.append(build_desktop_preview())
    made.extend(write_android())
    print("== 交付文件 ==")
    for path in made:
        print("  " + os.path.relpath(path, ROOT).replace("\\", "/"))

    print("== 色值清单（hex / token / 来源）==")
    for key, (hx, token, src, usage) in TOKENS.items():
        print(f"  {hx}  {token:12s} {src:16s} {usage}")

    print("== Edge 无头渲染 SVG/PNG 一致性自查 ==")
    check: dict[str, object] = edge_selfcheck()
    for k, v in check.items():
        if k != "edge_png":
            print(f"  {k}: {v}")

    leftovers: list[str] = [
        name for name in os.listdir(OUT)
        if name.startswith("edge_render") or name.startswith("lenscabin_svgcheck")
        or name.endswith("_check.png")
    ]
    print("  _app_brand 临时残留:", leftovers if leftovers else "无")


if __name__ == "__main__":
    main()
