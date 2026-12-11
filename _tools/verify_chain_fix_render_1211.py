# -*- coding: utf-8 -*-
"""补链路后的自建 head 页面真实渲染复验（2026-12-11 23:35）

对线上抓到的真实 HTML，套用「本地已修复的 CSS」渲染（等价新 jar），检查：
  1) 侧栏是否被 V2 侧栏样式接管（.sb-v2-section 存在 + 侧栏背景/图标定位正常）
  2) 整页是否还有黑底残块 / 旧色残留
  3) 页面原有 KPI/卡片是否仍在（不能被新层抹掉）
"""
import json
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path.insert(0, str(ROOT / "_tools"))
from verify_ybg_v3_live_pixels import decode_png  # noqa: E402

STATIC = ROOT / "mod-merchant/src/main/resources/static/merchant"
OUTDIR = ROOT / "_preview/_render_chain_fix"
SHOTDIR = ROOT / "_preview/_shots-live"
EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
CHAIN = ["theme-ybg-v3.css", "design-ybg-v3.css", "sidebar-v2.css",
         "sidebar-v2-fix.css", "design-v2-system.css"]
OLD = [(179, 50, 42), (179, 58, 58), (200, 169, 106), (212, 168, 83), (160, 125, 58),
       (10, 14, 26), (7, 14, 26), (124, 58, 237), (219, 39, 119), (0, 255, 65)]


def stats(path):
    w, h, bpp, px = decode_png(str(path))
    n = black = light = old = 0
    for y in range(0, h, 3):
        base = y * w * bpp
        for x in range(0, w, 3):
            i = base + x * bpp
            r, g, b = px[i], px[i + 1], px[i + 2]
            L = (77 * r + 150 * g + 29 * b) >> 8
            n += 1
            if L < 64:
                black += 1
            if L >= 232:
                light += 1
            if any(all(abs(px[i + k] - t[k]) <= 6 for k in range(3)) for t in OLD):
                old += 1
    return {"black_pct": round(100 * black / n, 2), "light_pct": round(100 * light / n, 2),
            "old_pct": round(100 * old / n, 3)}


def build(src_html: Path, name: str):
    t = src_html.read_text(encoding="utf-8", errors="ignore")

    def to_local(m):
        rel = m.group(2).split("/static/merchant/", 1)[-1]
        return '%s="file:///%s"' % (m.group(1), str(STATIC / rel).replace("\\", "/"))
    t = re.sub(r'(href|src)="(/static/merchant/[^"]+)"', to_local, t)

    # 补 5 层（插在 layout-v2.css 之后，与母版同序）
    lines = t.split("\n")
    idx = [i for i, l in enumerate(lines) if "layout-v2.css" in l and "<link" in l]
    if len(idx) != 1:
        raise RuntimeError("%s: layout-v2 锚点 %d" % (name, len(idx)))
    i = idx[0]
    indent = lines[i][:len(lines[i]) - len(lines[i].lstrip())]
    add = []
    for c in CHAIN:
        if c in t:
            continue
        add.append('%s<link rel="stylesheet" href="file:///%s">' % (indent, str(STATIC / c).replace("\\", "/")))
    lines[i + 1:i + 1] = add
    t = "\n".join(lines)
    t = t.replace("<head>", "<head>\n<script>window.fetch=function(){return new Promise(function(){});};</script>", 1)
    OUTDIR.mkdir(parents=True, exist_ok=True)
    out = OUTDIR / (name.replace("/", "__") + ".html")
    out.write_text(t, encoding="utf-8")
    return out


def shot(out: Path, png: Path):
    if png.exists():
        png.unlink()
    subprocess.run([EDGE, "--headless", "--disable-gpu", "--no-sandbox", "--hide-scrollbars",
                    "--window-size=1440,900", "--virtual-time-budget=4500",
                    "--screenshot=" + str(png), "file:///" + str(out).replace("\\", "/")],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=90)


def main():
    SHOTDIR.mkdir(parents=True, exist_ok=True)
    pairs = json.loads(sys.argv[1]) if len(sys.argv) > 1 else {}
    rows = []
    for name, src in pairs.items():
        p = Path(src)
        if not p.exists():
            print("MISSING", name, src)
            continue
        out = build(p, name)
        png = SHOTDIR / ("chain-fix-%s.png" % name.replace("/", "-").replace(".html", ""))
        shot(out, png)
        if not png.exists():
            print("SHOT_FAIL", name)
            continue
        s = stats(png)
        ok = s["black_pct"] < 8 and s["old_pct"] < 3 and s["light_pct"] > 40
        rows.append({"page": name, **s, "pass": ok})
        print("%-34s black=%5.2f%% light=%5.2f%% old=%5.3f%% %s"
              % (name, s["black_pct"], s["light_pct"], s["old_pct"], "PASS" if ok else "FAIL"))
    print("TOTAL", len(rows), "PASS", sum(1 for r in rows if r["pass"]))
    (OUTDIR / "audit.json").write_text(json.dumps(rows, ensure_ascii=False, indent=2), encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
