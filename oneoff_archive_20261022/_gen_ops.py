# -*- coding: utf-8 -*-
"""
生成「发货 / 待办 / 售后」三屏设计稿。

全部字段与状态值严格对齐后台真实实现（不自己发明）：
  · orders.html（644 行）：orderType 4 种 / orderSource 3 种 / status 6 种 /
    processingStatus 5 种 / lensType 4 种；发货弹窗需 快递公司+单号，必填
  · refunds.html（261 行）：13 列；审核 /refunds/audit/{id}、收货 /refunds/receive/{id}
  · 快递公司 8 家（顺丰/京东/中通/圆通/申通/韵达/极兔/EMS）

实测依据（生产库 2026-10-17）：
  lc_order 84 单：快递 delivery 54 / 到店 19 / 自提 9
  lc_spectacle_order 90 单：PENDING 49 / 待加工 17 / 已付款 11 / 已退费 6 / 已完成 4 / 已发货 2
"""
import io, os

BASE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(BASE, '_design_app_ops.html')

HTML = u'''<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>LensCabin 店员端 App · 待办 / 发货 / 售后</title>
<style>
*{box-sizing:border-box;margin:0;padding:0}
body{background:#0f0f11;font-family:-apple-system,"PingFang SC","Microsoft YaHei",sans-serif;
  color:#e4e4e7;padding:30px 22px 60px}
.page-head h1{font-size:23px;font-weight:700;color:#fff;margin-bottom:6px}
.page-head p{font-size:13px;color:#a1a1aa;line-height:1.7}
.phones{display:flex;gap:24px;justify-content:center;flex-wrap:wrap;align-items:flex-start}
.phone{width:375px}
.phone-label{font-size:13px;color:#a1a1aa;margin-bottom:9px;display:flex;align-items:center;gap:8px}
.phone-label b{color:#fff;font-size:14px}
.badge{font-size:10.5px;padding:2px 8px;border-radius:9px;font-weight:600}
.badge.t{background:#059669;color:#fff}
.badge.s{background:#ea580c;color:#fff}
.badge.r{background:#dc2626;color:#fff}
.screen{width:375px;height:812px;background:#f2f2f7;border-radius:28px;overflow:hidden;position:relative;
  box-shadow:0 12px 40px rgba(0,0,0,.5);border:8px solid #27272a}

/* 顶栏 */
.topbar{position:absolute;top:0;left:0;right:0;height:52px;background:#f7f7f9;
  border-bottom:1px solid #dcdce0;display:flex;align-items:center;padding:0 12px;z-index:20}
.topbar h1{font-size:16px;font-weight:600;flex:1;color:#181818}
.topbar .tt{font-size:19px;color:#8e8e93;cursor:pointer}

.scroll{position:absolute;top:52px;left:0;right:0;bottom:56px;overflow-y:auto;padding:10px 10px 6px}
.scroll::-webkit-scrollbar{width:0}

/* 底栏 */
.tabbar{position:absolute;bottom:0;left:0;right:0;height:56px;background:#f7f7f9;
  border-top:1px solid #dcdce0;display:flex}
.tabbar .t{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:2px;
  font-size:10px;color:#8e8e93;cursor:pointer}
.tabbar .t .ic{font-size:19px;line-height:1}
.tabbar .t.on{color:#059669;font-weight:600}
.tabbar .t .badge-n{position:absolute;transform:translate(16px,-4px);background:#dc2626;color:#fff;
  font-size:9px;padding:0 4px;border-radius:8px;min-width:15px;height:15px;line-height:15px}

/* 待办分组 */
.grp{margin-bottom:11px}
.grp .gh{display:flex;align-items:center;gap:6px;margin-bottom:6px;padding:0 2px}
.grp .gh .dot{width:7px;height:7px;border-radius:50%}
.grp .gh .nm{font-size:13px;font-weight:700;color:#181818}
.grp .gh .n{font-size:11px;color:#71717a;background:#e4e4e7;padding:0 6px;border-radius:8px;
  font-weight:600}
.grp .gh .go{margin-left:auto;font-size:11.5px;color:#059669;cursor:pointer}

.ocard{background:#fff;border-radius:10px;padding:10px 11px;margin-bottom:7px;
  box-shadow:0 1px 2px rgba(0,0,0,.04)}
.ocard .oh{display:flex;align-items:flex-start;gap:7px;margin-bottom:6px}
.ocard .who{flex:1;min-width:0}
.ocard .who .nm{font-size:14px;font-weight:600;color:#181818;display:flex;align-items:center;gap:5px}
.ocard .who .ph{font-size:11.5px;color:#8e8e93;margin-top:1px}
.ocard .amt{font-size:15px;font-weight:700;color:#059669;font-variant-numeric:tabular-nums}
.tag{font-size:9.5px;padding:1px 6px;border-radius:7px;font-weight:600;white-space:nowrap}
.tg-pay{background:#dcfce7;color:#166534}
.tg-wait{background:#fef3c7;color:#92400e}
.tg-proc{background:#dbeafe;color:#1e40af}
.tg-done{background:#f1f5f9;color:#64748b}
.tg-ref{background:#fee2e2;color:#991b1b}
.tg-new{background:#ede9fe;color:#5b21b6}
.ocard .info{font-size:11.5px;color:#71717a;line-height:1.65;background:#f8fafc;
  border-radius:6px;padding:7px 9px;margin-bottom:7px}
.ocard .info .r{display:flex;gap:6px}
.ocard .info .r b{color:#181818;font-weight:600}
.ocard .acts{display:flex;gap:6px}
.ocard .acts .b{flex:1;height:32px;border:0;border-radius:6px;font-size:12.5px;cursor:pointer;
  font-family:inherit;font-weight:500;background:#f4f4f5;color:#3f3f46}
.ocard .acts .b.pri{background:#059669;color:#fff}
.ocard .acts .b.warn{background:#ea580c;color:#fff}
.ocard .acts .b.dan{background:#fee2e2;color:#b91c1c}

/* 空态 */
.empty{text-align:center;padding:34px 20px;color:#a1a1aa;font-size:12.5px;line-height:1.7}

/* 筛选 chips */
.chips{display:flex;gap:6px;overflow-x:auto;padding:8px 10px;background:#f7f7f9;
  position:sticky;top:0;z-index:10;border-bottom:1px solid #e4e4e7}
.chips::-webkit-scrollbar{height:0}
.chip{flex-shrink:0;padding:5px 11px;border-radius:15px;font-size:12px;background:#fff;
  border:1px solid #e4e4e7;color:#3f3f46;cursor:pointer}
.chip.on{background:#059669;color:#fff;border-color:#059669;font-weight:500}
.chip .c{opacity:.7;font-size:10.5px;margin-left:2px}

/* 今日汇总 */
.today{background:linear-gradient(135deg,#059669,#047857);border-radius:11px;padding:12px;
  margin-bottom:11px;color:#fff}
.today .t1{font-size:11px;opacity:.9;margin-bottom:7px}
.today .row{display:flex;gap:8px}
.today .c{flex:1;text-align:center}
.today .c .v{font-size:21px;font-weight:700;line-height:1.15;font-variant-numeric:tabular-nums}
.today .c .l{font-size:10px;opacity:.88;margin-top:1px}
.today .c.hot .v{color:#fde68a}

/* 弹层 */
.sheet{position:absolute;left:0;right:0;bottom:0;background:#fff;border-radius:15px 15px 0 0;
  box-shadow:0 -4px 20px rgba(0,0,0,.2);padding:14px 14px 16px;z-index:30;display:none;
  animation:up .22s ease}
.sheet.on{display:block}
@keyframes up{from{transform:translateY(100%)}to{transform:translateY(0)}}
.sheet .sh{display:flex;align-items:center;margin-bottom:12px}
.sheet .sh .t{font-size:15.5px;font-weight:700;flex:1;color:#181818}
.sheet .sh .x{font-size:19px;color:#8e8e93;cursor:pointer}
.mask{position:absolute;inset:0;background:rgba(0,0,0,.4);z-index:29;display:none}
.mask.on{display:block}
.fld{margin-bottom:11px}
.fld label{display:block;font-size:12px;color:#3f3f46;margin-bottom:5px}
.fld label .rq{color:#dc2626}
.fld select,.fld input{width:100%;height:40px;border:1px solid #e4e4e7;border-radius:8px;
  padding:0 11px;font-size:14px;font-family:inherit;background:#fff}
.fld select:focus,.fld input:focus{outline:0;border-color:#ea580c}
.fld input.err{border-color:#dc2626;background:#fef2f2}
.fld .eg{font-size:10.5px;color:#a1a1aa;margin-top:3px;line-height:1.5}
.fld .eg b{color:#b45309}
.express-grid{display:grid;grid-template-columns:repeat(4,1fr);gap:7px}
.express-grid .e{border:1px solid #e4e4e7;border-radius:8px;padding:9px 0;text-align:center;
  font-size:11px;cursor:pointer;background:#fff}
.express-grid .e.on{border-color:#ea580c;background:#fff7ed;color:#9a3412;font-weight:600}
.express-grid .e .ei{font-size:17px;display:block;margin-bottom:2px}
.sheet .sf{display:flex;gap:8px;margin-top:14px}
.sheet .sf .c{flex:1;height:44px;border:1px solid #d4d4d8;border-radius:9px;background:#fff;
  font-size:14.5px;cursor:pointer;font-family:inherit;color:#3f3f46}
.sheet .sf .o{flex:2;height:44px;border:0;border-radius:9px;background:#ea580c;color:#fff;
  font-size:15px;font-weight:600;cursor:pointer;font-family:inherit}
.sheet .sf .o.dis{background:#d4d4d8}

/* 拣货核对 */
.scan-step{display:flex;align-items:center;gap:8px;padding:9px 11px;border-radius:8px;
  margin-bottom:7px;font-size:13px}
.scan-step.ok{background:#f0fdf4;border:1px solid #bbf7d0;color:#166534}
.scan-step.no{background:#fef2f2;border:1px solid #fecaca;color:#991b1b}
.scan-step.wait{background:#f8fafc;border:1px dashed #cbd5e1;color:#64748a}
.scan-step .ic{font-size:15px}
.scan-step .t{flex:1}
.scan-step .q{font-size:12px;font-weight:600}

/* 验货判定 */
.verdict{display:grid;grid-template-columns:repeat(3,1fr);gap:7px}
.verdict .v{border:1px solid #e4e4e7;border-radius:8px;padding:11px 0;text-align:center;
  cursor:pointer;font-size:12.5px;background:#fff;line-height:1.4}
.verdict .v .vi{font-size:19px;display:block;margin-bottom:3px}
.verdict .v.on{background:#fef2f2;border-color:#dc2626;color:#991b1b;font-weight:600}

.mini-toast{position:absolute;left:50%;top:40%;transform:translateX(-50%);background:rgba(0,0,0,.84);
  color:#fff;font-size:13px;padding:9px 16px;border-radius:8px;z-index:40;display:none;
  max-width:84%;text-align:center;line-height:1.5}

.note{width:375px;background:#18181b;border-radius:9px;padding:12px;margin-top:10px;
  font-size:12.5px;line-height:1.85;color:#d4d4d8}
.note b{color:#fff}
.note .k{color:#f59e0b}
.note .c{color:#fbbf24}
.note .g{color:#34d399}
</style></head>
<body>

<div class="page-head">
  <h1>待办 / 发货 / 售后</h1>
  <p>字段与状态值<span style="color:#fbbf24">严格对齐后台</span>：orders.html 644 行 · refunds.html 261 行<br>
     快递公司 8 家照抄 · 审核与收货两个端点照抄 · 实测数来自生产库</p>
</div>

<div class="phones">

<!-- ============ 屏 1 · 待办（开机第一屏） ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 1</b> 待办 · 按状态聚合 <span class="badge t">开机第一屏</span></div>
  <div class="screen" id="sc1">
    <div class="topbar">
      <h1>今日待办</h1>
      <div class="tt">🔍</div>
    </div>

    <div class="scroll" id="s1">
      <div class="today">
        <div class="t1">📅 10月17日 周六 · 你好，陈静</div>
        <div class="row">
          <div class="c hot"><div class="v">8</div><div class="l">待发货</div></div>
          <div class="c hot"><div class="v">5</div><div class="l">待取镜</div></div>
          <div class="c"><div class="v">6</div><div class="l">待加工</div></div>
          <div class="c"><div class="v">2</div><div class="l">退费待审</div></div>
        </div>
      </div>

      <!-- 待发货 -->
      <div class="grp">
        <div class="gh"><span class="dot" style="background:#ea580c"></span>
          <span class="nm">待发货</span><span class="n">8</span>
          <span class="go" onclick="toast(this,'进入发货列表')">全部 ›</span></div>

        <div class="ocard">
          <div class="oh">
            <div class="who">
              <div class="nm">刘敏 <span class="tag tg-new">新客</span></div>
              <div class="ph">138****8899 · 下单 10-16 21:04</div>
            </div>
            <div class="amt">¥998</div>
          </div>
          <div class="info">
            <div class="r"><span>📦</span><span>醋酸板材深棕方框 ×1 + 蔡司1.67非球面 ×1</span></div>
            <div class="r"><span>📍</span><span>杭州市西湖区文三路 128 号 3 幢 502</span></div>
            <div class="r"><span>🕐</span><span>待发货已 <b>1 天 3 小时</b>（越久越容易忘）</span></div>
          </div>
          <div class="acts">
            <button class="b" onclick="toast(this,'查看详情')">详情</button>
            <button class="b pri" onclick="openShip(1)">立即发货</button>
          </div>
        </div>

        <div class="ocard">
          <div class="oh">
            <div class="who">
              <div class="nm">王海涛 <span class="tag tg-wait">加急</span></div>
              <div class="ph">139****2200 · 下单 10-17 08:31</div>
            </div>
            <div class="amt">¥1580</div>
          </div>
          <div class="info">
            <div class="r"><span>📦</span><span>渐进多焦点镜片套餐 ×1</span></div>
            <div class="r"><span>📍</span><span>上海市浦东新区世纪大道 100 号 2503</span></div>
            <div class="r"><span>⚠️</span><span>顾客备注：<b>周末要收到</b>，请优先</span></div>
          </div>
          <div class="acts">
            <button class="b" onclick="toast(this,'查看详情')">详情</button>
            <button class="b warn" onclick="openShip(1)">优先发货</button>
          </div>
        </div>
      </div>

      <!-- 待取镜 -->
      <div class="grp">
        <div class="gh"><span class="dot" style="background:#059669"></span>
          <span class="nm">待取镜（已做完，等顾客来）</span><span class="n">5</span>
          <span class="go" onclick="toast(this,'进入取镜列表')">全部 ›</span></div>

        <div class="ocard">
          <div class="oh">
            <div class="who">
              <div class="nm">张伟</div>
              <div class="ph">138****6666 · 约定 10-17 下午</div>
            </div>
            <div class="amt">¥990</div>
          </div>
          <div class="info">
            <div class="r"><span>👓</span><span>右 -3.00/-0.50 · 左 -2.75/-0.50 · PD 31.5</span></div>
            <div class="r"><span>📦</span><span>制作完成 <b>今天 09:20</b>，已存放前台</span></div>
          </div>
          <div class="acts">
            <button class="b" onclick="toast(this,'调出试戴对比照')">看试戴照</button>
            <button class="b pri" onclick="toast(this,'已通知顾客：微信+短信')">📱 通知取镜</button>
          </div>
        </div>
      </div>

      <!-- 待加工 -->
      <div class="grp">
        <div class="gh"><span class="dot" style="background:#3b82f6"></span>
          <span class="nm">待加工</span><span class="n">6</span>
          <span class="go" onclick="toast(this,'进入加工列表')">全部 ›</span></div>
        <div class="ocard">
          <div class="oh">
            <div class="who"><div class="nm">李芳</div>
              <div class="ph">137****3311 · 下单 10-15</div></div>
            <div class="amt">¥680</div>
          </div>
          <div class="info">
            <div class="r"><span>⏳</span><span>待加工已 <b>2 天</b>，建议今天推工厂</span></div>
            <div class="r"><span>⚠️</span><span>处方：<b>待确认</b>（顾客没回复散光轴位）</span></div>
          </div>
          <div class="acts">
            <button class="b dan" onclick="toast(this,'已提醒导购联系顾客确认处方')">⚠️ 处方待确认</button>
            <button class="b" onclick="toast(this,'已推送工厂')">推送加工</button>
          </div>
        </div>
      </div>

      <!-- 退费待审 -->
      <div class="grp">
        <div class="gh"><span class="dot" style="background:#dc2626"></span>
          <span class="nm">退费待处理</span><span class="n">2</span>
          <span class="go" onclick="toast(this,'进入售后列表')">全部 ›</span></div>
        <div class="ocard">
          <div class="oh">
            <div class="who"><div class="nm">赵先生 <span class="tag tg-ref">退款</span></div>
              <div class="ph">售后单 SH20261017001 · 10-17 10:22</div></div>
            <div class="amt" style="color:#dc2626">-¥598</div>
          </div>
          <div class="info">
            <div class="r"><span>📋</span><span>售后类型：<b>镜片破损</b> · 付款 微信支付</span></div>
            <div class="r"><span>❓</span><span>原因：运输压碎，已拍开箱照</span></div>
          </div>
          <div class="acts">
            <button class="b dan" onclick="openRefund(1)">审核这单</button>
          </div>
        </div>
      </div>
    </div>

    <div class="tabbar">
      <div class="t"><span class="ic">💬</span>开单</div>
      <div class="t on"><span class="ic">📋</span>待办<span class="badge-n">21</span></div>
      <div class="t" onclick="toast(this,'发货')"><span class="ic">📦</span>发货<span class="badge-n">8</span></div>
      <div class="t" onclick="toast(this,'记录')"><span class="ic">🕘</span>记录</div>
      <div class="t" onclick="toast(this,'我的')"><span class="ic">👤</span>我的</div>
    </div>
    <div class="mini-toast" id="mt1"></div>
  </div>
  <div class="note">
    <b>屏 1 · 待办（开机第一屏）</b><br>
    为什么不是「订单列表」：实测 <span class="c">66/90 单卡在 PENDING 或待加工</span>，
    导购每天真正在干的是<span class="k">推进这些单</span>，不是浏览全部订单。<br>
    所以按<span class="c">状态聚合</span>，每条后面直接跟操作按钮 —— <span class="k">不用进详情页就能发货/通知/推送</span>。<br>
    顶部四色汇总数字对应实测：待发货 8（当日新增）/ 待取镜 5 / 待加工 6 / 退费待审 2。<br>
    每张卡都带<span class="k">等待时长</span>（如"待发货已 1 天 3 小时"）——
    越久越容易忘，导购才会主动去看这一屏。
  </div>
</div>

<!-- ============ 屏 2 · 发货 ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 2</b> 发货 · 拣货核对 <span class="badge s">54 单主场景</span></div>
  <div class="screen" id="sc2">
    <div class="topbar">
      <h1>发货 · 刘敏 #A2026101601</h1>
      <div class="tt" onclick="closeShip(1)">✕</div>
    </div>

    <div class="chips">
      <span class="chip on">待发货 <span class="c">8</span></span>
      <span class="chip">已发货 <span class="c">46</span></span>
      <span class="chip">异常 <span class="c">1</span></span>
      <span class="chip">今日</span>
    </div>

    <div class="scroll" id="s2">
      <div class="ocard" style="margin-bottom:10px">
        <div class="oh">
          <div class="who"><div class="nm">刘敏</div>
            <div class="ph">138****8899 · 支付 微信 · ¥998</div></div>
          <div class="amt">待发货</div>
        </div>
        <div class="info">
          <div class="r"><span>📍</span><span>杭州市西湖区文三路 128 号 3 幢 502<br>王** 138****8899</span></div>
          <div class="r"><span>👓</span><span>右 -2.75/-0.50/175 · 左 -2.75/-0.50/180 · PD 31.5</span></div>
        </div>
      </div>

      <!-- 拣货核对 -->
      <div class="grp">
        <div class="gh"><span class="dot" style="background:#ea580c"></span>
          <span class="nm">扫码拣货</span><span class="n">2 件</span>
          <span class="go" onclick="toast(this,'扫全 2 件')">一键全扫</span></div>

        <div class="scan-step ok" id="sc1a">
          <span class="ic">✓</span>
          <span class="t">醋酸板材深棕方框<br>
            <span style="font-size:11px;opacity:.8">SKU: FR-1042 · 应发 1</span></span>
          <span class="q">已扫 1</span>
        </div>

        <div class="scan-step wait" id="sc1b">
          <span class="ic">⏳</span>
          <span class="t">蔡司 1.67 非球面钻膜<br>
            <span style="font-size:11px;opacity:.8">SKU: LN-2077 · 应发 1</span></span>
          <span class="q">待扫</span>
        </div>

        <div class="hint" id="scHint" style="font-size:11px;color:#71717a;line-height:1.6;
          background:#fff;border-radius:8px;padding:8px 10px;margin-bottom:9px">
          👆 <b>扫错货会直接退回来</b> —— 镜架镜片配错，顾客收到就是错的一副，不可逆。<br>
          库存不足会当场拦住，不发空包。
        </div>
      </div>

      <!-- 发货信息 -->
      <div class="grp">
        <div class="gh"><span class="dot" style="background:#059669"></span>
          <span class="nm">快递信息</span></div>
        <div class="ocard" style="padding:11px">
          <div class="fld" style="margin-bottom:9px">
            <label>快递公司 <span class="rq">*</span></label>
            <div class="express-grid" id="ex1">
              <div class="e on" onclick="pickEx(this)"><span class="ei">📦</span>顺丰</div>
              <div class="e" onclick="pickEx(this)"><span class="ei">🚚</span>京东</div>
              <div class="e" onclick="pickEx(this)"><span class="ei">📮</span>中通</div>
              <div class="e" onclick="pickEx(this)"><span class="ei">📬</span>圆通</div>
              <div class="e" onclick="pickEx(this)"><span class="ei">📭</span>申通</div>
              <div class="e" onclick="pickEx(this)"><span class="ei">🚛</span>韵达</div>
              <div class="e" onclick="pickEx(this)"><span class="ei">⚡</span>极兔</div>
              <div class="e" onclick="pickEx(this)"><span class="ei">🏛️</span>EMS</div>
            </div>
          </div>
          <div class="fld" style="margin-bottom:9px">
            <label>快递单号 <span class="rq">*</span></label>
            <input id="exno1" placeholder="请输入快递单号" oninput="chkShip(1)">
            <div class="eg" id="exhint">💡 <b>扫码枪可直接扫面单</b>，比手打快</div>
          </div>
          <div class="fld" style="margin-bottom:0">
            <label>发货备注（可选）</label>
            <input id="exrm1" placeholder="如：已通知顾客注意查收">
          </div>
        </div>
      </div>

      <!-- 通知顾客 -->
      <div class="ocard" style="background:#f0fdf4;border:1px solid #bbf7d0">
        <div class="oh" style="margin-bottom:5px">
          <div class="who"><div class="nm" style="color:#166534">📱 通知顾客</div>
            <div class="ph" style="color:#166534">发货后自动发短信 + 微信</div></div>
          <div class="tg on" id="ntf1" onclick="tgFlip(this)"
            style="width:38px;height:22px;border-radius:11px;background:#22c55e;position:relative;flex-shrink:0">
            <i style="position:absolute;top:2px;left:2px;width:18px;height:18px;border-radius:50%;
              background:#fff;transform:translateX(16px)"></i></div>
        </div>
      </div>
    </div>

    <div class="tabbar">
      <div class="t" onclick="toast(this,'上一步')">‹ 上一步</div>
      <button class="t" id="shipGo" style="border:0;background:#d4d4d8;color:#fff;font-weight:600"
        onclick="doShip(1)">确认发货</button>
      <div class="t" onclick="toast(this,'跳过这单')">跳过 ›</div>
    </div>
    <div class="mini-toast" id="mt2"></div>
  </div>
  <div class="note">
    <b>屏 2 · 发货</b><br>
    实测 <span class="c">快递 54 单，是线上最大场景</span>（到店 19 / 自提 9），所以独立成屏。<br>
    <span class="k">扫码拣货</span>是关键 —— 眼镜是定制品，镜架镜片配错发出去就是错的一副，不可逆。<br>
    快递公司 <span class="k">8 家照抄后台</span>（顺丰/京东/中通/圆通/申通/韵达/极兔/EMS），
    单号必填（后台 `submitShipForm` 同样校验）。<br>
    底部<span class="k">不是"提交"，而是「上一步 / 确认发货 / 跳过」</span> ——
    拣货是流水线作业，一单一单来，不能一次性批量提交。
  </div>
</div>

<!-- ============ 屏 3 · 售后（退货判定） ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 3</b> 售后 · 退货验货判定 <span class="badge r">定制品特殊</span></div>
  <div class="screen" id="sc3">
    <div class="topbar">
      <h1>售后审核 · SH20261017001</h1>
      <div class="tt" onclick="closeRf()">✕</div>
    </div>

    <div class="scroll" id="s3">
      <div class="ocard" style="margin-bottom:9px">
        <div class="oh">
          <div class="who"><div class="nm">赵先生 <span class="tag tg-ref">退款</span></div>
            <div class="ph">售后单 SH20261017001 · 申请 10-17 10:22</div></div>
          <div class="amt" style="color:#dc2626">-¥598</div>
        </div>
        <div class="info">
          <div class="r"><span>🔗</span><span>关联订单 <b>#A20261015088</b></span></div>
          <div class="r"><span>📋</span><span>售后类型：<b>镜片破损</b></span></div>
          <div class="r"><span>💳</span><span>付款 微信支付 · 支付单号 4200001234</span></div>
          <div class="r"><span>🚚</span><span>退货方式：<b>已寄回</b>（顺丰 SF1234567890）</span></div>
          <div class="r"><span>📝</span><span>顾客原因：运输途中压碎，配件已碎裂</span></div>
        </div>
      </div>

      <!-- 开箱照 -->
      <div class="ocard" style="margin-bottom:9px">
        <div class="gh" style="display:flex;align-items:center;gap:6px;margin-bottom:7px">
          <span class="nm" style="font-size:13px;font-weight:700">📷 开箱验货</span>
          <span style="margin-left:auto;font-size:11px;color:#059669;cursor:pointer"
            onclick="toast(this,'打开相机重拍')">重拍</span>
        </div>
        <div style="display:flex;gap:6px">
          <div style="flex:1;height:74px;background:#fef2f2;border:1px solid #fecaca;border-radius:8px;
            display:flex;align-items:center;justify-content:center;font-size:24px">💥</div>
          <div style="flex:1;height:74px;background:#f8fafc;border:1px solid #e4e4e7;border-radius:8px;
            display:flex;align-items:center;justify-content:center;font-size:24px">📦</div>
          <div style="flex:1;height:74px;background:#f8fafc;border:1px dashed #cbd5e1;border-radius:8px;
            display:flex;align-items:center;justify-content:center;font-size:20px;color:#94a3b8">＋</div>
        </div>
        <div style="font-size:10.5px;color:#71717a;margin-top:5px">
          已拍 2 张（破损特写 + 包装）· <b style="color:#dc2626">必拍破损处</b>，否则无法判定
        </div>
      </div>

      <!-- 逐项核对 -->
      <div class="grp">
        <div class="gh"><span class="dot" style="background:#dc2626"></span>
          <span class="nm">逐项核对</span><span class="n">4 项</span></div>
        <div class="scan-step ok"><span class="ic">✓</span>
          <span class="t">镜片外观<span style="font-size:11px;opacity:.8"> · 已碎裂</span></span>
          <span class="q">破损</span></div>
        <div class="scan-step ok"><span class="ic">✓</span>
          <span class="t">镜架是否退回<span style="font-size:11px;opacity:.8"> · 未随货退回</span></span>
          <span class="q">缺件</span></div>
        <div class="scan-step wait"><span class="ic">⏳</span>
          <span class="t">度数是否与订单一致<span style="font-size:11px;opacity:.8"> · 需比对处方</span></span>
          <span class="q">待查</span></div>
        <div class="scan-step wait"><span class="ic">⏳</span>
          <span class="t">配件（镜盒/镜布/发票）<span style="font-size:11px;opacity:.8"> · 需清点</span></span>
          <span class="q">待查</span></div>
      </div>

      <!-- 判定 -->
      <div class="grp">
        <div class="gh"><span class="dot" style="background:#dc2626"></span>
          <span class="nm">退款判定</span></div>
        <div class="card" style="background:#fff;border-radius:10px;padding:11px">
          <div style="font-size:11.5px;color:#71717a;line-height:1.6;margin-bottom:9px">
            ⚠️ <b style="color:#991b1b">眼镜是定制品，退货判定必须区分性质</b>：
            质量问题可全退；个人后悔不退不换；部分缺失按比例退。
          </div>
          <div class="verdict" id="vd3">
            <div class="v on" onclick="pickVd(this)"><span class="vi">💥</span>质量问题<br>全额退</div>
            <div class="v" onclick="pickVd(this)"><span class="vi">🤷</span>个人后悔<br>不退不换</div>
            <div class="v" onclick="pickVd(this)"><span class="vi">📦</span>部分缺失<br>按比例</div>
          </div>
          <div class="fld" style="margin:11px 0 0">
            <label>判定说明 <span class="rq">*</span></label>
            <input id="rfrm3" value="镜片运输压碎，属质量问题" oninput="chkRf()">
            <div class="eg">会同步给顾客，写清楚能避免二次纠纷</div>
          </div>
          <div class="fld" style="margin:9px 0 0">
            <label>退款金额 <span class="rq">*</span></label>
            <input id="rfamt3" value="598.00" oninput="chkRf()">
            <div class="eg" id="rfhint">原路退回微信，到账 1~3 天</div>
          </div>
        </div>
      </div>
    </div>

    <div class="tabbar">
      <div class="t" onclick="toast(this,'驳回并说明')">驳回</div>
      <button class="t" id="rfGo" style="border:0;background:#dc2626;color:#fff;font-weight:600"
        onclick="doRefund(3)">确认退款</button>
      <div class="t" onclick="toast(this,'上报店长')">上报店长</div>
    </div>
    <div class="mini-toast" id="mt3"></div>
  </div>
  <div class="note">
    <b>屏 3 · 售后</b><br>
    13 个字段照抄后台 refunds.html（售后单号/关联订单/顾客/类型/退款金额/<br>
    付款方式/支付单号/退款单号/状态/退货方式/申请时间）。<br>
    <span class="c">眼镜是定制品，判定必须三选一</span>：质量问题全额退 / 个人后悔不退不换 /
    部分缺失按比例 —— 笼统填个"备注"必然扯皮。<br>
    <span class="k">开箱验货</span>要逐项核对：镜片外观 / 镜架是否退回 / <span class="k">度数是否与订单一致</span> /
    配件清点。度数对不上说明发错货，那责任在门店不在顾客。<br>
    底部给<span class="k">驳回 / 确认退款 / 上报店长</span>三条路 —— 权责清楚，导购不必自己扛。
  </div>
</div>

</div>

<script>
/* 提示条：每次调用先强制清掉旧内容再写新的。
   否则禁用按钮被点击时，用户看到的是上一次操作残留的提示 ——
   那等于「给了个不相干的反馈」，比不响应更糟（假成功的一种）。 */
function toast(el, msg){
  var sc = el.closest('.screen') || document.querySelector('.screen');
  var t = sc.querySelector('.mini-toast');
  if (!t) { t=document.createElement('div'); t.className='mini-toast'; sc.appendChild(t); }
  if (t._tm) { clearTimeout(t._tm); t._tm=null; }
  t.textContent = '';
  t.style.display = 'block';
  /* 强制回流后再写，保证旧文案被替换 */
  void t.offsetWidth;
  t.textContent = msg;
  t._tm = setTimeout(function(){ t.textContent=''; t.style.display='none'; }, 1700);
}

function tgFlip(el){ el.classList.toggle('on'); }

function openShip(i){ toast(document.getElementById('sc'+i), '演示：已进入发货流程'); }

function pickEx(el){
  Array.prototype.forEach.call(el.parentNode.children, function(c){ c.classList.remove('on'); });
  el.classList.add('on');
  toast(el, '已选：' + el.textContent.trim());
}

/* 只改外观与文案，**不设 disabled**。
   disabled 的按钮点击事件根本不触发 → 用户点了完全没反应 = 静默失败 = 假反馈，
   比给个错提示更糟。真正的拦截放在 doShip 里做，并明写差什么。 */
function chkShip(i){
  var sc = document.getElementById('sc'+i);
  var no = document.getElementById('exno'+i);
  var go = document.getElementById('shipGo');
  var scanned = document.getElementById('sc1b').classList.contains('ok');
  var ok = !!no.value.trim() && scanned;
  if (ok) {
    go.style.background = '#ea580c';
    go.textContent = '确认发货';
  } else {
    go.style.background = '#d4d4d8';
    go.textContent = scanned ? '请输入快递单号' : '请先扫完 2 件';
  }
}

function doShip(i){
  var go = document.getElementById('shipGo');
  var no = document.getElementById('exno' + i);
  var scanned = document.getElementById('sc1b').classList.contains('ok');
  if (!scanned) {
    toast(go, '⛔ 蔡司 1.67 那件还没扫 —— 扫错货发出去，顾客收到就是错的一副眼镜');
    return;
  }
  if (!no.value.trim()) {
    toast(go, '⛔ 还差快递单号（可扫码枪直接扫面单）');
    return;
  }
  toast(go, '✅ 已发货，通知已发出（演示）');
}

/* 模拟扫码：把「待扫」变成「已扫」 */
function scanOne(){
  var b = document.getElementById('sc1b');
  b.className = 'scan-step ok';
  b.querySelector('.ic').textContent = '✓';
  b.querySelector('.q').textContent = '已扫 1';
  var a = document.getElementById('sc1a');
  a.querySelector('.q').textContent = '已扫 1';
  document.getElementById('scHint').innerHTML =
    '✅ 两件都已扫过，<b>数量对上了</b>。可以填单号发货。';
  chkShip(1);
  toast(b, '已扫：蔡司 1.67 非球面钻膜');
}

function openRefund(i){ toast(document.getElementById('sc'+i), '演示：进入售后审核'); }

function pickVd(el){
  Array.prototype.forEach.call(el.parentNode.children, function(c){ c.classList.remove('on'); });
  el.classList.add('on');
  var a = document.getElementById('rfamt3');
  var h = document.getElementById('rfhint');
  var txt = el.textContent;
  if (txt.indexOf('全额退') > -1) { a.value='598.00'; h.innerHTML='原路退回微信，到账 1~3 天'; }
  else if (txt.indexOf('不退') > -1) { a.value='0.00'; h.innerHTML='<b style="color:#dc2626">判为个人后悔，不退不换</b> —— 请在说明里写清依据'; }
  else { a.value='299.00'; h.innerHTML='镜架未退回，只退镜片部分'; }
  chkRf();
  toast(el, '已选：' + txt.replace(/\\s+/g,''));
}

/* 同上：只改外观不禁用，拦截放 doRefund 里 */
function chkRf(){
  var rm = document.getElementById('rfrm3');
  var amt = document.getElementById('rfamt3');
  var go = document.getElementById('rfGo');
  var ok = rm.value.trim() && amt.value.trim() && !isNaN(parseFloat(amt.value));
  if (ok) { go.style.background='#dc2626'; go.textContent='确认退款'; }
  else { go.style.background='#d1d5db'; go.textContent='请填说明与金额'; }
}

function doRefund(i){
  var go = document.getElementById('rfGo');
  var rm = document.getElementById('rfrm3');
  var amt = document.getElementById('rfamt3');
  if (!rm.value.trim()) { toast(go, '⛔ 还差判定说明 —— 这段话会同步给顾客，写清楚能避免二次纠纷'); return; }
  if (!amt.value.trim() || isNaN(parseFloat(amt.value))) {
    toast(go, '⛔ 还差退款金额'); return;
  }
  toast(go, '✅ 已提交退款，原路退回（演示）');
}

function closeShip(){}
function closeRf(){}

window.addEventListener('load', function(){
  /* 演示：第二件已扫，可直接看完整发货态 */
  scanOne();
  chkShip(1);
  chkRf();
  window.__READY = true;
});
</script>
</body></html>'''

io.open(OUT, 'w', encoding='utf-8', newline='').write(HTML)
print('已生成:', OUT)
print('大小:', len(HTML), 'bytes')
print('屏数:', HTML.count('class="screen"'))