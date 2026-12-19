# -*- coding: utf-8 -*-
"""批次 3：login / member / points / coupon / wallet / recharge"""
import io

HTML = '_miniapp_redesign_preview.html'
s = io.open(HTML, encoding='utf-8').read()
A = './_miniapp_assets/'
IC = 'viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"'
BK = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M15 5l-7 7 7 7"/></svg>'
CHK = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3.4" stroke-linecap="round" stroke-linejoin="round"><path d="M4.5 12.5l5 5 10-11"/></svg>'
MED = '<svg ' + IC + '><circle cx="12" cy="9" r="5.4"/><path d="M9 13.4L7.6 21l4.4-2.4 4.4 2.4-1.4-7.6"/></svg>'

CSS = """
/* ===== 登录 ===== */
.loginp{position:relative;display:flex;flex-direction:column;min-height:620px;overflow:hidden}
.lbg{position:absolute;inset:0;width:100%;height:100%;object-fit:cover}
.lmask{position:absolute;inset:0;background:linear-gradient(180deg,rgba(18,16,14,.30) 0%,rgba(18,16,14,.52) 44%,rgba(18,16,14,.86) 100%)}
.lhero{position:relative;padding:46px 24px 0;color:#fff;text-align:center}
.lbadge{display:inline-flex;align-items:center;justify-content:center;border:1px solid rgba(255,255,255,.42);border-radius:999px;padding:5px 16px;font-size:10.5px;letter-spacing:2.2px;font-weight:600}
.lt1{font-size:27px;font-weight:750;margin-top:18px;letter-spacing:-.6px}
.lt2{font-size:12.5px;color:rgba(255,255,255,.7);margin-top:8px}
.lpanel{position:relative;margin-top:auto;background:#fff;border-radius:24px 24px 0 0;padding:24px 22px 22px;box-shadow:0 -8px 30px rgba(0,0,0,.2)}
.lsteps{display:flex;align-items:center;gap:8px;margin-bottom:22px}
.lst{display:flex;align-items:center;gap:6px}
.lst .n{width:19px;height:19px;border-radius:50%;background:#eeece7;color:#8d877f;font-size:10px;font-weight:700;display:flex;align-items:center;justify-content:center}
.lst.on .n{background:#1a1a1a;color:#fff}
.lst .t{font-size:11.5px;color:var(--ink3);font-weight:600}
.lst.on .t{color:var(--ink)}
.lline{flex:1;height:1.5px;background:#eeece7;border-radius:2px}
.lbtn{height:48px;border-radius:14px;background:#1a1a1a;color:#fff;font-size:14px;font-weight:650;display:flex;align-items:center;justify-content:center;gap:7px}
.lbtn svg{width:17px;height:17px;color:#5ec97c}
.lskip{text-align:center;font-size:11.5px;color:var(--ink2);margin-top:14px;text-decoration:underline;text-underline-offset:3px}
.lagree{display:flex;align-items:flex-start;justify-content:center;gap:5px;margin-top:18px;font-size:10px;color:var(--ink3);line-height:1.65;flex-wrap:wrap}
.lcb{width:13px;height:13px;border-radius:4px;border:1px solid #c9c4bb;display:flex;align-items:center;justify-content:center;flex:0 0 13px;margin-top:1px}
.lcb.on{background:#2563EB;border-color:#2563EB}
.lcb svg{width:9px;height:9px;color:#fff}
.lagree u{color:#2563EB;text-decoration:underline}
.lcancel{text-align:center;font-size:11.5px;color:var(--ink3);margin-top:16px}
/* ===== 会员中心 ===== */
.mcard{position:relative;margin:12px 16px 0;border-radius:18px;overflow:hidden;background:#1a1a1a;color:#fff;padding:18px 16px}
.mcard .glow{position:absolute;inset:0;background:radial-gradient(130% 90% at 100% 0%,rgba(179,50,42,.55),transparent 58%)}
.mlv{display:flex;align-items:center;gap:6px;font-size:12px;font-weight:650;position:relative}
.mlv svg{width:14px;height:14px;color:#d9b26a}
.mnm{font-size:17px;font-weight:700;margin-top:13px;position:relative}
.mds{font-size:10.5px;color:rgba(255,255,255,.6);margin-top:4px;position:relative}
.mpbar{height:5px;border-radius:3px;background:rgba(255,255,255,.18);margin-top:15px;overflow:hidden;position:relative}
.mpfill{height:100%;background:linear-gradient(90deg,#c9963f,#f0d59b);border-radius:3px}
.mptx{font-size:9.5px;color:rgba(255,255,255,.55);margin-top:7px;position:relative}
.btgrid{display:grid;grid-template-columns:repeat(4,1fr);gap:8px}
.bt{background:#faf9f7;border-radius:12px;padding:10px 4px;text-align:center}
.bt svg{width:17px;height:17px;color:var(--accent)}
.bt .bn{font-size:10px;font-weight:650;margin-top:6px}
.bt .bd{font-size:8.5px;color:var(--ink3);margin-top:2px;line-height:1.3}
.lvl{border:1px solid var(--line);border-radius:13px;padding:11px 12px;margin-bottom:8px}
.lvl.cur{border-color:#1a1a1a;background:#faf9f7}
.lvl:last-child{margin-bottom:0}
.lvlh{display:flex;align-items:center;gap:8px}
.lvlh .li{width:22px;height:22px;flex:0 0 22px}
.lvlh .ln{font-size:12.5px;font-weight:650}
.lvlh .lc{font-size:9.5px;color:var(--ink3);margin-top:4px}
.lvltag{margin-left:auto;font-size:9px;background:#1a1a1a;color:#fff;border-radius:4px;padding:2.5px 6px;font-weight:600;flex:0 0 auto}
.lvlb{display:flex;flex-wrap:wrap;gap:5px;margin-top:9px}
.lvlb span{font-size:9.5px;color:var(--ink2);background:#f4f1ea;border-radius:5px;padding:2.5px 7px}
/* ===== 积分商城 ===== */
.phd{margin:12px 16px 0;background:#1a1a1a;color:#fff;border-radius:18px;padding:18px 16px;display:flex;align-items:center;gap:10px}
.phd .pl{font-size:10.5px;color:rgba(255,255,255,.6)}
.phd .pn{font-size:30px;font-weight:750;letter-spacing:-1px;margin-top:2px;line-height:1.1}
.phd .pb{margin-left:auto;height:32px;padding:0 13px;border-radius:10px;background:#fff;color:#1a1a1a;font-size:11px;font-weight:650;display:flex;align-items:center;flex:0 0 auto}
.tip3{display:flex;align-items:center;gap:8px;font-size:11px;color:var(--ink2);padding:5px 0}
.tip3 i{width:16px;height:16px;border-radius:50%;background:#f4f1ea;color:var(--ink2);font-size:9px;font-weight:700;display:flex;align-items:center;justify-content:center;flex:0 0 16px;font-style:normal}
.pgrid2{display:grid;grid-template-columns:1fr 1fr;gap:10px}
.pgc{background:#fff;border-radius:14px;overflow:hidden;box-shadow:0 1px 2px rgba(26,26,26,.03),0 6px 18px rgba(26,26,26,.05)}
.pgc .pi{aspect-ratio:7/4;background:linear-gradient(180deg,#f7f5f1 0%,#fdfcfa 58%,#ffffff 100%)}
.pgc .pi img{width:100%;height:100%;object-fit:contain;padding:3px}
.pgc .pn2{font-size:11.5px;font-weight:600;padding:7px 9px 0;line-height:1.3}
.pgc .pb2{display:flex;align-items:center;justify-content:space-between;padding:6px 9px 9px}
.pgc .pp2{font-size:11.5px;font-weight:700;color:var(--accent)}
.pgc .pbtn{height:22px;padding:0 8px;border-radius:7px;background:#1a1a1a;color:#fff;font-size:9.5px;font-weight:600;display:flex;align-items:center}
/* ===== 优惠券 ===== */
.cp2{margin:12px 16px 0;background:#fff;border-radius:14px;display:flex;overflow:hidden;position:relative}
.cp2 .bar2{position:absolute;left:0;top:0;bottom:0;width:4px;background:var(--accent)}
.cp2.used .bar2,.cp2.expired .bar2{background:#d6d1c8}
.cpl{width:96px;padding:14px 8px;text-align:center;border-right:1px dashed #e6e2da;flex:0 0 96px}
.cpa{font-size:20px;font-weight:750;color:var(--accent)}
.cp2.used .cpa,.cp2.expired .cpa{color:var(--ink3)}
.cpc{font-size:9px;color:var(--ink3);margin-top:3px}
.cpr{flex:1;padding:12px;display:flex;flex-direction:column;min-width:0}
.cpn{font-size:12.5px;font-weight:650}
.cpt2{font-size:9.5px;color:var(--ink3);margin-top:4px}
.cpbtn2{margin-top:auto;align-self:flex-start;height:24px;padding:0 10px;border-radius:7px;background:#1a1a1a;color:#fff;font-size:10px;font-weight:600;display:flex;align-items:center}
.cp2.used .cpbtn2,.cp2.expired .cpbtn2{background:#f0ece5;color:var(--ink3)}
/* ===== 钱包明细 ===== */
.wcard{margin:12px 16px 0;background:#1a1a1a;color:#fff;border-radius:18px;padding:20px 16px;position:relative;overflow:hidden}
.wcard .glow{position:absolute;inset:0;background:radial-gradient(130% 90% at 100% 0%,rgba(179,50,42,.5),transparent 58%)}
.wl{font-size:10.5px;color:rgba(255,255,255,.6);position:relative}
.wa{font-size:30px;font-weight:750;margin-top:4px;letter-spacing:-.8px;position:relative}
.wli{display:flex;align-items:center;justify-content:space-between;padding:12px 0;border-bottom:1px solid var(--line);gap:12px}
.wli:last-child{border-bottom:none;padding-bottom:0}
.wli .d{font-size:12px;font-weight:600}
.wli .t{font-size:9.5px;color:var(--ink3);margin-top:3px}
.wli .a{font-size:13px;font-weight:700;flex:0 0 auto}
.wli .a.plus{color:var(--accent)}
.wli .a.minus{color:var(--ink2)}
/* ===== 试戴充值 ===== */
.rq{margin:12px 16px 0;background:#1a1a1a;color:#fff;border-radius:18px;padding:18px 16px;position:relative;overflow:hidden}
.rq .glow{position:absolute;inset:0;background:radial-gradient(130% 90% at 100% 0%,rgba(179,50,42,.5),transparent 58%)}
.rq .l{font-size:10.5px;color:rgba(255,255,255,.6);position:relative}
.rq .n{font-size:26px;font-weight:750;margin-top:3px;position:relative}
.rq .d{font-size:10px;color:rgba(255,255,255,.5);margin-top:7px;line-height:1.5;position:relative}
.pkg{display:grid;grid-template-columns:1fr 1fr;gap:9px}
.pk{border:1.5px solid var(--line);border-radius:13px;padding:12px 12px 11px;position:relative}
.pk.on{border-color:#1a1a1a;background:#faf9f7}
.pk .pc{font-size:14px;font-weight:750}
.pk .ptag{position:absolute;right:8px;top:8px;font-size:8.5px;background:var(--accent);color:#fff;border-radius:4px;padding:1.5px 5px;font-weight:600}
.pk .pp2{font-size:18px;font-weight:750;color:var(--accent);margin-top:7px}
.pk .pp2 small{font-size:10px;font-weight:600}
.pk .pu{font-size:9px;color:var(--ink3);margin-top:2px}
.pk .ck{position:absolute;right:8px;bottom:8px;width:16px;height:16px;border-radius:50%;background:#1a1a1a;display:flex;align-items:center;justify-content:center}
.pk .ck svg{width:10px;height:10px;color:#fff}
.cust{display:flex;align-items:center;gap:9px}
.cust .cl{font-size:12.5px;font-weight:550;flex:0 0 auto}
.custbox{flex:1;height:36px;border:1px solid var(--line);border-radius:10px;display:flex;align-items:center;padding:0 11px;font-size:11.5px;color:var(--ink3)}
"""

# ---------------- 登录 ----------------
WXG = '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M9.2 3.6C5.1 3.6 1.8 6.4 1.8 9.9c0 2 1.2 3.8 3 5l-.7 2.3 2.6-1.3c.8.2 1.7.4 2.5.4h.6a5.7 5.7 0 0 1-.2-1.5c0-3.3 3.2-6 7.1-6h.6c-.6-3-3.7-5.2-7.3-5.2zM6.6 8.4a.9.9 0 1 1 0-1.8.9.9 0 0 1 0 1.8zm5.2 0a.9.9 0 1 1 0-1.8.9.9 0 0 1 0 1.8z"/><path d="M22.2 14.8c0-2.9-2.8-5.2-6.2-5.2s-6.2 2.3-6.2 5.2 2.8 5.2 6.2 5.2c.7 0 1.4-.1 2.1-.3l2.2 1.1-.6-2c1.6-1 2.5-2.4 2.5-4zm-8.2-1a.8.8 0 1 1 0-1.6.8.8 0 0 1 0 1.6zm4.1 0a.8.8 0 1 1 0-1.6.8.8 0 0 1 0 1.6z"/></svg>'

login = f"""
      <!-- ========== 登录（子页） ========== -->
      <div class="pg" id="pg-login">
        <div class="loginp">
          <img class="lbg" src="{A}login_bg.jpg" alt="">
          <div class="lmask"></div>
          <div class="lhero">
            <div class="lbadge">LENSCABIN</div>
            <div class="lt1">AI 智能试戴</div>
            <div class="lt2">选到最适合你的眼镜</div>
          </div>
          <div class="lpanel">
            <div class="lsteps">
              <div class="lst on"><div class="n">1</div><div class="t">手机号</div></div>
              <div class="lline"></div>
              <div class="lst"><div class="n">2</div><div class="t">头像</div></div>
            </div>
            <div class="lbtn">{WXG}一键授权登录</div>
            <div class="lskip">无法授权？微信直接登录 →</div>
            <div class="lagree"><div class="lcb on">{CHK}</div>我已阅读并同意<u>《用户协议》</u>和<u>《隐私政策》</u></div>
            <div class="lcancel">暂不登录，先逛逛</div>
          </div>
        </div>
      </div>"""

# ---------------- 会员中心 ----------------
BEN = [('<path d="M12 3.2l2.6 5.3 5.9.9-4.3 4.1 1 5.8-5.2-2.7-5.2 2.7 1-5.8-4.3-4.1 5.9-.9z"/>', '专属折扣', '9.5折优惠'),
       ('<rect x="3.5" y="8" width="17" height="12" rx="2"/><path d="M3.5 12h17M12 8v12"/><path d="M12 8c-1.6 0-3.2-1-3.2-2.4S10.4 3.4 12 8zM12 8c1.6 0 3.2-1 3.2-2.4S13.6 3.4 12 8z"/>', '生日礼包', '生日双倍积分'),
       ('<path d="M3 7h10v9H3z"/><path d="M13 10h4l4 3.2V16h-8z"/><circle cx="7" cy="18.4" r="1.7"/><circle cx="17.4" cy="18.4" r="1.7"/>', '免费配送', '全场免运费'),
       ('<path d="M4 4h16v12H8l-4 4V4z"/><path d="M8 9h8M8 12h5"/>', '优先客服', '专属客服通道'),
       ('<circle cx="8" cy="12" r="3.4"/><circle cx="16.5" cy="12" r="3.4"/><path d="M11.4 12h1.7M4.6 12H3M21 12h-1.1"/>', '免费清洗', '眼镜终身清洗'),
       ('<path d="M4 8l8-4 8 4v8l-8 4-8-4z"/><path d="M4 8l8 4 8-4M12 12v8"/>', '新品优先', '新品优先购买'),
       ('<path d="M3.5 7h17v11a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 18V7z"/><path d="M3.5 7l2-3.5h13l2 3.5M9 12a3 3 0 0 0 6 0"/>', '专属优惠券', '每月专属券'),
       ('<path d="M12 3l3.2 6.5 7.2 1-5.2 5 1.2 7.1-6.4-3.4-6.4 3.4 1.2-7.1-5.2-5 7.2-1z"/>', '积分加倍', '消费积分1.5倍')]
LEVELS = [('普通会员', '注册即可', '#b08d6a', 0, ['基础购物', '积分累计', '标准客服']),
          ('白银会员', '累计消费满1000元', '#a8a8a8', 0, ['9.8折优惠', '积分1.2倍', '生日礼包']),
          ('黄金会员', '累计消费满5000元', '#c9963f', 1, ['9.5折优惠', '积分1.5倍', '免费配送', '优先客服']),
          ('钻石会员', '累计消费满20000元', '#7a9fd6', 0, ['9折优惠', '积分2倍', '专属顾问', 'VIP活动', '免费验光'])]

member = f"""
      <!-- ========== 会员中心（子页） ========== -->
      <div class="pg" id="pg-member">
        <div class="navd"><div class="bk">{BK}</div>会员中心</div>
        <div class="mcard"><div class="glow"></div>
          <div class="mlv">{MED}黄金会员</div>
          <div class="mnm">陈小雅</div>
          <div class="mds">累计消费 ¥5,280</div>
          <div class="mpbar"><div class="mpfill" style="width:26.4%"></div></div>
          <div class="mptx">距离钻石会员还差 ¥14,720</div>
        </div>
        <div class="card2">
          <div class="ct">会员权益</div>
          <div class="btgrid">""" + ''.join(
    f'<div class="bt"><svg {IC}>{b[0]}</svg><div class="bn">{b[1]}</div><div class="bd">{b[2]}</div></div>' for b in BEN) + f"""</div>
        </div>
        <div class="card2">
          <div class="ct">等级说明</div>
""" + ''.join(
    f'          <div class="lvl{" cur" if L[3] else ""}"><div class="lvlh">'
    f'<svg class="li" {IC} style="color:{L[2]}">{MED[4:-6]}</svg>'
    f'<div><div class="ln">{L[0]}</div><div class="lc">{L[1]}</div></div>'
    + ('<div class="lvltag">当前等级</div>' if L[3] else '') +
    f'</div><div class="lvlb">' + ''.join(f'<span>{x}</span>' for x in L[4]) + '</div></div>\n'
    for L in LEVELS) + f"""        </div>
        <div class="bottomspace"></div>
      </div>"""

# ---------------- 积分商城 ----------------
PG = [('50元优惠券', 500, 'frame_223.jpg'), ('120元优惠券', 1000, 'frame_225.jpg'),
      ('眼镜清洁套装', 800, 'frame_226.jpg'), ('眼镜布礼盒', 300, 'frame_227.jpg')]

points = f"""
      <!-- ========== 积分商城（子页） ========== -->
      <div class="pg" id="pg-points">
        <div class="navd"><div class="bk">{BK}</div>积分商城</div>
        <div class="phd"><div><div class="pl">我的积分</div><div class="pn">580</div></div><div class="pb">每日签到</div></div>
        <div class="card2">
          <div class="ct">积分获取方式</div>
          <div class="tip3"><i>1</i>消费1元=1积分</div>
          <div class="tip3"><i>2</i>每日签到=5积分</div>
          <div class="tip3"><i>3</i>邀请好友=100积分</div>
        </div>
        <div class="sec" style="margin-top:16px">
          <div class="sec-head"><div><div class="sec-title">积分兑换</div></div></div>
          <div class="pgrid2">""" + ''.join(
    f'<div class="pgc"><div class="pi"><img src="{A}{g[2]}" alt=""></div>'
    f'<div class="pn2">{g[0]}</div><div class="pb2"><span class="pp2">{g[1]}积分</span>'
    f'<div class="pbtn">兑换</div></div></div>' for g in PG) + f"""</div>
        </div>
        <div class="bottomspace"></div>
      </div>"""

# ---------------- 优惠券 ----------------
CP = [('新人专享券', 50, 500, '2026.12.31到期', 'available'),
      ('会员专享券', 100, 1000, '2026.12.31到期', 'available'),
      ('限时优惠卷', 300, 2000, '2026.10.31到期', 'available'),
      ('中秋特惠券', 80, 800, '2026.09.30到期', 'used'),
      ('国庆特惠券', 120, 1200, '2026.08.31到期', 'expired')]

coupon = f"""
      <!-- ========== 优惠券（子页） ========== -->
      <div class="pg" id="pg-coupon">
        <div class="navd"><div class="bk">{BK}</div>优惠券</div>
        <div class="tabs2" style="margin-top:0"><div class="on">可使用</div><div>已使用</div><div>已过期</div></div>
""" + ''.join(
    f'        <div class="cp2 {c[3] if len(c) > 4 else "available" if False else c[4]}"><div class="bar2"></div>'
    f'<div class="cpl"><div class="cpa">¥{c[1]}</div><div class="cpc">满{c[2]}可用</div></div>'
    f'<div class="cpr"><div class="cpn">{c[0]}</div><div class="cpt2">{c[3]}</div>'
    f'<div class="cpbtn2">' + ('立即使用' if c[4] == 'available' else ('已使用' if c[4] == 'used' else '已过期')) + '</div></div></div>\n'
    for c in CP) + """        <div class="bottomspace"></div>
      </div>"""

# ---------------- 钱包明细 ----------------
WL = [('订单 LC20261021001 消费', '2026-10-21 09:34', '-288.00', 0),
      ('订单 LC20261020003 消费', '2026-10-20 09:13', '-604.80', 0),
      ('新用户首单奖励金', '2026-10-18 20:11', '+20.00', 1),
      ('订单退款 RF202610150011', '2026-10-15 17:02', '+198.00', 1),
      ('订单 LC20261012008 消费', '2026-10-12 11:26', '-358.00', 0)]

wallet = f"""
      <!-- ========== 钱包明细（子页） ========== -->
      <div class="pg" id="pg-wallet">
        <div class="navd"><div class="bk">{BK}</div>钱包明细</div>
        <div class="wcard"><div class="glow"></div><div class="wl">现金余额</div><div class="wa">¥0.00</div></div>
        <div class="card2">
          <div class="ct">明细记录</div>
""" + ''.join(
    f'          <div class="wli"><div><div class="d">{w[0]}</div><div class="t">{w[1]}</div></div>'
    f'<div class="a {"plus" if w[3] else "minus"}">{w[2]}</div></div>\n' for w in WL) + """        </div>
        <div class="bottomspace"></div>
      </div>"""

# ---------------- 试戴充值 ----------------
PKG = [(10, '9.9', '0.99', ''), (50, '39.9', '0.80', '热门'), (100, '69.9', '0.70', '推荐'), (500, '299', '0.60', '超值')]
pk = ''.join(
    f'<div class="pk{" on" if i == 1 else ""}">'
    + (f'<div class="ptag">{p[3]}</div>' if p[3] else '') +
    f'<div class="pc">{p[0]}次</div><div class="pp2"><small>¥</small>{p[1]}</div>'
    f'<div class="pu">¥{p[2]}/次</div>'
    + (f'<div class="ck">{CHK}</div>' if i == 1 else '') + '</div>'
    for i, p in enumerate(PKG))

recharge = f"""
      <!-- ========== 试戴充值（子页） ========== -->
      <div class="pg" id="pg-recharge">
        <div class="navd"><div class="bk">{BK}</div>试戴充值</div>
        <div class="rq"><div class="glow"></div><div class="l">当前试戴次数</div><div class="n">12 次</div>
          <div class="d">AI智能试戴，足不出户选到最适合你的眼镜</div></div>
        <div class="card2">
          <div class="ct">选择充值套餐</div>
          <div class="pkg">{pk}</div>
        </div>
        <div class="card2">
          <div class="cust"><div class="cl">自定义次数</div><div class="custbox">输入次数</div></div>
        </div>
        <div class="card2">
          <div class="ct">充值说明</div>
          <div class="tip3"><i>1</i>充值次数永久有效，不会过期</div>
          <div class="tip3"><i>2</i>每次AI试戴消耗1次，试戴失败不扣费</div>
          <div class="tip3"><i>3</i>充值后立即到账，可在AI试戴页查看余额</div>
          <div class="tip3"><i>4</i>如有问题请联系客服：400-888-8888</div>
        </div>
        <div class="sbar"><div class="stot">应付<b>¥39.9</b></div><div class="sbtn">立即充值</div></div>
        <div class="bottomspace"></div>
      </div>"""

s = s.replace('</style>', CSS + '</style>', 1)
anchor = '\n    </div>\n\n      <!-- tabbar（移出滚动容器，固定在手机框底部） -->'
assert anchor in s
s = s.replace(anchor, '\n' + login + '\n' + member + '\n' + points + '\n' + coupon + '\n' + wallet + '\n' + recharge + anchor, 1)
io.open(HTML, 'w', encoding='utf-8').write(s)
print('已插入：login / member / points / coupon / wallet / recharge')
for pid in ('login', 'member', 'points', 'coupon', 'wallet', 'recharge'):
    print('  pg-%s:' % pid, ('id="pg-%s"' % pid) in s)
