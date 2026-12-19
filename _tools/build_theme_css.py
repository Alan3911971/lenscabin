# -*- coding: utf-8 -*-
"""
把 theme-dark.css（单深色覆盖层）升级为 theme.css（双主题：昼白 / 夜黑）。

做法：
  1. 原文件的 :root 变量块换成两块 —— :root（昼）与 html[data-theme="dark"]（夜）；
  2. 原文里所有硬编码颜色换成语义变量，使同一份规则在两种主题下都成立；
  3. 生成 merchant / admin 两份 theme.css（token 完全一致）。

幂等：输入固定为 theme.css 自身（若已存在则先 strip 掉 token 块再重写），
      或首次从 theme-dark.css 迁移。
"""
import os
import re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# ---------------------------------------------------------------- token
TOKENS_LIGHT = """/* ===================== 昼间（默认）：白底 + 冷灰分层 =====================
 * 不打 data-theme 时即为此套，JS 失效也安全降级到明亮模式。
 */
:root {
  /* 层次：页面底 → 面 → 次级面 → 悬停面 */
  --bg:          #f5f6f8;
  --surface:     #ffffff;
  --surface-2:   #f7f8fa;
  --surface-3:   #eff1f5;
  --surface-4:   #e5e8ee;

  /* 边框 */
  --line:        #e3e6ec;
  --line-soft:   #edeff3;
  --line-strong: #ccd1da;

  /* 文字 */
  --text:        #16181d;
  --text-2:      #5b6270;
  --text-3:      #8b929e;
  --text-inv:    #ffffff;

  /* 强调与语义 */
  --accent:      #b3322a;
  --accent-hi:   #92271f;
  --accent-dim:  rgba(179, 50, 42, 0.08);
  /* accent-text：用于「彩字压淡色底」场景（标签/激活Tab/数值），
     昼间深红 #92271f（淡底 7.4:1）／夜间亮红 #f07268（深底 6.2:1）。
     直接拿 --accent 当文字色在夜间只有 3.7:1，别改回去。 */
  --accent-text: #92271f;
  --accent-border: rgba(179, 50, 42, 0.30);
  --accent-hover:  rgba(179, 50, 42, 0.10);
  --success:     #0f8a5f;
  --success-dim: rgba(15, 138, 95, 0.09);
  --success-border: rgba(15, 138, 95, 0.28);
  --success-hover:  rgba(15, 138, 95, 0.16);
  --success-text: #0a6b49;
  --warning:     #b0741a;
  --warning-dim: rgba(176, 116, 26, 0.10);
  --warning-border: rgba(176, 116, 26, 0.28);
  --warning-hover:  rgba(176, 116, 26, 0.16);
  --warning-text: #7f5408;
  --danger:      #c53636;
  --danger-dim:  rgba(197, 54, 54, 0.09);
  --danger-border: rgba(197, 54, 54, 0.28);
  --danger-hover:  rgba(197, 54, 54, 0.16);
  --danger-text: #a32a2a;
  --info:        #2f6fd0;
  --info-dim:    rgba(47, 111, 208, 0.09);
  --info-border: rgba(47, 111, 208, 0.28);
  --info-hover:  rgba(47, 111, 208, 0.16);
  --info-text:   #255089;
  /* purple：大屏渠道/品类第四色（原大屏写死 #9b59b6，接入主题后按 AA 调过） */
  --purple:      #7c5cbf;
  --purple-dim:  rgba(124, 92, 191, 0.09);
  --purple-border: rgba(124, 92, 191, 0.28);
  --purple-hover:  rgba(124, 92, 191, 0.16);
  --purple-text: #5b448f;

  /* 尺寸与阴影（浅色靠 1px 边框 + 极轻投影，不用重阴影） */
  --radius:      10px;
  --radius-lg:   14px;
  --radius-pill: 999px;
  --shadow:      0 1px 2px rgba(16, 24, 40, 0.05);
  --shadow-lg:   0 16px 40px rgba(16, 24, 40, 0.13);
  --ring:        0 0 0 3px rgba(179, 50, 42, 0.16);

  --font:        'Inter', 'Noto Sans SC', -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif;
  --font-mono:   'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace;

  /* 组件级语义（两种主题必须都定义，否则切换后失效） */
  --header-bg:   rgba(255, 255, 255, 0.88);
  --table-head-bg: #f1f3f7;
  --input-bg:    #ffffff;
  --knob:        #ffffff;
  --on-accent:   #ffffff;
  --switch-off:  #ccd1da;
  --sidebar-border: #e3e6ec;
  --stripe:      rgba(16, 24, 40, 0.016);
  --scrollbar:   #ccd1da;
  --scrollbar-hover: #b4bac5;
  --overlay:     rgba(16, 24, 40, 0.40);
  --sel-bg:      rgba(179, 50, 42, 0.16);
  --sel-fg:      #16181d;
  --btn-close-filter: none;

  /* 覆盖旧变量，让仍按老变量写法的局部样式一起跟过来 */
  --ink:         #16181d;
  --ink-soft:    #2c313b;
  --gilt:        #b3322a;
  --gilt-dark:   #8f271f;
  --gilt-light:  #8b929e;
  --cream:       #f5f6f8;
  --paper:       #ffffff;
  --muted:       #5b6270;
  --border:      #e3e6ec;
  --card-bg:     #ffffff;
  --content-bg:  #f5f6f8;
  --sidebar-bg:  #ffffff;
  --sidebar-hover: #f3f5f8;
  --sidebar-active: #eef1f6;
  --sidebar-text: #5b6270;
  --sidebar-text-active: #16181d;
  --font-serif:  var(--font);
  --sidebar-w:   230px;
  --sidebar-accent: var(--accent);
  --accent-hover-color: #92271f;
  --text-secondary: #5b6270;
}"""

TOKENS_DARK = """/* ===================== 夜间：深灰分层 + 高对比 =====================
 * <html data-theme="dark"> 时生效。靠边框分层，阴影只做极轻贴地感。
 */
html[data-theme="dark"] {
  --bg:          #0d0e10;
  --surface:     #16181d;
  --surface-2:   #1c1f25;
  --surface-3:   #20242b;
  --surface-4:   #272c34;

  --line:        #2a3039;
  --line-soft:   #21252c;
  --line-strong: #3a4150;

  --text:        #e8eaed;
  --text-2:      #a0a6af;
  --text-3:      #6c727c;
  --text-inv:    #0d0e10;

  --accent:      #e8503f;
  --accent-hi:   #ff6a57;
  --accent-dim:  rgba(232, 80, 63, 0.14);
  --accent-text: #f07268;
  --accent-border: rgba(232, 80, 63, 0.30);
  --accent-hover:  rgba(232, 80, 63, 0.14);
  --success:     #34d399;
  --success-dim: rgba(52, 211, 153, 0.13);
  --success-border: rgba(52, 211, 153, 0.28);
  --success-hover:  rgba(52, 211, 153, 0.22);
  --success-text: #a7f3d0;
  --warning:     #f5a524;
  --warning-dim: rgba(245, 165, 36, 0.13);
  --warning-border: rgba(245, 165, 36, 0.28);
  --warning-hover:  rgba(245, 165, 36, 0.22);
  --warning-text: #fbd38d;
  --danger:      #f05252;
  --danger-dim:  rgba(240, 82, 82, 0.13);
  --danger-border: rgba(240, 82, 82, 0.28);
  --danger-hover:  rgba(240, 82, 82, 0.22);
  --danger-text: #ffb4b4;
  --info:        #5b9eff;
  --info-dim:    rgba(91, 158, 255, 0.13);
  --info-border: rgba(91, 158, 255, 0.28);
  --info-hover:  rgba(91, 158, 255, 0.20);
  --info-text:   #bfdbfe;
  /* purple：大屏渠道/品类第四色（浅紫 #a78bfa 在深底 6.6:1） */
  --purple:      #a78bfa;
  --purple-dim:  rgba(167, 139, 250, 0.13);
  --purple-border: rgba(167, 139, 250, 0.28);
  --purple-hover:  rgba(167, 139, 250, 0.22);
  --purple-text: #d3c2f7;

  --shadow:      0 1px 2px rgba(0, 0, 0, 0.40);
  --shadow-lg:   0 18px 48px rgba(0, 0, 0, 0.55);
  --ring:        0 0 0 3px rgba(232, 80, 63, 0.22);

  --header-bg:   rgba(17, 19, 22, 0.92);
  --table-head-bg: #1c1f25;
  --input-bg:    #101216;
  --knob:        #ffffff;
  --on-accent:   #ffffff;
  --switch-off:  #3a4049;
  --sidebar-border: #1a1d22;
  --stripe:      rgba(255, 255, 255, 0.012);
  --scrollbar:   #2c313a;
  --scrollbar-hover: #3a4049;
  --overlay:     rgba(0, 0, 0, 0.62);
  --sel-bg:      rgba(232, 80, 63, 0.30);
  --sel-fg:      #ffffff;
  --btn-close-filter: invert(1) grayscale(1) brightness(1.6);

  --ink:         #e8eaed;
  --ink-soft:    #cfd3d9;
  --gilt:        #e8503f;
  --gilt-dark:   #c33f30;
  --gilt-light:  #8b8f97;
  --cream:       #0d0e10;
  --paper:       #14161a;
  --muted:       #a0a6af;
  --border:      #2a3039;
  --card-bg:     #16181d;
  --content-bg:  #0d0e10;
  --sidebar-bg:  #08090b;
  --sidebar-hover: #15171b;
  --sidebar-active: #1b1e23;
  --sidebar-text: #8b919a;
  --sidebar-text-active: #ffffff;
  --accent-hover-color: #ff6a57;
  --text-secondary: #a0a6af;
}"""

# ------------------------------------------------- 硬编码颜色 → 语义变量
# 顺序敏感：先整块替换（含 color:#fff 的复合块），再处理剩下的单点。
PAIRS = [
    # 选中文字 / 滚动条
    ("::selection { background: rgba(232, 80, 63, 0.3); color: #fff; }",
     "::selection { background: var(--sel-bg); color: var(--sel-fg); }"),
    ("::-webkit-scrollbar-thumb { background: #2c313a; border-radius: 6px; border: 2px solid var(--bg); }",
     "::-webkit-scrollbar-thumb { background: var(--scrollbar); border-radius: 6px; border: 2px solid var(--bg); }"),
    ("::-webkit-scrollbar-thumb:hover { background: #3a4049; }",
     "::-webkit-scrollbar-thumb:hover { background: var(--scrollbar-hover); }"),

    # 顶栏 / 侧边栏边框
    ("background: rgba(17, 19, 22, 0.92) !important;", "background: var(--header-bg) !important;"),
    ("border-right: 1px solid #1a1d22 !important;", "border-right: 1px solid var(--sidebar-border) !important;"),
    ("border-bottom: 1px solid #1a1d22 !important;", "border-bottom: 1px solid var(--sidebar-border) !important;"),
    ("border-color: #1a1d22 !important;", "border-color: var(--sidebar-border) !important;"),
    ("border-left: 1px solid #1c1f25;", "border-left: 1px solid var(--line-soft);"),

    # 侧边栏选中态：深色是白字，浅色必须变深字
    ("  color: #ffffff !important;\n  font-weight: 600;\n  box-shadow: inset 2px 0 0 var(--accent);",
     "  color: var(--sidebar-text-active) !important;\n  font-weight: 600;\n  box-shadow: inset 2px 0 0 var(--accent);"),
    ("  color: #ffffff !important;\n  border-left: 3px solid var(--accent) !important;",
     "  color: var(--sidebar-text-active) !important;\n  border-left: 3px solid var(--accent) !important;"),

    # 视角切换选中块
    (".view-toggle.active, .view-toggle .active {\n  background: var(--surface-4) !important;\n  color: #fff !important;\n}",
     ".view-toggle.active, .view-toggle .active {\n  background: var(--surface-4) !important;\n  color: var(--text) !important;\n}"),

    # 次按钮 hover 文字
    ("  border-color: var(--line-strong) !important;\n  color: #fff !important;\n}",
     "  border-color: var(--line-strong) !important;\n  color: var(--text) !important;\n}"),

    # 主按钮 / 分页选中：红底白字，两套主题都成立
    ("  color: #ffffff !important;\n}", "  color: var(--on-accent) !important;\n}"),
    (".pagination .page-item.active .page-link { background: var(--accent) !important; border-color: var(--accent) !important; color: #fff !important; font-weight: 600; }",
     ".pagination .page-item.active .page-link { background: var(--accent) !important; border-color: var(--accent) !important; color: var(--on-accent) !important; font-weight: 600; }"),
    ("  color: #fff !important;\n  font-weight: 600;\n}", "  color: var(--on-accent) !important;\n  font-weight: 600;\n}"),

    # 表头文字
    ("color: #8b929c !important;", "color: var(--text-3) !important;"),
    ("background: rgba(255, 255, 255, 0.012) !important;", "background: var(--stripe) !important;"),
    (".table thead th,\n.table > thead > tr > th {\n  background: var(--surface-2) !important;",
     ".table thead th,\n.table > thead > tr > th {\n  background: var(--table-head-bg) !important;"),
    (".table thead th {\n  background: var(--surface-2) !important;",
     ".table thead th {\n  background: var(--table-head-bg) !important;"),
    ("background: rgba(255, 255, 255, 0.04) !important;", "background: var(--surface-2) !important;"),

    # 输入框
    ("background: #101216 !important;", "background: var(--input-bg) !important;"),
    ("background-color: #101216 !important;", "background-color: var(--input-bg) !important;"),

    # 开关
    ("background: #3a4049 !important;", "background: var(--switch-off) !important;"),
    ("background: #2a2f37 !important;", "background: var(--switch-off) !important;"),
    (".status-switch .status-slider::before,\n.status-slider::before { background: #ffffff !important; }",
     ".status-switch .status-slider::before,\n.status-slider::before { background: var(--knob) !important; }"),

    # 骨架屏
    ("background: linear-gradient(90deg, #16191e 25%, #1d222a 37%, #16191e 63%) !important;",
     "background: linear-gradient(90deg, var(--surface-2) 25%, var(--surface-3) 37%, var(--surface-2) 63%) !important;"),

    # 关闭按钮 / 遮罩
    (".btn-close { filter: invert(1) grayscale(1) brightness(1.6); opacity: .55; }",
     ".btn-close { filter: var(--btn-close-filter); opacity: .55; }"),
    ("background: rgba(0, 0, 0, 0.62) !important;", "background: var(--overlay) !important;"),

    # 表内链接 hover
    ("color: #ff8a7a !important;", "color: var(--accent-hi) !important;"),

    # 侧边栏未读计数（红底白字）
    ("  background: var(--accent) !important;\n  color: #fff !important;\n  border-radius: var(--radius-pill);",
     "  background: var(--accent) !important;\n  color: var(--on-accent) !important;\n  border-radius: var(--radius-pill);"),

    # Alert 文字
    ("#ffb4b4 !important;", "var(--danger-text) !important;"),
    ("#a7f3d0 !important;", "var(--success-text) !important;"),
    ("#fbd38d !important;", "var(--warning-text) !important;"),
    ("#bfdbfe !important;", "var(--info-text) !important;"),
]

# 语义色边框/悬停底：rgba(R, G, B, alpha) 按色相 + alpha 分档
SEMMAP = [
    ("52, 211, 153", "success"),
    ("52,211,153", "success"),
    ("240, 82, 82", "danger"),
    ("240,82,82", "danger"),
    ("245, 165, 36", "warning"),
    ("245,165,36", "warning"),
    ("91, 158, 255", "info"),
    ("91,158,255", "info"),
    ("232, 80, 63", "accent"),
    ("232,80,63", "accent"),
]


def map_rgba(s):
    """把 rgb 三元组的 rgba 半透明色换成 --{name}-border / --{name}-hover。"""
    def repl(m):
        rgb, alpha = m.group(1), float(m.group(2))
        name = None
        for key, n in SEMMAP:
            if rgb.replace(" ", "") == key.replace(" ", ""):
                name = n
                break
        if not name:
            return m.group(0)
        bucket = "border" if alpha >= 0.28 else "hover"
        return "var(--%s-%s)" % (name, bucket)

    pat = r"rgba\(\s*(\d+,\s*\d+,\s*\d+)\s*,\s*(\d*\.?\d+)\s*\)"
    return re.sub(pat, repl, s)



PATCH_EXTRA = """
/* ==================== 细节修正（两种主题通用） ==================== */
/* KPI 左侧竖条：上下各收 6px，避开卡片 10px 圆角，否则圆角处会露出直角 */
.kpi-card::before {
  top: 6px !important;
  height: calc(100% - 12px) !important;
  border-radius: 2px !important;
}
"""

HEAD_COMMON = """/* ==========================================================================
 * LensCabin 后台 · 双主题视觉层（昼间白 / 夜间深色）
 * 文件：%(path)s
 *
 * 结构：
 *   1) :root                                    昼间 token
 *   2) html[data-theme="dark"]                  夜间 token
 *   3) 组件覆盖规则                             全部引用 var()，两套主题共用
 *
 * 切换：theme-switch.js 按本地时间自动选，并在 <html> 上写 data-theme；
 *       用户手动选择存 localStorage，优先于时间。
 * 回滚：删掉 theme.css 的 link（或 admin.css 里的内联段）即回到原始皮肤。
 * 注意：本文件注释内不得出现块注释结束符，改动时留意。
 * ========================================================================== */
"""


def build(src_path, out_path, mount_note):
    s = open(src_path, encoding="utf-8").read()

    # 1) 换掉头部注释（保留到第一个 :root 之前的内容里只留说明）
    idx = s.find(":root {")
    if idx < 0:
        raise SystemExit("找不到 :root 块：" + src_path)
    head = HEAD_COMMON % {"path": mount_note}

    # 2) 切掉旧 :root 块
    m = re.search(r":root\s*\{.*?\n\}", s, re.S)
    if not m:
        raise SystemExit(":root 块解析失败：" + src_path)
    body = s[m.end():]

    # 3) 硬编码 → 变量
    for a, b in PAIRS:
        body = body.replace(a, b)
    body = map_rgba(body)

    out = head + "\n" + TOKENS_LIGHT + "\n\n" + TOKENS_DARK + "\n" + body + "\n" + PATCH_EXTRA
    open(out_path, "w", encoding="utf-8", newline="\n").write(out)
    return out


def main():
    jobs = [
        ("mod-merchant/src/main/resources/static/merchant/theme-dark.css",
         "mod-merchant/src/main/resources/static/merchant/theme.css",
         "static/merchant/theme.css"),
        ("mod-admin/src/main/resources/static/admin/theme-dark.css",
         "mod-admin/src/main/resources/static/admin/theme.css",
         "static/admin/theme.css"),
    ]
    for src, out, note in jobs:
        sp = os.path.join(ROOT, src)
        op = os.path.join(ROOT, out)
        # 幂等：始终以 theme-dark.css 为唯一输入源重新生成，
        # 不拿 theme.css 自身当输入（否则两块 token 会叠加）。
        css = build(sp, op, note)
        print("%-58s %5d 行  %6d 字节" % (out, css.count("\n") + 1, len(css.encode())))

    # 残留硬编码颜色检查（排除 token 块）
    for _, out, _ in jobs:
        p = os.path.join(ROOT, out)
        s = open(p, encoding="utf-8").read()
        cut = s.split("}", 1)
        rules = s
        for m in re.finditer(r"(?m)^\s*(color|background|background-color|border-color)\s*:\s*#[0-9a-fA-F]{3,8}", rules):
            line = rules[:m.start()].count("\n") + 1
            print("  ! 残留硬编码 %s:%d %s" % (os.path.basename(out), line, m.group(0).strip()))


if __name__ == "__main__":
    main()
