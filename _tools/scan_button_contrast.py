#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
全局扫描按钮视觉缺陷（2026-10-24 用户报「按钮背景与字色不匹配看不清」）：
  A) 模板使用但 CSS 无定义的 .btn-* 类（渲染退化为浏览器默认，深色主题下尤甚）
  B) CSS 中 background/color 对比度不足的按钮规则（WCAG 相对亮度比 < 3.0）
  C) 深色主题（html[data-theme="dark"]）下文字色/背景色可能翻转的按钮规则
扫 mod-admin / mod-merchant 的 templates + static css。
"""
import os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))  # 仓库根
if len(sys.argv) > 1:
    ROOT = sys.argv[1]

CSS_DIRS = [
    os.path.join(ROOT, "mod-admin/src/main/resources/static"),
    os.path.join(ROOT, "mod-merchant/src/main/resources/static"),
]
TPL_DIRS = [
    os.path.join(ROOT, "mod-admin/src/main/resources/templates"),
    os.path.join(ROOT, "mod-merchant/src/main/resources/templates"),
]

# ---------- WCAG 对比度 ----------
def parse_color(c):
    c = c.strip().lower()
    m = re.match(r'#([0-9a-f]{3})\b', c)
    if m:
        h = m.group(1); return tuple(int(h[i]*2, 16) for i in range(3))
    m = re.match(r'#([0-9a-f]{6})\b', c)
    if m:
        h = m.group(1); return tuple(int(h[i:i+2], 16) for i in (0, 2, 4))
    m = re.match(r'rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)', c)
    if m:
        return tuple(int(m.group(i)) for i in (1, 2, 3))
    return None

def luminance(rgb):
    def f(v):
        v /= 255.0
        return v/12.92 if v <= 0.03928 else ((v+0.055)/1.055)**2.4
    r, g, b = (f(x) for x in rgb)
    return 0.2126*r + 0.7152*g + 0.0722*b

def contrast(fg, bg):
    l1, l2 = luminance(fg), luminance(bg)
    if l1 < l2: l1, l2 = l2, l1
    return (l1 + 0.05) / (l2 + 0.05)

# ---------- 收集 CSS 变量与规则 ----------
css_files = []
for d in CSS_DIRS:
    for dp, _, fns in os.walk(d):
        if '.bak' in dp: continue
        for fn in fns:
            if fn.endswith('.css'):
                css_files.append(os.path.join(dp, fn))

variables = {}   # name -> hex
rules = []       # (file, lineno, selector, {prop: value})
for f in css_files:
    text = open(f, encoding='utf-8', errors='ignore').read()
    # 变量（含 :root 与 [data-theme=dark] 两套，dark 后写会覆盖——简化：都记，dark 优先）
    for m in re.finditer(r'(--[\w-]+)\s*:\s*([^;}]+)', text):
        name, val = m.group(1), m.group(2).strip()
        if val.startswith('var('):
            inner = val[4:-1].split(',')[0].strip()
            if inner in variables: val = variables[inner]
        if parse_color(val):
            variables[name] = val
    # 规则
    for m in re.finditer(r'([^{}]+)\{([^{}]*)\}', text):
        sel, body = m.group(1).strip(), m.group(2)
        if '.btn' not in sel and 'badge' not in sel: continue
        props = dict(re.findall(r'([\w-]+)\s*:\s*([^;]+)', body))
        line = text[:m.start()].count('\n') + 1
        rules.append((f, line, sel, props))

def resolve(v):
    if not v: return None
    v = v.strip()
    m = re.match(r'var\((--[\w-]+)\)', v)
    if m:
        return variables.get(m.group(1))
    return v if parse_color(v) else None

# ---------- B) 对比度不足的按钮规则 ----------
print("========== B) 按钮规则对比度不足（< 3.0） ==========")
low = []
for f, line, sel, props in rules:
    bg = resolve(props.get('background', '')) or resolve(props.get('background-color', ''))
    fg = resolve(props.get('color', ''))
    if not bg or not fg: continue
    b, t = parse_color(bg), parse_color(fg)
    if not b or not t: continue
    c = contrast(t, b)
    if c < 3.0:
        low.append((c, os.path.basename(f), line, sel.strip()[:60], fg, bg))
for c, f, line, sel, fg, bg in sorted(low):
    print(f"  [{c:4.2f}] {f}:{line} {sel}  color={fg} bg={bg}")
if not low: print("  （无）")

# ---------- A) 模板用了但 CSS 没定义的 btn 类 ----------
print("\n========== A) 模板使用但 CSS 无定义的 .btn-* 类 ==========")
# CSS 中出现过的 btn 类名
defined = set()
for f, line, sel, props in rules:
    for cn in re.findall(r'\.(btn[\w-]*)', sel):
        defined.add(cn)
# 模板中出现的 btn 类（含 th:classappend 三元里的字面量）
used = {}
for d in TPL_DIRS:
    for dp, _, fns in os.walk(d):
        if '.bak' in dp: continue
        for fn in fns:
            if not fn.endswith('.html'): continue
            p = os.path.join(dp, fn)
            text = open(p, encoding='utf-8', errors='ignore').read()
            rel = os.path.relpath(p, ROOT)
            for m in re.finditer(r'btn-([\w-]+)', text):
                used.setdefault('btn-'+m.group(1), set()).add(rel)
missing = {k: v for k, v in used.items() if k not in defined and k not in ('btn',)}
for k in sorted(missing):
    files = sorted(missing[k])
    print(f"  {k}  <- {len(files)} 个模板: {', '.join(files[:6])}{' …' if len(files) > 6 else ''}")
if not missing: print("  （无）")

# ---------- C) 深色主题变量里的按钮组合 ----------
print("\n========== C) 深色主题按钮相关变量 ==========")
dark_vars = {}
for f in css_files:
    text = open(f, encoding='utf-8', errors='ignore').read()
    m = re.search(r'html\[data-theme="dark"\]\s*\{', text)
    if not m: continue
    seg = text[m.start():]
    end = seg.find('\n}')
    seg = seg[:end if end > 0 else len(seg)]
    for mm in re.finditer(r'(--[\w-]+)\s*:\s*([^;}]+)', seg):
        n, v = mm.group(1), mm.group(2).strip()
        if parse_color(v): dark_vars[n] = v
    print(f"  {os.path.basename(f)}: dark token 段共 {len(dark_vars)} 个颜色变量")
    break
for k in ['--surface-2', '--surface-3', '--text', '--accent', '--danger', '--warning', '--info', '--success']:
    if k in dark_vars:
        print(f"    {k} = {dark_vars[k]}")
print("\n完成。")
