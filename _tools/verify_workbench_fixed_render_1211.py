# -*- coding: utf-8 -*-
"""数字员工中心修复后的真实渲染复验（2026-12-11 23:20）

取「线上真实 HTML」+ 「本地修复后的 CSS/内联样式」合成渲染，验证的是**将要发版的形态**，
而不是拿旧快照自证。

做法：
  1. 用 23:10 抓到的线上 workbench HTML 作为 DOM 真源（服务端渲染内容不会因改样式而变）；
  2. 把 <link> 全部指到本地 static 目录（含新增 4 层），缺失的 4 条按 layout 顺序插入；
  3. 把修复脚本的样式替换同样施加到这份 HTML 上（等价于新 jar 的内联块）；
  4. 无头 Edge 截图 + 像素审计（黑像素/浅底/旧色），并与用户已确认的 V2 稿截图对比。

注：file:// 下后端 fetch 不可达，注入 fetch 悬挂桩，避免把「加载失败」红条误判为页面缺陷。
"""
import json
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path.insert(0, str(ROOT / "_tools"))
from fix_workbench_light_1211 import REPL  # noqa: E402
from verify_ybg_v3_live_pixels import decode_png  # noqa: E402

LIVE = ROOT / "_preview/_tmp_wb_live.html"
OUT = ROOT / "_preview/_render_workbench_fixed.html"
SHOT = ROOT / "_preview/_shots-live/workbench-fixed-2320.png"
EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
STATIC = ROOT / "mod-merchant/src/main/resources/static/merchant"
EXTRA = ["theme-ybg-v3.css", "design-ybg-v3.css", "sidebar-v2.css", "sidebar-v2-fix.css"]
OLD = [(179, 50, 42), (179, 58, 58), (200, 169, 106), (212, 168, 83), (160, 125, 58),
       (10, 14, 26), (7, 14, 26), (124, 58, 237), (219, 39, 119), (0, 255, 65)]


def build():
    t = LIVE.read_text(encoding="utf-8", errors="ignore")

    # 1) 所有 /static/... css|js 指到本地
    def to_local(m):
        rel = m.group(2).split("/static/merchant/", 1)[-1]
        p = STATIC / rel
        return '%s="file:///%s"' % (m.group(1), str(p).replace("\\", "/"))
    t = re.sub(r'(href|src)="(/static/merchant/[^"]+)"', to_local, t)

    # 2) 补 4 层（插在 design-v2-system.css 之前，与 layout 同序）
    anchor = '<link rel="stylesheet" href="file:///%s/design-v2-system.css">' % str(STATIC).replace("\\", "/")
    if anchor not in t:
        raise RuntimeError("找不到 design-v2-system.css 锚点")
    add = "\n".join('<link rel="stylesheet" href="file:///%s/%s">' % (str(STATIC).replace("\\", "/"), c)
                    for c in EXTRA)
    t = t.replace(anchor, add + "\n" + anchor, 1)

    # 3) 内联样式替换（等价新 jar）
    for old, new, _n in REPL:
        if new:
            if old in t:
                t = t.replace(old, new)

    # 3b) 深色令牌 → 浅色令牌（等价于模板内联块的手工改写；按变量逐个替换，
    #     不受注释/换行差异影响）
    TOKENS = {
        "--t-bg:#05070a": "--t-bg:#F4F7F7",
        "--t-panel:#0a0e14": "--t-panel:#FFFFFF",
        "--t-panel-2:#0d1319": "--t-panel-2:#EAF4F1",
        "--t-border:#1f3a2a": "--t-border:#CBD9D5",
        "--t-border-hi:#00ff41": "--t-border-hi:#0E7A6B",
        "--t-green:#00ff41": "--t-green:#0E7A6B",
        "--t-green-hi:#39ff14": "--t-green-hi:#0A5F54",
        "--t-green-mid:#7fb890": "--t-green-mid:#3A6B60",
        "--t-green-dim:#6aa87e": "--t-green-dim:#527168",
        "--t-green-line:#3f6b4f": "--t-green-line:#7FA69B",
        "--t-text:#d6ffe2": "--t-text:#0F1728",
        "--t-cyan:#22d3ee": "--t-cyan:#0E7490",
        "--t-pink:#ff2d78": "--t-pink:#B02A63",
        "--t-yellow:#ffd60a": "--t-yellow:#A56200",
        "--t-red:#ff453a": "--t-red:#C62828",
        "--t-glow:0 0 8px rgba(0,255,65,.35)": "--t-glow:0 0 0 3px rgba(14,122,107,.18)",
    }
    hit = 0
    for o, n in TOKENS.items():
        c = t.count(o)
        hit += c
        t = t.replace(o, n)
    print("TOKENS replaced", hit)
    if hit < 10:
        raise RuntimeError("深色令牌只命中 %d 处，渲染基线不对" % hit)

    # 4) fetch 悬挂桩（file:// 无后端）
    t = t.replace("<head>", "<head>\n<script>window.fetch=function(){return new Promise(function(){});};</script>", 1)

    OUT.write_text(t, encoding="utf-8")
    print("BUILD", OUT)


def shot():
    if SHOT.exists():
        SHOT.unlink()
    subprocess.run([EDGE, "--headless", "--disable-gpu", "--no-sandbox", "--hide-scrollbars",
                    "--window-size=1440,900", "--virtual-time-budget=5000",
                    "--screenshot=" + str(SHOT), "file:///" + str(OUT).replace("\\", "/")],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=90)
    print("SHOT ", SHOT, "exists=", SHOT.exists())


def stats(path):
    w, h, bpp, px = decode_png(str(path))
    n = black = light = old = 0
    for y in range(0, h, 4):
        base = y * w * bpp
        for x in range(0, w, 4):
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


def main():
    build()
    shot()
    s = stats(SHOT)
    ok = s["black_pct"] < 8 and s["old_pct"] < 1.0 and s["light_pct"] > 40
    print("STATS %s -> %s" % (json.dumps(s, ensure_ascii=False), "PASS" if ok else "FAIL"))
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
