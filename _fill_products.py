# -*- coding: utf-8 -*-
"""把预览里的假商品换成小程序真实商品（/api/v1/glasses/frames 返回的数据）"""
import io, json, re

HTML = '_miniapp_redesign_preview.html'
SRC = '_miniapp_redesign_preview.html.bak-products'
ASSETS = './_miniapp_assets/'

# ---------- 真实商品（来自 https://lenscabin.com/api/v1/glasses/frames?page=1&limit=50）----------
_raw = json.load(io.open('frames_all.json', encoding='utf-8'))
ITEMS = _raw if isinstance(_raw, list) else (_raw.get('items') or _raw.get('content') or [])
print('商品总数:', len(ITEMS))

P = {}
for p in ITEMS:
    img = (p.get('main_image') or '').strip()
    if not img:
        img = '/uploads/titan_biz.jpg'   # 与小程序 js 的兜底一致
    name = img.rsplit('/', 1)[-1]
    tags = []
    if p.get('isRecommend') == 1: tags.append('推荐')
    if p.get('isNew') == 1: tags.append('新品')
    if p.get('isHot') == 1: tags.append('热卖')
    price = p.get('retailPrice') or 0
    orig = p.get('marketPrice') or p.get('originalPrice') or 0
    P[p['id']] = dict(
        name=p['name'],
        brand=(p.get('brand') or '').strip() or 'LENSCABIN',
        img=ASSETS + name,
        price=int(round(float(price))),
        orig=int(round(float(orig))) if orig else None,
        tag=tags[0] if tags else '',
        desc=(p.get('description') or '').strip(),
    )

CAT = {'FRAME': '镜架', 'LENS': '镜片', 'FINISHED': '成镜', 'CARE': '护理'}
for p in ITEMS:
    if not P[p['id']]['desc']:
        P[p['id']]['desc'] = CAT.get(p.get('productCategory') or '', '眼镜')

RECO = [7, 9]                      # isRecommend → 精品
NEW = [2, 6, 12]                   # isNew → 新品
HOT = [4, 6, 10, 13, 14]           # isHot → 热销
ALL = sorted(P.keys())             # 商品页全部

ACTS3 = ('<div class="acts3">\n'
         '                  <div class="a3-tryon"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" '
         'stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="4.5" width="18" '
         'height="15" rx="2.5"/><path d="M10.3 9.5v5l4.5-2.5z" fill="currentColor" stroke="none"/></svg>'
         'AI 试戴</div><div class="a3-row"><div class="a3-cart">加入购物车</div>'
         '<div class="a3-buy">立即购买</div></div>\n                </div>')

def card_home(pid, indent=12):
    d = P[pid]
    sp = ' ' * indent
    si = ' ' * (indent + 2)
    tag = '<div class="tag">%s</div>' % d['tag'] if d['tag'] else ''
    orig = '<span class="orig">¥%s</span>' % d['orig'] if (d['orig'] and d['orig'] > d['price']) else ''
    return (
        '%s<div class="pcard">\n'
        '%s<div class="imgwrap"><img src="%s" alt="">%s</div>\n'
        '%s<div class="info">\n'
        '%s<div class="brand">%s</div>\n'
        '%s<div class="name">%s</div>\n'
        '%s<div class="meta"><span>%s</span></div>\n'
        '%s<div class="prow"><div><span class="price"><small>¥</small>%s</span>%s</div></div>\n'
        '%s%s\n'
        '%s</div>\n'
        '%s</div>' % (sp, si + '  ', d['img'], tag, si, si + '  ', d['brand'], si + '  ',
                      d['name'], si + '  ', d['desc'], si + '  ', d['price'], orig,
                      si + '  ', ACTS3, si, sp))

def card_prod(pid, indent=10):
    d = P[pid]
    sp = ' ' * indent
    tag = '<div class="tag">%s</div>' % d['tag'] if d['tag'] else ''
    orig = '<span class="orig">¥%s</span>' % d['orig'] if (d['orig'] and d['orig'] > d['price']) else ''
    return (
        '%s<div class="pcard">\n'
        '%s<div class="imgwrap"><img src="%s" alt="">%s</div>\n'
        '%s<div class="info"><div class="brand">%s</div><div class="name">%s</div><div class="meta">%s</div>\n'
        '%s<div class="prow"><div><span class="price"><small>¥</small>%s</span>%s</div></div>\n'
        '%s%s\n'
        '%s</div>\n'
        '%s</div>' % (sp, sp + '  ', d['img'], tag, sp + '  ', d['brand'], d['name'], d['desc'],
                      sp + '  ', d['price'], orig, sp + '  ', ACTS3, sp + '  ', sp))

# ---------- 定位并替换 pgrid 块 ----------
s = io.open(HTML, encoding='utf-8').read()
io.open(SRC, 'w', encoding='utf-8').write(s)   # 备份

def find_blocks(s, marker):
    """返回 [(start_of_inner, end_of_inner)]，end 为匹配 </div> 的起始下标"""
    out = []
    for m in re.finditer(re.escape(marker), s):
        i = m.end()
        depth = 1
        j = i
        while j < len(s) and depth > 0:
            if s.startswith('<div', j):
                depth += 1; j += 4
            elif s.startswith('</div', j):
                depth -= 1; j += 6
            else:
                j += 1
        if depth == 0:
            end = s.rindex('</div>', 0, j)
            out.append((i, end))
    return out

blocks = find_blocks(s, '<div class="pgrid">')
print('找到 pgrid 区块:', len(blocks))
assert len(blocks) == 4, '预期 4 个 pgrid（首页 3 + 商品页 1），实际 %d' % len(blocks)

plans = [RECO, NEW, HOT, ALL]
is_home = [True, True, True, False]

# 倒序替换，避免下标漂移
for idx in range(len(blocks) - 1, -1, -1):
    i, end = blocks[idx]
    ids = plans[idx]
    if is_home[idx]:
        inner = '\n' + '\n'.join(card_home(pid) for pid in ids) + '\n          '
    else:
        inner = '\n' + '\n'.join(card_prod(pid) for pid in ids) + '\n        '
    s = s[:i] + inner + s[end:]

io.open(HTML, 'w', encoding='utf-8').write(s)

# ---------- 商品总数同步为真实值 ----------
s = s.replace('共 128 款镜框', '共 %d 款商品' % len(ALL))
io.open(HTML, 'w', encoding='utf-8').write(s)

print('首页 精品 %d / 新品 %d / 热销 %d；商品页 %d' % (len(RECO), len(NEW), len(HOT), len(ALL)))
for pid in ALL:
    print('  ', pid, P[pid]['name'], '¥%d' % P[pid]['price'], P[pid]['img'].split('/')[-1], '|', P[pid]['desc'])
print('备份:', SRC)
