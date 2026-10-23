# -*- coding: utf-8 -*-
"""深色化：把页面级 <style> 里的纯白/近白背景换成主题变量

只改 background 属性，不碰 color / border，避免误伤文字色。
彩色浅底（badge 的 #d1fae5 之类）保留，交给后续逐页微调。
"""
import os, re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TPL = os.path.join(ROOT, 'mod-merchant/src/main/resources/templates/merchant')

WHITE = {
    '#fff': 'var(--surface)',
    '#ffffff': 'var(--surface)',
    'white': 'var(--surface)',
    '#fafaf8': 'var(--surface)',
    '#f8fafc': 'var(--surface)',
    '#fafafa': 'var(--surface)',
    '#fbfbfb': 'var(--surface)',
    '#f7f7f7': 'var(--surface)',
    '#f3f4f6': 'var(--bg)',
    '#f5f5f5': 'var(--surface-2)',
    '#f1f5f9': 'var(--surface-2)',
    '#1e293b': 'var(--bg)',
}

pat = re.compile(r'(background(?:-color)?\s*:\s*)(#[0-9a-fA-F]{3,6}|white)\b')

total = 0
for base, dirs, files in os.walk(TPL):
    for fn in files:
        if not fn.endswith('.html'):
            continue
        p = os.path.join(base, fn)
        s = open(p, encoding='utf-8').read()
        if '<style' not in s:
            continue
        m = re.search(r'(<style[^>]*>)(.*?)(</style>)', s, re.S)
        if not m:
            continue
        css = m.group(2)
        hits = []

        def rep(mm):
            val = mm.group(2).lower()
            if val in WHITE:
                hits.append(mm.group(2))
                return mm.group(1) + WHITE[val]
            return mm.group(0)

        new_css = pat.sub(rep, css)
        if hits:
            s2 = s[:m.start(2)] + new_css + s[m.end(2):]
            open(p, 'w', encoding='utf-8', newline='\n').write(s2)
            total += len(hits)
            print(f'{os.path.relpath(p, TPL):42s} 替换 {len(hits)} 处 {sorted(set(hits))}')

print(f'\n合计替换 {total} 处')
