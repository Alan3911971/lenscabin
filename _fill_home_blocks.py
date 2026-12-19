# -*- coding: utf-8 -*-
"""首页「服务特点」「顾客说」换成小程序真实默认数据（index.js data.features / data.reviews）"""
import io, re

P = '_miniapp_redesign_preview.html'
s = io.open(P, encoding='utf-8').read()

# ---- 服务特点：真实 3 项（index.js:50-54）----
FEATS = [
    ('<path d="M10.5 4.2a6.3 6.3 0 1 0 0 12.6 6.3 6.3 0 0 0 0-12.6z"/><path d="M15.4 15.4L21 21"/>',
     '专业验光合作', '与全国200+家专业验光机构合作'),
    ('<path d="M3 7h10v9H3z"/><path d="M13 10h4l4 3.2V16h-8z"/><circle cx="7" cy="18.4" r="1.7"/>'
     '<circle cx="17.4" cy="18.4" r="1.7"/>',
     '免费配送', '全场免运费，镜架+镜片套餐不满意就退'),
    ('<path d="M12 2.8l7.6 3v6.1c0 4.4-3.1 7.9-7.6 9.3-4.5-1.4-7.6-4.9-7.6-9.3V5.8l7.6-3z"/><path d="M8.9 12.1l2.2 2.2 4-4.3"/>',
     '正品保障', '品牌直供正品，附赠终身质保'),
]
feat_html = '\n'.join(
    '            <div class="feat"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" '
    'stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">%s</svg>'
    '<div class="t">%s</div><div class="d">%s</div></div>' % f for f in FEATS)

m = re.search(r'<div class="feats">\s*(?:<div class="feat">.*?</div>\s*)+</div>', s, re.S)
assert m, '未找到 feats 块'
s = s[:m.start()] + '<div class="feats">\n' + feat_html + '\n          </div>' + s[m.end():]

# ---- 顾客说：真实 3 条（index.js:55-72）----
REVIEWS = [
    ('陈', '陈小雅', 'Classic Round',
     'AI试戴功能太方便了！试了好几款最后选了个完全没想到的风格，收到实物比预览效果还要好。'),
    ('张', '张明远', 'Blue Light Shield',
     '第二次在LensCabin买了，品质一如既往的好。这次选了蓝光防护镜，办公一整天眼睛舒服多了。'),
    ('李', '李安妮', 'Aviator Sunglasses',
     '从下单到收到货不到48小时，包装非常精美，还有手写感谢卡。这个体验比线下配镜还要好。'),
]
STAR = ('<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 2.5l2.6 5.3 5.9.9-4.3 4.1 1 5.8'
        '-5.2-2.7-5.2 2.7 1-5.8L3.5 8.7l5.9-.9L12 2.5z"/></svg>')
rev_html = '\n'.join(
    '            <div class="review"><div class="stars">%s</div><div class="txt">%s</div>'
    '<div class="who"><div class="av">%s</div><div><div class="nm">%s</div><div class="pd">%s</div></div></div></div>'
    % (STAR * 5, r[3], r[0], r[1], r[2]) for r in REVIEWS)

m = re.search(r'<div class="reviews">\s*(?:<div class="review">.*?</div></div>\s*)+</div>', s, re.S)
assert m, '未找到 reviews 块'
s = s[:m.start()] + '<div class="reviews">\n' + rev_html + '\n          </div>' + s[m.end():]

io.open(P, 'w', encoding='utf-8').write(s)
print('服务特点 -> 真实 3 项：' + ' / '.join(f[1] for f in FEATS))
print('顾客说   -> 真实 3 条：' + ' / '.join(r[1] for r in REVIEWS))
