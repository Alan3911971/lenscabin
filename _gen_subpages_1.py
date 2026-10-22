# -*- coding: utf-8 -*-
"""批次 1：交易链路二级页 —— 商品详情 / 我的订单 / 收货地址 / 我的收藏"""
import io

HTML = '_miniapp_redesign_preview.html'
s = io.open(HTML, encoding='utf-8').read()

CSS = """
/* ===== 二级页通用 ===== */
.navd{height:44px;background:#1a1a1a;color:#fff;display:flex;align-items:center;justify-content:center;position:relative;font-size:14px;font-weight:600}
.navd .bk{position:absolute;left:12px;display:flex;align-items:center;justify-content:center}
.navd .bk svg{width:20px;height:20px}
.card2{margin:12px 16px 0;background:#fff;border-radius:16px;padding:14px 16px}
.card2 .ct{font-size:13px;font-weight:650;margin-bottom:10px}
.bottomspace{height:18px}
/* ===== 商品详情 ===== */
.dsw{position:relative;aspect-ratio:5/4;background:linear-gradient(180deg,#f7f5f1 0%,#fdfcfa 58%,#ffffff 100%)}
.dsw img{width:100%;height:100%;object-fit:contain;padding:12px 16px;display:block}
.dsw .dots{position:absolute;bottom:12px;left:50%;transform:translateX(-50%);display:flex;gap:5px}
.dsw .dots i{width:6px;height:6px;border-radius:50%;background:rgba(26,26,26,.22);display:block}
.dsw .dots i.on{background:#1a1a1a;width:15px;border-radius:3px}
.p2row{display:flex;align-items:baseline;gap:7px}
.p2{font-size:22px;font-weight:750;color:var(--accent)}
.p2o{font-size:11.5px;color:var(--ink3);text-decoration:line-through}
.dz{background:var(--accent);color:#fff;font-size:9.5px;font-weight:600;border-radius:5px;padding:2.5px 6px}
.dbrand2{font-size:10px;color:var(--ink3);letter-spacing:.8px;font-weight:600;margin-top:7px}
.dname2{font-size:15px;font-weight:650;margin-top:3px;line-height:1.4}
.ddesc2{font-size:11.5px;color:var(--ink2);line-height:1.6;margin-top:7px}
.crow2{display:flex;gap:10px;flex-wrap:wrap}
.cpt{width:34px;height:34px;border-radius:50%;border:1.5px solid var(--line);display:flex;align-items:center;justify-content:center}
.cpt.on{border-color:#1a1a1a;border-width:2px}
.cpt i{width:22px;height:22px;border-radius:50%;display:block}
.svc{display:grid;grid-template-columns:repeat(2,1fr);gap:10px}
.svc div{display:flex;align-items:center;gap:6px;font-size:11px;color:var(--ink2)}
.svc svg{width:15px;height:15px;color:var(--accent);flex:0 0 15px}
.drow2{display:flex;justify-content:space-between;font-size:11.5px;padding:8px 0;border-bottom:1px solid var(--line)}
.drow2:last-child{border-bottom:none;padding-bottom:0}
.drow2 span{color:var(--ink3)}
.bbar{position:sticky;bottom:0;margin-top:14px;background:#fff;border-top:1px solid var(--line);padding:9px 14px;display:flex;align-items:center;gap:8px}
.bbar .bic{display:flex;flex-direction:column;align-items:center;gap:2px;font-size:9.5px;color:var(--ink2);flex:0 0 auto;padding:0 3px}
.bbar .bic svg{width:18px;height:18px}
.bbar .btryon{height:38px;padding:0 11px;background:#1a1a1a;color:#fff;border-radius:11px;font-size:11.5px;font-weight:600;display:flex;align-items:center;gap:5px;flex:0 0 auto}
.bbar .btryon svg{width:13px;height:13px}
.bbar .brow{display:flex;gap:6px;flex:1;min-width:0}
.bbar .bbtn{flex:1;height:38px;border-radius:11px;font-size:11.5px;font-weight:600;display:flex;align-items:center;justify-content:center;min-width:0}
.bcart{background:#fff;border:1px solid #cfc9bc;color:#333331}
.bbuy{background:var(--accent);color:#fff}
/* ===== 我的订单 ===== */
.tabs2{display:flex;gap:0;padding:0 16px;border-bottom:1px solid var(--line);background:#fff;overflow-x:auto;scrollbar-width:none}
.tabs2::-webkit-scrollbar{display:none}
.tabs2 div{flex:0 0 auto;padding:12px 11px;font-size:12.5px;color:var(--ink2);position:relative;font-weight:550}
.tabs2 div.on{color:var(--ink);font-weight:650}
.tabs2 div.on:after{content:'';position:absolute;left:50%;transform:translateX(-50%);bottom:0;width:18px;height:2.5px;background:#1a1a1a;border-radius:2px}
.ocard{margin:12px 16px 0;background:#fff;border-radius:16px;overflow:hidden}
.ohead{display:flex;align-items:center;justify-content:space-between;padding:12px 14px;border-bottom:1px solid var(--line)}
.ono{font-size:11px;color:var(--ink3)}
.ost{font-size:11.5px;font-weight:650;color:var(--accent)}
.ogood{display:flex;gap:10px;padding:11px 14px;align-items:center}
.ogimg{width:58px;height:58px;border-radius:11px;background:#faf9f7;flex:0 0 58px;overflow:hidden}
.ogimg img{width:100%;height:100%;object-fit:contain;padding:3px}
.ogn{font-size:12.5px;font-weight:600;line-height:1.35}
.ogb{display:flex;align-items:baseline;gap:7px;margin-top:5px}
.ogp{font-size:12.5px;font-weight:700}
.ogq{font-size:10.5px;color:var(--ink3)}
.ofoot{padding:10px 14px;border-top:1px solid var(--line);display:flex;align-items:center;justify-content:space-between;gap:10px}
.otot{font-size:10.5px;color:var(--ink3)}
.otot b{font-size:13px;color:var(--ink)}
.oacts{display:flex;gap:6px}
.oabtn{height:28px;padding:0 11px;border-radius:9px;border:1px solid #d6d1c8;font-size:11px;font-weight:600;color:var(--ink2);display:flex;align-items:center}
.oabtn.pri{background:#1a1a1a;color:#fff;border-color:#1a1a1a}
/* ===== 收货地址 ===== */
.acard{margin:12px 16px 0;background:#fff;border-radius:16px;padding:14px}
.atop{display:flex;align-items:center;gap:8px}
.aname{font-size:13.5px;font-weight:650}
.aphone{font-size:12px;color:var(--ink2)}
.adt{font-size:9.5px;background:#1a1a1a;color:#fff;border-radius:4px;padding:2px 5px;font-weight:600}
.aad{font-size:11.5px;color:var(--ink2);line-height:1.55;margin-top:6px}
.aacts{display:flex;justify-content:flex-end;gap:14px;margin-top:10px;padding-top:10px;border-top:1px solid var(--line)}
.aab{font-size:11px;color:var(--ink2);display:flex;align-items:center;gap:5px}
.aab svg{width:13px;height:13px}
.aab.del{color:var(--accent)}
.addbtn{margin:16px;height:44px;border-radius:14px;background:#1a1a1a;color:#fff;font-size:13px;font-weight:600;display:flex;align-items:center;justify-content:center;gap:6px}
.addbtn svg{width:16px;height:16px}
/* ===== 我的收藏 ===== */
.frow{display:flex;align-items:center;justify-content:space-between;gap:6px;margin-top:6px}
.fbtn{height:26px;padding:0 9px;border-radius:9px;background:#1a1a1a;color:#fff;font-size:10.5px;font-weight:600;display:flex;align-items:center;flex:0 0 auto}
.rm{position:absolute;right:6px;top:6px;width:22px;height:22px;border-radius:50%;background:rgba(26,26,26,.5);color:#fff;font-size:10px;display:flex;align-items:center;justify-content:center}
"""

IC = 'viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"'
BK = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M15 5l-7 7 7 7"/></svg>'
A = './_miniapp_assets/'

# ---------------- 商品详情（真实商品 id=2）----------------
svc = [('<path d="M3 7h10v9H3z"/><path d="M13 10h4l4 3.2V16h-8z"/><circle cx="7" cy="18.4" r="1.7"/><circle cx="17.4" cy="18.4" r="1.7"/>', '免费配送'),
       ('<path d="M3 12a9 9 0 1 0 3-6.7"/><path d="M3 4v4h4"/>', '30天无理由退换'),
       ('<path d="M12 2.8l7.6 3v6.1c0 4.4-3.1 7.9-7.6 9.3-4.5-1.4-7.6-4.9-7.6-9.3V5.8l7.6-3z"/><path d="M8.9 12.1l2.2 2.2 4-4.3"/>', '正品保障'),
       ('<circle cx="12" cy="12" r="8.4"/><path d="M8.6 12.2c1.3-2 5.5-2 6.8 0"/>'.replace('r="8.4"', 'r="8.4"'), '专业验光')]
colors = ['#1a1a1a', '#8b7355', '#c0c0c0', '#d4a574']

detail = f"""
      <!-- ========== 商品详情（子页） ========== -->
      <div class="pg" id="pg-detail">
        <div class="navd"><div class="bk">{BK}</div>商品详情</div>
        <div class="dsw"><img src="{A}titan_biz.jpg" alt=""><div class="dots"><i class="on"></i><i></i><i></i></div></div>
        <div class="card2">
          <div class="p2row"><span class="p2">¥458</span></div>
          <div class="dbrand2">LENSCABIN</div>
          <div class="dname2">商务钛金方形眼镜</div>
          <div class="ddesc2">精选优质材料，舒适佩戴体验</div>
        </div>
        <div class="card2">
          <div class="ct">选择颜色</div>
          <div class="crow2">""" + ''.join(
    f'<div class="cpt{" on" if i == 0 else ""}"><i style="background:{c}"></i></div>' for i, c in enumerate(colors)
) + """</div>
        </div>
        <div class="card2">
          <div class="ct">服务保障</div>
          <div class="svc">""" + ''.join(f'<div><svg {IC}>{p}</svg>{t}</div>' for p, t in svc) + """</div>
        </div>
        <div class="card2">
          <div class="ct">商品详情</div>
          <div class="drow2"><span>适用人群</span><b>男女通用</b></div>
          <div class="drow2"><span>产地</span><b>中国</b></div>
        </div>
        <div class="bbar">
          <div class="bic"><svg """ + IC + """><circle cx="9.2" cy="20" r="1.4"/><circle cx="17.6" cy="20" r="1.4"/><path d="M2.5 3.5h2.2l2.4 12.2h11.6l2.3-8.5H6"/></svg>购物车</div>
          <div class="bic"><svg """ + IC + """><path d="M4 4h16v12H8l-4 4V4z"/><path d="M8 9h8M8 12h5"/></svg>咨询客服</div>
          <div class="btryon"><svg """ + IC + """><rect x="3" y="4.5" width="18" height="15" rx="2.5"/><path d="M10.3 9.5v5l4.5-2.5z" fill="currentColor" stroke="none"/></svg>AI 试戴</div>
          <div class="brow"><div class="bbtn bcart">加入购物车</div><div class="bbtn bbuy">立即购买</div></div>
        </div>
        <div class="bottomspace"></div>
      </div>"""

# ---------------- 我的订单 ----------------
TABS = [('all', '全部', 1), ('pending', '待付款', 0), ('processing', '加工进度', 0),
        ('paid', '待发货', 0), ('shipped', '待收货', 0), ('completed', '已完成', 0)]
ORDERS = [
    ('LC20261021001', '已完成', 'var(--ink2)',
     [('黑金系列复古圆框眼镜', '288', 1, 'round_229.jpg')],
     [('', '再次购买'), ('', '评价')]),
    ('LC20261020003', '待收货', 'var(--accent)',
     [('商务钛金方形眼镜', '458', 1, 'titan_biz.jpg'), ('1.56变色镜片', '298', 1, 'lens_titan.png')],
     [('', '确认收货')]),
    ('LC20261019007', '待付款', 'var(--accent)',
     [('飞行员款墨镜', '428', 1, 'pilot_rayban.jpg')],
     [('', '取消订单'), ('pri', '去支付')]),
]


def ocard(o):
    no, st, sc, goods, acts = o
    total = sum(int(g[1]) * g[2] for g in goods)
    qty = sum(g[2] for g in goods)
    gh = ''.join(
        f'<div class="ogood"><div class="ogimg"><img src="{A}{g[3]}" alt=""></div>'
        f'<div><div class="ogn">{g[0]}</div><div class="ogb">'
        f'<span class="ogp">¥{g[1]}</span><span class="ogq">x{g[2]}</span></div></div></div>' for g in goods)
    ah = ''.join(f'<div class="oabtn{" " + a[0] if a[0] else ""}">{a[1]}</div>' for a in acts)
    return (f'<div class="ocard"><div class="ohead"><div class="ono">订单号：{no}</div>'
            f'<div class="ost" style="color:{sc}">{st}</div></div>{gh}'
            f'<div class="ofoot"><div class="otot">共{qty}件商品，合计：<b>¥{total}</b></div>'
            f'<div class="oacts">{ah}</div></div></div>')


orders = f"""
      <!-- ========== 我的订单（子页） ========== -->
      <div class="pg" id="pg-orders">
        <div class="navd"><div class="bk">{BK}</div>我的订单</div>
        <div class="tabs2">""" + ''.join(
    f'<div class="{"on" if t[2] else ""}">{t[1]}</div>' for t in TABS) + """</div>
        """ + ''.join(ocard(o) for o in ORDERS) + """
        <div class="bottomspace"></div>
      </div>"""

# ---------------- 收货地址 ----------------
ADDRS = [('陈小雅', '138****6721', '广东省深圳市南山区科技园南区 高新科技园 B 栋 1208', 1),
         ('陈小雅', '138****6721', '广东省深圳市福田区华强北街道 赛格广场 32 层 3201', 0)]
PEN = '<svg ' + IC + '><path d="M4 20h4l10-10-4-4L4 16v4z"/><path d="M13.5 6.5l4 4"/></svg>'
DEL = '<svg ' + IC + '><path d="M4 7h16M9.5 7V5.2A1.2 1.2 0 0 1 10.7 4h2.6a1.2 1.2 0 0 1 1.2 1.2V7M6.5 7l.8 12.1A1.9 1.9 0 0 0 9.2 21h5.6a1.9 1.9 0 0 0 1.9-1.9L17.5 7"/><path d="M10 11v6M14 11v6"/></svg>'
PLUS = '<svg ' + IC + '><path d="M12 5v14M5 12h14"/></svg>'

address = f"""
      <!-- ========== 收货地址（子页） ========== -->
      <div class="pg" id="pg-address">
        <div class="navd"><div class="bk">{BK}</div>地址管理</div>
""" + ''.join(
    f'        <div class="acard"><div class="atop"><div class="aname">{a[0]}</div>'
    f'<div class="aphone">{a[1]}</div>'
    + (f'<div class="adt">默认</div>' if a[3] else '') +
    f'</div><div class="aad">{a[2]}</div>'
    f'<div class="aacts"><div class="aab">{PEN}编辑</div><div class="aab del">{DEL}删除</div></div></div>\n'
    for a in ADDRS) + f"""        <div class="addbtn">{PLUS}新增收货地址</div>
        <div class="bottomspace"></div>
      </div>"""

# ---------------- 我的收藏 ----------------
FAVS = [('黑金系列复古圆框眼镜', '288', 'round_229.jpg'),
        ('时尚猫眼太阳镜', '358', 'cat_226.jpg'),
        ('飞行员款墨镜', '428', 'pilot_rayban.jpg'),
        ('半框钛架眼镜', '418', 'half_mykita.jpg')]

favorite = f"""
      <!-- ========== 我的收藏（子页） ========== -->
      <div class="pg" id="pg-favorite">
        <div class="navd"><div class="bk">{BK}</div>我的收藏</div>
        <div class="sec" style="margin-top:12px"><div class="pgrid">
""" + ''.join(
    f'          <div class="pcard">\n'
    f'            <div class="imgwrap"><img src="{A}{f[2]}" alt=""><div class="rm">✕</div></div>\n'
    f'            <div class="info"><div class="name">{f[0]}</div><div class="meta">LENSCABIN</div>\n'
    f'              <div class="frow"><span class="price"><small>¥</small>{f[1]}</span>'
    f'<div class="fbtn">加入购物车</div></div>\n'
    f'            </div>\n          </div>\n' for f in FAVS) + """        </div></div>
        <div class="bottomspace"></div>
      </div>"""

# ---------------- 写入 ----------------
s = s.replace('</style>', CSS + '</style>', 1)
anchor = '\n    </div>\n\n      <!-- tabbar（移出滚动容器，固定在手机框底部） -->'
assert anchor in s, '未找到 screen 闭合 + tabbar 锚点'
pages = '\n' + detail + '\n' + orders + '\n' + address + '\n' + favorite
s = s.replace(anchor, pages + anchor, 1)
io.open(HTML, 'w', encoding='utf-8').write(s)
print('已插入 4 个子页：detail / orders / address / favorite')
for pid in ('detail', 'orders', 'address', 'favorite'):
    print('  id="pg-%s" 存在:' % pid, ('id="pg-%s"' % pid) in s)
