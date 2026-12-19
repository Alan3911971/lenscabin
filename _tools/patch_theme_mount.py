# -*- coding: utf-8 -*-
"""把双主题挂到两个后台的全部页面上（幂等，可重复执行）

挂载规则（按页面结构分三类）：
  A. 走 layout 的 head 片段（th:replace / th:insert layout :: head）—— layout 里已挂，跳过；
  B. 自写 head 且引了 merchant.css / admin.css —— 只需在其后补 theme-switch.js；
  C. 自写 head 且两样都没引（登录页、独立工具页）—— 补 theme.css + theme-switch.js。

商户 dashboard / store-board-preview / h5 控制台 / test 是自包含深色大屏页，
自带一整套配色与布局，强行套后台主题会破坏其版式，保持原样（EXCLUDE）。

用法：python _tools/patch_theme_mount.py
"""
import os
import re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
M_TPL = os.path.join(ROOT, "mod-merchant/src/main/resources/templates")
A_TPL = os.path.join(ROOT, "mod-admin/src/main/resources/templates")

# 自包含大屏 / 测试页，不纳入后台主题
EXCLUDE = {
    "merchant/dashboard.html",
    "merchant/store-board-preview.html",
    "merchant/test.html",
}


def siblings(base):
    return [(os.path.join(r, f), os.path.relpath(os.path.join(r, f), base).replace("\\", "/"))
            for r, _, fs in os.walk(base) for f in fs if f.endswith(".html")]


def insert_before_head_end(s, snippet):
    m = re.search(r"(?m)^([ \t]*)</head>", s)
    if m:
        ind = m.group(1)
        return s[:m.start()] + ind + snippet + "\n" + s[m.start():]
    # 单行到底的页面：</head> 不在行首
    i = s.find("</head>")
    if i < 0:
        return s
    return s[:i] + snippet + s[i:]


def patch(base, css_name, css_file, js_file, theme_link):
    stat = {"A 走layout": 0, "B 补脚本": 0, "C 补整套": 0, "跳过": 0}
    touched = []
    for p, rel in siblings(base):
        if rel in EXCLUDE:
            stat["跳过"] += 1
            continue
        s = open(p, encoding="utf-8").read()
        if "<html" not in s or "</head>" not in s:
            stat["跳过"] += 1
            continue
        if re.search(r"layout\s*::\s*head\s*\(", s):
            stat["A 走layout"] += 1
            continue

        changed = False
        has_app_css = css_name in s
        has_theme = theme_link in s or "theme.css" in s

        if not has_theme and not has_app_css:
            s = insert_before_head_end(s, theme_link + "\n" + js_file)
            stat["C 补整套"] += 1
            changed = True
        elif js_file not in s:
            # 挂在业务 css 之后；找不到就挂到 </head> 前
            anchor = re.search(r"(?m)^([ \t]*)<link[^>]*" + re.escape(css_name) + r"[^>]*>", s)
            if anchor:
                s = s[:anchor.end()] + "\n" + anchor.group(1) + js_file + s[anchor.end():]
            else:
                s = insert_before_head_end(s, js_file)
            stat["B 补脚本"] += 1
            changed = True

        if changed:
            open(p, "w", encoding="utf-8", newline="\n").write(s)
            touched.append(rel)
    return stat, touched


def main():
    m = patch(M_TPL, "merchant.css",
              "/static/merchant/theme.css",
              '<script th:src="@{/static/merchant/theme-switch.js}"></script>',
              '<link rel="stylesheet" th:href="@{/static/merchant/theme.css}">')
    a = patch(A_TPL, "admin.css",
              "/static/admin/theme.css",
              '<script th:src="@{/static/admin/theme-switch.js}"></script>',
              '<link rel="stylesheet" th:href="@{/static/admin/theme.css}">')

    for name, st, touched in (("商户后台", m[0], m[1]), ("SaaS 后台", a[0], a[1])):
        print("%s：%s" % (name, "，".join("%s %d" % (k, v) for k, v in st.items())))
        for t in touched[:6]:
            print("    改:", t)
        if len(touched) > 6:
            print("    ... 共 %d 页" % len(touched))


if __name__ == "__main__":
    main()
