#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
AI 系列页颜色 token 化。
只处理 <style> 块与 style="" 内联属性里的声明，按 CSS 属性语义映射，
绝不盲替换：color:#fff（按钮白字）保留，background:#fff 才映射到 --surface。

用法： python _tools/tokenize_ai_colors.py [--apply]
"""
import os, re, sys, collections

ROOT = 'mod-merchant/src/main/resources/templates/merchant/ai'
APPLY = '--apply' in sys.argv

# property 语义 -> {写死色: 主题变量}
TEXT_MAP = {
    '#09090b': 'var(--text)',   '#18181b': 'var(--text)',   '#111827': 'var(--text)',
    '#374151': 'var(--text-2)', '#52525b': 'var(--text-2)',
    '#71717a': 'var(--text-3)', '#a1a1aa': 'var(--text-3)', '#6b7280': 'var(--text-3)',
    '#9ca3af': 'var(--text-3)',
}
BG_MAP = {
    '#fff': 'var(--surface)',    '#ffffff': 'var(--surface)',
    '#fafafa': 'var(--bg)',      '#f8fafc': 'var(--bg)',
    '#f4f4f5': 'var(--surface-2)', '#f3f4f6': 'var(--surface-2)', '#f9fafb': 'var(--surface-2)',
}
BORDER_MAP = {
    '#e4e4e7': 'var(--border)',  '#d4d4d8': 'var(--border)',
    '#e5e7eb': 'var(--border)',  '#d1d5db': 'var(--border)',
}

# 命中 CSS 声明：prop: value;  （值里可能含空格/短横）
DECL = re.compile(r'([a-zA-Z-]+)\s*:\s*([^;{}]+)')

def map_value(prop, val):
    """按属性语义替换色值；返回新值或原值"""
    p = prop.strip().lower()
    v = val.strip()
    low = v.lower()
    # 提取值里的颜色（可能是简写如 1px solid #e4e4e7）
    hexes = re.findall(r'#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6})\b', low)
    if not hexes:
        return val

    if p in ('color', 'fill', 'stroke'):
        for h in hexes:
            if h in TEXT_MAP:
                return re.sub(re.escape(h), TEXT_MAP[h], v, flags=re.I)
        return val

    if p in ('background', 'background-color'):
        for h in hexes:
            if h in BG_MAP:
                return re.sub(re.escape(h), BG_MAP[h], v, flags=re.I)
        return val

    if p in ('border', 'border-top', 'border-bottom', 'border-left', 'border-right',
             'border-color', 'border-top-color', 'border-bottom-color',
             'outline', 'outline-color', 'box-shadow'):
        # box-shadow 里的颜色不换（阴影需要固定深色）
        if p == 'box-shadow':
            return val
        for h in hexes:
            if h in BORDER_MAP:
                return re.sub(re.escape(h), BORDER_MAP[h], v, flags=re.I)
        return val

    return val

def process_block(css):
    """处理一段 CSS 文本，逐条声明替换"""
    def repl(m):
        prop, val = m.group(1), m.group(2)
        nv = map_value(prop, val)
        if nv == val:
            return m.group(0)
        return f'{prop}:{nv}'
    return DECL.sub(repl, css)

def process_file(s):
    changed = 0
    # 1) <style>...</style>
    def style_repl(m):
        nonlocal changed
        inner = m.group(2)
        new = process_block(inner)
        if new != inner:
            changed += 1
        return m.group(1) + new + m.group(3)
    s = re.sub(r'(<style[^>]*>)(.*?)(</style>)', style_repl, s, flags=re.S)

    # 2) style="..."
    def attr_repl(m):
        nonlocal changed
        inner = m.group(2)
        new = process_block(inner)
        if new != inner:
            changed += 1
        return m.group(1) + new + m.group(3)
    s = re.sub(r'(style=")([^"]*)(")', attr_repl, s)
    return s, changed

total_files = 0
total_blocks = 0
report = []
for dp, _, fs in os.walk(ROOT):
    for f in sorted(fs):
        if not f.endswith('.html'): continue
        p = os.path.join(dp, f)
        s = open(p, encoding='utf-8', errors='replace').read()
        orig = s
        new, n = process_file(s)
        left = len(re.findall(r'#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6})\b', new))
        if new != orig:
            total_files += 1
            total_blocks += n
            report.append((os.path.relpath(p, ROOT), len(re.findall(r'#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6})\b', orig)), left))
            if APPLY:
                open(p, 'w', encoding='utf-8', newline='\n').write(new)

print(f'{"已写入" if APPLY else "试运行"}：{total_files} 个文件，{total_blocks} 处样式块有变更')
print(f'{"文件":34s} {"原色值数":>8s} {"剩余":>6s}')
for r, a, b in sorted(report, key=lambda x: -x[1])[:15]:
    print(f'{r:34s} {a:8d} {b:6d}')
