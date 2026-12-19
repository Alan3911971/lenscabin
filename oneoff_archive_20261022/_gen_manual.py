# -*- coding: utf-8 -*-
"""
按后台 guide-orders.html（930 行）真实实现重做「手动开单」屏。

上一版我漏掉的（后台全都有）：
  · 已选商品表格（名称/单价/数量/小计/单品折扣/是否参与打折/删除）
  · 配镜套餐下拉（自动添加套餐商品）
  · 商品搜索 + 多选
  · 加工费 · 整体折扣% · 优惠券 · 总金额 · 实收（倒推折扣）
  · 新客首单优惠开关（默认开，可取消）
  · 取镜方式（到店取货 / 代发货 → 联动发货地址）
  · 支付方式（含「未收费，挂单」）
  · 会员历史（按手机号查）
  · notDiscountable 限制打折商品 —— 与整体折扣叠加的算法

金额算法照抄后台：
  actualGoods = Σ(单价×数量 × 单品折扣% × 整体折扣%)   [notDiscountable 的不乘整体折扣]
  total       = Σ(单价×数量) + 加工费        ← 总金额（不打折的原始额）
  实收        = actualGoods + 加工费
  填实收 → 倒推各商品折扣（算不尽由最后一件补差）
"""
import io, re, os

BASE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(BASE, '_design_app_dual.html')
OUT = os.path.join(BASE, '_design_app_manual.html')
src = io.open(SRC, encoding='utf-8').read()

# 复用已确认页的顶部切换 + 底部输入区 CSS
bottom_css = src[src.index('.input-bar{'):src.index('.note{width:375px;')]

def grab_css(name):
    m = re.search(r'(/\* ===== ' + name + r'[^/]*?\*/.*?)(?=/\* ===== |\.input-bar\{)', src, re.S)
    return m.group(1) if m else ''

# 取 manual 区相关的 CSS（从 .manual 到 .mbar 结束）
css_manual = src[src.index('/* ===== 手动模式：分段表单 ===== */'):src.index('/* ========== 底部输入区')]

HTML = u'''<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>LensCabin 店员端 App · 手动开单（对齐后台真实实现）</title>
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
.badge.m{background:#ea580c;color:#fff}
.badge.a{background:#4f46e5;color:#fff}
.badge.k{background:#059669;color:#fff}
.screen{width:375px;height:812px;background:#f2f2f7;border-radius:28px;overflow:hidden;position:relative;
  box-shadow:0 12px 40px rgba(0,0,0,.5);border:8px solid #27272a}

.topbar{position:absolute;top:0;left:0;right:0;height:56px;background:#f7f7f9;
  border-bottom:1px solid #dcdce0;display:flex;align-items:center;padding:0 12px;z-index:20}
.topbar .back{width:30px;font-size:19px;color:#181818;cursor:pointer}
.seg{flex:1;display:flex;background:#e9e9ec;border-radius:9px;padding:3px}
.seg .seg-btn{flex:1;text-align:center;font-size:13.5px;padding:6px 0;border-radius:7px;
  color:#6b6b70;cursor:pointer;display:flex;align-items:center;justify-content:center;gap:5px}
.seg .seg-btn.on{background:#fff;color:#181818;font-weight:600;box-shadow:0 1px 3px rgba(0,0,0,.12)}
.seg .seg-btn.on.c-ai{color:#4f46e5}
.seg .seg-btn.on.c-manual{color:#ea580c}
.seg-dot{width:6px;height:6px;border-radius:50%;background:#4f46e5}
.seg .seg-btn.on.c-manual .seg-dot{background:#ea580c}

/* ========== 手动表单（对齐后台 guide-orders.html 分区） ========== */
.man{position:absolute;top:56px;left:0;right:0;bottom:0;background:#f2f2f7;overflow-y:auto;
  padding-bottom:70px}
.man::-webkit-scrollbar{width:0}
.sec{background:#fff;margin:8px 8px;border-radius:10px;overflow:hidden}
.sec .sh{background:#f8fafc;padding:7px 11px;font-size:12px;font-weight:700;color:#0f172a;
  border-bottom:1px solid #f1f1f3;display:flex;align-items:center;gap:5px}
.sec .sh .t{margin-left:auto;font-size:9.5px;font-weight:500;padding:1px 7px;border-radius:8px}
.t.ai{background:#dcfce7;color:#166534}
.t.must{background:#fee2e2;color:#991b1b}
.t.opt{background:#f1f5f9;color:#64748b}
.sec .sb{padding:10px 11px}
.row{display:flex;gap:8px;margin-bottom:8px;align-items:center}
.row:last-child{margin-bottom:0}
.row>label{width:62px;font-size:12px;color:#3f3f46;flex-shrink:0;display:flex;align-items:center;gap:2px}
.row>label .rq{color:#dc2626}
.row .ri{flex:1;display:flex;gap:6px;min-width:0}
.row input,.row select{flex:1;height:32px;border:1px solid #e4e4e7;border-radius:6px;padding:0 8px;
  font-size:13px;font-family:inherit;background:#fff;min-width:0}
.row input:focus,.row select:focus{outline:0;border-color:#ea580c}
.row input.aif{border-color:#22c55e;background:#f0fdf4}
.row input.miss{border-color:#dc2626;background:#fef2f2}
.row .u{width:26px;font-size:11px;color:#a1a1aa;flex-shrink:0}
.hint{font-size:10.5px;color:#8e8e93;line-height:1.5;margin-top:4px}
.hint b{color:#b45309}
.e3{display:flex;gap:6px;flex:1}
.e3 .e{flex:1}
.e3 .e em{font-style:normal;font-size:9.5px;color:#a1a1aa;display:block;margin-bottom:2px}
.e3 .e input{width:100%;height:30px;border:1px solid #e4e4e7;border-radius:6px;
  padding:0 4px;font-size:12.5px;font-family:inherit;text-align:center}
.e3 .e input:focus{outline:0;border-color:#ea580c}

/* 会员类型切换 */
.seg2{display:flex;background:#f1f1f3;border-radius:8px;padding:2.5px}
.seg2 .s2{flex:1;text-align:center;font-size:12px;padding:5px 0;border-radius:6px;cursor:pointer;
  color:#6b6b70;transition:all .15s}
.seg2 .s2.on{background:#fff;color:#181818;font-weight:600;box-shadow:0 1px 2px rgba(0,0,0,.1)}

/* 已选商品表格 */
.gt{width:100%;border-collapse:collapse;font-size:11.5px}
.gt th{background:#f8fafc;padding:5px 3px;font-size:10px;color:#71717a;font-weight:600;
  border-bottom:1px solid #e4e4e7;text-align:center;white-space:nowrap}
.gt td{padding:5px 3px;border-bottom:1px solid #f1f1f3;text-align:center;vertical-align:middle}
.gt td.nm{text-align:left;padding-left:5px;max-width:82px}
.gt td.nm .nm-t{font-size:11.5px;line-height:1.3;word-break:break-all}
.gt .sub{font-size:10px;color:#059669}
.gt input{width:100%;height:26px;border:1px solid #e4e4e7;border-radius:4px;padding:0 3px;
  font-size:11.5px;font-family:inherit;text-align:center}
.gt .del{color:#dc2626;font-size:14px;cursor:pointer;line-height:1}
.gt .nd{width:26px;height:26px;border:1px dashed #d4d4d8;border-radius:4px;color:#a1a1aa;
  font-size:13px;cursor:pointer;display:inline-flex;align-items:center;justify-content:center;
  background:#fff}
.gt .no-lock{background:#fff7ed}
.gt-wrap{overflow-x:auto;margin:0 -2px}
.gt-wrap::-webkit-scrollbar{height:0}
.empty{text-align:center;padding:14px 0;font-size:11.5px;color:#a1a1aa}

/* 搜索框 */
.srch{display:flex;gap:6px;margin-bottom:7px}
.srch input{flex:1;height:31px;border:1px solid #e4e4e7;border-radius:6px;padding:0 9px;
  font-size:12.5px;font-family:inherit}
.srch .btn-s{width:38px;height:31px;border:0;border-radius:6px;background:#f4f4f5;color:#3f3f46;
  font-size:14px;cursor:pointer}
.res{max-height:132px;overflow-y:auto;border:1px solid #f1f1f3;border-radius:6px}
.res .ri2{display:flex;justify-content:space-between;align-items:center;padding:7px 9px;
  border-bottom:1px solid #f1f1f3;font-size:12px;cursor:pointer}
.res .ri2:last-child{border-bottom:0}
.res .ri2:active{background:#f8fafc}
.res .ri2 .rp{color:#059669;font-weight:600}

/* 金额汇总 */
.amt{background:#f8fafc;border-radius:8px;padding:9px 11px}
.amt .r{display:flex;justify-content:space-between;font-size:12.5px;padding:3px 0}
.amt .r.tot{border-top:1px solid #e4e4e7;margin-top:5px;padding-top:8px;font-size:15px;font-weight:700}
.amt .r.tot .v{color:#059669}
.amt .r .warnv{color:#dc2626}

/* 支付方式 */
.pay{display:grid;grid-template-columns:repeat(3,1fr);gap:6px}
.pay .p{border:1px solid #e4e4e7;border-radius:7px;padding:9px 0;text-align:center;font-size:12px;
  cursor:pointer;background:#fff;display:flex;flex-direction:column;align-items:center;gap:3px}
.pay .p .ic{font-size:17px}
.pay .p.on{border-color:#22c55e;background:#f0fdf4;color:#166534;font-weight:600}
.pay .p.unpaid.on{border-color:#f59e0b;background:#fffbeb;color:#92400e}

.sw{display:flex;align-items:center;gap:7px;padding:7px 9px;background:#fffbeb;
  border:1px solid #fde68a;border-radius:7px;margin-bottom:8px}
.sw .tx{flex:1;font-size:11.5px;color:#92400e;line-height:1.45}
.sw .tg{width:38px;height:22px;border-radius:11px;background:#d4d4d8;position:relative;
  cursor:pointer;transition:background .2s;flex-shrink:0}
.sw .tg.on{background:#22c55e}
.sw .tg i{position:absolute;top:2px;left:2px;width:18px;height:18px;border-radius:50%;background:#fff;
  transition:transform .2s;box-shadow:0 1px 3px rgba(0,0,0,.2)}
.sw .tg.on i{transform:translateX(16px)}

/* 底部固定操作栏 */
.abar{position:absolute;bottom:0;left:0;right:0;background:#f7f7f9;border-top:1px solid #dcdce0;
  padding:9px 10px;display:flex;align-items:center;gap:7px}
.abar .g{flex:1;height:38px;border:1px solid #d4d4d8;border-radius:8px;background:#fff;
  color:#3f3f46;font-size:13px;cursor:pointer;font-family:inherit;white-space:nowrap}
.abar .go{flex:2.2;height:38px;border:0;border-radius:8px;background:#ea580c;color:#fff;
  font-size:14px;font-weight:600;cursor:pointer;font-family:inherit}
.abar .go.dis{background:#d4d4d8}

.mini-toast{position:absolute;left:50%;top:42%;transform:translateX(-50%);background:rgba(0,0,0,.84);
  color:#fff;font-size:13px;padding:9px 16px;border-radius:8px;z-index:30;display:none;
  max-width:82%;text-align:center;line-height:1.5}

.note{width:375px;background:#18181b;border-radius:9px;padding:12px;margin-top:10px;
  font-size:12.5px;line-height:1.85;color:#d4d4d8}
.note b{color:#fff}
.note .k{color:#f59e0b}
.note .c{color:#fbbf24}
</style></head>
<body>

<div class="page-head">
  <h1>手动开单 · 完全对齐后台真实实现</h1>
  <p>逐条核对 <b style="color:#fbbf24">guide-orders.html（930 行）</b> 后重做 —— 上一版漏掉了商品表格、套餐、<br>
     优惠券、整体折扣、实收倒推、首单优惠、取镜方式、支付方式这些真正的开单逻辑</p>
</div>

<div class="phones">

<!-- ============ 屏 1 · 商品已选（正常开单态） ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 1</b> 商品已选 · 正常开单 <span class="badge m">手动模式</span></div>
  <div class="screen" id="sc1">
    <div class="topbar">
      <div class="back">‹</div>
      <div class="seg">
        <div class="seg-btn c-ai" onclick="toast(this,'切到 AI 助手')">
          <span class="seg-dot"></span>AI 助手</div>
        <div class="seg-btn on c-manual" onclick="toast(this,'已是手动填单')">手动填单</div>
      </div>
      <div class="more">⋯</div>
    </div>

    <div class="man" id="man1">

      <!-- 顾客资料 -->
      <div class="sec">
        <div class="sh">👤 顾客资料<span class="t ai">AI 填 2 项</span></div>
        <div class="sb">
          <div class="row"><label>会员类型</label><div class="ri">
            <div class="seg2" style="width:100%">
              <div class="s2 on" onclick="pickSeg(this)">新会员</div>
              <div class="s2" onclick="pickSeg(this)">已有会员</div>
            </div>
          </div></div>
          <div class="row" id="mbrQ" style="display:none"><label>手机查询</label><div class="ri">
            <input placeholder="输入手机号">
            <button class="btn-s" onclick="toast(this,'查询会员')">🔍</button>
          </div></div>
          <div class="row"><label>姓名 <span class="rq">*</span></label><div class="ri">
            <input class="aif" value="张伟"></div></div>
          <div class="row"><label>电话 <span class="rq">*</span></label><div class="ri">
            <input class="aif" value="138****6666"></div></div>
          <div class="row"><label>发货地址</label><div class="ri">
            <input placeholder="输入发货地址"></div></div>
        </div>
      </div>

      <!-- 验光度数 -->
      <div class="sec">
        <div class="sh">👓 验光度数<span class="t ai">AI 填 · 需复核</span></div>
        <div class="sb">
          <div class="row"><label>右眼度数</label><div class="ri">
            <input class="aif" value="-3.00"></div></div>
          <div class="row"><label>右眼散光</label><div class="ri">
            <input class="aif" value="-0.50"></div></div>
          <div class="row"><label>左眼度数</label><div class="ri">
            <input class="aif" value="-2.75"></div></div>
          <div class="row"><label>左眼散光</label><div class="ri">
            <input class="aif" value="-0.50"></div></div>
          <div class="hint">💡 另填轴位 / 瞳距 / ADD 时，点上方「展开完整处方」查看</div>
        </div>
      </div>

      <!-- 订单信息 -->
      <div class="sec">
        <div class="sh">ℹ️ 订单信息</div>
        <div class="sb">
          <div class="row"><label>镜片规格</label><div class="ri">
            <input class="aif" value="1.67非球面"></div></div>
          <div class="row"><label>镜片品牌</label><div class="ri">
            <input value="依视路"></div></div>
          <div class="row"><label>开单日期</label><div class="ri">
            <input type="date" value="2026-10-17"></div></div>
        </div>
      </div>

      <!-- 商品选择 -->
      <div class="sec">
        <div class="sh">🕶 商品选择<span class="t must">已选 2 件</span></div>
        <div class="sb">
          <!-- 已选商品表格 -->
          <div style="font-size:10.5px;color:#71717a;margin-bottom:5px;display:flex;align-items:center;gap:4px">
            🛒 已选商品
          </div>
          <div class="gt-wrap">
          <table class="gt">
            <thead><tr>
              <th style="width:22px"></th><th>商品</th><th style="width:48px">单价</th>
              <th style="width:38px">数量</th><th style="width:52px">小计</th>
              <th style="width:40px">折扣%</th><th style="width:20px"></th>
            </tr></thead>
            <tbody id="items1">
              <tr>
                <td>🆕</td>
                <td class="nm"><div class="nm-t">醋酸板材深棕方框</div>
                  <div class="sub">¥380</div></td>
                <td><input value="380"></td>
                <td><input value="1"></td>
                <td style="font-weight:600">¥380</td>
                <td><input value="100"></td>
                <td class="del" onclick="delItem(this)">✕</td>
              </tr>
              <tr>
                <td class="no-lock">🔒</td>
                <td class="nm"><div class="nm-t">蔡司 1.67 非球面钻膜</div>
                  <div class="sub">¥598 · 不参与打折</div></td>
                <td><input value="598"></td>
                <td><input value="1"></td>
                <td style="font-weight:600">¥598</td>
                <td><input value="100" disabled></td>
                <td class="del" onclick="delItem(this)">✕</td>
              </tr>
            </tbody>
          </table>
          </div>
          <div class="hint" style="margin:6px 0 9px">
            🔒 = <b>限制打折商品</b>：只用自己的折扣，不乘整体折扣（照抄后台 <code>notDiscountable</code> 逻辑）
          </div>

          <!-- 套餐 -->
          <div class="row" style="margin-bottom:7px"><label style="width:auto">配镜套餐</label>
            <div class="ri"><select onchange="toast(this,'套餐商品已自动加入')">
              <option value="">选择套餐（自动添加套餐商品）</option>
              <option>商务套餐 - ¥880</option>
              <option>学生套餐 - ¥480</option>
              <option>渐进套餐 - ¥1580</option>
            </select></div></div>

          <!-- 搜索 -->
          <div class="srch">
            <input placeholder="搜索商品名称/编码..." id="q1">
            <button class="btn-s" onclick="doSearch(1)">🔍</button>
          </div>
          <div class="res" id="res1">
            <div class="empty">输入关键词搜索商品，点一下加入已选</div>
          </div>
          <div style="margin-top:6px;display:flex;gap:6px">
            <button class="btn-s" style="width:auto;flex:1;height:29px;font-size:11.5px;border-radius:6px"
              onclick="toast(this,'新：现场建一个商品')">＋ 现场建档</button>
          </div>
        </div>
      </div>

      <!-- 金额与折扣 -->
      <div class="sec">
        <div class="sh">💰 金额与折扣<span class="t must">必填</span></div>
        <div class="sb">
          <div class="sw">
            <div class="tx">🎁 新客首单优惠：该手机号在本店无已支付订单时，按营销中心「首单优惠」自动打折
              <b>取消则不打折</b></div>
            <div class="tg on" id="tg1" onclick="tgFlip(this)"><i></i></div>
          </div>
          <div class="row"><label>加工费</label><div class="ri">
            <input value="50" oninput="calc(1)"><span class="u">¥</span></div></div>
          <div class="row"><label>整体折扣</label><div class="ri">
            <input value="90" oninput="calc(1)"><span class="u">%</span></div></div>
          <div class="hint" style="margin-bottom:8px">默认 100（不打折），只影响参与打折的商品</div>
          <div class="row"><label>优惠券</label><div class="ri">
            <select onchange="applyCpn(this,1)">
              <option value="">不使用优惠券</option>
              <option>满1000减100</option>
              <option>88折</option>
            </select></div></div>
          <div class="row"><label>实收金额</label><div class="ri">
            <input id="act1" value="990.00" oninput="backCalc(1)"><span class="u">¥</span></div></div>
          <div class="hint" style="margin-bottom:8px">✏️ <b>直接填实收金额会自动倒推各商品折扣</b>，
            算不尽的差额由最后一件补上 —— 这正是导购现场议价的做法</div>
          <div class="amt">
            <div class="r"><span>商品原价合计</span><span id="gross1">¥978.00</span></div>
            <div class="r"><span>整体折扣（90%）</span><span id="gd1">-¥38.00</span></div>
            <div class="r"><span>加工费</span><span id="fee1v">¥50.00</span></div>
            <div class="r"><span>优惠券</span><span id="cpn1">未使用</span></div>
            <div class="r tot"><span>实收</span><span class="v" id="tot1">¥990.00</span></div>
          </div>
        </div>
      </div>

      <!-- 收费 -->
      <div class="sec">
        <div class="sh">💳 收费<span class="t opt">选支付方式即完成收费</span></div>
        <div class="sb">
          <div class="row"><label>取镜方式</label><div class="ri">
            <select id="pm1" onchange="toggleAddr(this,1)">
              <option value="store">到店取货</option>
              <option value="agent">代发货</option>
            </select></div></div>
          <div class="row" id="addr1" style="display:none"><label>发货地址</label><div class="ri">
            <input placeholder="请输入发货地址"></div></div>
          <div class="row" style="align-items:flex-start"><label style="padding-top:8px">支付方式</label>
            <div class="ri"><div class="pay" style="width:100%" id="pay1">
              <div class="p unpaid on" onclick="pickPay(this)">📋<span>未收费<br>挂单</span></div>
              <div class="p" onclick="pickPay(this)">💚<span>微信</span></div>
              <div class="p" onclick="pickPay(this)">💰<span>现金</span></div>
              <div class="p" onclick="pickPay(this)">🏦<span>银行卡</span></div>
              <div class="p" onclick="pickPay(this)">🔵<span>支付宝</span></div>
              <div class="p" onclick="pickPay(this)">➕<span>其他</span></div>
            </div></div></div>
        </div>
      </div>
      <div style="height:8px"></div>
    </div>

    <div class="abar">
      <button class="g" onclick="toast(this,'按手机号查会员历史')">🕘 历史</button>
      <button class="g" onclick="resetF(1)">重置</button>
      <button class="go dis" id="go1" onclick="submit1()">确认开单并收费</button>
    </div>
  </div>
  <div class="note">
    <b>屏 1 · 商品已选，正常开单态</b><br>
    这版的字段是<span class="k">逐条对齐后台 guide-orders.html</span> 的，上一版漏了一半：<br>
    ① <span class="c">已选商品表格</span>（后台是可编辑表格：单价/数量/单品折扣/删除）
    ② <span class="c">配镜套餐</span>（自动添加套餐商品）③ <span class="c">优惠券</span>（满减/折扣两种）
    ④ <span class="c">整体折扣%</span>⑤ <span class="c">实收倒推折扣</span> —— 导购现场议价就靠这个<br>
    ⑥ <span class="c">新客首单优惠开关</span>（默认开、可取消）⑦ <span class="c">取镜方式</span>联动发货地址
    ⑧ <span class="c">支付方式含「未收费挂单」</span>（挂单不收款先记账，后台有这个选项我之前漏了）<br>
    🔒 图标 = <span class="k">限制打折商品</span>，只用自己的折扣不乘整体折扣（后台 <code>notDiscountable</code>）。
  </div>
</div>

<!-- ============ 屏 2 · 商品搜索结果 ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 2</b> 搜商品 · 多选加入 <span class="badge k">高频操作</span></div>
  <div class="screen" id="sc2">
    <div class="topbar">
      <div class="back">‹</div>
      <div class="seg">
        <div class="seg-btn c-ai" onclick="toast(this,'切到 AI 助手')">
          <span class="seg-dot"></span>AI 助手</div>
        <div class="seg-btn on c-manual" onclick="toast(this,'已是手动填单')">手动填单</div>
      </div>
      <div class="more">⋯</div>
    </div>

    <div class="man" id="man2">
      <div class="sec">
        <div class="sh">🕶 搜索商品<span class="t ai">点一下即加入已选</span></div>
        <div class="sb">
          <div class="srch">
            <input placeholder="搜索商品名称/编码..." id="q2">
            <button class="btn-s" onclick="doSearch(2)">🔍</button>
          </div>
          <div class="res" id="res2" style="max-height:170px">
            <div class="empty">输入关键词搜索商品，点一下加入已选</div>
          </div>
          <div class="hint" style="margin-top:7px">
            👆 <b>搜索结果可直接点</b>，不用「选中→确认」两步 —— 后台那套在手机上太慢
          </div>
        </div>
      </div>

      <div class="sec">
        <div class="sh">🛒 已选 3 件<span class="t must">合计</span></div>
        <div class="sb">
          <div class="gt-wrap">
          <table class="gt">
            <thead><tr>
              <th style="width:22px"></th><th>商品</th><th style="width:44px">单价</th>
              <th style="width:34px">数量</th><th style="width:48px">小计</th>
              <th style="width:20px"></th>
            </tr></thead>
            <tbody id="items2">
              <tr><td>🆕</td><td class="nm"><div class="nm-t">醋酸板材深棕方框</div>
                <div class="sub">¥380</div></td>
                <td><input value="380"></td><td><input value="1"></td>
                <td style="font-weight:600">¥380</td><td class="del" onclick="delItem(this)">✕</td></tr>
              <tr><td>👓</td><td class="nm"><div class="nm-t">蔡司 1.67 非球面钻膜</div>
                <div class="sub">¥598</div></td>
                <td><input value="598"></td><td><input value="1"></td>
                <td style="font-weight:600">¥598</td><td class="del" onclick="delItem(this)">✕</td></tr>
              <tr><td>🧴</td><td class="nm"><div class="nm-t">超声波清洗液</div>
                <div class="sub">¥28</div></td>
                <td><input value="28"></td><td><input value="1"></td>
                <td style="font-weight:600">¥28</td><td class="del" onclick="delItem(this)">✕</td></tr>
            </tbody>
          </table>
          </div>
          <div class="amt" style="margin-top:9px">
            <div class="r"><span>商品原价合计</span><span>¥1006.00</span></div>
            <div class="r"><span>整体折扣 90%</span><span>-¥100.60</span></div>
            <div class="r"><span>加工费</span><span>¥50.00</span></div>
            <div class="r tot"><span>实收</span><span class="v">¥955.40</span></div>
          </div>
        </div>
      </div>
    </div>

    <div class="abar">
      <button class="g" onclick="toast(this,'按手机号查会员历史')">🕘 历史</button>
      <button class="g" onclick="resetF(2)">重置</button>
      <button class="go" onclick="submit2()">确认开单并收费</button>
    </div>
  </div>
  <div class="note">
    <b>屏 2 · 搜商品</b><br>
    后台是「搜索 → 列表 → 选中 → 点添加」三步，手机上太慢。<br>
    这里改成<span class="k">搜索结果点一下直接加进已选</span>，一次点击完成，导购单手能操作。<br>
    已选表格放搜索框<span class="c">正下方</span>——加了商品要能立刻看到，不用来回滚。
  </div>
</div>

<!-- ============ 屏 3 · 空态 + 现场建档 ============ -->
<div class="phone">
  <div class="phone-label"><b>屏 3</b> 还没选商品 · 空态引导 <span class="badge k">首单关键</span></div>
  <div class="screen" id="sc3">
    <div class="topbar">
      <div class="back">‹</div>
      <div class="seg">
        <div class="seg-btn c-ai" onclick="toast(this,'切到 AI 助手')">
          <span class="seg-dot"></span>AI 助手</div>
        <div class="seg-btn on c-manual" onclick="toast(this,'已是手动填单')">手动填单</div>
      </div>
      <div class="more">⋯</div>
    </div>

    <div class="man" id="man3">
      <div class="sec">
        <div class="sh">👤 顾客资料<span class="t ai">AI 填 2 项</span></div>
        <div class="sb">
          <div class="row"><label>姓名 <span class="rq">*</span></label><div class="ri">
            <input class="aif" value="张伟"></div></div>
          <div class="row"><label>电话 <span class="rq">*</span></label><div class="ri">
            <input class="aif" value="138****6666"></div></div>
        </div>
      </div>

      <div class="sec">
        <div class="sh">🕶 商品选择<span class="t must">必选</span></div>
        <div class="sb">
          <div class="empty" style="padding:16px 0 10px">
            还没选商品<br><span style="font-size:10.5px">搜索或用套餐，挑不到就现场建一个</span>
          </div>
          <div class="row" style="margin-bottom:7px"><label style="width:auto">配镜套餐</label>
            <div class="ri"><select onchange="toast(this,'套餐商品已自动加入')">
              <option value="">选择套餐（自动添加套餐商品）</option>
              <option>商务套餐 - ¥880</option>
              <option>学生套餐 - ¥480</option>
              <option>渐进套餐 - ¥1580</option>
            </select></div></div>
          <div class="srch">
            <input placeholder="搜索商品名称/编码..." id="q3">
            <button class="btn-s" onclick="doSearch(3)">🔍</button>
          </div>
          <div class="res" id="res3"><div class="empty">输入关键词搜索商品</div></div>
          <div style="margin-top:8px;display:flex;gap:6px">
            <button class="btn-s" style="width:auto;flex:1;height:33px;font-size:12px;border-radius:7px;
              border:1px dashed #8b5cf6;color:#7c3aed;background:#faf5ff;font-weight:600"
              onclick="openNew(3)">＋ 现场建档</button>
          </div>
          <div class="hint" style="margin-top:7px">
            库里只有 <b>15 个 SKU</b>，眼镜长尾很长 —— 挑不到很正常，直接建一个
          </div>
        </div>
      </div>

      <!-- 现场建档卡 -->
      <div class="sec" id="np3" style="display:none;border:1.5px solid #8b5cf6">
        <div class="sh" style="background:#f5f3ff;color:#5b21b6">🆕 现场建档 · 3 项必填</div>
        <div class="sb">
          <div class="row"><label>名称 <span class="rq">*</span></label><div class="ri">
            <input id="npn3" placeholder="如：醋酸板材深棕方框"></div></div>
          <div class="row"><label>类型</label><div class="ri">
            <select><option>镜架</option><option>镜片</option><option>配件</option></select></div></div>
          <div class="row"><label>售价 <span class="rq">*</span></label><div class="ri">
            <input id="npp3" placeholder="0.00"><span class="u">¥</span></div></div>
          <div class="row"><label>成本</label><div class="ri">
            <input placeholder="选填"><span class="u">¥</span></div></div>
          <div class="row"><label>标签照</label><div class="ri">
            <button class="btn-s" style="width:auto;flex:1;height:32px;font-size:11.5px;border-radius:6px"
              id="nps3" onclick="shoot(3)">📷 拍包装标签（店长审核要用）</button></div></div>
          <div style="display:flex;gap:6px;margin-top:9px">
            <button class="btn-s" style="flex:1;height:34px;font-size:12.5px;border-radius:7px"
              onclick="document.getElementById('np3').style.display='none'">取消</button>
            <button class="btn-s" style="flex:2;height:34px;font-size:12.5px;border-radius:7px;
              background:#8b5cf6;color:#fff;border:0;font-weight:600"
              onclick="mkProd(3)">建档并加入已选</button>
          </div>
        </div>
      </div>
      <div style="height:8px"></div>
    </div>

    <div class="abar">
      <button class="g" onclick="toast(this,'按手机号查会员历史')">🕘 历史</button>
      <button class="g" onclick="resetF(3)">重置</button>
      <button class="go dis" onclick="toast(this,'请先选商品')">确认开单并收费</button>
    </div>
  </div>
  <div class="note">
    <b>屏 3 · 空态</b><br>
    一进来就是「还没选商品」，所以空态要<span class="k">给三条出路</span>而不是一句「暂无数据」：<br>
    ① 选配镜套餐（一把加多件）② 搜索已有 ③ <span class="c">现场建档</span>（库里没有时）<br>
    建档要<span class="k">名称+售价+标签照</span>三项必填 —— 标签照是店长事后审「价格填得对不对」的唯一依据，
    没照片的建档一律拦住。<br>
    底部按钮<span class="k">置灰且点了给提示</span>，不让空着提交。
  </div>
</div>

</div>

<script>
/* 商品演示数据 */
var DEMO = [
  {n:'醋酸板材深棕方框', p:380, c:'¥380'},
  {n:'蔡司 1.67 非球面钻膜', p:598, c:'¥598'},
  {n:'依视路 1.74 高清定制', p:880, c:'¥880'},
  {n:'超声波清洗液', p:28, c:'¥28'},
  {n:'镜布（赠品）', p:15, c:'¥15'},
  {n:'硬质镜盒', p:45, c:'¥45'}
];

function toast(el, msg){
  var sc = el.closest('.screen') || document.querySelector('.screen');
  var t = sc.querySelector('.mini-toast');
  if (!t) { t = document.createElement('div'); t.className='mini-toast'; sc.appendChild(t); }
  t.textContent = msg; t.style.display='block';
  clearTimeout(t._tm); t._tm = setTimeout(function(){ t.style.display='none'; }, 1700);
}

function pickSeg(el){
  var box = el.parentNode;
  Array.prototype.forEach.call(box.children, function(c){ c.classList.remove('on'); });
  el.classList.add('on');
  var mbrQ = document.getElementById('mbrQ');
  if (mbrQ) mbrQ.style.display = (el.textContent.indexOf('已有')>-1) ? '' : 'none';
}

function tgFlip(el){
  el.classList.toggle('on');
  toast(el, el.classList.contains('on')
    ? '新客首单优惠：已开启（按营销中心配置自动打折）'
    : '新客首单优惠：已取消（不打折）');
}

function doSearch(i){
  var box = document.getElementById('res' + i);
  var h = '';
  for (var k = 0; k < DEMO.length; k++) {
    var d = DEMO[k];
    h += '<div class="ri2" onclick="addRow(this,' + i + ')">'
      +   '<span>' + d.n + '</span><span class="rp">' + d.c + ' ＋</span>'
      + '</div>';
  }
  box.innerHTML = h;
  toast(document.getElementById('q' + i), '搜到 ' + DEMO.length + ' 个，点一下即加入');
}

function addRow(el, i){
  var nm = el.querySelector('span').textContent;
  var pr = el.querySelector('.rp').textContent.replace(/[^0-9.]/g,'');
  var tb = document.getElementById('items' + i);
  if (!tb) { toast(el, '已加入「' + nm + '」'); return; }
  var tr = document.createElement('tr');
  tr.innerHTML = '<td>👓</td><td class="nm"><div class="nm-t">' + nm + '</div>'
    + '<div class="sub">¥' + pr + '</div></td>'
    + '<td><input value="' + pr + '"></td><td><input value="1"></td>'
    + '<td style="font-weight:600">¥' + pr + '</td>'
    + '<td class="del" onclick="delItem(this)">✕</td>';
  tb.appendChild(tr);
  toast(el, '已加入「' + nm + '」');
}

function delItem(el){
  var nm = el.closest('tr').querySelector('.nm-t').textContent;
  el.closest('tr').remove();
  toast(el, '已移除「' + nm + '」');
}

/* ===== 金额计算（照抄后台 guide-orders.html 的算法） ===== */
/* 读「整体折扣」的值。
   不能用 querySelector('.ri input[oninput*="calc"]') —— 加工费那行也带 calc，
   会先命中它，导致把加工费当成整体折扣用（实测算成 992，正确是 990）。
   统一改成按 label 文本定位。 */
function fieldOf(sc, labelText){
  var found = null;
  Array.prototype.forEach.call(sc.querySelectorAll('.row'), function(r){
    var lb = r.querySelector('label');
    if (lb && lb.textContent.indexOf(labelText) > -1 && !found) {
      found = r.querySelector('input');
    }
  });
  return found;
}

function calc(i){
  var sc = document.getElementById('sc' + i);
  var tb = document.getElementById('items' + i);
  if (!tb) return;
  var goodsTotal = 0, actualGoods = 0;
  var gIn = fieldOf(sc, '整体折扣');
  var global = gIn ? (parseFloat(gIn.value) || 100) : 100;
  if (isNaN(global)) global = 100;
  if (global < 0) global = 0;
  if (global > 100) global = 100;
  Array.prototype.forEach.call(tb.querySelectorAll('tr'), function(tr){
    var ins = tr.querySelectorAll('input');
    var price = parseFloat(ins[0].value) || 0;
    var qty = parseFloat(ins[1].value) || 0;
    var dIn = tr.querySelector('input[disabled]');
    var disc = dIn ? 100 : (parseFloat(ins[2] ? ins[2].value : 100) || 100);
    var notDiscountable = !!dIn;      /* 🔒 限制打折商品 */
    var itemTotal = price * qty;
    goodsTotal += itemTotal;
    /* 后台原逻辑：限制打折的不乘整体折扣 */
    if (notDiscountable) actualGoods += itemTotal * (disc / 100);
    else actualGoods += itemTotal * (disc / 100) * (global / 100);
    var sub = tr.querySelectorAll('td')[4];
    if (sub) sub.textContent = '¥' + itemTotal.toFixed(2);
  });
  var fIn = fieldOf(sc, '加工费');
  var fee = fIn ? (parseFloat(fIn.value) || 0) : 0;
  var gd = goodsTotal - actualGoods;
  var g = document.getElementById('gross' + i);
  var gdv = document.getElementById('gd' + i);
  var feev = document.getElementById('fee' + i + 'v');
  var totv = document.getElementById('tot' + i);
  var act = document.getElementById('act' + i);
  if (g) g.textContent = '¥' + goodsTotal.toFixed(2);
  if (gdv) gdv.textContent = '-' + '¥' + gd.toFixed(2);
  if (feev) feev.textContent = '¥' + fee.toFixed(2);
  var actual = actualGoods + fee;
  if (totv) totv.textContent = '¥' + actual.toFixed(2);
  /* 用户正在输入实收时不覆盖 */
  if (act && document.activeElement !== act) act.value = actual.toFixed(2);
}

/* 实收倒推折扣：算不尽由最后一件补差（照抄后台 recalcDiscountsFromActualAmount） */
function backCalc(i){
  var sc = document.getElementById('sc' + i);
  var tb = document.getElementById('items' + i);
  var act = document.getElementById('act' + i);
  if (!tb || !act) return;
  var target = parseFloat(act.value) || 0;
  if (target < 0) target = 0;
  var fIn = fieldOf(sc, '加工费');
  var fee = fIn ? (parseFloat(fIn.value) || 0) : 0;
  var targetGoods = Math.max(0, target - fee);
  var rows = Array.prototype.slice.call(tb.querySelectorAll('tr'));
  var discountable = [];
  var goodsTotal = 0;
  rows.forEach(function(tr, idx){
    var ins = tr.querySelectorAll('input');
    var t = (parseFloat(ins[0].value)||0) * (parseFloat(ins[1].value)||0);
    goodsTotal += t;
    if (!tr.querySelector('input[disabled]')) discountable.push({idx:idx, total:t});
  });
  if (goodsTotal === 0 || discountable.length === 0) { calc(i); return; }
  /* 按比例分摊到各可打折商品，最后一件补差额 */
  var acc = 0, remain = targetGoods;
  for (var k = 0; k < discountable.length; k++) {
    var d = discountable[k];
    var tr = rows[d.idx];
    var ins = tr.querySelectorAll('input');
    var itemTotal = d.total;
    var share = (k === discountable.length - 1) ? remain
              : (goodsTotal > 0 ? targetGoods * (itemTotal / goodsTotal) : 0);
    var pct = itemTotal > 0 ? (share / itemTotal) * 100 : 100;
    if (pct > 100) pct = 100;
    if (pct < 0) pct = 0;
    if (ins[2]) { ins[2].value = pct.toFixed(1); ins[2].classList.add('aif'); }
    acc += share;
    remain -= share;
  }
  var totv = document.getElementById('tot' + i);
  if (totv) totv.textContent = '¥' + (targetGoods + fee).toFixed(2);
  toast(act, '已按实收倒推各商品折扣');
}

function applyCpn(sel, i){
  var cpn = document.getElementById('cpn' + i);
  if (!cpn) return;
  if (!sel.value) {
    cpn.textContent = '未使用';
    toast(sel, '已取消优惠券，整体折扣恢复');
    return;
  }
  var txt = sel.options[sel.selectedIndex].text;
  cpn.textContent = txt;
  toast(sel, '已应用：' + txt);
}

function toggleAddr(sel, i){
  var a = document.getElementById('addr' + i);
  if (a) a.style.display = sel.value === 'agent' ? '' : 'none';
}

function pickPay(el){
  Array.prototype.forEach.call(el.parentNode.children, function(c){ c.classList.remove('on'); });
  el.classList.add('on');
}

function openNew(i){
  document.getElementById('np' + i).style.display = '';
  var sc = document.getElementById('sc' + i);
  sc.querySelector('.man').scrollTop = 99999;
}

function shoot(i){
  var b = document.getElementById('nps' + i);
  b.dataset.ok = '1';
  b.textContent = '✓ 包装标签.jpg（已拍照留证）';
  b.style.color = '#166534';
  b.style.background = '#f0fdf4';
  b.style.borderColor = '#22c55e';
}

function mkProd(i){
  var sc = document.getElementById('sc' + i);
  var n = document.getElementById('npn' + i);
  var p = document.getElementById('npp' + i);
  var s = document.getElementById('nps' + i);
  if (!n.value.trim()) { toast(sc, '名称必填'); return; }
  if (!p.value.trim()) { toast(sc, '售价必填'); return; }
  if (!s.dataset.ok) { toast(sc, '请先拍包装标签 —— 店长审核要靠它'); return; }
  document.getElementById('np' + i).style.display = 'none';
  toast(sc, '已建档并加入已选：' + n.value);
}

function resetF(i){
  toast(document.getElementById('sc' + i), '已重置（此为演示稿，实际会清空表单）');
}

function submit1(){
  var go = document.getElementById('go1');
  if (go && go.classList.contains('dis')) {
    toast(go, '请先选商品 / 补齐必填项');
    return;
  }
  toast(go, '确认开单并收费（演示稿）');
}

function submit2(){
  toast(document.getElementById('sc2'), '确认开单并收费（演示稿）');
}

window.__READY = true;
</script>
</body></html>'''

io.open(OUT, 'w', encoding='utf-8', newline='').write(HTML)
print('已生成:', OUT)
print('大小:', len(HTML), 'bytes')
print('屏数:', HTML.count('class="screen"'))