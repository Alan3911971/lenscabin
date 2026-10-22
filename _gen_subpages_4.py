# -*- coding: utf-8 -*-
"""批次 4：help / cs / fission / zhiyu / kiosk / scan"""
import io

HTML = '_miniapp_redesign_preview.html'
s = io.open(HTML, encoding='utf-8').read()
A = './_miniapp_assets/'
IC = 'viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"'
BK = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M15 5l-7 7 7 7"/></svg>'
CHK = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3.4" stroke-linecap="round" stroke-linejoin="round"><path d="M4.5 12.5l5 5 10-11"/></svg>'

CSS = """
/* ===== 帮助中心 ===== */
.hsearch{margin:12px 16px 0;height:38px;background:#fff;border-radius:12px;display:flex;align-items:center;gap:8px;padding:0 13px;font-size:11.5px;color:var(--ink3)}
.hsearch svg{width:15px;height:15px;flex:0 0 15px}
.hcat{display:flex;align-items:center;gap:10px;padding:11px 0;border-bottom:1px solid var(--line)}
.hcat:last-child{border-bottom:none;padding-bottom:0}
.hcat .hi{width:30px;height:30px;border-radius:9px;background:#faf9f7;display:flex;align-items:center;justify-content:center;flex:0 0 30px}
.hcat .hi svg{width:16px;height:16px;color:var(--accent)}
.hcat .hn{font-size:12.5px;font-weight:550}
.hcat .har{margin-left:auto;color:var(--ink3);font-size:13px}
.faq{border-bottom:1px solid var(--line);padding:11px 0}
.faq:last-child{border-bottom:none;padding-bottom:0}
.fq{display:flex;align-items:flex-start;gap:8px;font-size:12px;font-weight:550;line-height:1.45}
.fq .ar{margin-left:auto;color:var(--ink3);flex:0 0 auto;font-size:13px;transition:.2s}
.fq .ar.open{transform:rotate(90deg)}
.fa{font-size:11px;color:var(--ink2);line-height:1.65;margin-top:7px;padding-left:2px}
.hcc{display:flex;align-items:center;gap:10px;padding:12px 0}
.hcc .hi2{width:32px;height:32px;border-radius:10px;background:#1a1a1a;color:#fff;display:flex;align-items:center;justify-content:center;flex:0 0 32px}
.hcc .hi2 svg{width:17px;height:17px}
.hcc .ht{font-size:12.5px;font-weight:600}
.hcc .hd{font-size:10px;color:var(--ink3);margin-top:2px}
/* ===== 在线客服 ===== */
.cshead{background:#fff;border-bottom:1px solid var(--line);padding:12px 16px;display:flex;align-items:center}
.cshead .ch1{font-size:13.5px;font-weight:650}
.cshead .chs{display:flex;align-items:center;gap:5px;font-size:10px;color:var(--ink3);margin-top:3px}
.cshead .dot{width:6px;height:6px;border-radius:50%;background:#5ec97c;display:block}
.cshead .tr{margin-left:auto;height:26px;padding:0 10px;border-radius:8px;border:1px solid #ded9d0;font-size:10.5px;color:var(--ink2);display:flex;align-items:center}
.cscon{margin:12px 16px 0;background:#faf9f7;border-radius:12px;padding:9px 11px;display:flex;align-items:center;gap:9px}
.cscon img{width:36px;height:36px;border-radius:8px;object-fit:contain;background:#fff;padding:2px;flex:0 0 36px}
.cscon .cn{font-size:11px;color:var(--ink2)}
.cscon .cp{font-size:12px;font-weight:700;margin-top:2px}
.csmsgs{padding:14px 16px 0;display:flex;flex-direction:column;gap:11px}
.mrow{display:flex}
.mrow.me{justify-content:flex-end}
.bub{max-width:76%;padding:9px 12px;border-radius:14px;font-size:11.5px;line-height:1.6}
.bub.ai{background:#fff;color:var(--ink);border-bottom-left-radius:5px;box-shadow:0 1px 2px rgba(26,26,26,.04)}
.bub.me{background:#1a1a1a;color:#fff;border-bottom-right-radius:5px}
.csinput{position:sticky;bottom:0;margin-top:14px;background:#fff;border-top:1px solid var(--line);padding:9px 14px;display:flex;align-items:center;gap:8px}
.csinput .plus{width:26px;height:26px;border-radius:50%;border:1px solid #ded9d0;display:flex;align-items:center;justify-content:center;color:var(--ink3);font-size:15px;flex:0 0 26px}
.csinput .ip{flex:1;height:34px;background:#f5f3ee;border-radius:10px;display:flex;align-items:center;padding:0 11px;font-size:11.5px;color:var(--ink3)}
.csinput .sd{width:32px;height:32px;border-radius:50%;background:#1a1a1a;color:#fff;display:flex;align-items:center;justify-content:center;flex:0 0 32px}
.csinput .sd svg{width:15px;height:15px}
/* ===== 邀请好友（知遇会员） ===== */
.fmast{background:#1a1a1a;color:#fff;padding:22px 18px 24px}
.fmast .eyebrow{font-size:9px;letter-spacing:2.6px;color:rgba(255,255,255,.45);font-weight:600}
.fmast .mt{font-size:23px;font-weight:750;margin-top:10px;line-height:1.25;letter-spacing:-.4px}
.fmast .mt i{font-style:normal;color:#d9b26a}
.fmast .ms{font-size:10px;color:rgba(255,255,255,.5);margin-top:9px;letter-spacing:.6px}
.fnum{display:flex;align-items:center;gap:8px;margin-top:16px}
.fnum div{flex:1;text-align:center;border:1px solid rgba(255,255,255,.16);border-radius:11px;padding:9px 4px}
.fnum b{font-size:17px;font-weight:750;display:block}
.fnum span{font-size:8.5px;color:rgba(255,255,255,.45);margin-top:3px;display:block}
.fcard{margin:12px 16px 0;background:#fff;border-radius:16px;padding:14px 16px}
.fcard .fh{display:flex;align-items:baseline;justify-content:space-between;margin-bottom:10px}
.fcard .ft2{font-size:12px;font-weight:650;letter-spacing:.4px}
.fcard .fsub{font-size:9px;color:var(--ink3);letter-spacing:.6px}
.fbar{height:6px;background:#f0ece5;border-radius:4px;overflow:hidden}
.fbar div{height:100%;background:#1a1a1a;border-radius:4px}
.fmeta{display:flex;justify-content:space-between;font-size:10px;color:var(--ink3);margin-top:7px}
.rule{display:flex;gap:11px;padding:11px 0;border-bottom:1px solid var(--line)}
.rule:last-child{border-bottom:none;padding-bottom:0}
.rule .rn{font-size:10px;font-weight:750;color:var(--accent);flex:0 0 auto;width:20px;font-variant-numeric:tabular-nums}
.rule .rt{font-size:12px;font-weight:600}
.rule .rd{font-size:10.5px;color:var(--ink3);margin-top:3px;line-height:1.55}
.rule .rb{margin-top:6px;display:flex;gap:5px;flex-wrap:wrap}
.rule .rb span{font-size:9.5px;background:#faf7f2;border-radius:5px;padding:2px 7px;color:var(--ink2)}
.fentry{margin:12px 16px 0;background:#1a1a1a;color:#fff;border-radius:16px;padding:14px 16px;display:flex;align-items:center;gap:11px}
.fentry .fe1{font-size:12px;font-weight:650}
.fentry .fe2{font-size:9.5px;color:rgba(255,255,255,.5);margin-top:3px}
.fentry .go2{margin-left:auto;background:#fff;color:#1a1a1a;border-radius:9px;padding:6px 11px;font-size:10.5px;font-weight:700;flex:0 0 auto}
.fnote{font-size:9px;color:var(--ink3);text-align:center;padding:14px 26px 0;line-height:1.6}
/* ===== 知遇邀请码 ===== */
.qrcard{margin:14px 16px 0;background:#1a1a1a;border-radius:18px;padding:20px 18px;text-align:center;color:#fff;position:relative}
.qrbox{width:150px;height:150px;background:#fff;border-radius:12px;margin:0 auto;display:flex;align-items:center;justify-content:center;overflow:hidden}
.qrbox svg{width:126px;height:126px}
.qtag{position:absolute;right:14px;top:-8px;background:#d9b26a;color:#1a1a1a;font-size:8.5px;font-weight:750;letter-spacing:1.4px;border-radius:4px;padding:3px 7px}
.quser{font-size:9px;letter-spacing:1.2px;color:rgba(255,255,255,.45);margin-top:13px}
.quser b{color:#d9b26a;letter-spacing:.4px}
.qlink{font-size:9.5px;color:rgba(255,255,255,.5);margin-top:6px;word-break:break-all}
.qacts{display:flex;flex-direction:column;gap:8px;margin:14px 16px 0}
.qacts div{height:42px;border-radius:12px;display:flex;align-items:center;justify-content:center;font-size:12px;font-weight:650;gap:6px}
.qacts .q1{background:#1a1a1a;color:#fff}
.qacts .q2{background:#fff;border:1px solid #d6d1c8;color:var(--ink)}
.qstats{margin:14px 16px 0;background:#fff;border-radius:16px;padding:14px}
.qstats .qh{font-size:10px;color:var(--ink3);letter-spacing:1.4px;text-align:center}
.qgrid{display:flex;margin-top:11px}
.qgrid div{flex:1;text-align:center}
.qgrid b{font-size:17px;font-weight:750;display:block}
.qgrid span{font-size:9px;color:var(--ink3);margin-top:3px;display:block}
.qfoot{font-size:9.5px;color:var(--ink3);text-align:center;padding:14px 28px 0;line-height:1.65}
.qfoot b{color:var(--accent)}
/* ===== 试镜舱授权 ===== */
.ksp{min-height:560px;background:#141310;display:flex;align-items:center;justify-content:center;padding:24px}
.kcard{background:#1d1b18;border:1px solid rgba(255,255,255,.1);border-radius:20px;padding:28px 22px;text-align:center;width:100%;max-width:270px}
.klogo{width:46px;height:46px;border-radius:13px;background:#d9b26a;color:#1a1a1a;display:flex;align-items:center;justify-content:center;font-size:16px;font-weight:800;margin:0 auto;letter-spacing:-.5px}
.kbrand{font-size:11px;color:rgba(255,255,255,.5);letter-spacing:1.6px;margin-top:12px}
.kico{width:56px;height:56px;border-radius:50%;background:rgba(94,201,124,.14);color:#5ec97c;display:flex;align-items:center;justify-content:center;margin:22px auto 0}
.kico svg{width:28px;height:28px}
.kt{font-size:17px;font-weight:700;color:#fff;margin-top:14px}
.ks{font-size:10.5px;color:rgba(255,255,255,.45);margin-top:7px;line-height:1.6}
/* ===== 扫码试戴 ===== */
.scanhero{padding:26px 18px 0;text-align:center}
.scanhero .badge2{font-size:9px;letter-spacing:2.4px;color:var(--ink3);font-weight:600}
.scanhero .st1{font-size:25px;font-weight:750;margin-top:12px;letter-spacing:-.5px}
.scanhero .st2{font-size:11px;color:var(--ink3);margin-top:9px;line-height:1.6;padding:0 6px}
.startbtn{margin:16px 16px 0;height:48px;border-radius:14px;background:#1a1a1a;color:#fff;font-size:14px;font-weight:650;display:flex;align-items:center;justify-content:center;gap:7px}
.startbtn svg{width:16px;height:16px}
"""

# ---------------- 帮助中心 ----------------
HCAT = [('<circle cx="8" cy="12" r="3.4"/><circle cx="16.5" cy="12" r="3.4"/><path d="M11.4 12h1.7M4.6 12H3M21 12h-1.1"/>', '商品相关'),
        ('<path d="M3.5 7.5h17v10h-17z"/><path d="M3.5 7.5l8.5 6 8.5-6"/>', '订单物流'),
        ('<rect x="2.5" y="6" width="19" height="13" rx="3"/><path d="M2.5 10h19"/>', '支付退款'),
        ('<path d="M12 3l1.7 4.6L18 9.3l-4.3 1.7L12 15.6l-1.7-4.6L6 9.3l4.3-1.7L12 3z"/>', 'AI试戴'),
        ('<circle cx="12" cy="8.2" r="3.8"/><path d="M4.5 20.2c1-3.8 4-5.8 7.5-5.8s6.5 2 7.5 5.8"/>', '账户相关'),
        ('<path d="M3.5 7h17v11a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 18V7z"/><path d="M3.5 7l2-3.5h13l2 3.5M9 12a3 3 0 0 0 6 0"/>', '优惠券')]
FAQS = [('如何使用AI试戴？', '点击底部「AI试戴」tab，正对镜头拍一张正面照，系统会自动分析您的脸型，并推荐适合您的镜框。点击推荐的镜框即可查看试戴效果。', 1),
        ('如何下单购买？', '在商品详情页点击「立即购买」或「加入购物车」，然后进入购物车或订单确认页，填写收货地址，选择支付方式，点击「提交订单」即可完成下单。', 0),
        ('如何查看订单？', '在「我的」页面点击「全部订单」，可以查看所有订单。也可以点击「待付款」「待发货」「待收货」「已完成」等标签查看不同状态的订单。', 0),
        ('如何申请退款？', '在「我的」页面点击「退款/售后」，可以查看退款记录。已完成的订单可以申请退款，退款将在 3-5 个工作日内原路返回。', 0)]
HS = '<svg ' + IC + '><circle cx="11" cy="11" r="7"/><path d="M20 20l-3.5-3.5"/></svg>'
CHAT = '<svg ' + IC + '><path d="M4 4h16v12H8l-4 4V4z"/><path d="M8 9h8M8 12h5"/></svg>'

help_pg = f"""
      <!-- ========== 帮助中心（子页） ========== -->
      <div class="pg" id="pg-help">
        <div class="navd"><div class="bk">{BK}</div>帮助中心</div>
        <div class="hsearch">{HS}搜索问题关键词</div>
        <div class="card2">
          <div class="ct">常见问题</div>
""" + ''.join(
    f'          <div class="hcat"><div class="hi"><svg {IC}>{c[0]}</svg></div>'
    f'<div class="hn">{c[1]}</div><div class="har">›</div></div>\n' for c in HCAT) + f"""        </div>
        <div class="card2">
          <div class="ct">热门问题</div>
""" + ''.join(
    f'          <div class="faq"><div class="fq">{f[0]}<span class="ar{" open" if f[2] else ""}">›</span></div>'
    + (f'<div class="fa">{f[1]}</div>' if f[2] else '') + '</div>\n' for f in FAQS) + f"""        </div>
        <div class="card2">
          <div class="hcc"><div class="hi2">{CHAT}</div>
            <div><div class="ht">联系客服</div><div class="hd">客服电话：400-888-8888</div></div>
            <div class="har" style="margin-left:auto;color:var(--ink3)">›</div></div>
        </div>
        <div class="bottomspace"></div>
      </div>"""

# ---------------- 在线客服 ----------------
SEND = '<svg ' + IC + '><path d="M4 12l16-8-6 16-2.6-6.4L4 12z"/></svg>'
MSGS = [('ai', '您好，我是 LensCabin 智能客服，很高兴为您服务 🙂', 0),
        ('me', '这款商务钛金方形眼镜镜腿是多长的？', 1),
        ('ai', '这款「商务钛金方形眼镜」镜腿长度 145mm，镜框总宽 138mm，适合大部分成人脸型。需要我帮您预约 AI 试戴看看效果吗？', 0)]

cs_pg = f"""
      <!-- ========== 在线客服（子页） ========== -->
      <div class="pg" id="pg-cs">
        <div class="navd"><div class="bk">{BK}</div>在线客服</div>
        <div class="cshead">
          <div><div class="ch1">LensCabin 客服</div><div class="chs"><i class="dot"></i>AI客服在线</div></div>
          <div class="tr">转人工</div>
        </div>
        <div class="cscon"><img src="{A}titan_biz.jpg" alt="">
          <div><div class="cn">正在咨询：商务钛金方形眼镜</div><div class="cp">¥458</div></div></div>
        <div class="csmsgs">
""" + ''.join(
    f'          <div class="mrow{" me" if m[1] else ""}"><div class="bub {"me" if m[1] == "me" else "ai"}">{m[1]}</div></div>\n'
    for m in MSGS) + """        </div>
        <div class="csinput"><div class="plus">＋</div><div class="ip">请输入您的问题...</div><div class="sd">""" + SEND + """</div></div>
        <div class="bottomspace"></div>
      </div>"""

# ---------------- 邀请好友 ----------------
RULES = [('01', '2 人回本', '推 2 人即可收回入会成本，第 1 人返 20%，第 2 人返 80%。', ['第 1 人 20% = ¥59.4', '第 2 人 80% = ¥237.6']),
         ('02', '7 人成团', '你直推 2 人占 2/3 号位，4-7 号位由系统补齐，成团奖 ¥150-200。', ['1 团 7 人', '成团奖 ¥150-200']),
         ('03', '自动补位', '没人脉也能成团，上级与平台自动补位，空位会滑落到你的团队。', ['上级补位', '平台补位']),
         ('04', '9 人分红', '3 团或 9 直推解锁每日流水分红 1%-3%，10 团可升级 3%-5%。', ['3 团 / 9 直推解锁', '10 团升级'])]

fission = f"""
      <!-- ========== 邀请好友 / 知遇会员（子页） ========== -->
      <div class="pg" id="pg-fission">
        <div class="navd"><div class="bk">{BK}</div>知遇会员</div>
        <div class="fmast">
          <div class="eyebrow">ZHIYU · CHAPTER 02</div>
          <div class="mt">终身相守，<br><i>一朝相遇</i>。</div>
          <div class="ms">— 2 · 7 · 9 会员权益计划 —</div>
          <div class="fnum">
            <div><b>2</b><span>人回本</span></div>
            <div><b>7</b><span>人成团</span></div>
            <div><b>9</b><span>人分红</span></div>
          </div>
        </div>
        <div class="fcard">
          <div class="fh"><div class="ft2">成团进度</div><div class="fsub">2 / 7</div></div>
          <div class="fbar"><div style="width:28.6%"></div></div>
          <div class="fmeta"><span>已直推 2 人</span><span>还差 5 人成团</span></div>
        </div>
        <div class="fcard">
          <div class="fh"><div class="ft2">累计收益</div><div class="fsub">¥297.00</div></div>
          <div class="fmeta" style="margin-top:0"><span>可提现 ¥297.00</span><span>手续费 1.3%</span></div>
        </div>
        <div class="card2">
          <div class="ct">玩法 · 四个数字</div>
""" + ''.join(
    f'          <div class="rule"><div class="rn">{r[0]}</div><div>'
    f'<div class="rt">{r[1]}</div><div class="rd">{r[2]}</div>'
    f'<div class="rb">' + ''.join(f'<span>{x}</span>' for x in r[3]) + '</div></div></div>\n'
    for r in RULES) + f"""        </div>
        <div class="fentry"><div><div class="fe1">生成 AI 试戴邀请码</div><div class="fe2">扫码 / 转发微信好友，自动绑定直推</div></div><div class="go2">去生成</div></div>
        <div class="fnote">知遇会员为 LensCabin 会员权益计划<br>收益以实际成交为准，不构成收益承诺</div>
        <div class="bottomspace"></div>
      </div>"""

# ---------------- 知遇邀请码 ----------------
# 简易二维码示意（真实页面由后端生成，这里是占位图案）
qr_cells = [(2, 2), (2, 3), (2, 4), (3, 2), (3, 4), (4, 2), (4, 3), (4, 4),
            (2, 9), (2, 10), (2, 11), (3, 9), (3, 11), (4, 9), (4, 10), (4, 11),
            (9, 2), (9, 3), (9, 4), (10, 2), (10, 4), (11, 2), (11, 3), (11, 4),
            (6, 6), (6, 7), (7, 6), (7, 8), (8, 7), (8, 8), (6, 10), (7, 11),
            (8, 9), (9, 7), (10, 8), (11, 6), (10, 10), (11, 11), (6, 9), (9, 11)]
cells = ''.join(f'<rect x="{x * 6}" y="{y * 6}" width="6" height="6"/>' for x, y in qr_cells)

zhiyu = f"""
      <!-- ========== 知遇邀请码（子页） ========== -->
      <div class="pg" id="pg-zhiyu">
        <div class="navd"><div class="bk">{BK}</div>AI试戴邀请码</div>
        <div class="qrcard">
          <div class="qtag">ZHIYU</div>
          <div class="qrbox"><svg viewBox="0 0 72 72" fill="#1a1a1a">{cells}</svg></div>
          <div class="quser">USER ID · <b>10427</b></div>
          <div class="qlink">https://lenscabin.com/zhiyu?ref=10427</div>
        </div>
        <div class="qacts">
          <div class="q1">转发微信好友</div>
          <div class="q2">保存到相册</div>
          <div class="q2">复制链接</div>
        </div>
        <div class="qstats">
          <div class="qh">— 扫码数据 —</div>
          <div class="qgrid"><div><b>18</b><span>扫码数</span></div>
            <div><b>6</b><span>入会数</span></div><div><b>33%</b><span>转化率</span></div></div>
        </div>
        <div class="qfoot">朋友扫码后自动绑定为你的直推<br>TA 入会 297 元，你得<b> ¥59 - ¥238</b> 直推奖</div>
        <div class="bottomspace"></div>
      </div>"""

# ---------------- 试镜舱授权 ----------------
OK = '<svg ' + IC + '><path d="M4.5 12.5l5 5 10-11"/></svg>'
kiosk = f"""
      <!-- ========== 试镜舱授权（子页） ========== -->
      <div class="pg" id="pg-kiosk">
        <div class="ksp">
          <div class="kcard">
            <div class="klogo">LC</div>
            <div class="kbrand">LENSCABIN 试镜舱</div>
            <div class="kico">{OK}</div>
            <div class="kt">授权成功</div>
            <div class="ks">已登录成功，请回到试戴机屏幕<br>开始你的 AI 试戴体验</div>
          </div>
        </div>
      </div>"""

# ---------------- 扫码试戴 ----------------
SPK = '<svg ' + IC + '><path d="M12 3l1.7 4.6L18 9.3l-4.3 1.7L12 15.6l-1.7-4.6L6 9.3l4.3-1.7L12 3z"/></svg>'
GOPT = [('男', 0), ('女', 1)]
AOPT = [('18-25', 0), ('26-35', 1), ('36-45', 0), ('45+', 0)]
TOPT = [('光学镜架', 1), ('太阳镜', 0), ('防蓝光', 0)]


def opts(lst):
    return ''.join(f'<div class="opt{" on" if o[1] else ""}">{o[0]}</div>' for o in lst)


scan = f"""
      <!-- ========== 扫码试戴（子页） ========== -->
      <div class="pg" id="pg-scan">
        <div class="navd"><div class="bk">{BK}</div>AI 智能试戴</div>
        <div class="scanhero">
          <div class="badge2">— ATELIER · 试戴工作室 —</div>
          <div class="st1">AI 智能试戴</div>
          <div class="st2">选择试戴参数，AI 识别脸型<br>为你匹配适合的眼镜</div>
        </div>
        <div class="paramcard" style="margin-top:18px">
          <div class="pt">选择试戴参数</div>
          <div class="pgroup"><div class="pl">性别</div><div class="opts">{opts(GOPT)}</div></div>
          <div class="pgroup"><div class="pl">年龄段</div><div class="opts">{opts(AOPT)}</div></div>
          <div class="pgroup"><div class="pl">眼镜类型</div><div class="opts">{opts(TOPT)}</div></div>
        </div>
        <div class="startbtn">{SPK}开始 AI 试戴</div>
        <div class="card2" style="margin-top:14px">
          <div class="tip3"><i>1</i>正面免冠、摘掉眼镜，面部占画面 60% 以上</div>
          <div class="tip3"><i>2</i>光线均匀、背景简洁，识别效果更佳</div>
        </div>
        <div class="bottomspace"></div>
      </div>"""

s = s.replace('</style>', CSS + '</style>', 1)
anchor = '\n    </div>\n\n      <!-- tabbar（移出滚动容器，固定在手机框底部） -->'
assert anchor in s
s = s.replace(anchor, '\n' + help_pg + '\n' + cs_pg + '\n' + fission + '\n' + zhiyu + '\n' + kiosk + '\n' + scan + anchor, 1)
io.open(HTML, 'w', encoding='utf-8').write(s)
print('已插入：help / cs / fission / zhiyu / kiosk / scan')
for pid in ('help', 'cs', 'fission', 'zhiyu', 'kiosk', 'scan'):
    print('  pg-%s:' % pid, ('id="pg-%s"' % pid) in s)
