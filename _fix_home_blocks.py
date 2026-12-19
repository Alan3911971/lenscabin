# -*- coding: utf-8 -*-
"""重建 feats / reviews 块：按区间替换，彻底清掉上次正则残留"""
import io

P = '_miniapp_redesign_preview.html'
s = io.open(P, encoding='utf-8').read()

FEATS = [
    ('<path d="M10.5 4.2a6.3 6.3 0 1 0 0 12.6 6.3 6.3 0 0 0 0-12.6z"/><path d="M15.4 15.4L21 21"/>',
     '专业验光合作', '与全国200+家专业验光机构合作'),
    ('<path d="M3 7h10v9H3z"/><path d="M13 10h4l4 3.2V16h-8z"/><circle cx="7" cy="18.4" r="1.7"/>'
     '<circle cx="17.4" cy="18.4" r="1.7"/>',
     '免费配送', '全场免运费，镜架+镜片套餐不满意就退'),
    ('<path d="M12 2.8l7.6 3v6.1c0 4.4-3.1 7.9-7.6 9.3-4.5-1.4-7.6-4.9-7.6-9.3V5.8l7.6-3z"/>'
     '<path d="M8.9 12.1l2.2 2.2 4-4.3"/>',
     '正品保障', '品牌直供正品，附赠终身质保'),
]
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

feat_block = ('<div class="feats">\n' + '\n'.join(
    '            <div class="feat"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" '
    'stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">%s</svg>'
    '<div class="t">%s</div><div class="d">%s</div></div>' % f for f in FEATS) + '\n          </div>')

rev_block = ('<div class="reviews">\n' + '\n'.join(
    '            <div class="review"><div class="stars">%s</div><div class="txt">%s</div>'
    '<div class="who"><div class="av">%s</div><div><div class="nm">%s</div><div class="pd">%s</div></div></div></div>'
    % (STAR * 5, r[3], r[0], r[1], r[2]) for r in REVIEWS) + '\n          </div>')

# ---- feats：从 <div class="feats"> 到下一个 <div class="sec"> 之前 ----
i = s.index('<div class="feats">')
j = s.index('<div class="sec">', i)
s = s[:i] + feat_block + '\n        </div>\n        ' + s[j:]

# ---- reviews：从 <div class="reviews"> 到「商品页」注释之前 ----
i = s.index('<div class="reviews">')
j = s.index('<!-- ========== 商品页', i)
s = s[:i] + rev_block + '\n        </div>\n      </div>\n\n      ' + s[j:]

io.open(P, 'w', encoding='utf-8').write(s)
print('feat 数量:', s.count('<div class="feat">'), '（应 3）')
print('review 数量:', s.count('<div class="review">'), '（应 3）')
print('旧文案残留 极速发货/无忧退换/专属服务:',
      sum(k in s for k in ('极速发货', '无忧退换', '专属服务')), '处（说明区可能仍有引用）')
