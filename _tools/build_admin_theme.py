# -*- coding: utf-8 -*-
"""把 theme.css（双主题）内联进 admin.css 末尾（带标记，可重复执行）

背景：SaaS 后台大量页面各自写 <head>，部分不走 layout :: head 片段，无法用
      一行 <link> 统一挂载；而 CSS 规范要求 @import 必须在文件顶部，放顶部
      又会被 admin.css 后续规则覆盖。所以把主题内容拼到 admin.css 末尾 ——
      顺序上必然赢，且带标记可重复执行。

用法：python _tools/build_admin_theme.py
"""
import os
import re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ADMIN_CSS = os.path.join(ROOT, "mod-admin/src/main/resources/static/admin/admin.css")
THEME = os.path.join(ROOT, "mod-admin/src/main/resources/static/admin/theme.css")

BEGIN = "/* ===== BEGIN theme (auto-generated from theme.css, do not edit here) ===== */"
END = "/* ===== END theme ===== */"
LEGACY = [
    ("/* ===== BEGIN theme-dark (auto-generated from theme-dark.css, do not edit here) ===== */",
     "/* ===== END theme-dark ===== */"),
]

src = open(ADMIN_CSS, encoding="utf-8").read()
theme = open(THEME, encoding="utf-8").read()

# 清掉历史注入段（含旧的单深色版本）
for b, e in LEGACY + [(BEGIN, END)]:
    src = re.sub(re.escape(b) + r".*?" + re.escape(e), "", src, flags=re.S).rstrip()

block = "\n\n" + BEGIN + "\n" + theme.strip() + "\n" + END + "\n"
out = src + block
open(ADMIN_CSS, "w", encoding="utf-8", newline="\n").write(out)

print("admin.css 已注入双主题")
print("  admin.css 行数:", len(out.split("\n")))
print("  theme.css 行数:", len(theme.split("\n")))
print("  标记出现次数:", out.count(BEGIN), "/", out.count(END))
print("  旧标记残留  :", out.count("theme-dark"), "处")
