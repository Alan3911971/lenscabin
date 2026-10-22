# -*- coding: utf-8 -*-
"""PC 预览完整性校验：div 配平 / 全部页面可切换 / 每页 nav+footer / 关键文案 / 旧色残留"""
import io, os, re

ROOT = os.path.dirname(os.path.abspath(__file__))
HTML = os.path.join(ROOT, '_pc_site_preview.html')
s = io.open(HTML, encoding='utf-8').read()

# 1) div 配平
opens = len(re.findall(r'<div\b', s))
closes = len(re.findall(r'</div>', s))
print('div: %d 开 / %d 闭 -> %s' % (opens, closes, 'OK' if opens == closes else 'MISMATCH'))

# 2) 全部页面区块
pages = re.findall(r'id="pg-([a-z-]+)"', s)
print('页面区块 %d 个: %s' % (len(pages), ', '.join(pages)))

# 3) select 选项数
opts = re.findall(r'<option value="([a-z-]+)">', s)
print('切换选项 %d 个: %s' % (len(opts), ', '.join(opts)))
missing = [p for p in pages if p not in opts]
print('区块未进下拉:', missing or '无')

# 4) 每页都有 nav（logo）与 footer
for p in pages:
    blk = s.split('id="pg-%s"' % p, 1)[1].split('<div class="browser"', 1)[0]
    has_nav = 'class="logo"' in blk
    has_ft = '<footer>' in blk
    print('  %-9s nav=%s footer=%s len=%d' % (p, has_nav, has_ft, len(blk)))

# 5) 关键文案抽样（真实站点文案必须存在）
KEY = ['找到属于你的那一副', '全部镜框', '为你甄选', '拍照试戴', '购物车', '填写信息',
       '我的订单', '知遇会员专区', '欢迎回来', '提交订单', '商品信息',
       # 新增 10 页关键文案
       '订单详情', '收货地址', '个人资料', '退款 / 售后', 'AI 试戴',
       '品牌故事', '眼镜知识', 'NOVA', '279', '可提现余额', '核销码']
for k in KEY:
    print('文案 [%s]: %s' % (k, 'YES' if k in s else 'NO'))

# 6) 残留硬编码旧色（应只剩强调色）
for c in ['#c0392b', '#e94560', '#c9a227', '#e8c87a', '#c8a95a', '#b8860b', '#f59e0b']:
    n = s.count(c)
    print('旧色 %s: %d' % (c, n))
