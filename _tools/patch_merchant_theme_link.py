# -*- coding: utf-8 -*-
"""给自写 <head> 的商户后台页面补 theme-dark.css 引用

背景：148 个商户后台页里 125 个走 layout::head 片段（改一处即全生效），
      另有 23 个自己写 <head>（登录页、大屏、部分列表页），需要单独补。
      脚本幂等：已含 theme-dark.css 的跳过，可重复执行。
"""
import os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TPL = os.path.join(ROOT, 'mod-merchant/src/main/resources/templates/merchant')

SKIP = {'layout.html', 'ai/geo-frag.html'}

def rel(p):
    return os.path.relpath(p, TPL).replace('\\', '/')

targets, changed, skipped = [], [], []

for base, dirs, files in os.walk(TPL):
    for fn in files:
        if not fn.endswith('.html'):
            continue
        p = os.path.join(base, fn)
        r = rel(p)
        if r in SKIP:
            continue
        s = open(p, encoding='utf-8').read()
        if 'merchant.css' not in s:
            continue
        if 'theme-dark.css' in s:
            skipped.append(r)
            continue
        targets.append(r)

        # 在 merchant.css 那一行之后插入（保持 th: 前缀风格一致）
        def add_link(m):
            line = m.group(0)
            indent = re.match(r'[ \t]*', line).group(0)
            if 'th:href' in line:
                new = f'{indent}<link rel="stylesheet" th:href="@{{/static/merchant/theme-dark.css}}">'
            else:
                href = re.search(r'href="([^"]*merchant\.css)"', line)
                base_href = href.group(1).replace('merchant.css', 'theme-dark.css') if href else '/static/merchant/theme-dark.css'
                new = f'{indent}<link rel="stylesheet" href="{base_href}">'
            return line + '\n' + new

        s2 = re.sub(r'[ \t]*<link[^>]*merchant\.css[^>]*>', add_link, s, count=1)
        if s2 == s:
            print('★插入失败', r)
            continue
        open(p, 'w', encoding='utf-8', newline='\n').write(s2)
        changed.append(r)

print(f'补了 {len(changed)} 个页面：')
for x in changed:
    print('  +', x)
print(f'已含主题跳过 {len(skipped)} 个')
