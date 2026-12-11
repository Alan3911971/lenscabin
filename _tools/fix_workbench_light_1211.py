# -*- coding: utf-8 -*-
"""数字员工中心（ai/workbench.html）浅色化修复 2026-12-11 23:15

问题（本轮线上实测）：
  1) 该页自带 <head>，22:45 落地只加 design-v2-system.css / workbench-light-v3.css，
     漏了 theme-ybg-v3 / design-ybg-v3 / sidebar-v2 / sidebar-v2-fix → 母版 V2 侧栏无样式，散架。
  2) 内联 <style> 位于 link 之后，`.term-scope` 深色令牌同特异性后写，压掉浅色层 →
     「白壳 + 黑板」半黑半白。
  3) 内联块里仍有 12 处硬编码深色（#0a0e14 / #1f3a2a / #00ff41 / rgba(10,14,20,.94) / #000 等）。

用法：python _tools/fix_workbench_light_1211.py apply|verify
属性：bytes 级、幂等、保持原行尾（本文件为纯 LF）。
"""
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
P = os.path.join(ROOT, "mod-merchant/src/main/resources/templates/merchant/ai/workbench.html")
BAK = os.path.join(ROOT, "_backups/workbench-light-fix-20261211/workbench.html")

# (旧串, 新串, 期望命中次数)
REPL = [
    # 头部链路：补齐 4 层（与 layout.html 同序）
    ('    <link rel="stylesheet" th:href="@{/static/merchant/layout-v2.css}">\n'
     '    <link rel="stylesheet" th:href="@{/static/merchant/theme-ybg-v3.css}">\n'
     '    <link rel="stylesheet" th:href="@{/static/merchant/design-ybg-v3.css}">\n'
     '    <link rel="stylesheet" th:href="@{/static/merchant/sidebar-v2.css}">\n'
     '    <link rel="stylesheet" th:href="@{/static/merchant/sidebar-v2-fix.css}">\n'
     '    <script th:src="@{/static/merchant/theme-switch.js}"></script>',
     None, 1),  # 已由手工 Edit 完成，此处仅校验

    # 二级导航
    ('    background:#0a0e14; border-bottom:1px solid #1f3a2a;',
     '    background:#FFFFFF; border-bottom:1px solid #CBD9D5;', 1),
    ('    color:#6aa87e; font-size:11px; gap:2px; flex:none; border:1px solid transparent;',
     '    color:#527168; font-size:11px; gap:2px; flex:none; border:1px solid transparent;', 1),
    ('.ai-tab:hover { color:#00ff41; background:rgba(0,255,65,.07); border-color:#1f3a2a; text-decoration:none; }',
     '.ai-tab:hover { color:#0E7A6B; background:rgba(14,122,107,.07); border-color:#CBD9D5; text-decoration:none; }', 1),
    ('.ai-tab.on { color:#00ff41; background:rgba(0,255,65,.1); border-color:#00ff41; }',
     '.ai-tab.on { color:#0E7A6B; background:rgba(14,122,107,.10); border-color:#0E7A6B; }', 1),

    # 深青底 → 白字（原来绿底黑字，改浅色令牌后绿变深，黑字不可读）
    ('    color:#000; background:var(--t-green);',
     '    color:#FFFFFF; background:var(--t-green);', 1),
    ('    background:var(--t-green); color:#000;',
     '    background:#D9EDE7; color:#0F1728;', 1),
    ('.banner .b-dot { width:6px; height:6px; background:#000; opacity:.7; }',
     '.banner .b-dot { width:6px; height:6px; background:#0A5F54; opacity:.75; }', 1),
    ('    width:100%; background:var(--t-green); color:#000; border:none; font:inherit; font-weight:700;',
     '    width:100%; background:var(--t-green); color:#FFFFFF; border:none; font:inherit; font-weight:700;', 1),

    # 面板 / 名册 / 日志 / ticker
    ('.panel { border:1px solid var(--t-border); background:rgba(10,14,20,.94); border-radius:3px; overflow:hidden; }',
     '.panel { border:1px solid var(--t-border); background:#FFFFFF; border-radius:8px; overflow:hidden;'
     ' box-shadow:0 1px 2px rgba(15,23,40,.06); }', 1),
    ('.roster-node:hover { border-color:var(--t-green-line); background:#0f1720; }',
     '.roster-node:hover { border-color:var(--t-green-line); background:#F0F7F4; }', 1),
    ('    background:#000; padding:9px 10px; font-size:11px; line-height:1.85; color:var(--t-green-mid);',
     '    background:#F0F5F3; padding:9px 10px; font-size:11px; line-height:1.85; color:var(--t-green-mid);', 1),
    ('    background:#05070a; border-top:1px solid var(--t-border);',
     '    background:#E7F0ED; border-top:1px solid var(--t-border);', 1),

    # 扫描线改淡青纹理（原纯黑条纹，浅底上显脏）
    ('    background:repeating-linear-gradient(0deg, rgba(0,0,0,.25) 0 1px, transparent 1px 3px);',
     '    background:repeating-linear-gradient(0deg, rgba(14,122,107,.12) 0 1px, transparent 1px 4px);', 1),

    # 待确认块警示色（原亮黄在白底几乎不可见）
    ('    border:1px solid rgba(255,214,10,.45); background:rgba(255,214,10,.06);',
     '    border:1px solid rgba(165,98,0,.45); background:rgba(165,98,0,.07);', 1),

    # 动效高亮（原亮绿闪现，浅底上刺眼）
    ('    @keyframes rn-flash { 0%{background:rgba(0,255,65,.28)} 100%{background:var(--t-panel-2)} }',
     '    @keyframes rn-flash { 0%{background:rgba(14,122,107,.22)} 100%{background:var(--t-panel-2)} }', 1),
    ('    @keyframes lg-flash { 0%{background:rgba(0,255,65,.22)} 100%{background:var(--t-panel)} }',
     '    @keyframes lg-flash { 0%{background:rgba(14,122,107,.16)} 100%{background:var(--t-panel)} }', 1),
    ('           border-left:2px solid var(--t-green-line); background:rgba(0,255,65,.03); }',
     '           border-left:2px solid var(--t-green-line); background:rgba(14,122,107,.035); }', 1),

    # 页面两处内联底统一到浅青底（原 #EFF3F2）
    ('<body style="background:#EFF3F2 !important;">',
     '<body style="background:#F4F7F7 !important;">', 1),
    ('<div class="admin-main" style="background:#EFF3F2 !important; min-height: 100vh;">',
     '<div class="admin-main" style="background:#F4F7F7 !important; min-height: 100vh;">', 1),
]

LINKS = ["theme-ybg-v3.css", "design-ybg-v3.css", "sidebar-v2.css", "sidebar-v2-fix.css",
         "design-v2-system.css", "workbench-light-v3.css"]

# 内联 <style> 块内不允许残留的深色令牌（装饰 SVG 的 stroke 属性不算，它们在外层 markup）
FORBIDDEN = ["#05070a", "#0a0e14", "#0d1319", "#1f3a2a", "#00ff41", "#39ff14", "#7fb890",
             "#6aa87e", "#3f6b4f", "#d6ffe2", "#22d3ee", "#ff2d78", "#ffd60a", "#ff453a",
             "rgba(10,14,20", "rgba(0,255,65", "#0f1720", "rgba(0,0,0,.25"]


def read():
    return open(P, "rb").read()


def style_block(text):
    a = text.index("<style>")
    b = text.index("</style>", a)
    return text[a:b]


def apply():
    raw = read()
    if os.path.exists(BAK):
        print("  SKIP backup exists:", os.path.relpath(BAK, ROOT))
    else:
        os.makedirs(os.path.dirname(BAK), exist_ok=True)
        open(BAK, "wb").write(raw)
        print("  BAK ", os.path.relpath(BAK, ROOT))

    text = raw.decode("utf-8")
    for old, new, n in REPL:
        if new is None:
            if text.count(old) != 1:
                raise RuntimeError("锚点缺失/重复: %r" % old[:60])
            print("  OK   (已存在) 头部 4 层链路")
            continue
        c = text.count(old)
        if c != n:
            if c == 0 and new in text:
                print("  SKIP 已完成 %-46s" % old.strip()[:46])
                continue
            raise RuntimeError("命中 %d 次（期望 %d）: %r" % (c, n, old[:70]))
        text = text.replace(old, new, n)
        print("  FIX  %s" % old.strip()[:64])

    # 行尾：本文件应为纯 LF
    text = text.replace("\r\n", "\n")
    open(P, "wb").write(text.encode("utf-8"))
    print("  WROTE", os.path.relpath(P, ROOT))


def verify():
    text = read().decode("utf-8")
    ok = 0
    bad = []

    def chk(cond, msg):
        nonlocal ok
        if cond:
            ok += 1
            print("  PASS", msg)
        else:
            bad.append(msg)
            print("  FAIL", msg)

    for l in LINKS:
        n = text.count('<link rel="stylesheet" th:href="@{/static/merchant/%s}">' % l)
        chk(n == 1, "head 引入 %-24s ×1（实=%d）" % (l, n))
    i = text.index('href="@{/static/merchant/sidebar-v2.css}"')
    chk(text.index('href="@{/static/merchant/theme-ybg-v3.css}"') < i
        < text.index('design-v2-system.css') < text.index('workbench-light-v3.css'),
        "head 顺序 v3 → sidebar → V2 → workbench-light")

    sb = style_block(text)
    left = [t for t in FORBIDDEN if t in sb]
    chk(not left, "内联 style 无残留深色（残留=%s）" % (left or "无"))
    chk("--t-bg:#F4F7F7" in sb and "--t-text:#0F1728" in sb, "内联令牌为浅色真源")
    chk("color:#000" not in sb, "无绿底黑字")
    chk(text.count("background:#EFF3F2") == 0, "两处内联底已统一 #F4F7F7")

    raw = read()
    chk(b"\r\n" not in raw, "行尾纯 LF")
    chk(os.path.exists(BAK), "备份存在")

    print("\nRESULT %d/%d PASS" % (ok, ok + len(bad)))
    if bad:
        print("FAILED:")
        for b in bad:
            print("  -", b)
        return 1
    return 0


if __name__ == "__main__":
    mode = sys.argv[1] if len(sys.argv) > 1 else "verify"
    if mode == "apply":
        apply()
    sys.exit(verify())
