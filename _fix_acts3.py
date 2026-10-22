# -*- coding: utf-8 -*-
"""把商品卡按钮区从两排(1+2)改为一排等宽三钮，并把首页 colors 行并入 meta 行"""
import re

p = '_miniapp_redesign_preview.html'
s = open(p, encoding='utf-8').read()
orig_len = len(s)

# 1) 两排 -> 一排：拆掉 a3-row 包装，三个按钮平级
pat_row = re.compile(
    r'<div class="a3-tryon">(.*?)</div>\s*<div class="a3-row">\s*'
    r'<div class="a3-cart">(.*?)</div>\s*'
    r'<div class="a3-buy">(.*?)</div>\s*</div>',
    re.S)
n_row = len(pat_row.findall(s))
s = pat_row.sub(
    lambda m: ('<div class="a3-tryon">%s</div>'
               '<div class="a3-cart">%s</div>'
               '<div class="a3-buy">%s</div>') % (m.group(1), m.group(2), m.group(3)),
    s)

# 2) 文案极短化（紧跟 </svg> 的按钮文字）
pairs = [
    ('</svg>AI 试戴</div>', '</svg>试戴</div>'),
    ('</svg>加入购物车</div>', '</svg>加购</div>'),
    ('</svg>立即购买</div>', '</svg>购买</div>'),
]
n_txt = 0
for old, new in pairs:
    n_txt += s.count(old)
    s = s.replace(old, new)

# 3) 首页 6 处：colors 独立行并入 meta 行右侧
pat_colors = re.compile(r'<div class="meta">([^<]+)</div>\s*<div class="colors">(.*?)</div>', re.S)
n_colors = len(pat_colors.findall(s))
s = pat_colors.sub(
    lambda m: '<div class="meta"><span>%s</span><div class="colors">%s</div></div>' % (m.group(1).strip(), m.group(2)),
    s)

# 4) 清冗余：被行91同名覆盖的旧 .pcard .meta 规则（第83行）
s = s.replace('.pcard .meta{font-size:10px;color:var(--ink3);margin-top:3px}\n', '', 1)

open(p, 'w', encoding='utf-8').write(s)
print('a3-row 拆排: %d 处' % n_row)
print('文案替换: %d 处' % n_txt)
print('colors 并入 meta: %d 处' % n_colors)
print('文件长度 %d -> %d' % (orig_len, len(s)))
