# -*- coding: utf-8 -*-
"""用「生产真实 DOM」做样式对照渲染。

背景（2026-12-12）：`_preview/_perpage` 那套 12-10 快照与线上 DOM 已经不一致
（例如 ai__automation.html 只有 18KB、缺整段内联样式，渲染出来跟线上差一屏），
拿它做验收会得出错误结论。改用这里的方式：
  1. curl 带生产会话抓页面 HTML（`_preview/_livebase/`）；
  2. 同一份 HTML 只换 CSS 来源（prod=线上绝对地址 / local=本地 file:// 新层），
     其余 DOM 一模一样 → 差异 100% 落在 CSS 上，可归因。

用法：
  python _tools/render_live_1212.py --tag live-prod _preview/_livebase/ai_automation.html
  python _tools/render_live_1212.py --tag live-local _preview/_livebase/ai_automation.html \
      --css workbench-light-v3.css --css v2-ops-console.css
  # 需要模拟模板改动（加 class 等）时用 --patch-file：JSON {file: [[old,new], ...]}
"""
import json, pathlib, re, subprocess, sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
STATIC_LOCAL = ROOT / "mod-merchant/src/main/resources/static/merchant"
PROD = "https://lenscabin.com/static/merchant"
EDGE = r"C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe"

sys.path.insert(0, str(ROOT / "_tools"))
from verify_ybg_v3_live_pixels import decode_png


def pixels(path):
    w, h, bpp, px = decode_png(str(path))
    n = black = light = 0
    for y in range(0, h, 5):
        base = y * w * bpp
        for x in range(0, w, 5):
            i = base + x * bpp
            r, g, b = px[i], px[i + 1], px[i + 2]
            L = (77 * r + 150 * g + 29 * b) >> 8
            n += 1
            if L < 64: black += 1
            if L >= 232: light += 1
    return {"w": w, "h": h, "black_pct": round(100 * black / n, 2),
            "light_pct": round(100 * light / n, 2)}


def build(html_path, tag, extra_css, patch=None, width=1440, height=1000):
    src = pathlib.Path(html_path)
    t = src.read_text(encoding="utf-8", errors="ignore")

    if extra_css:  # local 模式：全部走本地文件
        t = t.replace('href="/static/merchant/', 'href="file:///Y:/mod-merchant/src/main/resources/static/merchant/')
        t = t.replace('src="/static/merchant/', 'src="file:///Y:/mod-merchant/src/main/resources/static/merchant/')
        adds = "\n".join('  <link rel="stylesheet" href="file:///Y:/%s/%s">'
                         % (STATIC_LOCAL.relative_to(ROOT).as_posix(), c) for c in extra_css)
    else:          # prod 模式：样式回源线上
        t = t.replace('href="/static/merchant/', 'href="%s/' % PROD)
        t = t.replace('src="/static/merchant/', 'src="%s/' % PROD)
        adds = ""

    if adds:
        t = t.replace("</head>", adds + "\n</head>", 1)

    if patch:
        for old, new in patch:
            t = t.replace(old, new)

    work = ROOT / "_preview/_render_live" / tag
    work.mkdir(parents=True, exist_ok=True)
    out = work / (src.stem + ".html")
    out.write_text(t, encoding="utf-8")

    png = work / (src.stem + ".png")
    subprocess.run([EDGE, "--headless", "--disable-gpu", "--no-sandbox", "--hide-scrollbars",
                    "--force-device-scale-factor=1", "--window-size=%d,%d" % (width, height),
                    "--virtual-time-budget=5000", "--screenshot=" + str(png),
                    "file:///" + str(out).replace("\\", "/")],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=120)
    if not png.exists():
        return {"page": src.name, "shot": False}
    return {"page": src.name, "shot": True, **pixels(png)}


if __name__ == "__main__":
    args = sys.argv[1:]
    tag = "live"
    css = []
    patch = None
    pages = []
    i = 0
    while i < len(args):
        a = args[i]
        if a == "--tag": tag = args[i + 1]; i += 2
        elif a == "--css": css.append(args[i + 1]); i += 2
        elif a == "--patch-file":
            patch = [tuple(x) for x in json.load(open(args[i + 1], encoding="utf-8"))["pairs"]]
            i += 2
        else: pages.append(a); i += 1
    if not pages:
        print(__doc__); sys.exit(1)
    rows = []
    for p in pages:
        r = build(p, tag, css, patch)
        rows.append(r)
        print("%-30s %s black=%s%% light=%s%%" % (r["page"], "OK" if r.get("shot") else "FAIL",
                                                  r.get("black_pct"), r.get("light_pct")))
    (ROOT / "_preview/_render_live" / tag / "audit.json").write_text(
        json.dumps(rows, ensure_ascii=False, indent=1), encoding="utf-8")
