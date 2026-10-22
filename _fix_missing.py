# -*- coding: utf-8 -*-
"""补齐对照出来的漏项：首页轮播按钮/推广条、我的页知遇卡、知遇邀请码杂志头、
   知遇会员刊头与玩法章节、订单详情操作记录"""
import io

HTML = '_miniapp_redesign_preview.html'
s = io.open(HTML, encoding='utf-8').read()
IC = 'viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"'

log = []

# ============ 1. 首页：轮播两个按钮 + 推广条改拍照口径 + 补推荐人数 ============
old_hero = '''          <div class="cap"><div class="t1">OCEAN &amp; FRAMES</div><div class="t2">大海与眼镜</div><div class="t3">夏日海边，时尚随行</div></div>
          <div class="cta">开始选镜</div>'''
new_hero = '''          <div class="cap"><div class="t1">OCEAN &amp; FRAMES</div><div class="t2">大海与眼镜</div><div class="t3">夏日海边，时尚随行，防晒护眼两不误</div></div>
          <div class="ctas"><div class="cta">开始选镜</div><div class="cta2">AI 试戴体验</div></div>'''
assert old_hero in s, 'hero 未命中'
s = s.replace(old_hero, new_hero, 1); log.append('首页轮播：补「AI 试戴体验」按钮 + 完整副标')

s = s.replace('.hero .cap{position:absolute;left:16px;bottom:14px;right:16px;color:#fff}',
              '.hero .cap{position:absolute;left:16px;bottom:48px;right:16px;color:#fff}', 1)
s = s.replace('.hero .cta{position:absolute;right:16px;bottom:14px;background:#fff;color:#1a1a1a;font-size:11.5px;font-weight:600;border-radius:999px;padding:6px 14px}',
              '.hero .ctas{position:absolute;left:16px;bottom:14px;display:flex;gap:7px}\n'
              '.hero .ctas .cta{background:#fff;color:#1a1a1a;font-size:11px;font-weight:600;border-radius:999px;padding:5px 13px}\n'
              '.hero .ctas .cta2{background:rgba(255,255,255,.14);color:#fff;border:1px solid rgba(255,255,255,.45);font-size:11px;font-weight:600;border-radius:999px;padding:5px 13px}', 1)

old_tb = '<div class="t1">不用到店，也能试戴</div><div class="t2">上传一张自拍，AI 即时匹配镜框效果</div>'
new_tb = '<div class="t1">不用到店，也能试戴</div><div class="t2">正对镜头拍一张，AI 即时为你匹配镜框效果</div>'
assert old_tb in s, '推广条未命中'
s = s.replace(old_tb, new_tb, 1); log.append('AI 推广条：改拍照口径')

# ============ 2. 我的页：知遇会员卡片 ============
CSS = """
/* ===== 我的页 · 知遇会员卡片 ===== */
.zcard{margin:12px 16px 0;background:#1a1a1a;color:#fff;border-radius:16px;padding:14px 15px;display:flex;align-items:center;gap:10px;position:relative;overflow:hidden}
.zcard .glow{position:absolute;inset:0;background:radial-gradient(130% 90% at 100% 0%,rgba(217,178,106,.3),transparent 60%)}
.zcard .zl{position:relative;min-width:0}
.zcard .zb{font-size:8.5px;letter-spacing:1.4px;color:#d9b26a;font-weight:750}
.zcard .zt{font-size:12.5px;font-weight:650;margin-top:6px}
.zcard .zs{font-size:9.5px;color:rgba(255,255,255,.55);margin-top:4px}
.zcard .ze{margin-left:auto;font-size:10.5px;font-weight:650;background:#fff;color:#1a1a1a;border-radius:9px;padding:6px 10px;flex:0 0 auto;position:relative}
/* ===== 知遇邀请码 · 杂志头 ===== */
.zqmast{padding:20px 18px 4px;text-align:center}
.zqmast .zeyebrow{font-size:9px;letter-spacing:2px;color:var(--ink3);font-weight:700}
.zqmast .ztitle{font-size:21px;font-weight:750;margin-top:9px;letter-spacing:-.4px}
.zqmast .ztitle em{font-style:normal;color:var(--accent)}
.zqmast .zsub{font-size:10px;color:var(--ink3);margin-top:7px;letter-spacing:.6px}
/* ===== 知遇会员 · 玩法章节头 ===== */
.editag{font-size:9px;letter-spacing:2px;color:var(--ink3);font-weight:750}
.edh2{font-size:20px;font-weight:750;margin-top:8px;letter-spacing:-.4px;line-height:1.2}
.edh2 i{font-style:italic;color:var(--accent)}
.edlede{font-size:11px;color:var(--ink2);line-height:1.7;margin-top:9px}
.edlede b{color:var(--accent);font-weight:700}
"""

ZCARD = """        <div class="zcard"><div class="glow"></div>
          <div class="zl"><div class="zb">ZHIYU · 知遇会员</div>
            <div class="zt">邀请好友 · 共享 AI 试戴权益</div>
            <div class="zs">专属邀请码 · 入会奖励自动到账</div></div>
          <div class="ze">立即查看 ›</div>
        </div>
"""
# 插到 uhead 结束后的位置（uhead 之后紧跟的 <div class= 之前）
i = s.index('<div class="pg" id="pg-user">')
j = s.index('\n', i)
# 找到 uhead 的闭合：</div> 后紧跟 <div class="（卡片开头）
k = s.index('</div>', s.index('<div class="qr">', i))
ins = k + len('</div>')
# 避免插入位置落在 uhead 内部，直接找 uhead 块结束后第一个换行
s = s[:ins + 1] + ZCARD + s[ins + 1:]
log.append('我的页：补「ZHIYU · 知遇会员」卡片')

# ============ 3. 知遇邀请码页：杂志头 ============
old_z = '<div class="qrcard">'
new_z = ('<div class="zqmast">\n          <div class="zeyebrow">第三章 · AI眼镜试戴邀请码</div>\n'
         '          <div class="ztitle">你的<em>AI眼镜试戴邀请码</em></div>\n'
         '          <div class="zsub">— 一键分享 · 自动绑定直推 —</div>\n        </div>\n        '
         '<div class="qrcard">')
assert old_z in s, 'qrcard 未命中'
s = s.replace(old_z, new_z, 1)
s = s.replace('<div class="qrcard">', '<div class="qrcard" style="margin-top:14px">', 1)
log.append('知遇邀请码页：补杂志头（eyebrow/标题/副标）')

# ============ 4. 知遇会员页：刊头还原 + 玩法章节头 ============
s = s.replace('<div class="mt">终身相守，<br><i>一朝相遇</i>。</div>',
              '<div class="mt">知遇 <i>·</i> ZHIYU</div>', 1)
s = s.replace('<div class="ms">— ZHIYU · 297 —</div>',
              '<div class="ms">— 终身相守 · 一朝相遇 —</div>', 1)
log.append('知遇会员页：刊头还原为「知遇 · ZHIYU / — 终身相守 · 一朝相遇 —」')

old_play = '        <div class="card2">\n          <div class="ct">玩法 · 四个数字</div>'
new_play = ('        <div class="sec" style="margin-top:18px">\n'
            '          <div class="editag">CHAPTER 02 · 玩法</div>\n'
            '          <div class="edh2">Four rules <i>for</i> a lifetime.</div>\n'
            '          <div class="edlede">知遇会员的玩法，可以浓缩为四个数字——<b>2、7、9、297</b>。它们构成了完整的回报链条。</div>\n'
            '        </div>\n'
            '        <div class="card2">\n          <div class="ct">四个数字</div>')
if old_play in s:
    s = s.replace(old_play, new_play, 1); log.append('知遇会员页：补玩法章节头 + 导语')

# ============ 5. 订单详情：操作记录 + 费用明细 + 订单备注 + 联系客服 ============
LOGS = [('加工中', '2026-10-20 14:30', '镜片加工、镜框装配中'),
        ('支付成功', '2026-10-20 09:13', '微信支付'),
        ('提交订单', '2026-10-20 09:12', '')]
tl = ''.join(f'<div class="tli done"><div class="dot"></div><div class="line"></div>'
             f'<div class="tn">{L[0]}</div><div class="tt">{L[1]}</div>'
             + (f'<div class="td">{L[2]}</div>' if L[2] else '') + '</div>' for L in LOGS)
REC = f"""          <div class="fdiv" style="margin:14px 0 12px"></div>
          <div class="ogrid">
            <div class="oir" style="justify-content:space-between"><span class="l" style="color:var(--ink);font-weight:650">操作记录</span><span class="v" style="color:var(--ink3)">3 条</span></div>
          </div>
          <div class="tl" style="margin-top:10px">{tl}</div>
"""
anchor = '        <div class="card2">\n          <div class="ct">收货信息</div>'
if anchor in s:
    s = s.replace(anchor, REC + anchor, 1); log.append('订单详情：补「操作记录」时间线')

s = s.replace('<div class="fee"><span>商品金额</span><b>¥756</b></div>',
              '<div class="ct">费用明细</div>\n          <div class="fee"><span>商品金额</span><b>¥756</b></div>', 1)
log.append('订单详情：金额区加「费用明细」标题')

s = s.replace('<div class="oir"><span class="l">支付时间</span><span class="v">2026-10-20 09:13</span></div>',
              '<div class="oir"><span class="l">支付时间</span><span class="v">2026-10-20 09:13</span></div>\n'
              '            <div class="oir"><span class="l">订单备注</span><span class="v">—</span></div>\n'
              '            <div class="oir"><span class="l">物流方式</span><span class="v">快递配送</span></div>', 1)
log.append('订单详情：补订单备注 / 物流方式')

s = s.replace('<div class="bbar"><div class="brow"><div class="bbtn bcart">申请退款</div><div class="bbtn bbuy">确认收货</div></div></div>',
              '<div class="bbar">\n'
              '          <div class="bic"><svg ' + IC + '><path d="M4 4h16v12H8l-4 4V4z"/><path d="M8 9h8M8 12h5"/></svg>联系客服</div>\n'
              '          <div class="brow"><div class="bbtn bcart">申请退款</div><div class="bbtn bbuy">确认收货</div></div>\n'
              '        </div>', 1)
log.append('订单详情：底栏补「联系客服」')

s = s.replace('</style>', CSS + '</style>', 1)
io.open(HTML, 'w', encoding='utf-8').write(s)
print('已补齐：')
for l in log:
    print('  -', l)
