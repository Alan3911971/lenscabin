#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""后台双主题对比度审计（WCAG 2.1）

用法：python _tools/contrast_audit.py
读取两份 theme.css 的 :root（昼）/ html[data-theme="dark"]（夜）变量，
对「文字/图标 在 底色」的固定组合算对比度，低于阈值就标 FAIL。

阈值：正文 4.5（AA normal text），大字/图标/图形 3.0（AA large text & non-text）
"""
import re
import sys
import os

FILES = [
    ("商户", "mod-merchant/src/main/resources/static/merchant/theme.css"),
    ("SaaS", "mod-admin/src/main/resources/static/admin/theme.css"),
]

# (标签, 前景变量, 背景变量, 阈值, 说明)
PAIRS = [
    ("正文",         "--text",          "--surface",        4.5, "表格正文/标题"),
    ("正文/页底",    "--text",          "--bg",             4.5, "页面空白处文字"),
    ("次级文字",     "--text-2",        "--surface",        4.5, "表格单元格/说明"),
    ("三级文字",     "--text-3",        "--surface",        4.5, "弱提示文字"),
    ("★表头文字",    "--table-head-fg", "--table-head-bg",  4.5, "表格 thead 小字"),
    ("★主按钮字",    "--on-accent",     "--accent",         4.5, "btn-primary 白字"),
    ("★主按钮hover", "--on-accent",     "--accent-hi",      4.5, "btn-primary:hover"),
    ("★侧栏未选",    "--sidebar-text",  "--sidebar-bg",     4.5, "侧边菜单"),
    ("侧栏选中",     "--sidebar-text-active", "--sidebar-active", 4.5, "当前菜单项"),
    ("输入框字",     "--text",          "--input-bg",       4.5, "表单输入"),
    ("占位/弱图",    "--text-3",        "--surface-2",      3.0, "图标/分隔弱元素"),
]


def parse_vars(css, selector):
    """取出某个选择器块里的变量；只处理 hex 值"""
    out = {}
    # 找到 selector { ... }（支持嵌套花括号无、简单块）
    for m in re.finditer(re.escape(selector) + r"\s*\{", css):
        i = m.end() - 1
        depth = 0
        for j in range(i, len(css)):
            if css[j] == "{":
                depth += 1
            elif css[j] == "}":
                depth -= 1
                if depth == 0:
                    block = css[i + 1:j]
                    for vm in re.finditer(r"(--[\w-]+)\s*:\s*(#[0-9a-fA-F]{3,8})\s*;", block):
                        out[vm.group(1)] = vm.group(2)
                    break
    return out


def hex2rgb(h):
    h = h.lstrip("#")
    if len(h) == 3:
        h = "".join(c * 2 for c in h)
    if len(h) == 8:
        h = h[:6]
    return tuple(int(h[k:k + 2], 16) for k in (0, 2, 4))


def lum(rgb):
    def ch(c):
        c = c / 255.0
        return c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4
    r, g, b = (ch(x) for x in rgb)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def ratio(a, b):
    la, lb = lum(a), lum(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


def audit(path, label):
    if not os.path.exists(path):
        print("  文件不存在:", path)
        return 0, 0
    css = open(path, encoding="utf-8").read()
    day = parse_vars(css, ":root")
    night = parse_vars(css, 'html[data-theme="dark"]')
    fails = 0
    total = 0
    print("\n=== %s  (%s) ===" % (label, path))
    print("昼变量 %d 个 / 夜变量 %d 个" % (len(day), len(night)))
    for theme, vars_ in (("昼", day), ("夜", night)):
        print("  --%s--" % theme)
        for name, fg_v, bg_v, need, note in PAIRS:
            fg, bg = vars_.get(fg_v), vars_.get(bg_v)
            if not fg or not bg:
                continue
            total += 1
            r = ratio(hex2rgb(fg), hex2rgb(bg))
            ok = r >= need
            if not ok:
                fails += 1
            print("   %-4s %-13s %s on %s = %5.2f:1  (需 %.1f)  %s  %s"
                  % (theme, name, fg, bg, r, need, "OK  " if ok else "FAIL", note))
    return total - fails, total


def main():
    tot_ok = tot = 0
    for label, path in FILES:
        ok, t = audit(path, label)
        tot_ok += ok
        tot += t
    print("\n汇总：%d/%d 通过" % (tot_ok, tot))
    return 0 if tot_ok == tot else 1


if __name__ == "__main__":
    sys.exit(main())
