# -*- coding: utf-8 -*-
"""预览文件结构校验：标签配平 + 按钮区结构"""
import re
s = open('_miniapp_redesign_preview.html', encoding='utf-8').read()

# 1) div 开合配平（整体）
opens = len(re.findall(r'<div\b', s))
closes = len(re.findall(r'</div>', s))
print('div: %d 开 / %d 闭 -> %s' % (opens, closes, 'OK' if opens == closes else 'MISMATCH'))

# 2) 按钮区结构
print('a3-row 残留:', s.count('class="a3-row"'))
print('旧文案「AI 试戴」:', s.count('AI 试戴'))
print('旧文案「加入购物车」:', s.count('加入购物车'))
print('旧文案「立即购买」:', s.count('立即购买'))
# 每个 acts3 内应恰好 3 个直接按钮子项
acts = re.findall(r'<div class="acts3">(.*?)</div>\s*</div>', s, re.S)
bad = 0
for i, blk in enumerate(acts):
    kids = re.findall(r'<div class="a3-(tryon|cart|buy)">', blk)
    if len(kids) != 3:
        bad += 1
        print('  acts3 #%d 按钮数=%d 异常' % (i + 1, len(kids)))
print('acts3 区块: %d 个，三钮异常: %d 个' % (len(acts), bad))
print('新文案「试戴/加购/购买」:', s.count('>试戴<') if '>试戴<' in s else len(re.findall(r'</svg>试戴</div>', s)))

# 3) 五页手机屏与 tab 都在
for pg in ['pg-index', 'pg-products', 'pg-tryon', 'pg-cart', 'pg-user']:
    assert 'id="%s"' % pg in s, pg
print('五个页面区块: OK')
print('tabbar:', s.count('class="tabbar"'), '处')
