#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
land_v2_system_1211.py —— 把 2026-12-11 已确认的 V2 设计系统 + 侧栏点击缺陷修复稿
                          正式落地到 mod-merchant 生产源码层（纯本地源码，不编译/不部署）。

范围（增量，保留 DOM / 样式 / 函数名 / 路由集合）：
  A. 侧栏系统域修复（诊断稿 _preview/_design/sidebar-v2-fix-preview.html 已验证）
     1) layout.html 的 data-section="sys" 块整块替换：
        - 拆成「工厂店装修」「系统设置」两个 .menu-group，各带 .menu-toggle
        - 补 OWNER 可见条件；系统设置组含 FACTORY_ADMIN
        - 系统设置内按 FACTORY_ADMIN 条件补回 3 入口（加工厂绑定/角色权限/设备管理）
     2) 新增 static/merchant/sidebar-v2-fix.css，head 引入
  B. V2 设计系统层统一落地
     1) 由 _preview/_design/design-v2-system.css 派生生产版
        - 去掉预览层 @import、去掉「抹平旧外壳」类规则（会隐藏生产侧栏/破坏布局）
        - .v2-content 前缀规则扩为 .merchant-content / .admin-main 双作用域
        - 保留令牌、卡片/KPI、表格、按钮/表单/标签、弹窗、旧色兜底
     2) 7 个 head 页在 sidebar-v2.css 之后追加 2 行 link（最后一层生效）
     3) workbench-light-v3.css 落地 + ai/workbench.html 引入，并对 3 处内联
        background:#05070a !important 做值替换 + 隐藏 .graph-bg（设计稿 clean_body 同口径）
     4) 两个大屏页经 layout :: head 自动继承 V2 层，不单独改模板

用法：python _tools/land_v2_system_1211.py apply|verify|rollback
性质：幂等；bytes 级操作不改行尾；备份落 _backups/v2-system-land-20261211/
"""
import os
import re
import shutil
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TPL = os.path.join(ROOT, "mod-merchant", "src", "main", "resources", "templates", "merchant")
STATIC = os.path.join(ROOT, "mod-merchant", "src", "main", "resources", "static", "merchant")
DESIGN = os.path.join(ROOT, "_preview", "_design")
BACKUP = os.path.join(ROOT, "_backups", "v2-system-land-20261211")

HEAD_PAGES = [
    "layout.html", "login.html", "wx-binding.html",
    "ai/geo-frag.html", "ai/brand/probe.html", "ai/brand/onboarding.html",
    "h5/store-staff-console.html",
]
WORKBENCH = "ai/workbench.html"

FIX_CSS_SRC = os.path.join(DESIGN, "sidebar-v2-fix.css")
FIX_CSS_DST = os.path.join(STATIC, "sidebar-v2-fix.css")
V2_CSS_SRC = os.path.join(DESIGN, "design-v2-system.css")
V2_CSS_DST = os.path.join(STATIC, "design-v2-system.css")
WB_CSS_SRC = os.path.join(DESIGN, "workbench-light-v3.css")
WB_CSS_DST = os.path.join(STATIC, "workbench-light-v3.css")

LINK_FIX = b'<link rel="stylesheet" th:href="@{/static/merchant/sidebar-v2-fix.css}">'
LINK_V2 = b'<link rel="stylesheet" th:href="@{/static/merchant/design-v2-system.css}">'
LINK_WB = b'<link rel="stylesheet" th:href="@{/static/merchant/workbench-light-v3.css}">'
ANCHOR = b'design-ybg-v3.css'

FIX_SYS_OLD_START = '<div class="sb-v2-section" data-section="sys">'
FIX_SYS_NEW = """<div class="sb-v2-section" data-section="sys">
                <div class="sb-v2-label">系统域</div>
                <div class="menu-group" th:if="${session.merchantRole == 'OWNER' or session.merchantRole == 'MANAGER' or session.merchantRole == 'STORE_ADMIN'}">
                    <button type="button" class="menu-toggle"><span><i class="fas fa-paint-roller me-2"></i>工厂店装修</span><i class="fas fa-chevron-down"></i></button>
                    <div class="menu-sub">
                        <a class="nav-link" th:href="@{/merchant/shop-templates}"><i class="fas fa-th-large me-2"></i><span>工厂店模板</span></a>
                        <a class="nav-link" th:href="@{/merchant/decorations}"><i class="fas fa-paint-roller me-2"></i><span>页面装修</span></a>
                        <a class="nav-link" th:href="@{/merchant/media}"><i class="fas fa-images me-2"></i><span>图片空间</span></a>
                        <a class="nav-link" th:href="@{/merchant/store-config}"><i class="fas fa-sliders-h me-2"></i><span>工厂店配置</span></a>
                    </div>
                </div>
                <div class="menu-group" th:if="${session.merchantRole == 'OWNER' or session.merchantRole == 'MANAGER' or session.merchantRole == 'STORE_ADMIN' or session.merchantRole == 'FACTORY_ADMIN'}">
                    <button type="button" class="menu-toggle"><span><i class="fas fa-sliders-h me-2"></i>系统设置</span><i class="fas fa-chevron-down"></i></button>
                    <div class="menu-sub">
                        <a class="nav-link" th:href="@{/merchant/recharge}"><i class="fas fa-coins me-2"></i><span>模型充值</span></a>
                        <a class="nav-link" th:href="@{/merchant/dict-config}"><i class="fas fa-book me-2"></i><span>字典配置</span></a>
                        <a class="nav-link" th:href="@{/merchant/sys-logs}"><i class="fas fa-sliders-h me-2"></i><span>系统参数</span></a>
                        <a class="nav-link" th:href="@{/merchant/monitor}"><i class="fas fa-bug me-2"></i><span>监控日志</span></a>
                        <div th:if="${session.merchantRole == 'FACTORY_ADMIN'}">
                            <div class="menu-sub-header">工厂端配置</div>
                            <a class="nav-link" th:href="@{/merchant/proc-factories}"><i class="fas fa-industry me-2"></i><span>加工厂绑定</span></a>
                            <a class="nav-link" th:href="@{/merchant/roles}"><i class="fas fa-user-shield me-2"></i><span>角色权限管理</span></a>
                            <a class="nav-link" th:href="@{/merchant/devices}"><i class="fas fa-tablet-alt me-2"></i><span>设备管理</span></a>
                        </div>
                    </div>
                </div>
            </div>"""

V2_HEADER = """/* ==========================================================================
 * LensCabin 商家后台 · 青绿 V2 设计系统层（全站统一浅色作战台）
 * 设计：UI Designer / 像素君 · 2026-12-11（用户已确认 workbench-light-v2 为标准）
 * 落地：2026-12-11，增量落地到 static/merchant/，由 layout :: head 最后一层引入
 *
 * 派生自 _preview/_design/design-v2-system.css（78 页逐页设计稿层），差异：
 *   1. 去掉预览层 @import（workbench-light-v3.css / sidebar-v2-system.css 各自独立落地）
 *   2. 去掉「抹平旧外壳」规则（display:none 隐藏侧栏 / 覆盖主区宽度）——生产必须保留
 *   3. .v2-content 前缀规则扩为 .merchant-content / .admin-main 双作用域，使生产页面命中
 *   4. 去掉 .card / .panel 的 overflow:hidden，避免裁掉下拉与浮层
 * 原则：纯增量，不改 DOM / 文本 / 图片 / 数据 / JS / 路由；只用现有类名命中。
 * 回滚：python _tools/land_v2_system_1211.py rollback
 * ========================================================================== */
"""

# 预览层里会破坏生产布局的规则（整段删除）
DROP_BLOCKS = [
    ".v2-content > div:first-child",
    ".v2-content .admin-sidebar,",
    ".v2-content .merchant-sidebar",
    ".v2-content .merchant-main,",
    ".v2-content .admin-main {",
    ".v2-content .merchant-content",
    ".v2-content .term-scope::after",
]


def build_v2_css():
    src = open(V2_CSS_SRC, "rb").read().decode("utf-8")
    lines = src.split("\n")
    out, i = [], 0
    while i < len(lines):
        ln = lines[i]
        # 跳过文件头注释块（到第一个 §1 之前）
        if i == 0 and ln.startswith("/* ==="):
            while i < len(lines) and "==========" not in lines[i]:
                i += 1
            i += 1
            continue
        if ln.startswith("@import "):
            i += 1
            continue
        if any(ln.strip().startswith(b) for b in DROP_BLOCKS):
            # 跳过整条规则（可能多行，直到 } ）
            while i < len(lines) and "}" not in lines[i]:
                i += 1
            i += 1
            continue
        # 生产作用域扩展：.v2-content X -> .v2-content X, .merchant-content X, .admin-main X
        if ln.startswith(".v2-content "):
            sel, _, rest = ln.partition("{")
            base = sel.strip()[len(".v2-content "):].strip()
            extra = []
            for scope in (".merchant-content", ".admin-main"):
                extra.append("%s %s" % (scope, base))
            ln = sel.rstrip() + ", " + ", ".join(extra) + " {" + rest
        # 全局 .sidebar 横向化：限定在内容区，避免误伤别处
        if ln.startswith(".sidebar {") or ln.startswith(".sidebar .item"):
            ln = ".merchant-content " + ln
        # 去掉卡片 overflow:hidden（会裁掉下拉）
        if "overflow: hidden; margin-bottom: 14px !important;" in ln:
            ln = ln.replace("  overflow: hidden; margin-bottom: 14px !important;", "  margin-bottom: 14px !important;")
        out.append(ln)
        i += 1
    body = "\n".join(out)
    return (V2_HEADER + "\n" + body.lstrip("\n")).encode("utf-8")


def build_fix_css():
    src = open(FIX_CSS_SRC, "rb").read().decode("utf-8")
    hdr = """/* ==========================================================================
 * LensCabin 商家后台 · V2 侧栏系统域修复层（生产落地版 2026-12-11）
 * 依据：_preview/_design/sidebar-v2-fix.css（点击验证 open 0 → 1 PASS）
 * 不改路由、不改既有折叠脚本、不改业务域结构。
 * ========================================================================== */
"""
    marker = "/* 1. 系统域拆成两个独立"
    i = src.index(marker)
    return (hdr + "\n" + src[i:]).encode("utf-8")


def build_wb_css():
    src = open(WB_CSS_SRC, "rb").read().decode("utf-8")
    hdr = """/* ==========================================================================
 * LensCabin 商家后台 · AI 数字员工工作台「青绿浅色」层（生产落地版 2026-12-11）
 * 依据：用户已确认的 workbench-light-v2 稿；与 design-v2-system.css 同时引入。
 * 内联 !important 在模板侧做值替换，本层负责 .term-scope token 与组件重着色。
 * ========================================================================== */
"""
    marker = "/* ── 1. 全局浅色 token"
    i = src.index(marker)
    return (hdr + "\n" + src[i:]).encode("utf-8")


def bpath(rel):
    return os.path.join(BACKUP, rel.replace("/", "__"))


def do_backup(rels):
    os.makedirs(BACKUP, exist_ok=True)
    for rel in rels:
        p = os.path.join(TPL, rel)
        b = bpath(rel)
        if not os.path.exists(b):
            shutil.copy2(p, b)


def replace_sys_block(raw):
    """在 layout 的 <nav> 内精确替换 data-section=sys 块，bytes 级、幂等"""
    text = raw.decode("utf-8")
    start = text.index(FIX_SYS_OLD_START)
    # 该块结束于紧随其后的 <hr class="border-secondary"
    end = text.index("<hr", start)
    old = text[start:end]
    if "th:if=\"${session.merchantRole == 'OWNER'" in old and "工厂店装修</span>" in old:
        return raw, False
    new = text[:start] + FIX_SYS_NEW + "\n\n            " + text[end:]
    out = new.encode("utf-8")
    # layout.html 真源为纯 CRLF（记忆里的 CRLF 锚点坑）：新块统一回 CRLF，禁止混入裸 LF
    if raw.count(b"\r\n") > 0 and raw.count(b"\r\n") == raw.count(b"\n"):
        out = out.replace(b"\r\n", b"\n").replace(b"\n", b"\r\n")
    return out, True


def apply():
    do_backup(HEAD_PAGES + [WORKBENCH])
    # --- 行尾补齐：layout.html 真源纯 CRLF，历史插入可能混入裸 LF，先归一化（幂等） ---
    p = os.path.join(TPL, "layout.html")
    raw = open(p, "rb").read()
    if raw.count(b"\r\n") != raw.count(b"\n") and raw.count(b"\r\n") > 0:
        raw = raw.replace(b"\r\n", b"\n").replace(b"\n", b"\r\n")
        open(p, "wb").write(raw)
        print("  EOL  layout.html 归一化为纯 CRLF")
    # --- A1 layout 系统域 ---
    p = os.path.join(TPL, "layout.html")
    raw = open(p, "rb").read()
    raw, changed = replace_sys_block(raw)
    if changed:
        open(p, "wb").write(raw)
    print("  A1 layout 系统域:", "REPLACED" if changed else "SKIP(already)")

    # --- 三个 CSS 落地 ---
    for dst, builder, label in ((FIX_CSS_DST, build_fix_css, "sidebar-v2-fix.css"),
                                (V2_CSS_DST, build_v2_css, "design-v2-system.css"),
                                (WB_CSS_DST, build_wb_css, "workbench-light-v3.css")):
        data = builder()
        open(dst, "wb").write(data)
        print("  CSS -> static/merchant/%-28s %d bytes" % (label, len(data)))

    # --- 7 个 head 页在链路末尾（design-ybg-v3.css 之后）补 V2 层 link ---
    # layout 是侧栏母版，额外带 sidebar-v2-fix.css；其余 6 页无侧栏，只带 V2 层。
    for rel in HEAD_PAGES:
        p = os.path.join(TPL, rel)
        raw = open(p, "rb").read()
        need_fix = (rel == "layout.html") and b"sidebar-v2-fix.css" not in raw
        need_v2 = b"design-v2-system.css" not in raw
        if not need_fix and not need_v2:
            print("  SKIP %-36s (already linked)" % rel)
            continue
        lines = raw.split(b"\n")
        out, inserted = [], 0
        for ln in lines:
            out.append(ln)
            if ANCHOR in ln and b"<link" in ln:
                indent = ln[:len(ln) - len(ln.lstrip())]
                if need_fix:
                    out.append(indent + LINK_FIX)
                if need_v2:
                    out.append(indent + LINK_V2)
                inserted += 1
        if inserted != 1:
            raise RuntimeError("%s: anchor hit %d (expect 1)" % (rel, inserted))
        data = b"\n".join(out)
        if raw.count(b"\r\n") > 0 and raw.count(b"\r\n") == raw.count(b"\n"):
            data = data.replace(b"\r\n", b"\n").replace(b"\n", b"\r\n")
        open(p, "wb").write(data)
        print("  OK   %-36s +%d link" % (rel, int(need_fix) + int(need_v2)))

    # --- workbench 内联深色替换 + 2 行 link ---
    p = os.path.join(TPL, WORKBENCH)
    raw = open(p, "rb").read()
    if b"workbench-light-v3.css" not in raw:
        raw = raw.replace(b'<script th:src="@{/static/merchant/theme-switch.js}"></script>',
                          b'<script th:src="@{/static/merchant/theme-switch.js}"></script>\n'
                          b'    <link rel="stylesheet" th:href="@{/static/merchant/design-v2-system.css}">\n'
                          b'    ' + LINK_WB)
    raw = raw.replace(b'<body style="background:#05070a !important;">',
                      b'<body style="background:#EFF3F2 !important;">')
    raw = raw.replace(b'<div class="admin-main" style="background:#05070a !important; min-height: 100vh;">',
                      b'<div class="admin-main" style="background:#EFF3F2 !important; min-height: 100vh;">')
    # .term-scope token 与 footer 的深色值由 workbench-light-v3.css 覆盖；此处补 .graph-bg 隐藏
    if b".v2-land-graph-hide" not in raw:
        patch = ("\n/* V2 浅色落地：终端波浪装饰在浅底形成大灰带，隐藏 */\n"
                 ".graph-bg { display:none !important; }\n.v2-land-graph-hide {}\n</style>")
        raw = raw.replace(b"</style>", patch.encode("utf-8"), 1)
    open(p, "wb").write(raw)
    print("  OK   ai/workbench.html 内联深色→浅底 + 2 link + graph-bg 隐藏")
    return 0


def verify():
    ok = True
    def chk(cond, msg):
        nonlocal ok
        print("  %s %s" % ("PASS" if cond else "FAIL", msg))
        if not cond:
            ok = False

    # A1 系统域结构与角色可见性
    sys.path.insert(0, os.path.join(ROOT, "_tools"))
    import diag_sidebar_v2_clicks as diag
    src = open(os.path.join(TPL, "layout.html"), encoding="utf-8").read()
    i = src.index('<div th:fragment="sidebar">')
    a = src.index("<nav>", i)
    b = src.index("</nav>", a) + 6
    nav = src[a:b]
    expect = {"OWNER": 55, "MANAGER": 63, "STORE_ADMIN": 63, "FACTORY_ADMIN": 27}
    for role, cfg in diag.ROLES.items():
        exp = diag.expand(nav, cfg)
        links = re.findall(r'href="([^"]+)"', exp)
        n = len(links)   # 与诊断稿 a.nav-link / href 口径一致（含 2 条非 /merchant 链接）
        toggles = exp.count('class="menu-toggle"')
        chk(n == expect[role] and len(set(links)) == len(links),
            "%-14s links=%d (expect %d) unique=%s toggles=%d" % (role, n, expect[role], len(set(links)) == len(links), toggles))
    chk("工厂店装修</span>" in nav and "系统设置</span>" in nav, "系统域拆为两个可点击 .menu-toggle 分组")
    chk("/merchant/proc-factories" in nav and "/merchant/roles" in nav and "/merchant/devices" in nav,
        "FACTORY_ADMIN 3 入口已补回")

    # CSS 与 link 链路
    chk(open(FIX_CSS_DST, "rb").read() == build_fix_css(), "sidebar-v2-fix.css 落地字节一致")
    chk(open(V2_CSS_DST, "rb").read() == build_v2_css(), "design-v2-system.css 落地字节一致")
    chk(open(WB_CSS_DST, "rb").read() == build_wb_css(), "workbench-light-v3.css 落地字节一致")
    v2 = open(V2_CSS_DST, "rb").read()
    rule_lines = [l for l in v2.decode("utf-8").splitlines() if not l.strip().startswith(("*", "/*", "*/"))]
    chk(not any(l.strip().startswith("@import") for l in rule_lines)
        and b".v2-content .admin-sidebar" not in v2
        and b"overflow: hidden; margin-bottom" not in v2,
        "V2 生产层无预览 @import / 无隐藏侧栏 / 无裁切")
    for rel in HEAD_PAGES:
        raw = open(os.path.join(TPL, rel), "rb").read()
        want_fix = 1 if rel == "layout.html" else 0
        pure_crlf = raw.count(b"\r\n") == raw.count(b"\n") and raw.count(b"\r\n") > 0
        pure_lf = raw.count(b"\r\n") == 0
        clean_eol = pure_crlf if rel == "layout.html" else pure_lf
        chk(raw.count(b"sidebar-v2-fix.css") == want_fix and raw.count(b"design-v2-system.css") == 1
            and clean_eol and os.path.exists(bpath(rel)),
            "%-36s fix=%d v2=1 / %s / 备份" % (rel, want_fix, "CRLF" if rel == "layout.html" else "LF"))
    wb = open(os.path.join(TPL, WORKBENCH), "rb").read()
    chk(wb.count(b"#05070a !important") == 0 and b"background:#EFF3F2 !important" in wb,
        "workbench 内联 !important 深色已清零")
    chk(b"workbench-light-v3.css" in wb and b"design-v2-system.css" in wb and b"graph-bg { display:none" in wb,
        "workbench 2 link + 灰带隐藏")
    print("\n=== verify: %s ===" % ("ALL PASS" if ok else "HAS FAIL"))
    return 0 if ok else 1


def rollback():
    if not os.path.isdir(BACKUP):
        print("no backup dir")
        return 1
    for rel in HEAD_PAGES + [WORKBENCH]:
        b = bpath(rel)
        if os.path.exists(b):
            shutil.copy2(b, os.path.join(TPL, rel))
            print("  restore", rel)
    for dst in (FIX_CSS_DST, V2_CSS_DST, WB_CSS_DST):
        if os.path.exists(dst):
            os.remove(dst)
            print("  remove", os.path.basename(dst))
    print("rollback done")
    return 0


if __name__ == "__main__":
    cmd = sys.argv[1] if len(sys.argv) > 1 else "verify"
    fn = {"apply": apply, "verify": verify, "rollback": rollback}.get(cmd)
    if not fn:
        print("usage: land_v2_system_1211.py apply|verify|rollback")
        sys.exit(2)
    sys.exit(fn())
