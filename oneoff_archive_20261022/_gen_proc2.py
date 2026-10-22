# -*- coding: utf-8 -*-
"""
重做加工屏 —— 按用户澄清的真实规则：
  **判定只看商品列表里勾选的「需要加工」开关，不做任何推断。**

后台真实实现（products.html 已核实）：
  · 勾选框 id=needProcessing，**默认 checked**（默认需要加工）
  · 文案：「需要加工（选中=需要，取消=不需要）」
  · 保存：`if (!checked) formData.set('needProcessing','false')`
    → **只有取消勾选才提交 false**；勾选时走默认值 true
  · 编辑回填：`needProcessing.checked = p.needProcessing !== false`
  · 分类级：创建分类时 confirm「该分类下的商品是否需要加工？确定=需要，取消=不需要」
  · 详情页展示：`needProcessing == false ? '不需要加工' : '需要加工'`
    （即 **null / 空值 = 需要加工**，这是真实语义）

生产库现状（2026-10-17 实查）：
  · lc_merchant_product 15 个：need_processing 10 个空字符串 + 5 个 NULL → 全部走默认「需要加工」
  · lc_category 5 个（太阳镜/近视镜/老花镜/隐形眼镜/运动镜）：need_processing 全 NULL
  → 后果：护理液、硬质镜盒这类纯成品目前也会被推进加工流程
"""
import io, os

BASE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(BASE, '_design_app_proc2.html')

HTML = u'''<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>LensCabin 店员端 App · 加工（按商品设置勾选）</title>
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
.scroll.full{top:52px}
.scroll::-webkit-scrollbar{width:0}

.tabbar{position:absolute;bottom:0;left:0;right:0;height:56px;background:#f7f7f9;
  border-top:1px solid #dcdce0;display:flex}
.tabbar .t{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:2px;
  font-size:10px;color:#8e8e93;cursor:pointer}
.tabbar .t .ic{font-size:19px;line-height:1}
.tabbar .t.on{color:#3b82f6;font-weight:600}

/* 判定规则条 —— 原文照抄后台勾选框文案 */
.judge{background:linear-gradient(140deg,#1d4ed8,#1e40af);border-radius:11px;padding:11px 12px;
  margin-bottom:10px;color:#fff}
.judge .t1{font-size:12px;font-weight:700;display:flex;align-items:center;gap:5px;margin-bottom:7px}
.judge .rule{font-size:10.5px;line-height:1.7;background:rgba(255,255,255,.14);border-radius:7px;
  padding:8px 9px}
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

/* 开关来源标注：谁配的、配在哪一级 —— 这是可追溯的关键 */
.src{background:#f0f9ff;border:1px solid #bae6fd;border-radius:7px;padding:7px 9px;
  font-size:11px;color:#075985;line-height:1.65;margin-bottom:7px}
.src .lv{display:inline-block;font-size:9.5px;padding:1px 6px;border-radius:6px;margin-right:5px;
  font-weight:700;vertical-align:1px}
.lv-item{background:#3b82f6;color:#fff}
.lv-cat{background:#0e7490;color:#fff}
.lv-def{background:#f59e0b;color:#fff}
.src b{color:#0c4a6e}

.pc .rx{font-size:11.5px;color:#3f3f46;background:#f8fafc;border-radius:6px;padding:7px 9px;
  margin-bottom:7px;line-height:1.6}
.pc .rx .t{font-size:10px;color:#8e8e93;margin-bottom:3px}
.pc .rx .eyes{display:flex;gap:7px}
.pc .rx .eye{flex:1}
.pc .rx .eye .el{font-size:9.5px;color:#8e8e93}
.pc .rx .eye .ev{font-size:12px;font-weight:600;color:#181818;font-variant-numeric:tabular-nums}
.pc .rx .eye .ev.miss{color:#dc2626;font-weight:500}
.pc .rx .pd{font-size:10.5px;color:#8e8e93;margin-top:4px}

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

/* 不需要加工：明写去向 */
.skip{background:#fff;border-radius:10px;padding:10px 11px;margin-bottom:8px;
  box-shadow:0 1px 2px rgba(0,0,0,.04)}
.skip .ph{display:flex;align-items:flex-start;gap:7px}
.skip .who .nm{font-size:14px;font-weight:600;color:#3f3f46}
.skip .who .sub{font-size:11px;color:#94a3b8;margin-top:1px}
.skip .why{background:#f8fafc;border:1px solid #e2e8f0;border-radius:6px;padding:7px 9px;
  font-size:11px;color:#475569;line-height:1.65;margin-top:7px}
.skip .why b{color:#334155}

/* 商品加工开关（现场建档时带出来） */
.pcard{background:#fff;border:1.5px solid #3b82f6;border-radius:10px;padding:11px;margin-bottom:8px}
.pcard .ph2{font-size:12px;font-weight:700;color:#1e40af;margin-bottom:9px;
  display:flex;align-items:center;gap:5px}
.swrow{display:flex;align-items:center;gap:9px;padding:9px 10px;background:#f8fafc;
  border-radius:8px;margin-bottom:8px}
.swrow .l{flex:1}
.swrow .l .t{font-size:12.5px;color:#181818;font-weight:600}
.swrow .l .d{font-size:10.5px;color:#8e8e93;margin-top:2px;line-height:1.5}
.tg2{width:44px;height:25px;border-radius:13px;background:#d4d4d8;position:relative;
  cursor:pointer;transition:background .2s;flex-shrink:0}
.tg2.on{background:#3b82f6}
.tg2 i{position:absolute;top:2.5px;left:2.5px;width:20px;height:20px;border-radius:50%;background:#fff;
  transition:transform .2s;box-shadow:0 1px 3px rgba(0,0,0,.2)}
.tg2.on i{transform:translateX(19px)}
.swrow.warn{background:#fffbeb;border:1px solid #fde68a}
.swrow.warn .tg2.on{background:#f59e0b}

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
  <h1>加工 · 按商品设置里勾选的开关</h1>
  <p>判定<b style="color:#fbbf24">只看商品列表里那个「需要加工」勾选框</b>，不做任何推断<br>
     规则原文照抄后台：<code style="color:#a1a1aa">选中=需要，取消=不需要</code> · 默认勾选 · 没设置按需要加工</p>
</div>

<div class="phones">

<!-- ============ 屏 1 · 加工列表 ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 1</b> 加工列表 <span class="badge p">按勾选</span></div>
  <div class="screen" id="sc1">
    <div class="topbar">
      <h1>加工</h1>
      <div class="tt" onclick="toast(this,'设置')">⚙️</div>
    </div>

    <div class="chips">
      <span class="chip on">待确认处方 <span class="c">3</span></span>
      <span class="chip">待加工 <span class="c">70</span></span>
      <span class="chip">加工中 <span class="c">4</span></span>
      <span class="chip">质检完成 <span class="c">2</span></span>
      <span class="chip">待取货 <span class="c">3</span></span>
    </div>

    <div class="scroll">
      <div class="judge">
        <div class="t1">☑️ 加工判定规则</div>
        <div class="rule">
          <b>订单里有任一商品勾选了「需要加工」→ 这单进加工</b><br>
          读的就是商品列表里那个勾选框（<b>选中=需要，取消=不需要</b>），
          不看类型、不看材质、<b>不猜</b>。<br>
          一个都没勾 → 不进加工，<b>直接走发货</b>。
        </div>
        <div class="cnt">
          <div class="c"><div class="v">79</div><div class="l">有勾选·进加工</div></div>
          <div class="c"><div class="v">5</div><div class="l">都没勾·直发</div></div>
          <div class="c"><div class="v">70</div><div class="l">其中快递单</div></div>
        </div>
      </div>

      <!-- 卡片：标出开关来源 -->
      <div class="pc">
        <div class="ph">
          <div class="who">
            <div class="nm">刘敏 <span class="tag tg-ship">快递</span></div>
            <div class="sub">10-16 下单 · 收件：杭州西湖区</div>
          </div>
        </div>
        <div class="src">
          <span class="lv lv-item">商品开关</span>
          <b>1.67防蓝光近视镜片</b> 勾选了「需要加工」→ 本单进加工<br>
          <span class="lv lv-cat">分类</span>该镜片归「近视镜」，分类开关也未取消
        </div>
        <div class="rx">
          <div class="t">验光处方</div>
          <div class="eyes">
            <div class="eye"><div class="el">右眼 OD</div><div class="ev">-2.75 / -0.50 / 175</div></div>
            <div class="eye"><div class="el">左眼 OS</div><div class="ev">-2.75 / -0.50 / 180</div></div>
          </div>
          <div class="pd">PD 31.5mm · 镜架：醋酸板材深棕方框（<b style="color:#64748b">镜架未勾选</b>）</div>
        </div>
        <div class="steps">
          <div class="s done"><div class="d">✓</div><div class="t">处方<br>已确认</div></div>
          <div class="s now"><div class="d">2</div><div class="t">待加工</div></div>
          <div class="s"><div class="d">3</div><div class="t">加工中</div></div>
          <div class="s"><div class="d">4</div><div class="t">质检</div></div>
          <div class="s"><div class="d">5</div><div class="t">待发货</div></div>
        </div>
        <div class="acts">
          <button class="b" onclick="toast(this,'打开验光单原图逐项核对')">核对验光单</button>
          <button class="b pri" onclick="toast(this,'已推送工厂，待加工 70→69')">推送加工</button>
        </div>
      </div>

      <!-- 来自分类默认（商品没单独设，走分类） -->
      <div class="pc">
        <div class="ph">
          <div class="who">
            <div class="nm">陈静 <span class="tag tg-store">到店</span></div>
            <div class="sub">今天 09:15 · 顾客在店等 · 已等 3 小时</div>
          </div>
        </div>
        <div class="src">
          <span class="lv lv-def">默认</span>
          <b>近视成镜配镜套餐A</b> 未单独设置过开关 → 走默认值
          <b style="color:#b45309">（默认=需要加工）</b>
        </div>
        <div class="rx">
          <div class="t">验光处方</div>
          <div class="eyes">
            <div class="eye"><div class="el">右眼 OD</div><div class="ev">-3.00 / -0.50 / 180</div></div>
            <div class="eye"><div class="el">左眼 OS</div><div class="ev">-3.00 / -0.50 / 175</div></div>
          </div>
          <div class="pd">PD 32.0mm · ⚠️ 顾客在等，优先级最高</div>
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

      <!-- 处方待确认 -->
      <div class="pc">
        <div class="ph">
          <div class="who">
            <div class="nm">李芳 <span class="tag tg-err">处方待确认</span></div>
            <div class="sub">10-15 下单 · 自提 · 已等 2 天</div>
          </div>
        </div>
        <div class="src">
          <span class="lv lv-item">商品开关</span>
          <b>1.74超薄近视镜片</b> 勾选了「需要加工」→ 本单进加工
        </div>
        <div class="rx">
          <div class="t">验光处方</div>
          <div class="eyes">
            <div class="eye"><div class="el">右眼 OD</div>
              <div class="ev">-2.75 / -0.50 / <span class="miss">轴位?</span></div></div>
            <div class="eye"><div class="el">左眼 OS</div><div class="ev miss">度数未确认</div></div>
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

      <!-- 不需要加工：明写开关状态与去向 -->
      <div class="skip">
        <div class="ph">
          <div class="who">
            <div class="nm">王海涛 <span class="tag tg-wait">不需加工</span></div>
            <div class="sub">10-17 下单 · 快递 · ¥45</div>
          </div>
        </div>
        <div class="why">
          ☑️ <b>硬质镜盒</b>：勾选框<b>未勾选</b>（已取消）<br>
          ✗ 订单内无任何商品勾选「需要加工」<br>
          → <b>不进加工，直接进发货</b>
        </div>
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
    顶部蓝条直接<span class="c">照抄后台勾选框的文案</span>：「选中=需要，取消=不需要」——
    规则写在界面上，导购和店长不用猜口径，也不用去记后台逻辑。<br>
    每张卡新增<span class="k">开关来源标注</span>，三个颜色标签区分：
    <span class="k">商品开关</span>（单品自己勾的）· <span class="k">分类</span>（分类级设的）·
    <span class="k">默认</span>（没设过，按默认「需要加工」）——
    <b>店长查起来一眼知道这个判定是怎么来的</b>。<br>
    最后一条是<span class="k">不需加工</span>的卡，明写「勾选框未勾选 → 不进加工，直接进发货」，
    <b>不静默隐藏</b>。
  </div>
</div>

<!-- ============ 屏 2 · 加工详情 ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 2</b> 加工详情 · 逐件看开关 <span class="badge k">判定可追溯</span></div>
  <div class="screen" id="sc2">
    <div class="topbar">
      <div class="tt" onclick="toast(this,'返回')">‹</div>
      <h1 style="text-align:center;flex:0;margin:0 auto">加工详情</h1>
      <div class="tt" onclick="toast(this,'更多')">⋯</div>
    </div>

    <div class="scroll full">
      <div style="background:#fff;margin:10px;padding:12px;border-radius:10px">
        <div style="display:flex;align-items:center;gap:7px;margin-bottom:9px">
          <div style="flex:1">
            <div style="font-size:15px;font-weight:700;color:#181818">刘敏 · #A2026101601</div>
            <div style="font-size:11px;color:#8e8e93;margin-top:2px">10-16 21:04 · 快递 · ¥998</div>
          </div>
          <span class="tag tg-ship">快递</span>
        </div>

        <!-- 逐件开关 -->
        <div style="border-top:1px solid #f1f1f3;padding-top:10px">
          <div style="font-size:12px;font-weight:700;color:#181818;margin-bottom:4px">
            ☑️ 本单商品的「需要加工」开关</div>
          <div style="font-size:10.5px;color:#8e8e93;line-height:1.55;margin-bottom:9px">
            照抄后台商品列表那一列 · <b style="color:#059669">有一个勾选就进加工</b>
          </div>

          <div style="display:flex;align-items:center;gap:8px;padding:9px 10px;background:#f0fdf4;
            border:1px solid #bbf7d0;border-radius:8px;margin-bottom:6px">
            <div style="width:22px;height:22px;border-radius:5px;background:#22c55e;color:#fff;
              display:flex;align-items:center;justify-content:center;font-size:13px;flex-shrink:0">✓</div>
            <div style="flex:1;min-width:0">
              <div style="font-size:12.5px;font-weight:600;color:#166534">1.67防蓝光近视镜片 ×1</div>
              <div style="font-size:10.5px;color:#15803d;margin-top:1px">商品开关：已勾选「需要加工」</div>
            </div>
            <div style="font-size:14px;color:#059669;font-weight:700">进</div>
          </div>

          <div style="display:flex;align-items:center;gap:8px;padding:9px 10px;background:#f8fafc;
            border:1px solid #e2e8f0;border-radius:8px;margin-bottom:6px">
            <div style="width:22px;height:22px;border-radius:5px;border:1.5px solid #cbd5e1;
              display:flex;align-items:center;justify-content:center;font-size:13px;
              color:#cbd5e1;flex-shrink:0">□</div>
            <div style="flex:1;min-width:0">
              <div style="font-size:12.5px;font-weight:600;color:#3f3f46">醋酸板材深棕方框 ×1</div>
              <div style="font-size:10.5px;color:#94a3b8;margin-top:1px">商品开关：未勾选（镜架不用磨）</div>
            </div>
            <div style="font-size:12px;color:#94a3b8">不磨</div>
          </div>

          <div style="background:#f0f9ff;border:1px solid #bae6fd;border-radius:7px;padding:7px 10px;
            font-size:11px;color:#075985;line-height:1.6;margin-top:8px">
            ☑️ <b>判定结果</b>：订单内 1 件勾选了「需要加工」→ <b>本单进加工流程</b><br>
            <span style="opacity:.85">磨的是镜片，镜架直接装配</span>
          </div>
        </div>

        <!-- 处方 -->
        <div style="border-top:1px solid #f1f1f3;margin-top:10px;padding-top:10px">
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

        <div style="border-top:1px solid #f1f1f3;margin-top:10px;padding-top:10px">
          <div style="font-size:12px;font-weight:700;color:#181818;margin-bottom:7px">📷 验光单原图（核对依据）</div>
          <div style="display:flex;gap:7px">
            <div style="flex:1;height:70px;background:#f8fafc;border:1px solid #e4e4e7;border-radius:8px;
              display:flex;align-items:center;justify-content:center;font-size:25px">📄</div>
            <div style="flex:1;height:70px;background:#f8fafc;border:1px solid #e4e4e7;border-radius:8px;
              display:flex;align-items:center;justify-content:center;font-size:25px">📷</div>
          </div>
          <div style="font-size:10.5px;color:#8e8e93;margin-top:5px">
            AI 识别值与原图不一致时<span style="color:#dc2626;font-weight:600">以原图为准</span>，改这里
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
    核心是<span class="c">逐件列出开关状态</span>：勾了的绿底打勾「进」，
    没勾的灰底空框「不磨」—— <span class="k">一眼看清这单到底要磨哪件</span>。<br>
    底部「判定结果」把规则和结论都写出来：<b>1 件勾选 → 本单进加工，磨的是镜片</b>。<br>
    验光单原图作核对依据，明写「AI 值与原图不一致以原图为准」。
  </div>
</div>

<!-- ============ 屏 3 · 现场建档时带上开关 ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 3</b> 现场建档 · 顺带配开关 <span class="badge k">防漏</span></div>
  <div class="screen" id="sc3">
    <div class="topbar">
      <div class="tt" onclick="toast(this,'返回')">‹</div>
      <h1 style="text-align:center;flex:0;margin:0 auto">现场建档</h1>
      <div class="tt" onclick="toast(this,'关闭')">✕</div>
    </div>

    <div class="scroll full">
      <div class="pcard">
        <div class="ph2">🆕 现场建档 · 醋酸板材深棕方框</div>
        <div style="font-size:11px;color:#8e8e93;line-height:1.6;margin-bottom:10px">
          库里没有这个型号。后台商品列表里有「是否加工」勾选框，
          <b style="color:#1e40af">建档时一并配上</b>，否则以后开单时判定不了。
        </div>

        <!-- 开关 -->
        <div class="swrow" id="sw3">
          <div class="l">
            <div class="t">☑️ 需要加工</div>
            <div class="d">与后台商品列表同一个开关 · 选中=需要，取消=不需要</div>
          </div>
          <div class="tg2 on" id="tg3" onclick="tgFlip(this)"><i></i></div>
        </div>

        <div style="background:#fffbeb;border:1px solid #fde68a;border-radius:7px;padding:8px 10px;
          font-size:11px;color:#92400e;line-height:1.65;margin-bottom:10px">
          ⚠️ <b>镜架通常不需要加工</b>（磨的是镜片）。<br>
          如果这个商品是镜架，<b>建议取消勾选</b>；是镜片/成镜则保持勾选。<br>
          <span style="opacity:.85">拿不准就保持勾选 —— 少进加工会被漏掉，多进加工顶多多跑一趟。</span>
        </div>

        <div class="fld" style="margin-bottom:9px">
          <label style="display:block;font-size:12px;color:#3f3f46;margin-bottom:5px">名称 <span style="color:#dc2626">*</span></label>
          <input id="nm3" value="醋酸板材深棕方框"
            style="width:100%;height:38px;border:1px solid #e4e4e7;border-radius:8px;padding:0 11px;font-size:14px;font-family:inherit">
        </div>
        <div style="display:flex;gap:8px;margin-bottom:9px">
          <div class="fld" style="flex:1;margin:0">
            <label style="display:block;font-size:12px;color:#3f3f46;margin-bottom:5px">售价 <span style="color:#dc2626">*</span></label>
            <input id="pr3" value="380"
              style="width:100%;height:38px;border:1px solid #e4e4e7;border-radius:8px;padding:0 11px;font-size:14px;font-family:inherit">
          </div>
          <div class="fld" style="flex:1;margin:0">
            <label style="display:block;font-size:12px;color:#3f3f46;margin-bottom:5px">成本</label>
            <input value="120"
              style="width:100%;height:38px;border:1px solid #e4e4e7;border-radius:8px;padding:0 11px;font-size:14px;font-family:inherit">
          </div>
        </div>
        <div class="fld" style="margin-bottom:9px">
          <label style="display:block;font-size:12px;color:#3f3f46;margin-bottom:5px">分类</label>
          <select id="ct3" onchange="toast(this,'已选分类')"
            style="width:100%;height:38px;border:1px solid #e4e4e7;border-radius:8px;padding:0 11px;font-size:14px;font-family:inherit">
            <option>近视镜（分类开关：需要加工）</option>
            <option>老花镜（分类开关：需要加工）</option>
            <option>太阳镜</option>
            <option>运动镜</option>
            <option>隐形眼镜</option>
          </select>
          <div style="font-size:10.5px;color:#8e8e93;margin-top:4px;line-height:1.5">
            分类也会参与判定（后台创建分类时会问「该分类下的商品是否需要加工」）
          </div>
        </div>
        <div class="fld" style="margin-bottom:12px">
          <label style="display:block;font-size:12px;color:#3f3f46;margin-bottom:5px">标签照片（店长审核要用）</label>
          <button id="sh3" onclick="shoot()"
            style="width:100%;height:42px;border:1px dashed #94a3b8;border-radius:8px;background:#f8fafc;
            font-size:12.5px;color:#475569;cursor:pointer;font-family:inherit">📷 拍包装标签</button>
        </div>

        <div style="display:flex;gap:8px">
          <button class="b" onclick="toast(this,'已取消')"
            style="flex:1;height:42px;border:1px solid #d4d4d8;border-radius:8px;background:#fff;
            font-size:14px;color:#3f3f46;cursor:pointer;font-family:inherit">取消</button>
          <button class="b" id="mk3" onclick="mk()"
            style="flex:2;height:42px;border:0;border-radius:8px;background:#3b82f6;color:#fff;
            font-size:14.5px;font-weight:600;cursor:pointer;font-family:inherit">建档并用上</button>
        </div>
      </div>
    </div>
    <div class="mini-toast" id="mt3"></div>
  </div>
  <div class="note">
    <b>屏 3 · 现场建档带上开关</b><br>
    后台商品列表里有「是否加工」勾选框，<span class="c">现场建档必须一并配上</span>——
    不配的话这个商品以后开单时判定不了，会默认按「需要加工」处理。<br>
    界面上给了<span class="k">明确指引</span>：镜架通常<b>取消勾选</b>，镜片/成镜<b>保持勾选</b>，
    并说明「拿不准就勾上——少进会被漏掉，多进顶多多跑一趟」。<br>
    分类下拉里<span class="k">直接标出该分类的开关状态</span>（照抄后台创建分类时的询问逻辑）。<br>
    <b>这几项都没动生产库</b>，等你授权。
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

function tgFlip(el){
  el.classList.toggle('on');
  var row = el.closest('.swrow');
  row.classList.toggle('warn', !el.classList.contains('on'));
  var t = row.querySelector('.t');
  t.textContent = el.classList.contains('on') ? '☑️ 需要加工' : '☐ 不需要加工';
  var d = row.querySelector('.d');
  d.textContent = el.classList.contains('on')
    ? '与后台商品列表同一个开关 · 选中=需要，取消=不需要'
    : '已取消勾选 · 这个商品开单时不进加工，直接走发货';
  toast(el, el.classList.contains('on') ? '已设为「需要加工」' : '已设为「不需要加工」→ 开单时直接走发货');
}

function shoot(){
  var b = document.getElementById('sh3');
  b.textContent = '✓ 包装标签.jpg（已拍照留证）';
  b.style.color = '#166534';
  b.style.background = '#f0fdf4';
  b.style.borderColor = '#22c55e';
  b.style.borderStyle = 'solid';
}

function mk(){
  var nm = document.getElementById('nm3');
  var pr = document.getElementById('pr3');
  var sh = document.getElementById('sh3');
  if (!nm.value.trim()) { toast(nm, '名称必填'); return; }
  if (!pr.value.trim()) { toast(pr, '售价必填'); return; }
  if (sh.textContent.indexOf('✓') < 0) { toast(sh, '请先拍包装标签（店长审核要靠它）'); return; }
  var need = document.getElementById('tg3').classList.contains('on');
  toast(nm, '已建档并用上「' + nm.value + '」（需要加工：' + (need ? '是' : '否') + '）');
}

window.__READY = true;
</script>
</body></html>'''

io.open(OUT, 'w', encoding='utf-8', newline='').write(HTML)
print('已生成:', OUT)
print('大小:', len(HTML), 'bytes')
print('屏数:', HTML.count('class="screen"'))