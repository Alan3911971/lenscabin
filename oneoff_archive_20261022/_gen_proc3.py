# -*- coding: utf-8 -*-
"""
加工屏 v3 —— 本店自己加工，没有工厂推送。

v2 的错误：我把底部操作做成「推送工厂」，那是不存在的事实。
生产库证据（2026-10-17 实查）：
  · `lc_factory` 只有 1 条，factory_name = **「Demo眼镜工厂」**（演示数据，merchant_name 为空）
  · `lc_merchant_wo_process`（加工流程表）**0 条记录** —— 从来没用过
  · 无加工人员/工位相关表
  · `lc_merchant_wo_process` 的字段说明真相：
      assigned_worker  加工人  ← 门店内部的人
      wage_amount      工费    ← 按件算工钱，不是工厂结算
      outsourced       是否外包  ← 外包是可选项，默认不是
      outsourced_to / outsource_cost  外包对象与成本
    → 加工在门店内部完成，外包只是可选项

v3 改为：门店加工台自己推进工序，无工厂概念。
"""
import io, os

BASE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(BASE, '_design_app_proc3.html')

HTML = u'''<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>LensCabin 店员端 App · 加工台（本店自己加工）</title>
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
.chip.on{background:#3b82f6;color:#fff;border-color:#3b86f6;font-weight:500}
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

/* 门店加工台定位条 */
.bench{background:linear-gradient(140deg,#0f766e,#115e59);border-radius:11px;padding:11px 12px;
  margin-bottom:10px;color:#fff}
.bench .t1{font-size:12px;font-weight:700;display:flex;align-items:center;gap:5px;margin-bottom:7px}
.bench .rule{font-size:10.5px;line-height:1.7;background:rgba(255,255,255,.14);border-radius:7px;
  padding:8px 9px}
.bench .rule b{color:#fde68a}
.bench .cnt{display:flex;gap:8px;margin-top:9px}
.bench .cnt .c{flex:1;text-align:center;background:rgba(255,255,255,.13);border-radius:7px;padding:6px 3px}
.bench .cnt .c .v{font-size:17px;font-weight:700;font-variant-numeric:tabular-nums}
.bench .cnt .c .l{font-size:9.5px;opacity:.88}

/* 加工任务卡 */
.pc{background:#fff;border-radius:10px;padding:10px 11px;margin-bottom:8px;
  box-shadow:0 1px 2px rgba(0,0,0,.04)}
.pc .ph{display:flex;align-items:flex-start;gap:7px;margin-bottom:7px}
.pc .who{flex:1;min-width:0}
.pc .who .nm{font-size:14px;font-weight:600;color:#181818;display:flex;align-items:center;gap:5px}
.pc .who .sub{font-size:11px;color:#8e8e93;margin-top:1px}

.src{background:#f0f9ff;border:1px solid #bae6fd;border-radius:7px;padding:7px 9px;
  font-size:11px;color:#075985;line-height:1.65;margin-bottom:7px}
.src .lv{display:inline-block;font-size:9.5px;padding:1px 6px;border-radius:6px;margin-right:5px;
  font-weight:700;vertical-align:1px}
.lv-item{background:#3b82f6;color:#fff}
.lv-cat{background:#0e7490;color:#fff}
.lv-def{background:#f59e0b;color:#fff}

.pc .rx{font-size:11.5px;color:#3f3f46;background:#f8fafc;border-radius:6px;padding:7px 9px;
  margin-bottom:7px;line-height:1.6}
.pc .rx .t{font-size:10px;color:#8e8e93;margin-bottom:3px}
.pc .rx .eyes{display:flex;gap:7px}
.pc .rx .eye{flex:1}
.pc .rx .eye .el{font-size:9.5px;color:#8e8e93}
.pc .rx .eye .ev{font-size:12px;font-weight:600;color:#181818;font-variant-numeric:tabular-nums}
.pc .rx .eye .ev.miss{color:#dc2626;font-weight:500}
.pc .rx .pd{font-size:10.5px;color:#8e8e93;margin-top:4px}

/* 工序进度：门店内部四道工序 */
.steps{display:flex;align-items:center;margin:7px 0 8px}
.steps .s{flex:1;display:flex;flex-direction:column;align-items:center;gap:3px;position:relative}
.steps .s .d{width:19px;height:19px;border-radius:50%;background:#e4e4e7;color:#71717a;
  display:flex;align-items:center;justify-content:center;font-size:10px;font-weight:700;z-index:2}
.steps .s .t{font-size:9px;color:#8e8e93;text-align:center;line-height:1.3}
.steps .s.done .d{background:#0f766e;color:#fff}
.steps .s.done .t{color:#115e59;font-weight:600}
.steps .s.now .d{background:#3b82f6;color:#fff;box-shadow:0 0 0 3px #bfdbfe}
.steps .s.now .t{color:#1e40af;font-weight:700}
.steps .s.err .d{background:#dc2626;color:#fff}
.steps .s.err .t{color:#b91c1c;font-weight:600}
.steps .s::before{content:'';position:absolute;top:9px;left:-50%;width:100%;height:2px;
  background:#e4e4e7;z-index:1}
.steps .s:first-child::before{display:none}
.steps .s.done::before{background:#0f766e}

/* 加工人分配 */
.assign{display:flex;align-items:center;gap:8px;background:#f8fafc;border:1px solid #e2e8f0;
  border-radius:7px;padding:8px 9px;margin-bottom:7px}
.assign .who2{font-size:15px}
.assign .tx{flex:1}
.assign .tx .t{font-size:12.5px;font-weight:600;color:#181818}
.assign .tx .d{font-size:10.5px;color:#8e8e93;margin-top:1px}
.assign .chg{font-size:11.5px;color:#3b82f6;cursor:pointer;padding:5px 8px;
  border:1px solid #bfdbfe;border-radius:6px;background:#fff}

.pc .acts{display:flex;gap:6px}
.pc .acts .b{flex:1;height:31px;border:0;border-radius:6px;font-size:12px;cursor:pointer;
  font-family:inherit;background:#f4f4f5;color:#3f3f46;font-weight:500}
.pc .acts .b.pri{background:#0f766e;color:#fff}
.pc .acts .b.grn{background:#059669;color:#fff}
.pc .acts .b.dan{background:#fee2e2;color:#b91c1c}
.pc .acts .b.blu{background:#3b82f6;color:#fff}

.tag{font-size:9.5px;padding:1px 6px;border-radius:7px;font-weight:600;white-space:nowrap}
.tg-ship{background:#dbeafe;color:#1e40af}
.tg-store{background:#dcfce7;color:#166534}
.tg-self{background:#fef3c7;color:#92400e}
.tg-err{background:#fee2e2;color:#991b1b}
.tg-wait{background:#f1f5f9;color:#64748b}
.tg-urgent{background:#fde68a;color:#92400e}

.skip{background:#fff;border-radius:10px;padding:10px 11px;margin-bottom:8px;
  box-shadow:0 1px 2px rgba(0,0,0,.04)}
.skip .why{background:#f8fafc;border:1px solid #e2e8f0;border-radius:6px;padding:7px 9px;
  font-size:11px;color:#475569;line-height:1.65;margin-top:7px}
.skip .why b{color:#334155}

/* 外包（可选项，默认关闭） */
.out{background:#fff;border:1.5px dashed #94a3b8;border-radius:10px;padding:11px;margin-bottom:8px}
.out .oh{font-size:12px;font-weight:700;color:#475569;margin-bottom:8px;
  display:flex;align-items:center;gap:6px}
.swrow{display:flex;align-items:center;gap:9px;padding:9px 10px;background:#f8fafc;
  border-radius:8px;margin-bottom:8px}
.swrow .l{flex:1}
.swrow .l .t{font-size:12.5px;color:#181818;font-weight:600}
.swrow .l .d{font-size:10.5px;color:#8e8e93;margin-top:2px;line-height:1.5}
.tg2{width:44px;height:25px;border-radius:13px;background:#d4d4d8;position:relative;
  cursor:pointer;transition:background .2s;flex-shrink:0}
.tg2.on{background:#f59e0b}
.tg2 i{position:absolute;top:2.5px;left:2.5px;width:20px;height:20px;border-radius:50%;background:#fff;
  transition:transform .2s;box-shadow:0 1px 3px rgba(0,0,0,.2)}
.tg2.on i{transform:translateX(19px)}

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
  <h1>加工台 · <b style="color:#34d399">本店自己加工</b></h1>
  <p>生产库实查：<code style="color:#a1a1aa">lc_factory</code> 只有 1 条「<b style="color:#f59e0b">Demo眼镜工厂</b>」是演示数据，
     <code style="color:#a1a1aa">lc_merchant_wo_process</code> <b>0 条记录</b><br>
     加工由门店内部人员完成（表里有 <code style="color:#a1a1aa">assigned_worker 加工人</code>、
     <code style="color:#a1a1aa">wage_amount 工费</code>），<b>外包是可选项</b></p>
</div>

<div class="phones">

<!-- ============ 屏 1 · 加工台任务列表 ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 1</b> 加工台 · 门店自己推进 <span class="badge p">无工厂推送</span></div>
  <div class="screen" id="sc1">
    <div class="topbar">
      <h1>加工台</h1>
      <div class="tt" onclick="toast(this,'设置')">⚙️</div>
    </div>

    <div class="chips">
      <span class="chip on">待开工 <span class="c">70</span></span>
      <span class="chip">加工中 <span class="c">4</span></span>
      <span class="chip">质检 <span class="c">2</span></span>
      <span class="chip">待交付 <span class="c">3</span></span>
      <span class="chip">处方待确认 <span class="c">3</span></span>
    </div>

    <div class="scroll">
      <div class="bench">
        <div class="t1">🏪 本店加工台</div>
        <div class="rule">
          <b>本店自己加工，没有工厂推送</b>。<br>
          开单后进本店的加工队列，<b>分配给店里的加工师傅</b>在本店完成磨边装配。<br>
          判定仍按商品设置里的「需要加工」勾选框（<b>选中=需要，取消=不需要</b>）。
        </div>
        <div class="cnt">
          <div class="c"><div class="v">4</div><div class="l">加工中</div></div>
          <div class="c"><div class="v">3</div><div class="l">加工师傅在岗</div></div>
          <div class="c"><div class="v">0</div><div class="l">外包中</div></div>
        </div>
      </div>

      <!-- 加工中：已分配师傅 -->
      <div class="pc">
        <div class="ph">
          <div class="who">
            <div class="nm">陈静 <span class="tag tg-store">到店</span>
              <span class="tag tg-urgent">顾客在等</span></div>
            <div class="sub">今天 09:15 · 已等 3 小时</div>
          </div>
        </div>
        <div class="src">
          <span class="lv lv-item">商品开关</span>
          <b>近视成镜配镜套餐A</b> 勾选了「需要加工」→ 进本店加工台
        </div>
        <div class="assign">
          <div class="who2">👓</div>
          <div class="tx">
            <div class="t">李师傅（本店加工）</div>
            <div class="d">已开工 09:40 · 工费 ¥15/副</div>
          </div>
          <div class="chg" onclick="toast(this,'切换加工师傅')">换人</div>
        </div>
        <div class="rx">
          <div class="t">处方（磨片依据）</div>
          <div class="eyes">
            <div class="eye"><div class="el">右眼 OD</div><div class="ev">-3.00 / -0.50 / 180</div></div>
            <div class="eye"><div class="el">左眼 OS</div><div class="ev">-3.00 / -0.50 / 175</div></div>
          </div>
          <div class="pd">PD 32.0mm</div>
        </div>
        <div class="steps">
          <div class="s done"><div class="d">✓</div><div class="t">开单<br>入队</div></div>
          <div class="s now"><div class="d">2</div><div class="t">加工中</div></div>
          <div class="s"><div class="d">3</div><div class="t">质检</div></div>
          <div class="s"><div class="d">4</div><div class="t">交付</div></div>
        </div>
        <div class="acts">
          <button class="b blu" onclick="toast(this,'打开磨边机参数面板')">⚙️ 加工参数</button>
          <button class="b pri" onclick="toast(this,'已完成，转质检')">完成加工</button>
        </div>
      </div>

      <!-- 待开工 -->
      <div class="pc">
        <div class="ph">
          <div class="who">
            <div class="nm">刘敏 <span class="tag tg-ship">快递</span></div>
            <div class="sub">10-16 下单 · 收件：杭州西湖区</div>
          </div>
        </div>
        <div class="src">
          <span class="lv lv-item">商品开关</span>
          <b>1.67防蓝光近视镜片</b> 勾选「需要加工」<br>
          <span class="lv lv-cat">分类</span>镜架未勾选，不磨
        </div>
        <div class="assign">
          <div class="who2">⏳</div>
          <div class="tx">
            <div class="t" style="color:#b45309">未分配加工人</div>
            <div class="d">已排队 1 天 3 小时</div>
          </div>
          <div class="chg" onclick="toast(this,'选择加工师傅')">分配</div>
        </div>
        <div class="rx">
          <div class="t">处方（磨片依据）</div>
          <div class="eyes">
            <div class="eye"><div class="el">右眼 OD</div><div class="ev">-2.75 / -0.50 / 175</div></div>
            <div class="eye"><div class="el">左眼 OS</div><div class="ev">-2.75 / -0.50 / 180</div></div>
          </div>
          <div class="pd">PD 31.5mm · <b style="color:#64748b">膜层待确认（绿膜/蓝膜/加硬）</b></div>
        </div>
        <div class="steps">
          <div class="s done"><div class="d">✓</div><div class="t">开单<br>入队</div></div>
          <div class="s now"><div class="d">2</div><div class="t">待开工</div></div>
          <div class="s"><div class="d">3</div><div class="t">质检</div></div>
          <div class="s"><div class="d">4</div><div class="t">发货</div></div>
        </div>
        <div class="acts">
          <button class="b" onclick="toast(this,'核对验光单原图')">核对处方</button>
          <button class="b pri" onclick="toast(this,'已开工，分配给李师傅')">开始加工</button>
        </div>
      </div>

      <!-- 处方待确认 -->
      <div class="pc">
        <div class="ph">
          <div class="who">
            <div class="nm">李芳 <span class="tag tg-err">处方待确认</span>
              <span class="tag tg-self">自提</span></div>
            <div class="sub">10-15 下单 · 已等 2 天</div>
          </div>
        </div>
        <div class="src">
          <span class="lv lv-item">商品开关</span>
          <b>1.74超薄近视镜片</b> 勾选「需要加工」→ 进本店加工台
        </div>
        <div class="rx">
          <div class="t">处方（不完整）</div>
          <div class="eyes">
            <div class="eye"><div class="el">右眼 OD</div>
              <div class="ev">-2.75 / -0.50 / <span class="miss">轴位?</span></div></div>
            <div class="eye"><div class="el">左眼 OS</div><div class="ev miss">度数未确认</div></div>
          </div>
          <div class="pd">⚠️ 顾客未回复散光轴位 —— <b style="color:#dc2626">处方不全不能开工</b></div>
        </div>
        <div class="steps">
          <div class="s err"><div class="d">!</div><div class="t">待确认<br>处方</div></div>
          <div class="s"><div class="d">2</div><div class="t">待开工</div></div>
          <div class="s"><div class="d">3</div><div class="t">质检</div></div>
          <div class="s"><div class="d">4</div><div class="t">取货</div></div>
        </div>
        <div class="acts">
          <button class="b dan" onclick="toast(this,'已拨顾客电话')">⚠️ 催确认处方</button>
          <button class="b pri" onclick="toast(this,'补齐处方后可开工')">补齐处方</button>
        </div>
      </div>

      <!-- 不进加工 -->
      <div class="skip">
        <div class="why">
          ☑️ <b>硬质镜盒</b>：勾选框<b>未勾选</b><br>
          ✗ 订单内无任何商品勾选「需要加工」<br>
          → <b>不进本店加工台，直接走发货</b>
        </div>
      </div>
    </div>

    <div class="tabbar">
      <div class="t"><span class="ic">💬</span>开单</div>
      <div class="t"><span class="ic">📋</span>待办</div>
      <div class="t"><span class="ic">📦</span>发货</div>
      <div class="t"><span class="ic">🕘</span>记录</div>
      <div class="t on"><span class="ic">⚙️</span>加工台</div>
    </div>
    <div class="mini-toast" id="mt1"></div>
  </div>
  <div class="note">
    <b>屏 1 · 加工台（v3，改掉了「推送工厂」）</b><br>
    v2 我把底部做成「推送工厂」—— <span class="c">那是不存在的事实</span>。
    生产库证据：唯一的工厂叫「<b>Demo眼镜工厂</b>」（演示数据），加工流程表
    <span class="c">0 条记录</span>。<br>
    现在改成<span class="k">本店加工台</span>：开单后进本店队列 →
    <span class="k">分配给店里的加工师傅</span> → 本店完成磨边装配 → 质检 → 交付。<br>
    每张卡有<span class="k">「加工人」栏</span>（谁在做、开工多久、工费多少），可换人；
    没分配的时间也标出来（「已排队 1 天 3 小时」），导购才会主动去派活。<br>
    加工步骤从 5 步简化为 <span class="k">4 步</span>（开单入队 → 加工 → 质检 → 交付）——
    没有「推送工厂」这一环了。
  </div>
</div>

<!-- ============ 屏 2 · 加工工位详情 ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 2</b> 加工中 · 本店工位 <span class="badge k">度数命门</span></div>
  <div class="screen" id="sc2">
    <div class="topbar">
      <div class="tt" onclick="toast(this,'返回')">‹</div>
      <h1 style="text-align:center;flex:0;margin:0 auto">加工中</h1>
      <div class="tt" onclick="toast(this,'更多')">⋯</div>
    </div>

    <div class="scroll full">
      <div style="background:#fff;margin:10px;padding:12px;border-radius:10px">
        <div style="display:flex;align-items:center;gap:7px;margin-bottom:9px">
          <div style="flex:1">
            <div style="font-size:15px;font-weight:700;color:#181818">陈静 · #A2026101712</div>
            <div style="font-size:11px;color:#8e8e93;margin-top:2px">今天 09:15 · 到店 · ¥880</div>
          </div>
          <span class="tag tg-store">到店</span>
        </div>

        <!-- 加工人 -->
        <div class="assign">
          <div class="who2">👓</div>
          <div class="tx">
            <div class="t">李师傅（本店加工）</div>
            <div class="d">开工 09:40 · 已 32 分钟 · 工费 ¥15/副</div>
          </div>
          <div class="chg" onclick="toast(this,'切换加工师傅')">换人</div>
        </div>

        <!-- 加工台设备/参数 -->
        <div style="border-top:1px solid #f1f1f3;padding-top:10px;margin-bottom:10px">
          <div style="font-size:12px;font-weight:700;color:#181818;margin-bottom:7px">⚙️ 加工参数（本机）</div>
          <div style="font-size:12px;color:#3f3f46;line-height:1.95">
            <div>· 磨边机：<b>本机 1 号机</b></div>
            <div>· 镜片：1.56 非球面 · <b>膜层：待确认</b></div>
            <div>· 中心厚 / 边缘厚：待磨边机计算</div>
            <div>· 瞳距 PD 32.0mm（<b style="color:#059669">按处方，不许改</b>）</div>
            <div>· 镜架：板材方框（<b style="color:#64748b">只装配，不磨</b>）</div>
          </div>
          <div style="background:#fffbeb;border:1px solid #fde68a;border-radius:7px;padding:8px 10px;
            font-size:11px;color:#92400e;line-height:1.65;margin-top:8px">
            ⚠️ <b>膜层还没确认</b> —— 绿膜 / 蓝膜 / 加硬差价不小。<br>
            磨完就是钱，<b style="color:#991b1b">开工前先跟顾客确认</b>。
          </div>
        </div>

        <!-- 处方 -->
        <div style="border-top:1px solid #f1f1f3;padding-top:10px;margin-bottom:10px">
          <div style="font-size:12px;font-weight:700;color:#181818;margin-bottom:8px">
            👓 处方（磨片依据）
            <span style="font-size:10px;color:#dc2626;font-weight:500">· 逐项核对</span></div>
          <div style="display:flex;gap:8px;margin-bottom:8px">
            <div style="flex:1;background:#f8fafc;border-radius:7px;padding:9px">
              <div style="font-size:10px;color:#8e8e93">右眼 OD</div>
              <div style="font-size:14px;font-weight:700;color:#181818;margin:3px 0">-3.00</div>
              <div style="font-size:12px;color:#3f3f46;font-variant-numeric:tabular-nums">-0.50 / 180</div>
            </div>
            <div style="flex:1;background:#f8fafc;border-radius:7px;padding:9px">
              <div style="font-size:10px;color:#8e8e93">左眼 OS</div>
              <div style="font-size:14px;font-weight:700;color:#181818;margin:3px 0">-3.00</div>
              <div style="font-size:12px;color:#3f3f46;font-variant-numeric:tabular-nums">-0.50 / 175</div>
            </div>
          </div>
          <div style="display:flex;gap:7px;margin-bottom:9px">
            <div style="flex:1;height:64px;background:#f8fafc;border:1px solid #e4e4e7;border-radius:8px;
              display:flex;align-items:center;justify-content:center;font-size:23px">📄</div>
            <div style="flex:1;height:64px;background:#f8fafc;border:1px solid #e4e4e7;border-radius:8px;
              display:flex;align-items:center;justify-content:center;font-size:23px">📷</div>
          </div>
          <div style="font-size:10.5px;color:#8e8e93;line-height:1.55">
            验光单原图 · 与识别值不一致时<span style="color:#dc2626;font-weight:600">以原图为准</span>
          </div>
        </div>

        <!-- 质检 -->
        <div style="background:#f0fdf4;border:1px solid #bbf7d0;border-radius:8px;padding:9px 10px;
          font-size:11px;color:#166534;line-height:1.7">
          ✓ <b>完成后必检</b>：度数与处方是否一致 · 瞳距是否对准 ·
          有无划痕崩边 · 镜架是否变形<br>
          <span style="opacity:.85">度数磨错 = 顾客收到错的一副，不可逆</span>
        </div>
      </div>
    </div>

    <div class="tabbar">
      <div class="t" onclick="toast(this,'暂停')">暂停</div>
      <div class="t" style="background:#0f766e;color:#fff;font-weight:600"
        onclick="toast(this,'已完成，转质检')">完成加工</div>
      <div class="t" onclick="toast(this,'标记异常')">异常</div>
    </div>
    <div class="mini-toast" id="mt2"></div>
  </div>
  <div class="note">
    <b>屏 2 · 加工中</b><br>
    这一屏是<span class="c">给本店加工师傅用的工位屏</span>，所以：<br>
    · <span class="k">加工参数在本机完成</span>：磨边机编号、膜层、中心厚边缘厚 —— 都是门店自己的活<br>
    · <span class="k">PD 标注「按处方，不许改」</span> —— 瞳距改了整副就歪<br>
    · 镜架标注「只装配，不磨」—— 磨的是镜片<br>
    · <span class="c">膜层未确认标红拦在开工前</span> —— 磨完就是钱<br>
    · 底栏是「<span class="k">暂停 / 完成加工 / 异常</span>」，不是「推送工厂」。
  </div>
</div>

<!-- ============ 屏 3 · 外包（可选项，默认关） ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 3</b> 外包 · 默认不做 <span class="badge k">可选项</span></div>
  <div class="screen" id="sc3">
    <div class="topbar">
      <div class="tt" onclick="toast(this,'返回')">‹</div>
      <h1 style="text-align:center;flex:0;margin:0 auto">是否外包</h1>
      <div class="tt" onclick="toast(this,'关闭')">✕</div>
    </div>

    <div class="scroll full">
      <div class="bench" style="background:linear-gradient(140deg,#334155,#1e293b)">
        <div class="t1">🏪 默认：本店自己加工</div>
        <div class="rule">
          <b>外包是例外，不是常规。</b><br>
          只有本店做不了（特殊工艺 / 超大镜框 / 本店设备故障）才外包。<br>
          外包要额外走一遍<b>寄送 + 等待 + 回收</b>，慢且容易丢件。
        </div>
        <div class="cnt">
          <div class="c"><div class="v">0</div><div class="l">进行中外包</div></div>
          <div class="c"><div class="v">4</div><div class="l">本店加工中</div></div>
          <div class="c"><div class="v">3</div><div class="l">师傅在岗</div></div>
        </div>
      </div>

      <div class="out">
        <div class="oh">📦 这单要外包吗？</div>
        <div class="swrow" id="sw3">
          <div class="l">
            <div class="t" id="swT3">🏪 否 · 本店自己加工</div>
            <div class="d" id="swD3">默认选项。本店师傅磨边装配，最快最省</div>
          </div>
          <div class="tg2" id="tg3" onclick="tgFlip(this)"><i></i></div>
        </div>
      </div>

      <!-- 外包表单：默认隐藏 -->
      <div id="outF" style="display:none">
        <div class="out">
          <div class="oh">🚚 外包信息</div>
          <div class="fld" style="margin-bottom:9px">
            <label style="display:block;font-size:12px;color:#3f3f46;margin-bottom:5px">外包给谁 <span style="color:#dc2626">*</span></label>
            <select id="who3" style="width:100%;height:38px;border:1px solid #e4e4e7;border-radius:8px;padding:0 11px;font-size:14px;font-family:inherit">
              <option value="">请选择（本厂无外包记录，需手工填）</option>
            </select>
            <div style="font-size:10.5px;color:#8e8e93;margin-top:4px;line-height:1.5">
              ⚠️ 系统里唯一那条是「Demo眼镜工厂」演示数据，<b>不是真实可用的外包方</b>，
              实际请填外面合作的手工磨片档口
            </div>
          </div>
          <div class="fld" style="margin-bottom:9px">
            <label style="display:block;font-size:12px;color:#3f3f46;margin-bottom:5px">外包单价 <span style="color:#dc2626">*</span></label>
            <input id="cost3" placeholder="0.00"
              style="width:100%;height:38px;border:1px solid #e4e4e7;border-radius:8px;padding:0 11px;font-size:14px;font-family:inherit">
          </div>
          <div class="fld" style="margin-bottom:9px">
            <label style="display:block;font-size:12px;color:#3f3f46;margin-bottom:5px">预计完成天数</label>
            <input id="day3" value="3"
              style="width:100%;height:38px;border:1px solid #e4e4e7;border-radius:8px;padding:0 11px;font-size:14px;font-family:inherit">
            <div style="font-size:10.5px;color:#b45309;margin-top:4px;line-height:1.5">
              ⚠️ 外包要额外 2~3 天寄送等待，<b>答应顾客的时间要算进去</b>
            </div>
          </div>
          <div class="fld" style="margin-bottom:10px">
            <label style="display:block;font-size:12px;color:#3f3f46;margin-bottom:5px">外包原因 <span style="color:#dc2626">*</span></label>
            <select id="why3" style="width:100%;height:38px;border:1px solid #e4e4e7;border-radius:8px;padding:0 11px;font-size:14px;font-family:inherit">
              <option value="">请选择原因（必填，防乱用外包）</option>
              <option>本店设备故障/临时无磨边机</option>
              <option>特殊工艺（超薄/超高度数/异形镜架）</option>
              <option>本店当日产能已满，顾客等不及</option>
              <option>其他（需说明）</option>
            </select>
          </div>
          <div style="background:#fffbeb;border:1px solid #fde68a;border-radius:7px;padding:8px 10px;
            font-size:11px;color:#92400e;line-height:1.65;margin-bottom:10px">
            📌 <b>外包单要单独盯</b>：寄出后跟踪、回收后入库，
            丢了件算谁的必须提前说清楚。
          </div>
          <div style="display:flex;gap:8px">
            <button class="b" onclick="toast(this,'已取消')"
              style="flex:1;height:40px;border:1px solid #d4d4d8;border-radius:8px;background:#fff;
              font-size:14px;color:#3f3f46;cursor:pointer;font-family:inherit">取消</button>
            <button class="b" id="ok3" onclick="okOut()"
              style="flex:2;height:40px;border:0;border-radius:8px;background:#f59e0b;color:#fff;
              font-size:14.5px;font-weight:600;cursor:pointer;font-family:inherit">确认外包</button>
          </div>
        </div>
      </div>

      <!-- 本店加工（默认）时显示的说明 -->
      <div id="ownF" style="background:#fff;border-radius:10px;padding:12px;margin:0 10px">
        <div style="font-size:12px;font-weight:700;color:#0f766e;margin-bottom:8px;
          display:flex;align-items:center;gap:6px">🏪 本店加工怎么走</div>
        <div style="font-size:11.5px;color:#3f3f46;line-height:1.9">
          <div>1️⃣ 开单后自动进本店加工队列（商品勾了「需要加工」才进）</div>
          <div>2️⃣ 在加工台点「分配」选一位加工师傅</div>
          <div>3️⃣ 师傅在本机开工 → 磨边装配 → 点「完成加工」</div>
          <div>4️⃣ <b style="color:#b91c1c">质检必做</b>：度数 / 瞳距 / 外观</div>
          <div>5️⃣ 到店单当面交付 · 快递单转发货流程</div>
        </div>
        <div style="background:#f0fdf4;border:1px solid #bbf7d0;border-radius:7px;padding:8px 10px;
          margin-top:9px;font-size:11px;color:#166534;line-height:1.6">
          ✅ 实测当前：<b>外包 0 单</b> · 本店加工中 4 单 · 师傅在岗 3 人<br>
          <span style="opacity:.85">说明日常就是本店自己加工，外包基本不用</span>
        </div>
      </div>
      <div style="height:10px"></div>
    </div>
    <div class="mini-toast" id="mt3"></div>
  </div>
  <div class="note">
    <b>屏 3 · 外包（可选项，默认关）</b><br>
    因为加工是<span class="c">本店自己做的</span>，外包只是<b>例外通道</b>，所以：<br>
    · <span class="k">默认选项是「否 · 本店自己加工」</span>，不是「要不要外包」<br>
    · 开外包要填<b>四样</b>：外包给谁 / 单价 / 预计天数 / <span class="c">外包原因（必填）</span><br>
    · 提醒「外包要额外 2~3 天寄送等待，<b>答应顾客的时间要算进去</b>」<br>
    · 明写<span class="k">系统里唯一那条「Demo眼镜工厂」是演示数据，不是真实可用外包方</span><br>
    · 底部显示「本店加工怎么走」五步，让导购知道默认路径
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
  var on = el.classList.toggle('on');
  var t = document.getElementById('swT3');
  var d = document.getElementById('swD3');
  var of = document.getElementById('outF');
  var ow = document.getElementById('ownF');
  if (on) {
    t.textContent = '🚚 是 · 送到外面磨';
    d.textContent = '例外通道 · 需填外包方与原因';
    of.style.display = '';
    ow.style.display = 'none';
    toast(el, '切换为外包 · 需补齐外包信息');
  } else {
    t.textContent = '🏪 否 · 本店自己加工';
    d.textContent = '默认选项。本店师傅磨边装配，最快最省';
    of.style.display = 'none';
    ow.style.display = '';
    toast(el, '切回本店自己加工（推荐）');
  }
}

function okOut(){
  var who = document.getElementById('who3');
  var cost = document.getElementById('cost3');
  var why = document.getElementById('why3');
  var ok = document.getElementById('ok3');
  var miss = [];
  if (!who.value) miss.push('外包方');
  if (!cost.value.trim()) miss.push('单价');
  if (!why.value) miss.push('原因');
  if (miss.length) {
    /* 不禁用按钮，点了明确说差什么（禁用点了没反应= 静默失败） */
    toast(ok, '还差：' + miss.join(' / '));
    return;
  }
  toast(ok, '已标记为外包，记得登记寄出并跟踪');
}

window.__READY = true;
</script>
</body></html>'''

io.open(OUT, 'w', encoding='utf-8', newline='').write(HTML)
print('已生成:', OUT)
print('大小:', len(HTML), 'bytes')
print('屏数:', HTML.count('class="screen"'))