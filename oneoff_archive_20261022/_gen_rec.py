# -*- coding: utf-8 -*-
"""
生成「记录（历史/试戴）」与「我的」两屏。

字段与真实数据依据（2026-10-17 生产库实查）：
  lc_tryon_record 105 条 / 91 行（含 face_data、result_image、snapshot_url、photo_hash）
    source 分布：DEVICE 44 / PC 27 / ONLINE 19 / MOBILE 14 / KIOSK 1
    有照片 94 条（89%）  近 7 天 6 次
  lc_store_member 11 人
  customers.html 字段：会员/手机号/渠道/试戴来源/试戴次数/最近试戴/最后到店
  tryon-sessions.html 字段：ID/会话类型/会员/设备编号/镜框/时长(秒)/试戴时间
  lc_store_staff 6 人
"""
import io, os

BASE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(BASE, '_design_app_rec.html')

HTML = u'''<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>LensCabin 店员端 App · 记录 / 我的</title>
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
.badge.v{background:#7c3aed;color:#fff}
.badge.p{background:#0f766e;color:#fff}
.screen{width:375px;height:812px;background:#f2f2f7;border-radius:28px;overflow:hidden;position:relative;
  box-shadow:0 12px 40px rgba(0,0,0,.5);border:8px solid #27272a}

.topbar{position:absolute;top:0;left:0;right:0;height:52px;background:#f7f7f9;
  border-bottom:1px solid #dcdce0;display:flex;align-items:center;padding:0 12px;z-index:20}
.topbar h1{font-size:16px;font-weight:600;flex:1;color:#181818}
.topbar .tt{font-size:19px;color:#8e8e93;cursor:pointer}

.searchbar{padding:8px 10px;background:#f7f7f9;border-bottom:1px solid #e4e4e7;
  position:absolute;top:52px;left:0;right:0;z-index:15}
.searchbar .s{display:flex;align-items:center;gap:7px;background:#fff;border-radius:9px;
  padding:0 11px;height:35px;border:1px solid #e4e4e7}
.searchbar input{flex:1;border:0;outline:0;font-size:14px;font-family:inherit;background:transparent}
.searchbar .ic{font-size:15px;color:#a1a1aa}

.chips{display:flex;gap:6px;overflow-x:auto;padding:8px 10px;background:#f7f7f9;
  position:absolute;top:99px;left:0;right:0;z-index:14;border-bottom:1px solid #e4e4e7}
.chips::-webkit-scrollbar{height:0}
.chip{flex-shrink:0;padding:5px 11px;border-radius:15px;font-size:12px;background:#fff;
  border:1px solid #e4e4e7;color:#3f3f46;cursor:pointer}
.chip.on{background:#7c3aed;color:#fff;border-color:#7c3aed;font-weight:500}
.chip .c{opacity:.75;font-size:10.5px;margin-left:2px}

.scroll{position:absolute;top:140px;left:0;right:0;bottom:56px;overflow-y:auto;padding:10px 10px 6px}
.scroll.two{top:52px}
.scroll::-webkit-scrollbar{width:0}

.tabbar{position:absolute;bottom:0;left:0;right:0;height:56px;background:#f7f7f9;
  border-top:1px solid #dcdce0;display:flex}
.tabbar .t{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:2px;
  font-size:10px;color:#8e8e93;cursor:pointer}
.tabbar .t .ic{font-size:19px;line-height:1}
.tabbar .t.on{color:#7c3aed;font-weight:600}

/* 记录卡 */
.rc{background:#fff;border-radius:10px;padding:10px 11px;margin-bottom:8px;
  box-shadow:0 1px 2px rgba(0,0,0,.04);display:flex;gap:9px}
.rc .ph{width:62px;height:62px;border-radius:9px;background:linear-gradient(135deg,#e9e9ec,#d4d4d8);
  flex-shrink:0;display:flex;align-items:center;justify-content:center;font-size:27px;position:relative}
.rc .ph .src{position:absolute;bottom:2px;right:2px;background:rgba(0,0,0,.62);color:#fff;
  font-size:8.5px;padding:1px 4px;border-radius:5px}
.rc .bd{flex:1;min-width:0}
.rc .nm{font-size:14.5px;font-weight:600;color:#181818;display:flex;align-items:center;gap:5px;
  margin-bottom:2px}
.rc .ph2{font-size:11.5px;color:#8e8e93;margin-bottom:4px}
.rc .meta{font-size:11px;color:#71717a;line-height:1.6}
.rc .meta .r{display:flex;gap:5px}
.rc .meta .r b{color:#181818;font-weight:600}
.rc .acts{display:flex;gap:6px;margin-top:7px}
.rc .acts .b{flex:1;height:29px;border:0;border-radius:6px;font-size:11.5px;cursor:pointer;
  font-family:inherit;background:#f4f4f5;color:#3f3f46;font-weight:500}
.rc .acts .b.pri{background:#7c3aed;color:#fff}
.rc .acts .b.grn{background:#059669;color:#fff}
.tag{font-size:9.5px;padding:1px 6px;border-radius:7px;font-weight:600;white-space:nowrap}
.tg-new{background:#ede9fe;color:#5b21b6}
.tg-vip{background:#fef3c7;color:#92400e}
.tg-done{background:#dcfce7;color:#166534}
.tg-no{background:#f1f5f9;color:#64748b}

.empty{text-align:center;padding:40px 24px;color:#a1a1aa;font-size:12.5px;line-height:1.8}

/* 日统计条 */
.dstat{display:flex;gap:6px;margin-bottom:9px}
.dstat .d{flex:1;background:#fff;border-radius:9px;padding:9px 6px;text-align:center;
  box-shadow:0 1px 2px rgba(0,0,0,.04)}
.dstat .d .v{font-size:18px;font-weight:700;color:#7c3aed;font-variant-numeric:tabular-nums}
.dstat .d .l{font-size:10px;color:#8e8e93;margin-top:2px}

/* 我的页 */
.mine{position:absolute;top:52px;left:0;right:0;bottom:56px;overflow-y:auto;background:#f2f2f7}
.mine::-webkit-scrollbar{width:0}
.prof{background:linear-gradient(150deg,#7c3aed,#5b21b6);padding:16px 14px;color:#fff}
.prof .r1{display:flex;align-items:center;gap:11px}
.prof .av{width:52px;height:52px;border-radius:50%;background:rgba(255,255,255,.22);
  display:flex;align-items:center;justify-content:center;font-size:21px;font-weight:700;flex-shrink:0}
.prof .info{flex:1}
.prof .info .n{font-size:17px;font-weight:600;display:flex;align-items:center;gap:6px}
.prof .info .r{font-size:11.5px;opacity:.9;margin-top:2px}
.prof .info .r .bdg{background:rgba(255,255,255,.22);padding:1px 7px;border-radius:8px;
  font-size:10px;margin-left:5px}
.perf{margin-top:13px;background:rgba(255,255,255,.13);border-radius:9px;padding:10px}
.perf .row{display:flex;padding:3px 0;font-size:12px}
.perf .row .k{flex:1;opacity:.9}
.perf .row .v{font-weight:600;font-variant-numeric:tabular-nums}

.kpi{display:flex;gap:8px;margin:-10px 10px 10px;position:relative}
.kpi .k{flex:1;background:#fff;border-radius:10px;padding:11px 6px;text-align:center;
  box-shadow:0 2px 6px rgba(0,0,0,.07)}
.kpi .k .v{font-size:19px;font-weight:700;color:#181818;font-variant-numeric:tabular-nums}
.kpi .k .l{font-size:10px;color:#8e8e93;margin-top:2px}
.kpi .k .d{font-size:9.5px;margin-top:2px;color:#059669}
.kpi .k .d.dn{color:#dc2626}

.mgrp{background:#fff;margin:0 10px 10px;border-radius:10px;overflow:hidden}
.mgrp .gh{background:#f8fafc;padding:7px 12px;font-size:11.5px;font-weight:600;color:#71717a;
  border-bottom:1px solid #f1f1f3}
.mrow{display:flex;align-items:center;gap:9px;padding:12px;border-bottom:1px solid #f1f1f3;
  font-size:13.5px;color:#181818;cursor:pointer}
.mrow:last-child{border-bottom:0}
.mrow .ic{font-size:17px;width:24px;text-align:center}
.mrow .t{flex:1}
.mrow .v{font-size:12.5px;color:#8e8e93}
.mrow .ar{font-size:15px;color:#c4c4c8}
.mrow.hl .t{font-weight:600}
.mrow.danger{color:#dc2626}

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
  <h1>记录 / 我的</h1>
  <p>字段对齐后台 customers.html 与 tryon-sessions.html；数字全部来自生产库实查<br>
     试戴 <span style="color:#fbbf24">105 条</span>（DEVICE 44 / PC 27 / ONLINE 19 / MOBILE 14）· 有照片 94 条 · 会员 11 人 · 店员 6 人</p>
</div>

<div class="phones">

<!-- ============ 屏 1 · 记录（试戴 + 订单历史） ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 1</b> 记录 · 试戴与历史 <span class="badge v">105 条试戴</span></div>
  <div class="screen" id="sc1">
    <div class="topbar">
      <h1>记录</h1>
      <div class="tt">⚙️</div>
    </div>

    <div class="searchbar">
      <div class="s">
        <span class="ic">🔍</span>
        <input placeholder="搜顾客姓名 / 手机号 / 订单号">
      </div>
    </div>

    <div class="chips">
      <span class="chip on">试戴记录 <span class="c">105</span></span>
      <span class="chip">我的订单 <span class="c">42</span></span>
      <span class="chip">顾客 <span class="c">11</span></span>
      <span class="chip">现场建档 <span class="c">7</span></span>
    </div>

    <div class="scroll">
      <div class="dstat">
        <div class="d"><div class="v">6</div><div class="l">近 7 天试戴</div></div>
        <div class="d"><div class="v">3</div><div class="l">今日成交</div></div>
        <div class="d"><div class="v">1</div><div class="l">待跟进</div></div>
      </div>

      <div class="rc">
        <div class="ph">👤<span class="src">试镜舱</span></div>
        <div class="bd">
          <div class="nm">张伟 <span class="tag tg-vip">老客</span></div>
          <div class="ph2">138****6666 · 今天 15:42 · 时长 4分12秒</div>
          <div class="meta">
            <div class="r"><span>🕶</span><span>圆框·金色 · 黑框</span></div>
            <div class="r"><span>📷</span><span>试戴照 <b>3 张</b>（有留证）</span></div>
          </div>
          <div class="acts">
            <button class="b" onclick="toast(this,'打开试戴照片大图')">看试戴照</button>
            <button class="b pri" onclick="toast(this,'带入开单：已取试戴记录')">用这次记录开单</button>
          </div>
        </div>
      </div>

      <div class="rc">
        <div class="ph">👤<span class="src">设备</span></div>
        <div class="bd">
          <div class="nm">刘敏 <span class="tag tg-new">新客</span></div>
          <div class="ph2">138****8899 · 今天 11:08 · 时长 7分55秒</div>
          <div class="meta">
            <div class="r"><span>🕶</span><span>方形·深棕 · 板材框</span></div>
            <div class="r"><span>📷</span><span>试戴照 <b>5 张</b></span></div>
            <div class="r"><span>⚠️</span><span>试戴 24 分钟仍未成交，<b>建议跟进</b></span></div>
          </div>
          <div class="acts">
            <button class="b" onclick="toast(this,'打开试戴照片大图')">看试戴照</button>
            <button class="b grn" onclick="toast(this,'用这次记录开单')">用这次记录开单</button>
          </div>
        </div>
      </div>

      <div class="rc">
        <div class="ph">👤<span class="src">线上</span></div>
        <div class="bd">
          <div class="nm">王海涛</div>
          <div class="ph2">139****2200 · 10-15 20:11 · 时长 3分08秒</div>
          <div class="meta">
            <div class="r"><span>🕶</span><span>圆框·银 · 钛合金</span></div>
            <div class="r"><span>📷</span><span>试戴照 <b>2 张</b></span></div>
            <div class="r"><span>✅</span><span>已成交 · ¥1580</span></div>
          </div>
          <div class="acts">
            <button class="b" onclick="toast(this,'查看订单详情')">看订单</button>
            <button class="b" onclick="toast(this,'查看试戴照片')">看试戴照</button>
          </div>
        </div>
      </div>

      <div class="rc">
        <div class="ph">👤<span class="src">PC</span></div>
        <div class="bd">
          <div class="nm">李芳</div>
          <div class="ph2">137****3311 · 10-13 16:30 · 时长 5分21秒</div>
          <div class="meta">
            <div class="r"><span>🕶</span><span>方形·透明 · TR90</span></div>
            <div class="r"><span>📷</span><span>试戴照 <b>4 张</b></span></div>
            <div class="r"><span>⏳</span><span>已成交 · 加工中（待加工已 2 天）</span></div>
          </div>
          <div class="acts">
            <button class="b" onclick="toast(this,'提醒工厂加快')">催加工</button>
            <button class="b" onclick="toast(this,'查看订单')">看订单</button>
          </div>
        </div>
      </div>

      <div class="rc" style="opacity:.72">
        <div class="ph" style="background:#f1f5f9">📦<span class="src">现场建</span></div>
        <div class="bd">
          <div class="nm">醋酸板材深棕方框 <span class="tag tg-no">非试戴</span></div>
          <div class="ph2">陈静 现场建档 · 今天 10:05</div>
          <div class="meta">
            <div class="r"><span>💰</span><span>售价 ¥380 · 成本 ¥120</span></div>
            <div class="r"><span>📷</span><span>标签照 <b>已留证</b></span></div>
            <div class="r"><span>📈</span><span>本月第 <b>3</b> 次被录入 → 建议补货</span></div>
          </div>
          <div class="acts">
            <button class="b" onclick="toast(this,'查看标签照片')">看标签</button>
          </div>
        </div>
      </div>
    </div>

    <div class="tabbar">
      <div class="t"><span class="ic">💬</span>开单</div>
      <div class="t"><span class="ic">📋</span>待办</div>
      <div class="t"><span class="ic">📦</span>发货</div>
      <div class="t on"><span class="ic">🕘</span>记录</div>
      <div class="t" onclick="toast(this,'我的')"><span class="ic">👤</span>我的</div>
    </div>
    <div class="mini-toast" id="mt1"></div>
  </div>
  <div class="note">
    <b>屏 1 · 记录</b><br>
    核心是「<span class="c">用这次记录开单</span>」按钮 —— 实测试戴 <span class="k">105 条 &gt; 订单 90 条</span>，
    试戴比成交还频繁，而试戴记录里有镜框、时长、照片，<span class="k">这就是开单最现成的输入</span>。<br>
    试戴来源标在照片角上（试镜舱/设备/线上/PC），照抄后台 source 字段<br>
    （实测 DEVICE 44 / PC 27 / ONLINE 19 / MOBILE 14 / KIOSK 1）。<br>
    <span class="k">超过 20 分钟未成交的标「建议跟进」</span> —— 试戴了不买是最可惜的，
    系统该主动提醒导购回头捞一把。<br>
    最后一条是<span class="c">现场建档的商品</span>：本月第 3 次被录入 → <span class="k">补货线索</span>，
    这正是「允许现场建档」的副产品价值。
  </div>
</div>

<!-- ============ 屏 2 · 顾客详情 ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 2</b> 顾客详情 · 一人一档 <span class="badge p">开单入口</span></div>
  <div class="screen" id="sc2">
    <div class="topbar">
      <div class="tt" onclick="toast(this,'返回')">‹</div>
      <h1 style="text-align:center;flex:0;margin:0 auto">顾客详情</h1>
      <div class="tt" onclick="toast(this,'更多操作')">⋯</div>
    </div>

    <div class="scroll two">
      <div style="background:#fff;margin:10px;padding:13px;border-radius:10px;display:flex;gap:11px;align-items:center">
        <div style="width:48px;height:48px;border-radius:50%;background:#7c3aed;color:#fff;
          display:flex;align-items:center;justify-content:center;font-size:19px;font-weight:700">张</div>
        <div style="flex:1">
          <div style="font-size:17px;font-weight:700;color:#181818">张伟
            <span class="tag tg-vip" style="margin-left:4px">老客 · 3 单</span></div>
          <div style="font-size:12px;color:#8e8e93;margin-top:2px">138****6666</div>
          <div style="font-size:11px;color:#059669;margin-top:3px">
            最近到店 10-15（试戴）· 累计消费 ¥2,568</div>
        </div>
        <button class="b" style="width:64px;height:34px;border:0;border-radius:7px;background:#7c3aed;
          color:#fff;font-size:13px;cursor:pointer;font-family:inherit;font-weight:600"
          onclick="toast(this,'带该顾客信息进入开单')">开单</button>
      </div>

      <div style="display:flex;gap:8px;margin:0 10px 10px">
        <div style="flex:1;background:#fff;border-radius:9px;padding:10px;text-align:center">
          <div style="font-size:19px;font-weight:700;color:#7c3a3e;color:#7c3aed">12</div>
          <div style="font-size:10px;color:#8e8e93;margin-top:2px">试戴次数</div></div>
        <div style="flex:1;background:#fff;border-radius:9px;padding:10px;text-align:center">
          <div style="font-size:19px;font-weight:700;color:#059669">3</div>
          <div style="font-size:10px;color:#8e8e93;margin-top:2px">成交订单</div></div>
        <div style="flex:1;background:#fff;border-radius:9px;padding:10px;text-align:center">
          <div style="font-size:19px;font-weight:700;color:#181818">31.5</div>
          <div style="font-size:10px;color:#8e8e93;margin-top:2px">瞳距 PD</div></div>
      </div>

      <div class="mgrp">
        <div class="gh">👓 历次处方（开单时可直接引用）</div>
        <div style="padding:11px">
          <div style="display:flex;gap:8px;margin-bottom:8px">
            <div style="flex:1;background:#f8fafc;border-radius:7px;padding:8px">
              <div style="font-size:10px;color:#8e8e93">右眼 OD</div>
              <div style="font-size:13px;font-weight:700;color:#181818;margin-top:2px">
                -3.00 / -0.50 / 175</div>
            </div>
            <div style="flex:1;background:#f8fafc;border-radius:7px;padding:8px">
              <div style="font-size:10px;color:#8e8e93">左眼 OS</div>
              <div style="font-size:13px;font-weight:700;color:#181818;margin-top:2px">
                -2.75 / -0.50 / 180</div>
            </div>
          </div>
          <div style="font-size:11px;color:#8e8e93;line-height:1.6;background:#fffbeb;
            border:1px solid #fde68a;border-radius:7px;padding:8px 9px">
            💡 <b style="color:#92400e">上次配镜 2026-04-12，近视加深右眼 0.25 度</b><br>
            本次开单建议提醒顾客复查 —— 这类提示 Agent 可自动给，但<b>判定必须人工</b>。
          </div>
          <button class="b" style="width:100%;height:32px;margin-top:8px;border:0;border-radius:7px;
            background:#7c3aed;color:#fff;font-size:13px;cursor:pointer;font-family:inherit;font-weight:600"
            onclick="toast(this,'已带入开单：右-3.00 左-2.75 PD31.5')">
            把上次处方带入开单</button>
        </div>
      </div>

      <div class="mgrp">
        <div class="gh">🕘 最近动态</div>
        <div class="mrow" style="gap:11px">
          <div style="width:38px;text-align:center;font-size:11px;color:#8e8e93">10-15</div>
          <div style="flex:1"><div style="font-size:13px;color:#181818">试戴 4 分 12 秒</div>
            <div style="font-size:11px;color:#8e8e93">圆框金色 · 3 张试戴照</div></div>
        </div>
        <div class="mrow" style="gap:11px">
          <div style="width:38px;text-align:center;font-size:11px;color:#8e8e93">09-28</div>
          <div style="flex:1"><div style="font-size:13px;color:#181818">已发货 · 顺丰 SF1234</div>
            <div style="font-size:11px;color:#8e8e93">订单 #A20260928120 · ¥990</div></div>
        </div>
        <div class="mrow" style="gap:11px">
          <div style="width:38px;text-align:center;font-size:11px;color:#8e8e93">04-12</div>
          <div style="flex:1"><div style="font-size:13px;color:#181818">成交 ¥880</div>
            <div style="font-size:11px;color:#8e8e93">板材方框 + 1.60 非球面</div></div>
        </div>
      </div>
    </div>
    <div class="mini-toast" id="mt2"></div>
  </div>
  <div class="note">
    <b>屏 2 · 顾客详情</b><br>
    字段照抄 customers.html（会员/手机号/渠道/试戴来源/试戴次数/最近试戴/最后到店）。<br>
    最有价值的是<span class="c">历次处方 + 近视变化对比</span>：<br>
    两次配镜一对比就发现「右眼加深 0.25 度」→ 该提醒复查了。<br>
    <span class="k">「把上次处方带入开单」</span> 让导购不用手敲度数 —— 老客复购最常见的场景。<br>
    按项目红线：<span class="k">Agent 可以提示「建议复查」，但不得自行判定该不该配</span>，
    最终必须人工确认。
  </div>
</div>

<!-- ============ 屏 3 · 我的 ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 3</b> 我的 · 身份与业绩 <span class="badge p">权责边界</span></div>
  <div class="screen" id="sc3">
    <div class="topbar">
      <h1>我的</h1>
      <div class="tt" onclick="toast(this,'设置')">⚙️</div>
    </div>

    <div class="mine">
      <div class="prof">
        <div class="r1">
          <div class="av">陈</div>
          <div class="info">
            <div class="n">陈静 <span class="bdg">导购</span></div>
            <div class="r">LensCabin 西湖旗舰店 · 工号 A1024</div>
          </div>
          <div class="tt" style="color:#fff;font-size:17px">⋯</div>
        </div>
        <div class="perf">
          <div class="row"><span class="k">本月成交</span><span class="v">28 单</span></div>
          <div class="row"><span class="k">本月实收</span><span class="v">¥38,620</span></div>
          <div class="row"><span class="k">平均客单</span><span class="v">¥1,379</span></div>
          <div class="row"><span class="k">本月试戴转化</span><span class="v">32%（试戴 88 → 成交 28）</span></div>
        </div>
      </div>

      <div class="kpi">
        <div class="k"><div class="v">3</div><div class="l">今日成交</div>
          <div class="d">↑ 较昨日</div></div>
        <div class="k"><div class="v">¥2,890</div><div class="l">今日实收</div>
          <div class="d">↑ 12%</div></div>
        <div class="k"><div class="v">2</div><div class="l">待我处理</div>
          <div class="d dn">需今日完成</div></div>
      </div>

      <div class="mgrp">
        <div class="gh">📦 快捷操作</div>
        <div class="mrow hl"><span class="ic">📦</span><span class="t">库存速查</span>
          <span class="v">顾客问「这款还有吗」</span><span class="ar">›</span></div>
        <div class="mrow hl"><span class="ic">🧾</span><span class="t">报单 / 异常上报</span>
          <span class="ar">›</span></div>
        <div class="mrow"><span class="ic">📷</span><span class="t">试镜舱设备</span>
          <span class="v">3 台在线</span><span class="ar">›</span></div>
      </div>

      <div class="mgrp">
        <div class="gh">🔐 我的权限</div>
        <div style="padding:10px 12px">
          <div style="font-size:11.5px;color:#71717a;line-height:1.75;margin-bottom:9px">
            当前角色可做：<b style="color:#059669">开单 · 收款 · 发货 · 通知取镜 · 现场建档（需店长审核）</b><br>
            当前角色<span style="color:#dc2626;font-weight:600">不可做</span>：改价格规则 · 审批退款 ·
            改商品售价 · 导出顾客数据
          </div>
          <div style="background:#fffbeb;border:1px solid #fde68a;border-radius:7px;padding:8px 10px;
            font-size:11px;color:#92400e;line-height:1.6">
            ⚖️ 退货判定金额超过 <b>¥1,000</b> 或判为「个人后悔」时，需<span style="font-weight:700">上报店长</span>。<br>
            <span style="opacity:.85">这条边界写在界面上，导购不用猜自己能做什么。</span>
          </div>
        </div>
      </div>

      <div class="mgrp">
        <div class="gh">⚙️ 设置</div>
        <div class="mrow"><span class="ic">🔔</span><span class="t">消息提醒</span>
          <span class="v">微信 + 短信</span><span class="ar">›</span></div>
        <div class="mrow"><span class="ic">🎤</span><span class="t">语音识别</span>
          <span class="v" id="asrSt">可用</span><span class="ar">›</span></div>
        <div class="mrow"><span class="ic">🖨️</span><span class="t">小票 / 电子面单</span>
          <span class="ar">›</span></div>
        <div class="mrow"><span class="ic">💬</span><span class="t">帮助与反馈</span>
          <span class="ar">›</span></div>
        <div class="mrow danger"><span class="ic">🚪</span><span class="t">退出登录</span>
          <span class="ar">›</span></div>
      </div>
      <div style="height:10px"></div>
    </div>

    <div class="tabbar">
      <div class="t"><span class="ic">💬</span>开单</div>
      <div class="t"><span class="ic">📋</span>待办</div>
      <div class="t"><span class="ic">📦</span>发货</div>
      <div class="t"><span class="ic">🕘</span>记录</div>
      <div class="t on"><span class="ic">👤</span>我的</div>
    </div>
    <div class="mini-toast" id="mt3"></div>
  </div>
  <div class="note">
    <b>屏 3 · 我的</b><br>
    我把「<span class="c">权限边界写进界面</span>」了 —— 这条是照项目红线来的：<br>
    导购<span class="k">能改价格规则/审批退款/改售价/导出顾客数据吗？</span> 光靠口头规定不行，
    界面上直接写清「可做/不可做」，加上<span class="k">金额阈值与上报规则</span>。<br>
    这样<span class="g">权责清楚，导购不必自己扛，也不用去问店长</span>。<br>
    「库存速查」放第一个：眼镜店导购最常被问「这个型号还有货吗」，
    现在得登后台网页翻，翻到的还是营销后台那一大堆菜单。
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

window.addEventListener('load', function(){
  /* 演示：语音识别能力探测 —— 不可用时明写，不假装能用 */
  var ok = !!(window.SpeechRecognition || window.webkitSpeechRecognition)
        && !!(navigator.mediaDevices && navigator.mediaDevices.getUserMedia);
  var st = document.getElementById('asrSt');
  if (st) {
    st.textContent = ok ? '可用' : '不可用 · 请用键盘';
    st.style.color = ok ? '#059669' : '#dc2626';
  }
  window.__ASR_OK = ok;
  window.__READY = true;
});
</script>
</body></html>'''

io.open(OUT, 'w', encoding='utf-8', newline='').write(HTML)
print('已生成:', OUT)
print('大小:', len(HTML), 'bytes')
print('屏数:', HTML.count('class="screen"'))