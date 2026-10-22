# -*- coding: utf-8 -*-
"""批次 2：order 提交订单 / order-detail 订单详情 / refund 退款售后 / trecord 试戴记录"""
import io

HTML = '_miniapp_redesign_preview.html'
s = io.open(HTML, encoding='utf-8').read()
A = './_miniapp_assets/'
IC = 'viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"'
BK = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M15 5l-7 7 7 7"/></svg>'
CHK = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3.2" stroke-linecap="round" stroke-linejoin="round"><path d="M4.5 12.5l5 5 10-11"/></svg>'

CSS = """
/* ===== 提交订单 ===== */
.adbar{margin:12px 16px 0;background:#fff;border-radius:16px;padding:13px 14px;display:flex;align-items:center;gap:10px}
.adbar>svg{width:17px;height:17px;color:var(--accent);flex:0 0 17px}
.adbar .ainfo{flex:1;min-width:0}
.adbar .anm{font-size:12.5px;font-weight:650}
.adbar .aph{font-size:11px;color:var(--ink2);margin-left:6px;font-weight:400}
.adbar .aad2{font-size:11px;color:var(--ink2);margin-top:3px;line-height:1.5}
.adbar .arw{color:var(--ink3);flex:0 0 auto;font-size:14px}
.gitem{display:flex;gap:10px;padding:10px 0;border-bottom:1px solid var(--line);align-items:center}
.gitem:last-child{border-bottom:none;padding-bottom:0}
.gimg2{width:54px;height:54px;border-radius:10px;background:#faf9f7;flex:0 0 54px;overflow:hidden}
.gimg2 img{width:100%;height:100%;object-fit:contain;padding:3px}
.gnm{font-size:12.5px;font-weight:600;line-height:1.35}
.gbt{display:flex;align-items:baseline;gap:7px;margin-top:5px}
.gpr{font-size:12.5px;font-weight:700}
.gqt{font-size:10.5px;color:var(--ink3)}
.optrow{display:flex;align-items:center;gap:10px;padding:11px 0;border-bottom:1px solid var(--line)}
.optrow:last-child{border-bottom:none;padding-bottom:0}
.optrow .on2{font-size:12.5px;font-weight:550}
.optrow .od{font-size:10.5px;color:var(--ink3);margin-right:auto;margin-left:2px}
.rd{width:18px;height:18px;border-radius:50%;border:1.5px solid #d6d1c8;flex:0 0 18px;display:flex;align-items:center;justify-content:center;margin-left:auto}
.rd.on{border-color:#1a1a1a;background:#1a1a1a}
.rd svg{width:11px;height:11px;color:#fff}
.pico{width:16px;height:16px;flex:0 0 16px;color:var(--ink2)}
.pico svg{width:16px;height:16px}
.rmk{display:flex;align-items:center;gap:10px}
.rmk span{font-size:12.5px;font-weight:550;flex:0 0 auto}
.rmk .ph{font-size:11.5px;color:var(--ink3)}
.fee{display:flex;justify-content:space-between;font-size:12px;padding:6px 0}
.fee span:first-child{color:var(--ink2)}
.fee b{font-weight:600}
.fee.disc b{color:var(--accent)}
.fdiv{height:1px;background:var(--line);margin:6px 0}
.sbar{margin:14px 16px 0;background:#fff;border-radius:16px;padding:12px 14px;display:flex;align-items:center;gap:10px}
.sbar .stot{font-size:11px;color:var(--ink2)}
.sbar .stot b{font-size:18px;color:var(--accent);margin-left:4px}
.sbar .sbtn{margin-left:auto;height:40px;padding:0 22px;border-radius:12px;background:#1a1a1a;color:#fff;font-size:13px;font-weight:650;display:flex;align-items:center}
/* ===== 订单详情 ===== */
.sth{background:#1a1a1a;color:#fff;padding:18px 16px;display:flex;align-items:center;gap:12px}
.sth .sic{width:36px;height:36px;border-radius:50%;background:rgba(255,255,255,.13);display:flex;align-items:center;justify-content:center;flex:0 0 36px}
.sth .sic svg{width:19px;height:19px}
.sth .stx{font-size:16px;font-weight:700}
.sth .sds{font-size:10.5px;color:rgba(255,255,255,.6);margin-top:3px}
.psk{padding-top:6px}
.ptrack{position:relative;height:2px;background:#e8e4dc;border-radius:2px;margin:8px 22px 0}
.pfill{height:100%;background:var(--accent);border-radius:2px}
.psteps{display:flex;margin-top:-13px}
.pstep{flex:1;display:flex;flex-direction:column;align-items:center;gap:7px;min-width:0}
.pstep i{width:12px;height:12px;border-radius:50%;background:#e8e4dc;border:2px solid #fff;box-shadow:0 0 0 1px #e8e4dc;display:block}
.pstep.done i{background:var(--accent);box-shadow:0 0 0 1px var(--accent)}
.pstep.cur i{background:#fff;border:3px solid var(--accent);box-shadow:0 0 0 1px var(--accent)}
.pstep span{font-size:8.5px;color:var(--ink3);text-align:center;line-height:1.2;letter-spacing:-.2px}
.pstep.done span,.pstep.cur span{color:var(--ink2);font-weight:600}
.phead{display:flex;align-items:baseline;justify-content:space-between;margin-bottom:4px}
.phead .pg2{font-size:11.5px;color:var(--ink2);font-weight:600}
.phead .pp{font-size:13px;font-weight:700;color:var(--accent)}
.tl{padding-left:2px}
.tli{position:relative;padding-left:18px;padding-bottom:13px}
.tli:last-child{padding-bottom:0}
.tli .dot{position:absolute;left:0;top:4px;width:9px;height:9px;border-radius:50%;background:#e0dbd2;border:2px solid #fff;box-shadow:0 0 0 1px #e0dbd2}
.tli.done .dot{background:var(--accent);box-shadow:0 0 0 1px var(--accent)}
.tli .line{position:absolute;left:4px;top:15px;bottom:0;width:1.5px;background:#eae6df}
.tli:last-child .line{display:none}
.tli .tn{font-size:11.5px;font-weight:600;color:var(--ink3)}
.tli.done .tn{color:var(--ink)}
.tli .tt{font-size:10px;color:var(--ink3);margin-top:2px}
.tli .td{font-size:10px;color:var(--ink3);margin-top:2px;line-height:1.45}
.ogrid{display:flex;flex-direction:column;gap:9px}
.oir{display:flex;justify-content:space-between;font-size:11.5px;gap:12px;align-items:flex-start}
.oir .l{color:var(--ink3);flex:0 0 auto}
.oir .v{color:var(--ink2);text-align:right;word-break:break-all;display:flex;align-items:center;justify-content:flex-end;gap:5px;flex-wrap:wrap}
.cpbtn{font-size:9.5px;color:var(--accent);border:1px solid currentColor;border-radius:5px;padding:1px 5px;flex:0 0 auto;font-weight:600}
/* ===== 退款售后 ===== */
.apbar{margin:12px 16px 0;height:40px;border-radius:12px;border:1px dashed #d6d1c8;display:flex;align-items:center;justify-content:center;font-size:12px;font-weight:600;color:var(--ink2);gap:6px}
.apbar svg{width:14px;height:14px}
.rcard{margin:12px 16px 0;background:#fff;border-radius:16px;overflow:hidden}
.rhead{display:flex;align-items:center;justify-content:space-between;padding:12px 14px;border-bottom:1px solid var(--line)}
.rno{font-size:11px;color:var(--ink3)}
.rst{font-size:11.5px;font-weight:650}
.rbody{padding:12px 14px;display:flex;gap:10px}
.ric{width:34px;height:34px;border-radius:10px;background:#faf9f7;display:flex;align-items:center;justify-content:center;flex:0 0 34px}
.ric svg{width:17px;height:17px;color:var(--ink2)}
.rnm{font-size:12.5px;font-weight:600}
.rmeta{font-size:10.5px;color:var(--ink3);margin-top:4px;line-height:1.5}
.rfoot{padding:10px 14px;border-top:1px solid var(--line);display:flex;align-items:center;justify-content:space-between}
.rtime{font-size:10px;color:var(--ink3)}
.rdet{height:26px;padding:0 10px;border-radius:8px;border:1px solid #ded9d0;font-size:10.5px;font-weight:600;color:var(--ink2);display:flex;align-items:center}
/* ===== 试戴记录 ===== */
.statbar{display:flex;align-items:center;background:#fff;border-radius:16px;margin:12px 16px 0;padding:14px 6px}
.sitem{flex:1;text-align:center;min-width:0}
.sitem .sn2{font-size:19px;font-weight:750}
.sitem .sl2{font-size:10px;color:var(--ink3);margin-top:3px}
.sdiv{width:1px;height:26px;background:var(--line);flex:0 0 auto}
.tcard{margin:12px 16px 0;background:#fff;border-radius:16px;overflow:hidden}
.thead{display:flex;align-items:center;justify-content:space-between;padding:11px 14px;border-bottom:1px solid var(--line)}
.ttime{font-size:10.5px;color:var(--ink3);display:flex;align-items:center;gap:4px}
.ttime svg{width:12px;height:12px}
.tacts{display:flex;gap:6px}
.tab2{height:24px;padding:0 8px;border-radius:7px;border:1px solid #ded9d0;font-size:10px;color:var(--ink2);display:flex;align-items:center;gap:3px}
.tab2 svg{width:10px;height:10px}
.tphoto{position:relative;aspect-ratio:4/3;background:linear-gradient(150deg,#eae7e1,#d8d3c9);display:flex;align-items:center;justify-content:center}
.tphoto .ph2{display:flex;flex-direction:column;align-items:center;gap:6px;color:#8d877f}
.tphoto .ph2 svg{width:30px;height:30px}
.tphoto .ph2 span{font-size:10px}
.tsec{padding:12px 14px;border-top:1px solid var(--line)}
.tst{display:flex;align-items:center;justify-content:space-between;font-size:12.5px;font-weight:650;margin-bottom:9px}
.tst em{font-style:normal;font-size:10px;color:var(--ink3);font-weight:400}
.frow3{display:flex;gap:9px;overflow-x:auto;scrollbar-width:none;padding-bottom:2px}
.frow3::-webkit-scrollbar{display:none}
.fc{flex:0 0 96px;border-radius:12px;border:1px solid var(--line);overflow:hidden}
.fc .fim{aspect-ratio:7/4;background:#faf9f7}
.fc .fim img{width:100%;height:100%;object-fit:contain;padding:3px}
.fc .fn2{font-size:10.5px;font-weight:600;padding:6px 7px 0;line-height:1.3;height:29px;overflow:hidden}
.fc .fs2{font-size:9px;color:var(--ink3);padding:3px 7px 0}
.fc .fs2 b{color:var(--accent);font-size:10px}
.fc .fbtns{display:flex;gap:3px;padding:6px 6px 7px}
.fc .fbtns div{flex:1;height:20px;border-radius:6px;font-size:9px;display:flex;align-items:center;justify-content:center;border:1px solid #ded9d0;color:var(--ink2);font-weight:600}
.fc .fbtns div.tr{background:#1a1a1a;color:#fff;border-color:#1a1a1a}
.anl{display:flex;flex-direction:column;gap:7px}
.anl .ar{display:flex;justify-content:space-between;font-size:11px}
.anl .ar span{color:var(--ink3)}
.tbtns{margin:14px 16px 0;display:flex;flex-direction:column;gap:8px}
.tbtns .tb1{height:44px;border-radius:14px;background:#1a1a1a;color:#fff;font-size:13px;font-weight:650;display:flex;align-items:center;justify-content:center;gap:6px}
.tbtns .tb2{height:40px;border-radius:12px;border:1px solid #d6d1c8;color:var(--ink2);font-size:12px;display:flex;align-items:center;justify-content:center}
"""

# ---------------- 提交订单 ----------------
PIN = '<svg ' + IC + '><path d="M12 21s7-5.6 7-11a7 7 0 1 0-14 0c0 5.4 7 11 7 11z"/><circle cx="12" cy="10" r="2.6"/></svg>'
WX = '<svg ' + IC + '><rect x="3" y="3" width="18" height="18" rx="5"/><path d="M8.2 12.4l2.4 2.4 5-5.2"/></svg>'
BAL = '<svg ' + IC + '><rect x="2.5" y="6" width="19" height="13" rx="3"/><path d="M2.5 10h19"/><circle cx="17" cy="14.5" r="1.2" fill="currentColor" stroke="none"/></svg>'
ORDERS_GOODS = [('半框钛架眼镜', '418', 1, 'half_mykita.jpg'), ('商务钛金方形眼镜', '458', 1, 'titan_biz.jpg')]
gsum = sum(int(g[1]) * g[2] for g in ORDERS_GOODS)
disc = round(gsum * 0.2, 2)
pay = round(gsum - disc, 2)

order = f"""
      <!-- ========== 提交订单（子页） ========== -->
      <div class="pg" id="pg-order">
        <div class="navd"><div class="bk">{BK}</div>提交订单</div>
        <div class="adbar">{PIN}
          <div class="ainfo"><div><span class="anm">陈小雅</span><span class="aph">138****6721</span></div>
            <div class="aad2">广东省深圳市南山区科技园南区 高新科技园 B 栋 1208</div></div>
          <div class="arw">›</div>
        </div>
        <div class="card2">
          <div class="ct">商品清单</div>
""" + ''.join(
    f'          <div class="gitem"><div class="gimg2"><img src="{A}{g[3]}" alt=""></div>'
    f'<div><div class="gnm">{g[0]}</div><div class="gbt"><span class="gpr">¥{g[1]}</span>'
    f'<span class="gqt">x{g[2]}</span></div></div></div>\n' for g in ORDERS_GOODS) + f"""        </div>
        <div class="card2">
          <div class="ct">配送方式</div>
          <div class="optrow"><span class="on2">快递配送</span><span class="od">配送到家</span><div class="rd on">{CHK}</div></div>
          <div class="optrow"><span class="on2">门店自取</span><span class="od">到店取镜</span><div class="rd"></div></div>
        </div>
        <div class="card2">
          <div class="ct">支付方式</div>
          <div class="optrow"><span class="pico">{WX}</span><span class="on2">微信支付</span><div class="rd on">{CHK}</div></div>
          <div class="optrow"><span class="pico">{BAL}</span><span class="on2">余额支付</span><span class="od">余额 ¥0.00</span><div class="rd"></div></div>
        </div>
        <div class="card2">
          <div class="rmk"><span>订单备注</span><div class="ph">选填，可填写您的特殊需求</div></div>
        </div>
        <div class="card2">
          <div class="fee"><span>商品金额</span><b>¥{gsum}</b></div>
          <div class="fee"><span>运费</span><b>免运费</b></div>
          <div class="fee disc"><span>优惠 · 新用户首单</span><b>-¥{disc}</b></div>
          <div class="fdiv"></div>
          <div class="fee"><span>实付金额</span><b style="font-size:15px">¥{pay}</b></div>
        </div>
        <div class="sbar"><div class="stot">实付<b>¥{pay}</b></div><div class="sbtn">提交订单</div></div>
        <div class="bottomspace"></div>
      </div>"""

# ---------------- 订单详情 ----------------
STAGES = [('待确认处方', 1, 0), ('待加工', 1, 0), ('加工中', 0, 1), ('质检完成', 0, 0), ('待取货', 0, 0)]
steps = ''.join(
    f'<div class="pstep{" done" if d else ""}{" cur" if c else ""}"><i></i><span>{n}</span></div>' for n, d, c in STAGES)
FLOW = [('提交订单', '2026-10-20 09:12', '', 1), ('支付成功', '2026-10-20 09:13', '微信支付', 1),
        ('加工中', '2026-10-20 14:30', '镜片加工、镜框装配中', 1),
        ('加工完成', '', '质检合格，准备发货', 0), ('商家发货', '', '', 0),
        ('配送中', '', '', 0), ('已签收', '', '', 0)]
tl = ''.join(
    f'<div class="tli{" done" if f[3] else ""}"><div class="dot"></div><div class="line"></div>'
    f'<div class="tn">{f[0]}</div>' + (f'<div class="tt">{f[1]}</div>' if f[1] else '') +
    (f'<div class="td">{f[2]}</div>' if f[2] else '') + '</div>' for f in FLOW)

order_detail = f"""
      <!-- ========== 订单详情（子页） ========== -->
      <div class="pg" id="pg-order-detail">
        <div class="navd"><div class="bk">{BK}</div>订单详情</div>
        <div class="sth"><div class="sic"><svg {IC}><path d="M3 7h10v9H3z"/><path d="M13 10h4l4 3.2V16h-8z"/><circle cx="7" cy="18.4" r="1.7"/><circle cx="17.4" cy="18.4" r="1.7"/></svg></div>
          <div><div class="stx">待收货</div><div class="sds">商家已发货，请注意查收</div></div></div>
        <div class="card2">
          <div class="ct">订单流程</div>
          <div class="psk">
            <div class="phead"><span class="pg2">当前：加工中</span><span class="pp">50%</span></div>
            <div class="ptrack"><div class="pfill" style="width:50%"></div></div>
            <div class="psteps">{steps}</div>
          </div>
          <div class="fdiv" style="margin:14px 0 12px"></div>
          <div class="tl">{tl}</div>
        </div>
        <div class="card2">
          <div class="ct">收货信息</div>
          <div class="oir"><span class="l">收货人</span><span class="v">陈小雅 · 138****6721</span></div>
          <div class="oir" style="margin-top:7px"><span class="l">地址</span><span class="v">广东省深圳市南山区科技园南区 高新科技园 B 栋 1208</span></div>
        </div>
        <div class="card2">
          <div class="ct">商品清单</div>
""" + ''.join(
    f'          <div class="gitem"><div class="gimg2"><img src="{A}{g[3]}" alt=""></div>'
    f'<div><div class="gnm">{g[0]}</div><div class="gbt"><span class="gpr">¥{g[1]}</span>'
    f'<span class="gqt">x{g[2]}</span></div></div></div>\n'
    for g in [('商务钛金方形眼镜', '458', 1, 'titan_biz.jpg'), ('1.56变色镜片', '298', 1, 'lens_titan.png')]) + f"""        </div>
        <div class="card2">
          <div class="fee"><span>商品金额</span><b>¥756</b></div>
          <div class="fee"><span>运费</span><b>免运费</b></div>
          <div class="fee disc"><span>优惠</span><b>-¥151.20</b></div>
          <div class="fdiv"></div>
          <div class="fee"><span>实付金额</span><b style="font-size:15px">¥604.80</b></div>
        </div>
        <div class="card2">
          <div class="ct">订单信息</div>
          <div class="ogrid">
            <div class="oir"><span class="l">订单编号</span><span class="v">LC20261020003<span class="cpbtn">复制</span></span></div>
            <div class="oir"><span class="l">下单时间</span><span class="v">2026-10-20 09:12</span></div>
            <div class="oir"><span class="l">支付方式</span><span class="v">微信支付</span></div>
            <div class="oir"><span class="l">支付时间</span><span class="v">2026-10-20 09:13</span></div>
          </div>
        </div>
        <div class="bbar"><div class="brow"><div class="bbtn bcart">申请退款</div><div class="bbtn bbuy">确认收货</div></div></div>
        <div class="bottomspace"></div>
      </div>"""

# ---------------- 退款售后 ----------------
TABS_R = [('全部', 1), ('处理中', 0), ('已通过', 0), ('已拒绝', 0)]
REFUNDS = [('RF202610180032', '处理中', 'var(--accent)', 'EXCHANGE', '换货', '订单 #LC20261016012', '428.00', '度数不符，需要更换镜片', '2026-10-18 10:22'),
           ('RF202610150011', '已通过', '#2f7d55', 'REFUND', '退款', '订单 #LC20261012008', '198.00', '商品破损', '2026-10-15 16:40'),
           ('RF202610090005', '已拒绝', 'var(--ink3)', 'REFUND', '退款', '订单 #LC20261005021', '88.00', '不想要了', '2026-10-09 09:05')]
EXC = '<svg ' + IC + '><path d="M4 8h11a4 4 0 0 1 0 8h-3"/><path d="M7 5L4 8l3 3"/><path d="M20 16H9a4 4 0 0 1 0-8h3"/><path d="M17 13l3 3-3 3"/></svg>'
RET = '<svg ' + IC + '><path d="M9 4H5v4"/><path d="M5 8a8 8 0 1 1-1.5 6"/></svg>'
PLUS2 = '<svg ' + IC + '><path d="M12 5v14M5 12h14"/></svg>'

refund = f"""
      <!-- ========== 退款售后（子页） ========== -->
      <div class="pg" id="pg-refund">
        <div class="navd"><div class="bk">{BK}</div>退款/售后</div>
        <div class="tabs2" style="margin-top:0">""" + ''.join(
    f'<div class="{"on" if t[1] else ""}">{t[0]}</div>' for t in TABS_R) + f"""</div>
        <div class="apbar">{PLUS2}申请退款 / 换货</div>
""" + ''.join(
    f'        <div class="rcard"><div class="rhead"><div class="rno">申请单：{r[0]}</div>'
    f'<div class="rst" style="color:{r[2]}">{r[1]}</div></div>'
    f'<div class="rbody"><div class="ric">{EXC if r[3] == "EXCHANGE" else RET}</div>'
    f'<div><div class="rnm">{r[4]} · {r[5]}</div>'
    f'<div class="rmeta">金额：¥{r[6]}<br>原因：{r[7]}</div></div></div>'
    f'<div class="rfoot"><div class="rtime">{r[8]}</div><div class="rdet">查看详情</div></div></div>\n'
    for r in REFUNDS) + """        <div class="bottomspace"></div>
      </div>"""

# ---------------- 试戴记录 ----------------
FRAMES = [('黑金系列复古圆框眼镜', '288', '92', 'round_229.jpg'),
          ('半框钛架眼镜', '418', '88', 'half_mykita.jpg'),
          ('商务钛金方形眼镜', '458', '85', 'titan_biz.jpg'),
          ('飞行员款墨镜', '428', '81', 'pilot_rayban.jpg')]
imgsvg = '<svg ' + IC + '><rect x="3" y="5" width="18" height="14" rx="2.5"/><circle cx="12" cy="12" r="3.2"/><path d="M8.5 5l1.3-1.6h4.4L15.5 5"/></svg>'
CLK = '<svg ' + IC + '><circle cx="12" cy="12" r="8.6"/><path d="M12 7.4V12l3.2 2"/></svg>'
RT = '<svg ' + IC + '><path d="M4 11a8 8 0 1 1 2.3 5.6"/><path d="M4 5v6h6"/></svg>'
TR2 = '<svg ' + IC + '><path d="M4 7h16M9.5 7V5.2A1.2 1.2 0 0 1 10.7 4h2.6a1.2 1.2 0 0 1 1.2 1.2V7M6.5 7l.8 12.1A1.9 1.9 0 0 0 9.2 21h5.6a1.9 1.9 0 0 0 1.9-1.9L17.5 7"/></svg>'
SPK = '<svg ' + IC + '><path d="M12 3l1.7 4.6L18 9.3l-4.3 1.7L12 15.6l-1.7-4.6L6 9.3l4.3-1.7L12 3z"/><path d="M19 15l.8 2.2L22 18l-2.2.8L19 21l-.8-2.2L16 18l2.2-.8L19 15z"/></svg>'

trecord = f"""
      <!-- ========== 试戴记录（子页） ========== -->
      <div class="pg" id="pg-trecord">
        <div class="navd"><div class="bk">{BK}</div>我的试戴记录</div>
        <div class="statbar">
          <div class="sitem"><div class="sn2">3</div><div class="sl2">总试戴次数</div></div>
          <div class="sdiv"></div>
          <div class="sitem"><div class="sn2">7</div><div class="sl2">试戴镜框数</div></div>
          <div class="sdiv"></div>
          <div class="sitem"><div class="sn2">2</div><div class="sl2">收藏镜框</div></div>
        </div>
        <div class="tcard">
          <div class="thead"><div class="ttime">{CLK}2026-10-20 14:22</div>
            <div class="tacts"><div class="tab2">{RT}重新试戴</div><div class="tab2">{TR2}删除</div></div></div>
          <div class="tphoto"><div class="ph2">{imgsvg}<span>AI 试戴照片</span></div></div>
          <div class="tsec">
            <div class="tst"><span>AI 推荐镜框</span><em>共 4 款</em></div>
            <div class="frow3">
""" + ''.join(
    f'              <div class="fc"><div class="fim"><img src="{A}{f[3]}" alt=""></div>'
    f'<div class="fn2">{f[0]}</div><div class="fs2">匹配度 <b>{f[2]}%</b></div>'
    f'<div class="fbtns"><div>购买</div><div class="tr">试戴</div></div></div>\n' for f in FRAMES) + f"""            </div>
          </div>
          <div class="tsec">
            <div class="tst"><span>AI 脸型分析</span></div>
            <div class="anl">
              <div class="ar"><span>脸型</span><b>鹅蛋脸</b></div>
              <div class="ar"><span>推荐风格</span><b>圆框 / 半框</b></div>
              <div class="ar"><span>避免风格</span><b>过宽方形框</b></div>
            </div>
          </div>
        </div>
        <div class="tbtns"><div class="tb1">{SPK}开始新的试戴</div><div class="tb2">清空全部记录</div></div>
        <div class="bottomspace"></div>
      </div>"""

s = s.replace('</style>', CSS + '</style>', 1)
anchor = '\n    </div>\n\n      <!-- tabbar（移出滚动容器，固定在手机框底部） -->'
assert anchor in s
s = s.replace(anchor, '\n' + order + '\n' + order_detail + '\n' + refund + '\n' + trecord + anchor, 1)
io.open(HTML, 'w', encoding='utf-8').write(s)
print('已插入：order / order-detail / refund / trecord')
for pid in ('order', 'order-detail', 'refund', 'trecord'):
    print('  pg-%s:' % pid, ('id="pg-%s"' % pid) in s)
