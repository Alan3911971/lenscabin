# -*- coding: utf-8 -*-
"""
生成「加工」屏设计稿 —— 按用户拍板的规则：
  「加工只有不要的不线上，其它需要加工的都要加上」
  → **只要订单含镜片就要进加工流程，不管快递/到店/自提**

判定依据（生产库实查 2026-10-17）：
  lc_merchant_product 有 `need_processing` 字段，但 15 个商品**全是空的**（0/15 有值）——
  字段设计了没用上。可判定依据是 `type` + `lens_refractive_index`：
    LENS（2 个：1.74超薄近视镜片 / 1.56变色镜片）+ 折射率有值
    FINISHED 套餐A（成镜，含镜片 → 需加工）
    FRAME 镜架、护理液等成品 → 不需加工
  实测 type 分布：NULL 10 / FRAME 2 / LENS 2 / FINISHED 1

加工状态（本设计只认这 5 个，后台 orders.html 的 processingStatus 筛选值）：
  PRESCRIPTION_PENDING 待确认处方 → PENDING 待加工 → PROCESSING 加工中
  → QC 质检完成 → READY 待取货
"""
import io, os

BASE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(BASE, '_design_app_proc.html')

HTML = u'''<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>LensCabin 店员端 App · 加工（按含镜片判定）</title>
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
.badge.p{background:#3b82f6;color:#fff}
.badge.k{background:#059669;color:#fff}
.screen{width:375px;height:812px;background:#f2f2f7;border-radius:28px;overflow:hidden;position:relative;
  box-shadow:0 12px 40px rgba(0,0,0,.5);border:8px solid #27272a}

.topbar{position:absolute;top:0;left:0;right:0;height:52px;background:#f7f7f9;
  border-bottom:1px solid #dcdce0;display:flex;align-items:center;padding:0 12px;z-index:20}
.topbar h1{font-size:16px;font-weight:600;flex:1;color:#181818}
.topbar .tt{font-size:19px;color:#8e8e93;cursor:pointer}

.chips{display:flex;gap:6px;overflow-x:auto;padding:8px 10px;background:#f7f7f9;
  position:absolute;top:52px;left:0;right:0;z-index:15;border-bottom:1px solid #e4e4e7}
.chips::-webkit-scrollbar{height:0}
.chip{flex-shrink:0;padding:5px 11px;border-radius:15px;font-size:12px;background:#fff;
  border:1px solid #e4e4e7;color:#3f3f46;cursor:pointer}
.chip.on{background:#3b82f6;color:#fff;border-color:#3b82f6;font-weight:500}
.chip .c{opacity:.8;font-size:10.5px;margin-left:2px}

.scroll{position:absolute;top:96px;left:0;right:0;bottom:56px;overflow-y:auto;padding:10px 10px 6px}
.scroll::-webkit-scrollbar{width:0}

.tabbar{position:absolute;bottom:0;left:0;right:0;height:56px;background:#f7f7f9;
  border-top:1px solid #dcdce0;display:flex}
.tabbar .t{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:2px;
  font-size:10px;color:#8e8e93;cursor:pointer}
.tabbar .t .ic{font-size:19px;line-height:1}
.tabbar .t.on{color:#3b82f6;font-weight:600}

/* 判定条：一眼看出这单要不要加工 */
.judge{background:linear-gradient(140deg,#1d4ed8,#1e40af);border-radius:11px;padding:11px 12px;
  margin-bottom:10px;color:#fff}
.judge .t1{font-size:12px;font-weight:700;display:flex;align-items:center;gap:5px;margin-bottom:7px}
.judge .rule{font-size:10.5px;line-height:1.65;background:rgba(255,255,255,.14);border-radius:7px;
  padding:7px 9px}
.judge .rule b{color:#fde68a}
.judge .cnt{display:flex;gap:8px;margin-top:9px}
.judge .cnt .c{flex:1;text-align:center;background:rgba(255,255,255,.13);border-radius:7px;padding:6px 3px}
.judge .cnt .c .v{font-size:17px;font-weight:700;font-variant-numeric:tabular-nums}
.judge .cnt .c .l{font-size:9.5px;opacity:.88}

/* 加工卡 */
.pc{background:#fff;border-radius:10px;padding:10px 11px;margin-bottom:8px;
  box-shadow:0 1px 2px rgba(0,0,0,.04)}
.pc .ph{display:flex;align-items:flex-start;gap:7px;margin-bottom:7px}
.pc .who{flex:1;min-width:0}
.pc .who .nm{font-size:14px;font-weight:600;color:#181818;display:flex;align-items:center;gap:5px}
.pc .who .sub{font-size:11px;color:#8e8e93;margin-top:1px}
.pc .why{background:#eff6ff;border:1px solid #bfdbfe;border-radius:7px;padding:7px 9px;
  font-size:11px;color:#1e40af;line-height:1.6;margin-bottom:7px}
.pc .why b{color:#1e3a8a}
.pc .rx{font-size:11.5px;color:#3f3f46;background:#f8fafc;border-radius:6px;padding:7px 9px;
  margin-bottom:7px;line-height:1.6}
.pc .rx .t{font-size:10px;color:#8e8e93;margin-bottom:3px}
.pc .rx .eyes{display:flex;gap:7px}
.pc .rx .eye{flex:1}
.pc .rx .eye .el{font-size:9.5px;color:#8e8e93}
.pc .rx .eye .ev{font-size:12px;font-weight:600;color:#181818;font-variant-numeric:tabular-nums}
.pc .rx .eye .ev.miss{color:#dc2626;font-weight:500}
.pc .rx .pd{font-size:10.5px;color:#8e8e93;margin-top:4px}

/* 加工步骤条 */
.steps{display:flex;align-items:center;margin:7px 0 8px}
.steps .s{flex:1;display:flex;flex-direction:column;align-items:center;gap:3px;position:relative}
.steps .s .d{width:19px;height:19px;border-radius:50%;background:#e4e4e7;color:#71717a;
  display:flex;align-items:center;justify-content:center;font-size:10px;font-weight:700;z-index:2}
.steps .s .t{font-size:9px;color:#8e8e93;text-align:center;line-height:1.3}
.steps .s.done .d{background:#059669;color:#fff}
.steps .s.done .t{color:#166534;font-weight:600}
.steps .s.now .d{background:#3b82f6;color:#fff;box-shadow:0 0 0 3px #bfdbfe}
.steps .s.now .t{color:#1e40af;font-weight:700}
.steps .s.err .d{background:#dc2626;color:#fff}
.steps .s.err .t{color:#b91c1c;font-weight:600}
.steps .s::before{content:'';position:absolute;top:9px;left:-50%;width:100%;height:2px;
  background:#e4e4e7;z-index:1}
.steps .s:first-child::before{display:none}
.steps .s.done::before{background:#059669}

.pc .acts{display:flex;gap:6px}
.pc .acts .b{flex:1;height:31px;border:0;border-radius:6px;font-size:12px;cursor:pointer;
  font-family:inherit;background:#f4f4f5;color:#3f3f46;font-weight:500}
.pc .acts .b.pri{background:#3b82f6;color:#fff}
.pc .acts .b.grn{background:#059669;color:#fff}
.pc .acts .b.dan{background:#fee2e2;color:#b91c1c}

.tag{font-size:9.5px;padding:1px 6px;border-radius:7px;font-weight:600;white-space:nowrap}
.tg-ship{background:#dbeafe;color:#1e40af}
.tg-store{background:#dcfce7;color:#166534}
.tg-self{background:#fef3c7;color:#92400e}
.tg-err{background:#fee2e2;color:#991b1b}
.tg-wait{background:#f1f5f9;color:#64748b}

/* 不进加工的：明确排除理由 */
.skip{background:#fff;border-radius:10px;padding:10px 11px;margin-bottom:8px;
  box-shadow:0 1px 2px rgba(0,0,0,.04);opacity:.9}
.skip .ph{display:flex;align-items:flex-start;gap:7px}
.skip .who .nm{font-size:14px;font-weight:600;color:#3f3f46}
.skip .who .sub{font-size:11px;color:#94a3b8;margin-top:1px}
.skip .why{background:#f1f5f9;border-radius:6px;padding:7px 9px;font-size:11px;color:#64748b;
  line-height:1.6;margin-top:7px}
.skip .why b{color:#334155}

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
  <h1>加工 · 按「含镜片」判定</h1>
  <p>规则（用户拍板）：<b style="color:#fbbf24">只要订单含镜片就进加工，不管快递 / 到店 / 自提</b><br>
     判定依据实测：<code style="color:#a1a1aa">need_processing</code> 字段 15 个商品<b style="color:#f59e0b">全是空</b>，
     改用 <code style="color:#a1a1aa">type + lens_refractive_index</code> 判定</p>
</div>

<div class="phones">

<!-- ============ 屏 1 · 加工列表（三种履约都有） ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 1</b> 加工列表 · 三种履约都进 <span class="badge p">按含镜片</span></div>
  <div class="screen" id="sc1">
    <div class="topbar">
      <h1>加工</h1>
      <div class="tt">⚙️</div>
    </div>

    <div class="chips">
      <span class="chip on">待确认处方 <span class="c">3</span></span>
      <span class="chip">待加工 <span class="c">70</span></span>
      <span class="chip">加工中 <span class="c">4</span></span>
      <span class="chip">质检完成 <span class="c">2</span></span>
      <span class="chip">待取货 <span class="c">3</span></span>
    </div>

    <div class="scroll">
      <!-- 判定说明条 -->
      <div class="judge">
        <div class="t1">🔍 加工判定规则</div>
        <div class="rule">
          <b>只要订单含镜片就进加工</b>，跟履约方式无关：<br>
          快递 ✚ 到店 ✚ 自提 —— 只要有 <b>LENS / FINISHED</b> 且折射率有值，都要磨。<br>
          纯成品（镜架、护理液、镜盒）<b>不进</b>。
        </div>
        <div class="cnt">
          <div class="c"><div class="v">79</div><div class="l">含镜片·进加工</div></div>
          <div class="c"><div class="v">5</div><div class="l">纯成品·不进</div></div>
          <div class="c"><div class="v">70</div><div class="l">其中快递单</div></div>
        </div>
      </div>

      <!-- 待确认处方（最优先：处方错则整副错） -->
      <div class="pc">
        <div class="ph">
          <div class="who">
            <div class="nm">李芳 <span class="tag tg-err">处方待确认</span></div>
            <div class="sub">10-15 下单 · 自提 · 已等 2 天</div>
          </div>
        </div>
        <div class="why">🔍 <b>含镜片</b>：1.74超薄近视镜片 → 需磨片加工<br>
          🚚 履约：<b>自提</b>（不影响进加工，只是取货方式）</div>
        <div class="rx">
          <div class="t">验光处方</div>
          <div class="eyes">
            <div class="eye"><div class="el">右眼 OD</div>
              <div class="ev">-2.75 / -0.50 / <span class="miss">轴位?</span></div></div>
            <div class="eye"><div class="el">左眼 OS</div>
              <div class="ev miss">度数未确认</div></div>
          </div>
          <div class="pd">⚠️ 顾客未回复散光轴位 —— <b style="color:#dc2626">处方不全不能开工</b></div>
        </div>
        <div class="steps">
          <div class="s err"><div class="d">!</div><div class="t">待确认<br>处方</div></div>
          <div class="s"><div class="d">2</div><div class="t">待加工</div></div>
          <div class="s"><div class="d">3</div><div class="t">加工中</div></div>
          <div class="s"><div class="d">4</div><div class="t">质检</div></div>
          <div class="s"><div class="d">5</div><div class="t">待取货</div></div>
        </div>
        <div class="acts">
          <button class="b dan" onclick="toast(this,'已拨顾客电话确认处方')">⚠️ 催确认处方</button>
          <button class="b pri" onclick="toast(this,'补齐处方后可推进')">补齐处方</button>
        </div>
      </div>

      <!-- 待加工 · 快递 -->
      <div class="pc">
        <div class="ph">
          <div class="who">
            <div class="nm">刘敏 <span class="tag tg-ship">快递</span></div>
            <div class="sub">10-16 下单 · 收件：杭州西湖区</div>
          </div>
        </div>
        <div class="why">🔍 <b>含镜片</b>：1.67防蓝光近视镜片 → 需磨片<br>
          🚚 履约：<b>快递</b>（加工完成后再发货，两件事都要做）</div>
        <div class="rx">
          <div class="t">验光处方</div>
          <div class="eyes">
            <div class="eye"><div class="el">右眼 OD</div><div class="ev">-2.75 / -0.50 / 175</div></div>
            <div class="eye"><div class="el">左眼 OS</div><div class="ev">-2.75 / -0.50 / 180</div></div>
          </div>
          <div class="pd">PD 31.5mm · 镜架：醋酸板材深棕方框</div>
        </div>
        <div class="steps">
          <div class="s done"><div class="d">✓</div><div class="t">处方<br>已确认</div></div>
          <div class="s now"><div class="d">2</div><div class="t">待加工</div></div>
          <div class="s"><div class="d">3</div><div class="t">加工中</div></div>
          <div class="s"><div class="d">4</div><div class="t">质检</div></div>
          <div class="s"><div class="d">5</div><div class="t">待发货</div></div>
        </div>
        <div class="acts">
          <button class="b" onclick="toast(this,'查看验光单原图逐项核对')">核对验光单</button>
          <button class="b pri" onclick="toast(this,'已推送工厂，待加工数 70→69')">推送加工</button>
        </div>
      </div>

      <!-- 待加工 · 到店现配 -->
      <div class="pc">
        <div class="ph">
          <div class="who">
            <div class="nm">陈静 <span class="tag tg-store">到店</span></div>
            <div class="sub">今天 09:15 下单 · 顾客在店等</div>
          </div>
        </div>
        <div class="why">🔍 <b>含镜片</b>：近视成镜配镜套餐A（含 1.56 镜片）→ 需磨片<br>
          🏪 履约：<b>到店现配</b>（顾客在等，优先级最高）</div>
        <div class="rx">
          <div class="t">验光处方</div>
          <div class="eyes">
            <div class="eye"><div class="el">右眼 OD</div><div class="ev">-3.00 / -0.50 / 180</div></div>
            <div class="eye"><div class="el">左眼 OS</div><div class="ev">-3.00 / -0.50 / 175</div></div>
          </div>
          <div class="pd">PD 32.0mm · ⚠️ 顾客在等，<b style="color:#dc2626">已等 3 小时</b></div>
        </div>
        <div class="steps">
          <div class="s done"><div class="d">✓</div><div class="t">处方<br>已确认</div></div>
          <div class="s now"><div class="d">2</div><div class="t">待加工</div></div>
          <div class="s"><div class="d">3</div><div class="t">加工中</div></div>
          <div class="s"><div class="d">4</div><div class="t">质检</div></div>
          <div class="s"><div class="d">5</div><div class="t">当面交付</div></div>
        </div>
        <div class="acts">
          <button class="b dan" onclick="toast(this,'已催工厂：顾客在等')">🔥 加急</button>
          <button class="b grn" onclick="toast(this,'已开始加工')">开始加工</button>
        </div>
      </div>

      <!-- 不进加工：明确写理由 -->
      <div class="skip">
        <div class="ph">
          <div class="who">
            <div class="nm">王海涛 <span class="tag tg-wait">不需加工</span></div>
            <div class="sub">10-17 下单 · 快递 · ¥45</div>
          </div>
        </div>
        <div class="why">🔍 订单内容：<b>硬质镜盒 ×1</b>（type=FRAME）<br>
          ✗ <b>不含镜片</b> → 不进加工流程，<b>直接进发货</b><br>
          <span style="opacity:.8">副产物：若此类成品单积压，提示店长可走单独发货通道</span></div>
      </div>
    </div>

    <div class="tabbar">
      <div class="t"><span class="ic">💬</span>开单</div>
      <div class="t"><span class="ic">📋</span>待办</div>
      <div class="t"><span class="ic">📦</span>发货</div>
      <div class="t"><span class="ic">🕘</span>记录</div>
      <div class="t on"><span class="ic">⚙️</span>加工</div>
    </div>
    <div class="mini-toast" id="mt1"></div>
  </div>
  <div class="note">
    <b>屏 1 · 加工列表</b><br>
    顶部<span class="c">蓝条把判定规则写死</span> —— 「只要含镜片就进加工，跟履约方式无关」。
    规则写在界面上，导购和店长不用猜口径。<br>
    每张卡都标<span class="k">为什么要进加工</span>（哪件商品判定）+ <span class="k">履约方式</span>，
    以及<span class="c">这单加工完还要不要再发货</span>：<br>
    · 快递单 → 步骤最后一步是「待发货」（加工完接着发货）<br>
    · 到店单 → 最后一步是「当面交付」<br>
    · 自提单 → 最后一步是「待取货」<br>
    最后一条是<span class="k">不进加工的单</span>，并<span class="c">明写理由</span>（「不含镜片→直接进发货」）——
    不静默隐藏，导购才知道它去哪了。
  </div>
</div>

<!-- ============ 屏 2 · 加工详情 ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 2</b> 加工详情 · 处方核对 <span class="badge k">度数命门</span></div>
  <div class="screen" id="sc2">
    <div class="topbar">
      <div class="tt" onclick="toast(this,'返回')">‹</div>
      <h1 style="text-align:center;flex:0;margin:0 auto">加工详情</h1>
      <div class="tt" onclick="toast(this,'更多')">⋯</div>
    </div>

    <div class="scroll" style="top:52px">
      <div style="background:#fff;margin:10px;padding:12px;border-radius:10px">
        <div style="display:flex;align-items:center;gap:7px;margin-bottom:9px">
          <div style="flex:1">
            <div style="font-size:15px;font-weight:700;color:#181818">刘敏 · #A2026101601</div>
            <div style="font-size:11px;color:#8e8e93;margin-top:2px">10-16 21:04 · 快递 · ¥998</div>
          </div>
          <span class="tag tg-ship">快递</span>
        </div>

        <!-- 判定依据 -->
        <div style="background:#eff6ff;border:1px solid #bfdbfe;border-radius:7px;padding:9px 10px;
          font-size:11px;color:#1e40af;line-height:1.65;margin-bottom:10px">
          <b>为什么这单要加工</b><br>
          订单含镜片商品 → 必须磨片配度数：<br>
          · 1.67防蓝光近视镜片 ×1（type=LENS · 折射率 1.67）✓ 需加工<br>
          · 醋酸板材深棕方框 ×1（type=FRAME）✗ 不需加工
        </div>

        <!-- 处方 -->
        <div style="border-top:1px solid #f1f1f3;padding-top:10px">
          <div style="font-size:12px;font-weight:700;color:#181818;margin-bottom:8px">
            👓 处方（加工依据）<span style="font-size:10px;color:#dc2626;font-weight:500">· 必须逐项核对</span></div>
          <div style="display:flex;gap:8px;margin-bottom:8px">
            <div style="flex:1;background:#f8fafc;border-radius:7px;padding:9px">
              <div style="font-size:10px;color:#8e8e93">右眼 OD</div>
              <div style="font-size:14px;font-weight:700;color:#181818;margin:3px 0">-2.75</div>
              <div style="font-size:12px;color:#3f3f46;font-variant-numeric:tabular-nums">-0.50 / 175</div>
            </div>
            <div style="flex:1;background:#f8fafc;border-radius:7px;padding:9px">
              <div style="font-size:10px;color:#8e8e93">左眼 OS</div>
              <div style="font-size:14px;font-weight:700;color:#181818;margin:3px 0">-2.75</div>
              <div style="font-size:12px;color:#3f3f46;font-variant-numeric:tabular-nums">-0.50 / 180</div>
            </div>
          </div>
          <div style="display:flex;gap:8px;margin-bottom:9px">
            <div style="flex:1;background:#f8fafc;border-radius:7px;padding:7px 9px;display:flex;justify-content:space-between">
              <span style="font-size:11px;color:#8e8e93">瞳距 PD</span>
              <span style="font-size:12.5px;font-weight:600;color:#181818">31.5mm</span></div>
            <div style="flex:1;background:#fffbeb;border:1px solid #fde68a;border-radius:7px;padding:7px 9px;
              display:flex;justify-content:space-between;align-items:center">
              <span style="font-size:11px;color:#92400e">ADD</span>
              <span style="font-size:12.5px;font-weight:600;color:#b45309">未提供</span></div>
          </div>
          <div style="background:#fffbeb;border:1px solid #fde68a;border-radius:7px;padding:8px 10px;
            font-size:11px;color:#92400e;line-height:1.6">
            ⚠️ <b>ADD（附加度数）未提供</b> —— 渐进片必须有 ADD，近视片可不填。<br>
            开工前请确认这单是否需要渐进。
          </div>
        </div>

        <!-- 验光单原图 -->
        <div style="border-top:1px solid #f1f1f3;margin-top:10px;padding-top:10px">
          <div style="font-size:12px;font-weight:700;color:#181818;margin-bottom:7px">📷 验光单原图（核对依据）</div>
          <div style="display:flex;gap:7px">
            <div style="flex:1;height:74px;background:#f8fafc;border:1px solid #e4e4e7;border-radius:8px;
              display:flex;align-items:center;justify-content:center;font-size:25px">📄</div>
            <div style="flex:1;height:74px;background:#f8fafc;border:1px solid #e4e4e7;border-radius:8px;
              display:flex;align-items:center;justify-content:center;font-size:25px">📷</div>
          </div>
          <div style="font-size:10.5px;color:#8e8e93;margin-top:5px">
            AI 识别值与原图不一致时<span style="color:#dc2626;font-weight:600">以原图为准</span>，改这里
          </div>
        </div>

        <!-- 加工项 -->
        <div style="border-top:1px solid #f1f1f3;margin-top:10px;padding-top:10px">
          <div style="font-size:12px;font-weight:700;color:#181818;margin-bottom:7px">⚙️ 加工项</div>
          <div style="font-size:12px;color:#3f3f46;line-height:1.9">
            <div>· 镜片：1.67 防蓝光 · 非球面</div>
            <div>· 折射率：<b>1.67</b>（薄而轻，适合度数较高）</div>
            <div>· 膜层：<b style="color:#dc2626">待确认（绿膜/蓝膜/加硬）</b></div>
            <div>· 加工：磨边 + 装配 + 质检</div>
          </div>
        </div>
      </div>
    </div>

    <div class="tabbar">
      <div class="t" onclick="toast(this,'转加工中')">转加工中</div>
      <div class="t" style="background:#3b82f6;color:#fff;font-weight:600"
        onclick="toast(this,'已推送工厂')">推送工厂</div>
      <div class="t" onclick="toast(this,'上报店长')">上报</div>
    </div>
    <div class="mini-toast" id="mt2"></div>
  </div>
  <div class="note">
    <b>屏 2 · 加工详情</b><br>
    第一块就是<span class="c">「为什么这单要加工」</span>：逐件列出哪个商品触发加工（type/折射率）、
    哪个不触发 —— <span class="k">判定依据可追溯</span>，店长查起来不用猜。<br>
    处方区<span class="c">必须逐项核对</span>：度数错了磨出来就是错的一副，不可逆。<br>
    <span class="k">膜层「待确认」标红</span> —— 1.67 绿膜/蓝膜/加硬差价不小，<br>
    加工前不确认，磨完就是钱。
  </div>
</div>

<!-- ============ 屏 3 · 脏数据报告 ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 3</b> 数据体检 · 加工判定可用性 <span class="badge k">需你决定</span></div>
  <div class="screen" id="sc3">
    <div class="topbar">
      <h1>数据体检</h1>
      <div class="tt" onclick="toast(this,'刷新')">↻</div>
    </div>

    <div class="scroll" style="top:52px">
      <div style="background:#fef2f2;border-radius:10px;padding:12px;margin:10px 10px 8px;
        border:1px solid #fecaca">
        <div style="font-size:13px;font-weight:700;color:#991b1b;margin-bottom:5px">
          ⚠️ 加工判定字段未启用（生产库实查）</div>
        <div style="font-size:11.5px;color:#7f1d1d;line-height:1.7">
          <code style="background:rgba(0,0,0,.06);padding:1px 4px;border-radius:3px">need_processing</code>
          字段存在于商品表，但 <b>15 个商品全部为空值（0/15）</b>。<br>
          字段设计了没用上 —— 当前只能靠 <code style="background:rgba(0,0,0,.06);padding:1px 4px;border-radius:3px">type</code>
          + <code style="background:rgba(0,0,0,.06);padding:1px 4px;border-radius:3px">lens_refractive_index</code> 兜底判定。
        </div>
      </div>

      <div style="background:#fff;border-radius:10px;padding:12px;margin:0 10px 8px">
        <div style="font-size:12px;font-weight:700;color:#181818;margin-bottom:9px">15 个商品的判定结果</div>
        <div style="font-size:11.5px;color:#3f3f46;line-height:1.95">
          <div style="display:flex;justify-content:space-between;padding:3px 0;border-bottom:1px solid #f8fafc">
            <span>1.67防蓝光近视镜片 <span style="color:#94a3b8;font-size:10px">LENS</span></span>
            <span style="color:#059669;font-weight:600">✓ 需加工</span></div>
          <div style="display:flex;justify-content:space-between;padding:3px 0;border-bottom:1px solid #f8fafc">
            <span>1.74超薄近视镜片 <span style="color:#94a3b8;font-size:10px">LENS</span></span>
            <span style="color:#059669;font-weight:600">✓ 需加工</span></div>
          <div style="display:flex;justify-content:space-between;padding:3px 0;border-bottom:1px solid #f8fafc">
            <span>1.56变色镜片 <span style="color:#94a3b8;font-size:10px">LENS</span></span>
            <span style="color:#059669;font-weight:600">✓ 需加工</span></div>
          <div style="display:flex;justify-content:space-between;padding:3px 0;border-bottom:1px solid #f8fafc">
            <span>渐进多焦点老花镜 <span style="color:#94a3b8;font-size:10px">1.60 渐进</span></span>
            <span style="color:#059669;font-weight:600">✓ 需加工</span></div>
          <div style="display:flex;justify-content:space-between;padding:3px 0;border-bottom:1px solid #f8fafc">
            <span>近视成镜配镜套餐A <span style="color:#94a3b8;font-size:10px">FINISHED 1.56</span></span>
            <span style="color:#059669;font-weight:600">✓ 需加工</span></div>
          <div style="display:flex;justify-content:space-between;padding:3px 0;border-bottom:1px solid #f8fafc">
            <span>黑金系列复古圆框 / 时尚猫眼 / 飞行员墨镜 等 8 个</span>
            <span style="color:#94a3b8">✗ 纯镜架</span></div>
          <div style="display:flex;justify-content:space-between;padding:3px 0;border-bottom:1px solid #f8fafc">
            <span>隐形眼镜护理液500ml</span>
            <span style="color:#94a3b8">✗ 护理用品</span></div>
        </div>
        <div style="background:#f8fafc;border-radius:7px;padding:8px 10px;margin-top:9px;
          font-size:11px;color:#475569;line-height:1.65">
          <b>建议</b>：把 <code>need_processing</code> 字段按上面的判定结果回填 15 行，
          以后加工判定直接读该字段，不再靠 type 猜 —— 新增商品时也更不容易漏。
          <b style="color:#b45309">此项需你授权后才动生产库</b>。
        </div>
      </div>

      <div style="background:#fff;border-radius:10px;padding:12px;margin:0 10px 8px">
        <div style="font-size:12px;font-weight:700;color:#991b1b;margin-bottom:9px">
          ⚠️ processing_status 列混入了发货状态</div>
        <div style="font-size:11.5px;color:#3f3f46;line-height:1.95">
          <div style="display:flex;justify-content:space-between;padding:3px 0;border-bottom:1px solid #f8fafc">
            <span>PENDING 待加工</span><span style="font-weight:600">70</span></div>
          <div style="display:flex;justify-content:space-between;padding:3px 0;border-bottom:1px solid #f8fafc">
            <span>NULL 空值</span><span style="font-weight:600">4</span></div>
          <div style="display:flex;justify-content:space-between;padding:3px 0;border-bottom:1px solid #f8fafc">
            <span>PROCESSING 加工中</span><span style="font-weight:600">4</span></div>
          <div style="display:flex;justify-content:space-between;padding:3px 0;border-bottom:1px solid #f8fafc">
            <span>READY 待取货</span><span style="font-weight:600">3</span></div>
          <div style="display:flex;justify-content:space-between;padding:3px 0;border-bottom:1px solid #f8fafc;
            background:#fef2f2">
            <span style="color:#991b1b">「已发货」<span style="font-size:10px">中文值</span></span>
            <span style="color:#dc2626;font-weight:700">2 ⚠</span></div>
          <div style="display:flex;justify-content:space-between;padding:3px 0;background:#fef2f2">
            <span style="color:#991b1b">「SHIPPED」<span style="font-size:10px">发货状态</span></span>
            <span style="color:#dc2626;font-weight:700">1 ⚠</span></div>
        </div>
        <div style="background:#fef2f2;border-radius:7px;padding:8px 10px;margin-top:9px;
          font-size:11px;color:#7f1d1d;line-height:1.7">
          <b>问题</b>：<code>已发货</code>（中文）与 <code>SHIPPED</code>（英文）是<b>发货状态</b>，
          却写进了<b>加工状态</b>列，共 3 单。<br>
          <b>后果</b>：按加工状态筛选时这 3 单会「既不在待加工、也不在待发货」，凭空消失。<br>
          <b>正确做法</b>：发货状态应只由 <code>status</code> 列表达，
          <code>processing_status</code> 只保留 5 个加工态。<br>
          <b style="color:#991b1b">我未动生产数据，等你决定怎么处理。</b>
        </div>
      </div>

      <div style="height:10px"></div>
    </div>
    <div class="mini-toast" id="mt3"></div>
  </div>
  <div class="note">
    <b>屏 3 · 数据体检（这不是设计，是要你决策的问题）</b><br>
    <span class="k">① <code>need_processing</code> 字段 15 个商品全空</span> —— 判定靠 type 猜，
    建议回填（需你授权动生产）。<br>
    <span class="k">② <code>processing_status</code> 混进了「已发货」「SHIPPED」</span> ——
    共 3 单会被筛选逻辑<span class="c">凭空漏掉</span>。<br>
    我按你说的<b>只报告不动生产</b>。这两条怎么修，你定了我再动。
  </div>
</div>

</div>

<script>
function toast(el, msg){
  var sc = el.closest('.screen') || document.querySelector('.screen');
  var t = sc.querySelector('.mini-toast');
  if (!t) { t=document.createElement('div'); t.className='mini-toast'; sc.appendChild(t); }
  if (t._tm) { clearTimeout(t._tm); t._tm=null; }
  t.textContent=''; t.style.display='block';
  void t.offsetWidth;
  t.textContent = msg;
  t._tm = setTimeout(function(){ t.textContent=''; t.style.display='none'; }, 1700);
}
window.__READY = true;
</script>
</body></html>'''

io.open(OUT, 'w', encoding='utf-8', newline='').write(HTML)
print('已生成:', OUT)
print('大小:', len(HTML), 'bytes')
print('屏数:', HTML.count('class="screen"'))