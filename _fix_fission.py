# -*- coding: utf-8 -*-
"""知遇会员页：① CTA 改为「生成AI眼镜试戴邀请码」② 补回被漏掉的全部统计块"""
import io

HTML = '_miniapp_redesign_preview.html'
s = io.open(HTML, encoding='utf-8').read()

# ---------- ① 文案 ----------
a = '<div class="fe1">生成 AI 试戴邀请码</div>'
b = '<div class="fe1">生成AI眼镜试戴邀请码</div>'
if a in s:
    s = s.replace(a, b, 1); print('CTA 文案已改')
else:
    print('CTA 文案片段未命中')

CSS = """
/* ===== 知遇会员：统计区（补回） ===== */
.fmast .mta{display:flex;gap:7px;margin-top:14px}
.fmast .mta span{border:1px solid rgba(255,255,255,.22);border-radius:7px;padding:3.5px 8px;font-size:8.5px;letter-spacing:.8px;color:rgba(255,255,255,.72);font-weight:600}
.bento{display:grid;grid-template-columns:1fr 1fr;gap:9px;margin:12px 16px 0}
.bcard{grid-column:span 2;background:#1a1a1a;color:#fff;border-radius:16px;padding:15px 16px;position:relative;overflow:hidden}
.bcard .glow{position:absolute;inset:0;background:radial-gradient(130% 90% at 100% 0%,rgba(217,178,106,.34),transparent 60%)}
.bcard .bl{font-size:9px;letter-spacing:1.4px;color:rgba(255,255,255,.55);position:relative}
.bcard .ba{font-size:28px;font-weight:750;position:relative;margin-top:5px;letter-spacing:-.6px}
.bcard .ba small{font-size:14px;font-weight:600;margin-right:1px}
.bcard .brow{display:flex;align-items:center;justify-content:space-between;margin-top:11px;position:relative;gap:10px}
.bcard .bs{font-size:9.5px;color:rgba(255,255,255,.55)}
.bcard .bw{height:28px;padding:0 11px;border-radius:9px;background:#fff;color:#1a1a1a;font-size:10.5px;font-weight:700;display:flex;align-items:center;flex:0 0 auto}
.bcard .bf{font-size:8.5px;color:rgba(255,255,255,.4);margin-top:9px;position:relative;line-height:1.5}
.kpi{background:#fff;border-radius:16px;padding:13px 10px;text-align:center}
.kpi .kn{font-size:22px;font-weight:750}
.kpi .kl{font-size:8.5px;letter-spacing:1.2px;color:var(--ink3);margin-top:3px;font-weight:650}
.kpi .ks{font-size:9.5px;color:var(--ink2);margin-top:4px}
.mini3{display:flex;gap:9px;margin:9px 16px 0}
.mini3 div{flex:1;background:#fff;border-radius:13px;padding:11px 4px;text-align:center;min-width:0}
.mini3 .mn{font-size:16px;font-weight:750}
.mini3 .mn em{font-style:normal;font-size:10px;color:var(--ink3);font-weight:600}
.mini3 .ml{font-size:8.5px;letter-spacing:.7px;color:var(--ink3);margin-top:5px;font-weight:600;line-height:1.3}
.sectt{font-size:12.5px;font-weight:650;margin:16px 16px 0}
.sectt em{font-style:normal;font-size:10px;color:var(--ink3);font-weight:500;letter-spacing:.4px}
.tlist{margin:8px 16px 0;background:#fff;border-radius:16px;overflow:hidden}
.trow{display:flex;align-items:center;gap:10px;padding:11px 14px;border-bottom:1px solid var(--line)}
.trow:last-child{border-bottom:none}
.tav{width:30px;height:30px;border-radius:50%;background:#efe9df;color:#8a7a5f;font-size:11px;font-weight:700;display:flex;align-items:center;justify-content:center;flex:0 0 30px}
.tinfo{font-size:12px;font-weight:600;min-width:0}
.tinfo .ttm{font-size:9.5px;color:var(--ink3);margin-top:2px;font-weight:400}
.ttag{margin-left:auto;font-size:9px;border-radius:4px;padding:2.5px 6px;font-weight:600;background:#f4f1ea;color:var(--ink2);flex:0 0 auto}
.ttag.gold{background:#f7ecd6;color:#9a7433}
.ttag.green{background:#e6f3ea;color:#2f7d55}
.amt2{font-size:12.5px;font-weight:700;color:var(--accent);margin-left:auto;flex:0 0 auto}
.amt2.minus{color:var(--ink2)}
.rlabel .sub{font-size:9.5px;color:var(--ink3);display:block;margin-top:2px;font-weight:400}
"""

# ---------- ② 补回统计块 ----------
# masthead 内加 meta 行
mast_old = '''        <div class="fmast">
          <div class="eyebrow">ZHIYU · CHAPTER 02</div>
          <div class="mt">终身相守，<br><i>一朝相遇</i>。</div>
          <div class="ms">— 2 · 7 · 9 会员权益计划 —</div>
          <div class="fnum">'''
mast_new = '''        <div class="fmast">
          <div class="eyebrow">ISSUE NO.297 · OCTOBER 2026</div>
          <div class="mt">终身相守，<br><i>一朝相遇</i>。</div>
          <div class="ms">— ZHIYU · 297 —</div>
          <div class="mta"><span>¥297 ENTRY</span><span>2-7-9</span><span>LIFETIME</span></div>
          <div class="fnum">'''
assert mast_old in s, 'masthead 未命中'
s = s.replace(mast_old, mast_new, 1)

# 在两个 fcard 之前插入：可提现余额大卡 + KPI 双卡 + 三段迷你卡
STATS = """        <div class="bento">
          <div class="bcard"><div class="glow"></div>
            <div class="bl">WITHDRAWABLE · 可提现</div>
            <div class="ba"><small>¥</small>297.00</div>
            <div class="brow"><div class="bs">ACTIVE · 已开通</div><div class="bw">申请提现 →</div></div>
            <div class="bf">提现手续费 1.3% · 实际到账 = 申请额 × 98.7%</div>
          </div>
          <div class="kpi"><div class="kn">2</div><div class="kl">TEAM · 团队</div><div class="ks">7 人成团</div></div>
          <div class="kpi"><div class="kn">2</div><div class="kl">DIRECT · 直推</div><div class="ks">9 人分红</div></div>
        </div>
        <div class="mini3">
          <div><div class="mn">2<em>/7</em></div><div class="ml">GROUPS<br>成团进度</div></div>
          <div><div class="mn"><em>¥</em>297</div><div class="ml">BONUS<br>累计收益</div></div>
          <div><div class="mn">2<em>/9</em></div><div class="ml">DIVIDEND<br>直推分红</div></div>
        </div>
"""
anchor = '        <div class="fcard2">\n          <div class="fh"><div class="ft2">成团进度</div>'
assert anchor in s, 'fcard 锚点未命中'
s = s.replace(anchor, STATS + anchor, 1)

# 去掉我原来简化的「成团进度 / 累计收益」两张卡（与三段迷你卡重复）
d1 = '''        <div class="fcard2">
          <div class="fh"><div class="ft2">成团进度</div><div class="fsub">2 / 7</div></div>
          <div class="fbar"><div style="width:28.6%"></div></div>
          <div class="fmeta"><span>已直推 2 人</span><span>还差 5 人成团</span></div>
        </div>
        <div class="fcard2">
          <div class="fh"><div class="ft2">累计收益</div><div class="fsub">¥297.00</div></div>
          <div class="fmeta" style="margin-top:0"><span>可提现 ¥297.00</span><span>手续费 1.3%</span></div>
        </div>
'''
if d1 in s:
    s = s.replace(d1, '', 1); print('已移除与迷你卡重复的两卡')

# 补「我的团队 / 奖励 / 提现」三个列表
TEAM = """        <div class="sectt">我的团长 <em>team.</em></div>
        <div class="tlist">
          <div class="trow"><div class="tav">陈</div>
            <div class="tinfo">陈小雅<div class="ttm">2026-10-18 加入</div></div>
            <div class="ttag gold">直推</div></div>
          <div class="trow"><div class="tav">林</div>
            <div class="tinfo">林知微<div class="ttm">2026-10-19 加入</div></div>
            <div class="ttag">成员</div></div>
        </div>
        <div class="sectt">奖励 <em>ledger.</em></div>
        <div class="tlist">
          <div class="trow"><div class="rlabel">直推推荐奖励<span class="sub">2026-10-18</span></div>
            <div class="amt2">+¥237.6</div></div>
          <div class="trow"><div class="rlabel">直推推荐奖励<span class="sub">2026-10-19</span></div>
            <div class="amt2">+¥59.4</div></div>
        </div>
        <div class="sectt">提现 <em>withdraw.</em></div>
        <div class="tlist">
          <div class="trow"><div class="rlabel">待确认收款<span class="sub">2026-10-20</span></div>
            <div class="amt2 minus">-¥100.00</div></div>
        </div>
"""
cta_anchor = '        <div class="fentry">'
assert cta_anchor in s, 'CTA 锚点未命中'
s = s.replace(cta_anchor, TEAM + cta_anchor, 1)

s = s.replace('</style>', CSS + '</style>', 1)
io.open(HTML, 'w', encoding='utf-8').write(s)
print('知遇会员页统计区已补回')
for k in ('WITHDRAWABLE', 'TEAM · 团队', 'DIRECT · 直推', 'GROUPS', 'DIVIDEND', '我的团长', 'withdraw.'):
    print('  %s:' % k, k in s)
