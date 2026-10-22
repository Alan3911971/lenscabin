# -*- coding: utf-8 -*-
"""首页商品卡：colors 独立行上移并入 meta 行右侧（信息不变，少一行高度）"""
import re
p = '_miniapp_redesign_preview.html'
s = open(p, encoding='utf-8').read()

pat = re.compile(
    r'<div class="meta">([^<]+)</div>\s*'
    r'<div class="prow">(.*?)</div>\s*'
    r'<div class="colors">(.*?)</div>',
    re.S)
n = len(pat.findall(s))
s = pat.sub(
    lambda m: ('<div class="meta"><span>%s</span><div class="colors">%s</div></div>\n'
               '                <div class="prow">%s</div>')
    % (m.group(1).strip(), m.group(3), m.group(2)),
    s)
open(p, 'w', encoding='utf-8').write(s)
print('colors 并入 meta: %d 处' % n)
# 复核：不应再有独立 colors 行跟在 prow 后
print('残留独立 colors 行:', len(re.findall(r'<div class="colors">', s)) - n, '处（应为0）')
