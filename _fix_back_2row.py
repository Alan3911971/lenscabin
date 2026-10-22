# -*- coding: utf-8 -*-
"""商品卡按钮区恢复原设计两排结构（AI试戴整行 + 加购/购买并排），用舒适化尺寸解决拥挤"""
import re
p = '_miniapp_redesign_preview.html'
s = open(p, encoding='utf-8').read()

# 1) CSS：acts3 改回两排列布局
old_css = """.acts3{margin-top:8px;display:flex;gap:5px}
.acts3>view{flex:1;min-width:0;height:28px;border-radius:8px;font-size:9.5px;font-weight:600;display:flex;align-items:center;justify-content:center;gap:3px;padding:0 2px}
.acts3>view svg{width:11px;height:11px;flex:0 0 11px}"""
new_css = """.acts3{margin-top:8px;display:flex;flex-direction:column;gap:6px}
.acts3>view{height:29px;border-radius:8px;font-size:11px;font-weight:600;display:flex;align-items:center;justify-content:center;gap:5px;padding:0 4px;min-width:0;overflow:hidden}
.acts3>view svg{width:13px;height:13px;flex:0 0 13px}
.acts3 .a3-row{display:flex;gap:6px}
.acts3 .a3-row>view{flex:1}"""
assert old_css in s, 'CSS 基线不匹配'
s = s.replace(old_css, new_css, 1)

# 挤出宽度：网格 gap 10->8、卡 info padding 10->9
s = s.replace('.pgrid{display:grid;grid-template-columns:1fr 1fr;gap:10px}',
              '.pgrid{display:grid;grid-template-columns:1fr 1fr;gap:8px}', 1)
s = s.replace('.pcard .info{padding:10px 10px 12px}',
              '.pcard .info{padding:9px 9px 11px}', 1)

# 2) 文案恢复全称
for old, new in [('</svg>试戴</div>', '</svg>AI 试戴</div>'),
                 ('</svg>加购</div>', '</svg>加入购物车</div>'),
                 ('</svg>购买</div>', '</svg>立即购买</div>')]:
    s = s.replace(old, new)

# 3) 10 处：cart/buy 两个平级钮包回 a3-row（两排）
pat = re.compile(r'<div class="a3-cart">(.*?)</div><div class="a3-buy">(.*?)</div>', re.S)
n = len(pat.findall(s))
s = pat.sub(lambda m: '<div class="a3-row"><div class="a3-cart">%s</div><div class="a3-buy">%s</div></div>'
             % (m.group(1), m.group(2)), s)

# 4) 首页两列小卡：第二排去掉图标（宽度只够放文字），商品页大卡保留
i0 = s.index('id="pg-index"')
i1 = s.index('id="pg-products"')
head, home, tail = s[:i0], s[i0:i1], s[i1:]
def strip_svg(seg):
    seg = re.sub(r'(<div class="a3-cart">)<svg[^>]*>.*?</svg>', r'\1', seg, flags=re.S)
    seg = re.sub(r'(<div class="a3-buy">)<svg[^>]*>.*?</svg>', r'\1', seg, flags=re.S)
    return seg
home2 = strip_svg(home)
s = head + home2 + tail

open(p, 'w', encoding='utf-8').write(s)
print('两排结构恢复: %d 处' % n)
print('首页第二排去图标:', len(re.findall(r'<div class="a3-cart">', home)) - len(re.findall(r'<div class="a3-cart"><svg', home2)), '处')
