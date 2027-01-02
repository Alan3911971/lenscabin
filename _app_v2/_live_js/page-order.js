/* split-src/page-order.js —— 开单屏接真数据（P0 第 4 屏）
 *
 * 数据源（全部生产现成接口，无假数据）：
 *   - 会员    GET  /merchant/api/app/customers/{id}
 *             含 member{...} + orders[]（历史单，可「再来一副」）+ prescriptions[]（验光处置单）
 *   - 商品    GET  /merchant/api/app/products?keyword=
 *             ★ 接口实况：size 默认 30，且 frames+lenses 合计到 30 就 break
 *               → 一次最多 30 件，不是全库；搜关键词收紧，别假装"全部商品"
 *   - 下单    POST /merchant/api/app/orders
 *
 * 口径（与后端 MerchantAppWriteController#createOrder / GuideOrderPricingService 对齐）：
 *   - 手机号必须 ^1[3-9]\d{9}$（后端硬校验，前端先拦一次给出人话提示）
 *   - 整体折扣是「百分比」：0 或 10~100；1~9 会被后端拒（防 0 元单），前端先拦
 *   - itemType 必须带 FRAME / LENS —— 后端按它分流写 order_item，
 *     缺省会被当镜架（踩坑 2026-10-22-27：镜片明细全写成 FRAME）
 *   - notDiscountable 商品不吃整体折扣（后端只乘自己的 item.discount）
 *   - paymentMethod 传空串 = 挂单（status=PENDING）；BALANCE 走钱包原子扣款，不足直接报错不静默
 *   - 首单优惠：后端按「手机号已付单数 == 0」+ 门店配置折扣率判定，
 *     前端只勾选申请，不自己算金额（预览稿写的「满 299 减 50」与生产实现不一致，不做）
 *
 * 无接口不做（预览稿有、生产没有 → 整块隐藏，不造假）：
 *   - 套餐（无套餐接口）
 *   - 优惠券（App 无开单用券接口，券只在 AI 营销链路里）
 *   - 「存草稿」（无草稿接口）
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var PAY_CN = { WECHAT: '微信', ALIPAY: '支付宝', CASH: '现金', CARD: '银行卡', BALANCE: '储值余额' };
  var LEVEL_CN = { NORMAL: '普通', SILVER: '银卡', GOLD: '金卡', PLATINUM: '白金', DIAMOND: '钻石' };
  var PICK_CN = { STORE_PICKUP: '到店自取', EXPRESS: '快递配送' };
  var RX_KEYS = ['rightSph', 'rightCyl', 'rightAxis', 'leftSph', 'leftCyl', 'leftAxis', 'rightPd', 'leftPd'];

  var S = null;

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function m(v) { var s = F.money(v); return s === null ? '—' : s; }
  function num(v) {
    if (v === null || v === undefined || v === '') return 0;
    var n = Number(v);
    return isNaN(n) ? 0 : n;
  }
  function levelCn(v) { return LEVEL_CN[v] || (v || ''); }
  function round2(n) { return Math.round(n * 100) / 100; }

  function blank() {
    return {
      mid: null,
      member: null,              // {id,name,phone,memberLevel,orderCount,totalSales}
      name: '', phone: '',
      rx: { rightSph: '', rightCyl: '', rightAxis: '', leftSph: '', leftCyl: '', leftAxis: '', rightPd: '', leftPd: '' },
      rxSave: '',                // '' | saving | saved | error（配镜参数自动保存状态）
      _rxSaved: '',              // 上次已保存快照，避免带出后无谓保存
      _rxTimer: null, _rxSeq: 0,
      rows: [],                  // {key,id,name,price,qty,itemType,notDiscountable}
      discount: '100',
      fee: '0',
      firstOrder: false,
      pay: 'WECHAT',
      pick: 'STORE_PICKUP',
      addr: { to: '', ph: '', detail: '' },
      kw: '', cat: '全部',
      prod: { frames: [], lenses: [] },
      prodLoaded: false, prodTotal: 0,
      hist: [],
      seq: 0, prodSeq: 0,
      submitting: false,
      msg: null,                 // {type:'err'|'ok', text}
      done: null                 // 下单成功结果
    };
  }

  /* ---------- 算价（复刻后端 GuideOrderPricingService 口径，不含首单优惠） ---------- */

  function calc() {
    var rate = num(S.discount);
    if (rate < 0) rate = 0;
    if (rate > 100) rate = 100;
    var goods = 0, actualGoods = 0, qtyAll = 0;
    for (var i = 0; i < S.rows.length; i++) {
      var r = S.rows[i];
      var line = num(r.price) * num(r.qty || 1);
      goods += line;
      qtyAll += num(r.qty || 1);
      // 不参与打折的商品只乘自己的单品折扣（前端没有单品折扣，即 100%）
      actualGoods += r.notDiscountable ? line : line * rate / 100;
    }
    var fee = num(S.fee);
    var actual = actualGoods + fee;
    return {
      rate: rate,
      goods: round2(goods),
      fee: round2(fee),
      qty: qtyAll,
      cut: round2(goods - actualGoods),
      actual: round2(actual)
    };
  }

  /* ---------- 渲染：顾客 ---------- */

  function renderHead() {
    var box = el('ordHead');
    if (!box) return;
    if (!S.member && !S.name) {
      box.innerHTML =
        '<div class="block" style="padding:12px 14px; margin-bottom:8px">' +
        '<div class="grp" style="margin:0 0 6px"><b>顾客</b><em>散客：填姓名和手机号即可开单</em></div>' +
        '<div class="field"><label>姓名</label><input id="ordName" data-ordname placeholder="顾客姓名" autocomplete="off"></div>' +
        '<div class="field" style="margin-bottom:8px"><label>手机号</label>' +
        '<input id="ordPhone" data-ordphone class="num" inputmode="tel" placeholder="11 位手机号" autocomplete="off"></div>' +
        '<button class="btn ghost" data-go="members" style="width:100%">从会员里选人</button>' +
        '</div>';
      return;
    }
    var initial = (S.name || '顾').slice(0, 1);
    var sub = (S.phone ? esc(S.phone) : '未填手机号');
    if (S.member) {
      sub += ' · 历史 ' + (S.member.orderCount || 0) + ' 单';
      if (S.member.totalSales != null) sub += ' · 累计 ' + m(S.member.totalSales);
    }
    var lv = S.member && S.member.memberLevel
      ? '<span class="lv">' + esc(levelCn(S.member.memberLevel)) + '</span>' : '';
    box.innerHTML =
      '<div class="custbar">' +
      '<div class="av">' + esc(initial) + '</div>' +
      '<div class="tx"><b>' + esc(S.name || '顾客') + lv + '</b>' +
      '<span class="mono">' + sub + '</span></div>' +
      '<button class="chg" data-go="members">换人</button>' +
      '</div>' +
      (S.member ? '' :
        '<div style="font-size:11px; color:var(--sub-2); margin:2px 2px 8px; line-height:1.6">' +
        '散客未建档 · 手机号必须填对，首单优惠与余额支付都按它判定</div>') +
      (S.member ? '' : '<div class="block" style="padding:10px 14px; margin-bottom:8px">' +
        '<div class="field" style="margin-bottom:8px"><label>手机号</label>' +
        '<input id="ordPhone" data-ordphone class="num" inputmode="tel" value="' + esc(S.phone) + '" autocomplete="off"></div>' +
        '</div>');
  }

  /* ---------- 渲染：验光处置单 ---------- */

  function rxField(eye, key, label, val) {
    return '<div class="field"><label>' + label + '</label>' +
      '<input class="num" data-ordrx="' + key + '" value="' + esc(val) + '" ' +
      'inputmode="decimal" placeholder="—" autocomplete="off"></div>';
  }

  function renderRx() {
    var box = el('ordRx');
    if (!box) return;
    var rx = S.rx;
    var has = RX_KEYS.some(function (k) { return String(rx[k] || '').trim() !== ''; });
    var hintText = S.rxSave === 'saving' ? '正在自动保存…'
      : S.rxSave === 'saved' ? '已自动保存 · 下次开单自动带出'
      : S.rxSave === 'error' ? '自动保存失败，稍后重试'
      : has ? '已带出最近一次 · 改了会自动保存'
      : S.mid ? '无历史 · 录入后会自动保存' : '留空也能开单，加工前补';
    var hint = '<em id="ordRxHint">' + hintText + '</em>';
    box.innerHTML =
      '<div class="grp"><b>验光处置单</b>' + hint + '</div>' +
      '<div style="font-size:11.5px; color:var(--ink-2); font-weight:650; margin:2px 0 6px">右眼 ' +
      '<span class="mono" style="color:var(--sub-2)">OD</span></div>' +
      '<div class="rx-grid" style="margin-bottom:10px">' +
      rxField('R', 'rightSph', 'SPH', rx.rightSph) +
      rxField('R', 'rightCyl', 'CYL', rx.rightCyl) +
      rxField('R', 'rightAxis', 'AXIS', rx.rightAxis) + '</div>' +
      '<div style="font-size:11.5px; color:var(--ink-2); font-weight:650; margin:2px 0 6px">左眼 ' +
      '<span class="mono" style="color:var(--sub-2)">OS</span></div>' +
      '<div class="rx-grid">' +
      rxField('L', 'leftSph', 'SPH', rx.leftSph) +
      rxField('L', 'leftCyl', 'CYL', rx.leftCyl) +
      rxField('L', 'leftAxis', 'AXIS', rx.leftAxis) + '</div>' +
      '<div class="rx-grid" style="margin-top:10px">' +
      rxField('R', 'rightPd', 'PD 右', rx.rightPd) +
      rxField('L', 'leftPd', 'PD 左', rx.leftPd) +
      '<div></div></div>';
  }

  /* ---------- 渲染：商品行 + 选品 ---------- */

  function rowHtml(r, i) {
    var sub = r.itemType === 'LENS' ? '镜片' : '镜架';
    if (r.stock != null) sub += ' · 库存 ' + r.stock;
    if (r.notDiscountable) sub += ' · 不参与折扣';
    if (r.hist) sub += ' · 来自历史单';
    return '<div class="newrow">' +
      '<span class="nm"><b>' + esc(r.name) + '</b><small>' + esc(sub) + '</small></span>' +
      '<input class="qi" style="width:74px" data-ordprice="' + i + '" value="' + esc(r.price) + '" ' +
      'inputmode="decimal" autocomplete="off">' +
      '<button class="nbtn" data-ordq="-1" data-i="' + i + '">−</button>' +
      '<input class="qi" data-ordqi="' + i + '" value="' + esc(r.qty) + '" inputmode="numeric" autocomplete="off">' +
      '<button class="nbtn" data-ordq="1" data-i="' + i + '">＋</button>' +
      '<button class="del" data-ordel="' + i + '">×</button>' +
      '</div>';
  }

  function renderItems() {
    var box = el('ordItems');
    if (!box) return;
    var h = '';
    if (S.rows.length) {
      h += '<div class="grp"><b>商品</b><em>' + S.rows.length + ' 行 · 单价可改（议价）</em></div>' +
        '<div class="block" style="padding:2px 14px">';
      for (var i = 0; i < S.rows.length; i++) h += rowHtml(S.rows[i], i);
      h += '</div>';
    } else {
      h += '<div class="grp"><b>商品</b><em>空单</em></div>' +
        '<div class="block" style="text-align:center; padding:18px 14px; color:var(--sub); font-size:12px">' +
        '还没加货品 · 从下面选一件</div>';
    }
    h += '<div class="grp"><b>加货品</b><em id="ordAddN">' +
      (S.prodLoaded ? (S.prodTotal + ' 件可选') : '加载中…') + '</em></div>' +
      '<div class="srch" style="margin-bottom:7px"><span class="ic2">⌕</span>' +
      '<input id="ordKw" data-ordkw placeholder="搜品名 / 品牌 / 条码" value="' + esc(S.kw) + '" autocomplete="off"></div>' +
      '<div class="newcats" id="ordCats"></div>' +
      '<div class="sku-add" id="ordAdd"></div>';
    box.innerHTML = h;
    renderCats();
    renderAddList();
    if (S.prodLoaded && S.prodTotal === 0) {
      var n = el('ordAddN');
      if (n) n.textContent = '本店无在售商品';
    }
  }

  function renderCats() {
    var box = el('ordCats');
    if (!box) return;
    var f = S.prod.frames.length, l = S.prod.lenses.length;
    var cats = [['全部', f + l], ['镜架', f], ['镜片', l]];
    box.innerHTML = cats.map(function (c) {
      return '<button class="mini' + (S.cat === c[0] ? ' on' : '') + '" data-ordcat="' + c[0] + '">' +
        c[0] + '<em>' + c[1] + '</em></button>';
    }).join('');
  }

  function addList() {
    if (!S.prodLoaded) return [];
    var out = [];
    if (S.cat === '全部' || S.cat === '镜架') {
      for (var i = 0; i < S.prod.frames.length; i++) out.push({ p: S.prod.frames[i], t: 'FRAME' });
    }
    if (S.cat === '全部' || S.cat === '镜片') {
      for (var j = 0; j < S.prod.lenses.length; j++) out.push({ p: S.prod.lenses[j], t: 'LENS' });
    }
    var kw = (S.kw || '').trim().toLowerCase();
    if (kw) {
      out = out.filter(function (x) {
        var p = x.p;
        var hay = ((p.name || '') + ' ' + (p.brand || '') + ' ' + (p.barcode || '') + ' ' + (p.productNo || ''));
        return hay.toLowerCase().indexOf(kw) >= 0;
      });
    }
    return out;
  }

  function renderAddList() {
    var box = el('ordAdd');
    if (!box) return;
    if (!S.prodLoaded) { box.innerHTML = '<div class="empty">加载商品…</div>'; return; }
    var list = addList();
    var n = el('ordAddN');
    if (n) n.textContent = (S.cat === '全部' ? '' : S.cat + ' · ') + list.length + ' 件' +
      (S.prodTotal >= 30 ? '（接口单次最多 30 件，搜关键词缩小）' : '');
    if (!list.length) { box.innerHTML = '<div class="empty">没有匹配的货品 · 换个词或分类</div>'; return; }
    box.innerHTML = list.map(function (x) {
      var p = x.p;
      var sub = (x.t === 'LENS' ? '镜片' : '镜架') +
        (p.brand ? ' · ' + p.brand : '') +
        ' · ' + m(p.retailPrice) + '/件' +
        (p.stock != null ? ' · 库存 ' + p.stock : '') +
        (p.notDiscountable ? ' · 不打折' : '');
      return '<div class="r" data-ordadd="' + p.id + '" data-t="' + x.t + '">' +
        '<span class="nm">' + esc(p.name || '未命名商品') + '<small>' + esc(sub) + '</small></span>' +
        '<span class="pl">＋</span></div>';
    }).join('');
  }

  /* ---------- 渲染：优惠 / 取镜 / 收款 ---------- */

  function renderOpt() {
    var box = el('ordOpt');
    if (!box) return;
    var c = calc();
    var d = num(S.discount);
    var dBad = !(d === 0 || d >= 10) || d > 100;
    var h = '<div class="grp"><b>优惠</b><em>整体折扣按百分比</em></div>' +
      '<div class="rx-grid" style="margin-bottom:6px">' +
      '<div class="field"><label>整体折扣 %</label>' +
      '<input class="num" id="ordDiscount" data-orddiscount value="' + esc(S.discount) + '" ' +
      'inputmode="decimal" autocomplete="off"></div>' +
      '<div class="field"><label>加工费</label>' +
      '<input class="num" id="ordFee" data-ordfee value="' + esc(S.fee) + '" inputmode="decimal" autocomplete="off"></div>' +
      '<div class="field"><label>折后商品</label>' +
      '<input class="num" value="' + esc(m(c.goods - c.cut)) + '" disabled></div>' +
      '</div>' +
      '<div class="opt-note">' + (dBad
        ? '<b>折扣只能是 0 或 10~100</b> · 1~9 不是百分比，后端会拒绝'
        : (d === 100 ? '不打折（100%）' : '打 ' + d + ' 折 · 商品部分减 ' + m(c.cut))) +
      ' · 标「不打折」的商品不吃这个折扣</div>';

    h += '<button class="mini' + (S.firstOrder ? ' on' : '') + '" data-ordfirst="1">' +
      (S.firstOrder ? '✓ 已申请新客首单优惠' : '申请新客首单优惠') + '</button>' +
      '<div class="opt-note">是否算新客由后台按<b>该手机号已付单数</b>判定，折扣率取门店营销配置；' +
      '不符合就不减，不报错</div>';
    box.innerHTML = h;
  }

  function renderPick() {
    var box = el('ordPick');
    if (!box) return;
    var h = '<div class="grp"><b>取镜方式</b><em>决定后续提醒</em></div>' +
      '<div class="newcats">' +
      ['STORE_PICKUP', 'EXPRESS'].map(function (k) {
        return '<button class="mini' + (S.pick === k ? ' on' : '') + '" data-ordpick="' + k + '">' +
          PICK_CN[k] + '</button>';
      }).join('') + '</div>';

    if (S.pick === 'EXPRESS') {
      h += '<div class="grp"><b>收货信息</b><em>快递单要用</em></div>' +
        '<div class="block" style="padding:12px 14px; margin-bottom:8px">' +
        '<div class="field" style="margin-bottom:8px"><label>收件人</label>' +
        '<input data-ordaddr="to" value="' + esc(S.addr.to) + '" placeholder="收件人姓名" autocomplete="off"></div>' +
        '<div class="field" style="margin-bottom:8px"><label>手机号</label>' +
        '<input data-ordaddr="ph" class="num" inputmode="tel" value="' + esc(S.addr.ph) + '" placeholder="11 位手机号" autocomplete="off"></div>' +
        '<div class="field" style="margin-bottom:0"><label>详细地址</label>' +
        '<input data-ordaddr="detail" value="' + esc(S.addr.detail) + '" placeholder="省市区 + 详细地址" autocomplete="off"></div>' +
        '</div>' +
        '<div class="opt-note">三项都填才算出库地址；不填后端仍能开单，但发货段贴不了单</div>';
    }

    h += '<div class="grp"><b>收款方式</b><em>传空 = 挂单待收</em></div>' +
      '<div class="newcats">' +
      ['WECHAT', 'ALIPAY', 'CASH', 'CARD', 'BALANCE', ''].map(function (k) {
        return '<button class="mini' + (S.pay === k ? ' on' : '') + '" data-ordpay="' + k + '">' +
          (k ? PAY_CN[k] : '先不收款') + '</button>';
      }).join('') + '</div>';
    if (S.pay === 'BALANCE') {
      h += '<div class="opt-note">余额不足会<b>整单失败不扣款</b>（后端原子扣减），' +
        '本单金额按折后算：' + m(calc().actual) + '</div>';
    } else if (S.pay === '') {
      h += '<div class="opt-note">挂单：订单状态 <b>待收费</b>，单据里可以后续收款</div>';
    } else {
      h += '<div class="opt-note">' + PAY_CN[S.pay] + '收款 · 提交即记为已收款（status=PAID）</div>';
    }
    box.innerHTML = h;
  }

  /* ---------- 渲染：结算 + 提交 ---------- */

  function renderSum() {
    var box = el('ordSum');
    if (!box) return;
    if (S.done) {
      var d = S.done;
      box.innerHTML =
        '<div class="block" style="padding:16px 14px; text-align:center">' +
        '<div style="font-size:26px; color:var(--jade); line-height:1.2">✓</div>' +
        '<div style="font-size:14px; font-weight:700; margin:6px 0 4px">' + esc(d.message || '开单成功') + '</div>' +
        '<div class="mono" style="font-size:12px; color:var(--sub)">' + esc(d.orderNo || '') + '</div>' +
        '<div style="font-size:22px; font-weight:700; margin:8px 0 2px">' + esc(m(d.actualPayAmount)) + '</div>' +
        '<div style="font-size:11px; color:var(--sub-2)">' + esc(d.status === 'PAID' ? '已收款' : '待收费') +
        (d.firstOrderDiscount && Number(d.firstOrderDiscount) > 0
          ? ' · 首单已减 ' + m(d.firstOrderDiscount) : '') + '</div>' +
        '</div>' +
        '<div class="t-acts" style="margin-top:12px">' +
        (window.LcPrint && window.LcPrint.available()
          ? '<button class="btn ghost" data-ordprint="1">打印配镜单</button>' : '') +
        '<button class="btn ghost" data-ordagain2="1">再开一单</button>' +
        '<button class="btn" data-go="orders" data-seg="order">去单据看这单</button>' +
        '</div>';
      return;
    }
    var c = calc();
    var h = '<div class="sum" style="margin-top:11px">' +
      '<div class="r"><span>商品小计 · ' + c.qty + ' 件</span><span>' + m(c.goods) + '</span></div>' +
      '<div class="r"><span>加工费</span><span>' + m(c.fee) + '</span></div>';
    if (c.cut > 0) {
      h += '<div class="r"><span>整体折扣 · ' + c.rate + '%</span>' +
        '<span class="discount">-' + m(c.cut) + '</span></div>';
    }
    if (S.firstOrder) {
      h += '<div class="r"><span class="lbl">新客首单<em>后台按已付单数核定</em></span>' +
        '<span class="discount">未计</span></div>';
    }
    h += '<div class="r total"><span>预计应收</span><span>' + m(c.actual) + '</span></div>' +
      (S.firstOrder ? '<div class="opt-note" style="margin:4px 0 0">首单如果核定通过，实收会低于这个数</div>' : '') +
      '</div>';

    if (S.msg && S.msg.type === 'err') {
      h += '<div class="block" style="padding:10px 14px; margin-top:10px; border-color:var(--seal)">' +
        '<div style="font-size:12px; color:var(--seal); line-height:1.6">' + esc(S.msg.text) + '</div></div>';
    }

    h += '<div class="t-acts" style="margin-top:12px">' +
      '<button class="btn ghost" data-go="orders">去单据</button>' +
      '<button class="btn" data-ordsubmit="1"' + (S.submitting ? ' disabled' : '') + '>' +
      (S.submitting ? '提交中…' : (S.pay === '' ? '挂单开单' : '收款开单 ' + m(c.actual))) + '</button></div>';
    box.innerHTML = h;
  }

  /* ---------- 渲染：历史单 ---------- */

  function renderHist() {
    var box = el('ordHist');
    if (!box) return;
    if (!S.member) { box.innerHTML = ''; return; }
    var hs = S.hist.slice(0, 3);
    var h = '<div class="grp"><b>历史订单</b><em>最近 ' + hs.length + ' 单</em></div>';
    if (!hs.length) {
      h += '<div class="block" style="padding:14px; text-align:center; color:var(--sub); font-size:12px">' +
        '这位会员在接口返回里没有历史单 · 这单就是第一单</div>';
      box.innerHTML = h;
      return;
    }
    h += '<div class="hist">' + hs.map(function (o, i) {
      var items = [];
      if (o.frameName) items.push(o.frameName);
      if (o.lensName) items.push(o.lensName);
      return '<div class="h"><span class="tx"><b>' + esc(o.orderNo || '—') + '</b>' +
        '<small>' + esc(String(o.createdAt || '').replace('T', ' ').slice(0, 10)) + ' · ' +
        esc(items.length ? items.join(' + ') : '无商品快照') + '</small></span>' +
        '<span class="am">' + m(o.actualPayAmount) + '</span>' +
        '<button class="re" data-ordagain="' + i + '">再来一副</button></div>';
    }).join('') + '</div>';
    box.innerHTML = h;
  }

  /* ---------- 全量渲染 ---------- */

  function renderAll() {
    renderHead();
    renderRx();
    renderItems();
    renderOpt();
    renderPick();
    renderSum();
    renderHist();
  }

  /* ---------- 数据加载 ---------- */

  function loadProducts(kw) {
    var seq = ++S.prodSeq;
    AppApi.products(kw || '').then(function (r) {
      if (seq !== S.prodSeq) return;          // 旧响应迟到，丢弃
      if (!r || !r.success) {
        S.prodLoaded = true; S.prod = { frames: [], lenses: [] }; S.prodTotal = 0;
        renderItems();
        return;
      }
      S.prod = { frames: r.frames || [], lenses: r.lenses || [] };
      S.prodTotal = S.prod.frames.length + S.prod.lenses.length;
      S.prodLoaded = true;
      renderCats();
      renderAddList();
    }).catch(function () {
      if (seq !== S.prodSeq) return;
      S.prodLoaded = true; S.prod = { frames: [], lenses: [] }; S.prodTotal = 0;
      renderAddList();
    });
  }

  /* ---------- 配镜参数自动保存（会员档案 lc_prescription） ---------- */

  function rxSnapshot() {
    return RX_KEYS.map(function (k) { return String(S.rx[k] == null ? '' : S.rx[k]).trim(); }).join('|');
  }

  function updateRxHint() {
    var h = el('ordRxHint');
    if (!h) return;
    var has = RX_KEYS.some(function (k) { return String(S.rx[k] || '').trim() !== ''; });
    h.textContent = S.rxSave === 'saving' ? '正在自动保存…'
      : S.rxSave === 'saved' ? '已自动保存 · 下次开单自动带出'
      : S.rxSave === 'error' ? '自动保存失败，稍后重试'
      : has ? '已带出最近一次 · 改了会自动保存'
      : S.mid ? '无历史 · 录入后会自动保存' : '留空也能开单，加工前补';
  }

  function saveRxNow() {
    if (!S.mid || !AppApi.saveCustomerPrescription) return;
    if (S._rxTimer) { clearTimeout(S._rxTimer); S._rxTimer = null; }
    var snap = rxSnapshot();
    if (snap === S._rxSaved) return;
    var seq = ++S._rxSeq;
    var mid = S.mid;
    S.rxSave = 'saving'; updateRxHint();
    var body = {};
    RX_KEYS.forEach(function (k) { body[k] = String(S.rx[k] == null ? '' : S.rx[k]).trim(); });
    Promise.resolve(AppApi.saveCustomerPrescription(mid, body)).then(function (r) {
      if (seq !== S._rxSeq || mid !== S.mid) return;
      if (r && r.success) {
        S._rxSaved = snap;
        S.rxSave = r.saved === false ? '' : 'saved';
      } else {
        S.rxSave = 'error';
      }
      updateRxHint();
    }).catch(function () {
      if (seq !== S._rxSeq || mid !== S.mid) return;
      S.rxSave = 'error'; updateRxHint();
    });
  }

  function scheduleRxSave() {
    if (!S.mid) return;
    if (S._rxTimer) clearTimeout(S._rxTimer);
    S._rxTimer = setTimeout(saveRxNow, 700);
    if (S.rxSave !== 'saving') { S.rxSave = 'saving'; updateRxHint(); }
  }

  function loadMember(mid) {
    var seq = ++S.seq;
    // 换人先清空上一次的验光值，避免甲的配镜参数串到乙
    RX_KEYS.forEach(function (k) { S.rx[k] = ''; });
    S._rxSaved = ''; S.rxSave = ''; S._rxSeq++;
    if (S._rxTimer) { clearTimeout(S._rxTimer); S._rxTimer = null; }
    AppApi.customer(mid).then(function (r) {
      if (seq !== S.seq) return;
      if (!r || !r.success) {
        setMsg('err', '会员信息没取到：' + ((r && r.message) || '稍后重试'));
        renderAll();
        return;
      }
      var mm = r.member || {};
      S.mid = mm.id;
      S.member = {
        id: mm.id, name: mm.name, phone: mm.phone,
        memberLevel: mm.memberLevel, orderCount: mm.orderCount,
        totalSales: mm.totalSales
      };
      S.name = mm.name || '';
      S.phone = mm.phone || '';
      S.hist = mm.orders || [];
      var rxs = mm.prescriptions || [];
      if (rxs.length) {
        var rx = rxs[0];                      // 最近一次（会员档案优先，回退历史订单验光列）
        RX_KEYS.forEach(function (k) {
          S.rx[k] = (rx[k] === null || rx[k] === undefined) ? '' : String(rx[k]);
        });
      }
      S._rxSaved = rxSnapshot();
      S.rxSave = '';
      renderAll();
    }).catch(function () {
      if (seq !== S.seq) return;
      setMsg('err', '网络异常，会员信息没取到');
      renderAll();
    });
  }

  /* ---------- 提交 ---------- */

  function setMsg(type, text) { S.msg = { type: type, text: text }; }

  function validate(c) {
    if (!String(S.name || '').trim()) return '请先选会员或填顾客姓名';
    var ph = String(S.phone || '').trim();
    if (!/^1[3-9]\d{9}$/.test(ph)) return '手机号要 11 位（1 开头），当前「' + (ph || '空') + '」提交会被后端拒';
    if (!S.rows.length) return '至少选一件商品';
    for (var i = 0; i < S.rows.length; i++) {
      if (num(S.rows[i].qty) < 1) return '第 ' + (i + 1) + ' 行数量要不小于 1';
      if (num(S.rows[i].price) <= 0) return '第 ' + (i + 1) + ' 行单价要大于 0';
    }
    var d = num(S.discount);
    if (!(d === 0 || d >= 10) || d > 100) return '整体折扣只能是 0 或 10~100';
    if (S.pay === 'BALANCE' && !S.mid) return '余额支付只支持本店已建档会员';
    return null;
  }

  function buildBody() {
    var rows = S.rows.map(function (r) {
      return {
        id: r.id || undefined,
        name: r.name,
        price: num(r.price),
        qty: num(r.qty) || 1,
        itemType: r.itemType,
        notDiscountable: !!r.notDiscountable
      };
    });
    var body = {
      consumerName: String(S.name).trim(),
      consumerPhone: String(S.phone).trim(),
      items: rows,
      processingFee: num(S.fee),
      discount: num(S.discount),
      paymentMethod: S.pay || '',
      pickupMethod: S.pick,
      applyFirstOrder: !!S.firstOrder
    };
    // 加工台要按镜架/镜片配对：顶层也带一份（与后台开单同口径）
    var fr = S.rows.filter(function (r) { return r.itemType === 'FRAME'; })[0];
    var ln = S.rows.filter(function (r) { return r.itemType === 'LENS'; })[0];
    if (fr) { body.frameName = fr.name; body.framePrice = num(fr.price); if (fr.id) body.frameId = fr.id; }
    if (ln) { body.lensName = ln.name; body.lensPrice = num(ln.price); if (ln.id) body.lensId = ln.id; }
    if (S.pick === 'EXPRESS') {
      body.shippingAddress = [S.addr.to.trim(), S.addr.ph.trim(), S.addr.detail.trim()]
        .filter(function (x) { return x; }).join(' ');
    }
    // 验光：只送有值的字段（空串会被后端当 null，这里干脆不送）
    var rx = {};
    RX_KEYS.forEach(function (k) {
      var v = String(S.rx[k] == null ? '' : S.rx[k]).trim();
      if (v !== '') rx[k] = v;
    });
    if (Object.keys(rx).length) body.prescription = rx;
    return body;
  }

  function submit() {
    if (S.submitting) return;
    saveRxNow();                              // 提交前把待防抖的配镜参数改动立即落会员档案
    var bad = validate(calc());
    if (bad) { setMsg('err', bad); renderSum(); return; }
    S.submitting = true; S.msg = null;
    renderSum();
    AppApi.createOrder(buildBody()).then(function (r) {
      S.submitting = false;
      if (!r || !r.success) {
        setMsg('err', (r && r.message) || '开单失败，稍后重试');
        renderSum();
        return;
      }
      S.done = r;
      renderSum();
      window.scrollTo(0, 0);
    }).catch(function (e) {
      S.submitting = false;
      setMsg('err', '网络异常，单没开成：' + ((e && e.message) || '稍后重试'));
      renderSum();
    });
  }

  /* ---------- 蓝牙打印：把当前单组装成壳侧行协议（v1.0.7） ----------
   * 行协议见 split/page-print.js 头注释；纸宽/设备选择都在壳侧浮层解决，
   * 这里只负责「这一单打什么」。普通浏览器里 LcPrint 不存在，永远走不到。 */
  function buildPrintDoc() {
    var d = S.done || {};
    var c = calc();
    var now = new Date();
    var pad = function (n) { return (n < 10 ? '0' : '') + n; };
    var ts = now.getFullYear() + '-' + pad(now.getMonth() + 1) + '-' + pad(now.getDate()) +
      ' ' + pad(now.getHours()) + ':' + pad(now.getMinutes());
    var lines = [];
    lines.push({ t: 'title', text: 'LensCabin 配镜单' });
    lines.push({ t: 'div' });
    lines.push({ t: 'kv', k: '单号', v: String(d.orderNo || '') });
    var who = (S.member && S.member.name) ? S.member.name : (String(S.name || '').trim() || '散客');
    var phone = (S.member && S.member.phone) ? S.member.phone : String(S.phone || '').trim();
    lines.push({ t: 'kv', k: '会员', v: who + (phone ? '  ' + phone : '') });
    lines.push({ t: 'kv', k: '时间', v: ts });
    lines.push({ t: 'div' });
    // 商品行（rows 与屏幕所见一致）
    for (var i = 0; i < S.rows.length; i++) {
      var r = S.rows[i];
      lines.push({ t: 'item', name: String(r.name || ''), qty: String(num(r.qty) || 1),
        amount: m(num(r.price) * (num(r.qty) || 1)) });
    }
    lines.push({ t: 'div' });
    lines.push({ t: 'kvRight', k: '商品小计', v: m(c.goods) });
    if (num(S.fee) > 0) lines.push({ t: 'kvRight', k: '加工费', v: m(num(S.fee)) });
    if (c.cut > 0) lines.push({ t: 'kvRight', k: '整体折扣 ' + c.rate + '%', v: '-' + m(c.cut) });
    if (d.firstOrderDiscount && Number(d.firstOrderDiscount) > 0) {
      lines.push({ t: 'kvRight', k: '首单优惠', v: '-' + m(d.firstOrderDiscount) });
    }
    lines.push({ t: 'kvRight', k: '应收', v: m(d.actualPayAmount) });
    // 度数（有才打；RxKeys 顺序与页面一致）
    var rx = S.rx || {};
    var hasRx = RX_KEYS.some(function (k) { return String(rx[k] || '').trim() !== ''; });
    if (hasRx) {
      lines.push({ t: 'div' });
      lines.push({ t: 'kv', k: '度数', v: '' });
      var fmt = function (side) {
        return '  ' + String(rx[side + 'Sph'] || '-') + ' / ' +
          String(rx[side + 'Cyl'] || '-') + ' x' + (String(rx[side + 'Axis'] || '-'));
      };
      lines.push({ t: 'text', text: 'R ' + fmt('right') });
      lines.push({ t: 'text', text: 'L ' + fmt('left') });
      if (String(rx.rightPd || '').trim() || String(rx.leftPd || '').trim()) {
        lines.push({ t: 'text', text: 'PD ' + String(rx.rightPd || '-') + ' / ' + String(rx.leftPd || '-') });
      }
    }
    lines.push({ t: 'div' });
    lines.push({ t: 'kv', k: '取货', v: PICK_CN[S.pick] || S.pick });
    lines.push({ t: 'kv', k: '收款', v: (PAY_CN[S.pay] || '挂单待收') +
      (d.status === 'PAID' ? ' · 已收' : ' · 待收') });
    if (S.pick === 'EXPRESS') {
      var addr = [S.addr.to, S.addr.ph, S.addr.detail].map(function (x) { return String(x || '').trim(); })
        .filter(function (x) { return x; }).join(' ');
      if (addr) lines.push({ t: 'kv', k: '地址', v: addr });
    }
    lines.push({ t: 'center', text: '谢谢惠顾 · LensCabin 镜舱' });
    return lines;
  }

  /* ---------- 进屏 ---------- */

  function openOrder(params) {
    var p = params || {};
    if (S && S.done) return;                       // 成功页不自动重置，等用户点「再开一单」
    if (!S) S = blank();
    var mid = p.mid ? String(p.mid) : '';
    if (mid && mid !== String(S.mid)) {
      loadMember(p.mid);                           // 换人：拉完详情再整体渲染
    } else {
      // 散客（无 mid）：带上姓名就填进去，其余空着等店员填手机号
      if (!S.mid && !String(S.name).trim() && p.cust) S.name = p.cust;
      renderAll();
    }
    if (!S.prodLoaded) loadProducts('');
  }

  /* ---------- 事件 ---------- */

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;

    var add = t.closest('[data-ordadd]');
    if (add) {
      var pid = add.getAttribute('data-ordadd');
      var type = add.getAttribute('data-t') || 'FRAME';
      var pool = type === 'LENS' ? S.prod.lenses : S.prod.frames;
      var p = null;
      for (var i = 0; i < pool.length; i++) { if (String(pool[i].id) === String(pid)) { p = pool[i]; break; } }
      if (!p) return;
      // 同一商品再点一次 = 数量 +1（不重复加行，避免店员误点堆行）
      for (var k = 0; k < S.rows.length; k++) {
        if (S.rows[k].id && String(S.rows[k].id) === String(pid) && S.rows[k].itemType === type) {
          S.rows[k].qty = num(S.rows[k].qty) + 1;
          renderItems(); renderSum(); return;
        }
      }
      S.rows.push({
        id: p.id, name: p.name || '未命名商品', price: num(p.retailPrice),
        qty: 1, itemType: type, notDiscountable: !!p.notDiscountable, stock: p.stock
      });
      renderItems(); renderSum();
      return;
    }

    var del = t.closest('[data-ordel]');
    if (del) {
      var di = Number(del.getAttribute('data-ordel'));
      S.rows.splice(di, 1);
      renderItems(); renderSum();
      return;
    }

    var q = t.closest('[data-ordq]');
    if (q) {
      var qi = Number(q.getAttribute('data-i'));
      var delta = Number(q.getAttribute('data-ordq'));
      var row = S.rows[qi];
      if (!row) return;
      row.qty = Math.max(1, num(row.qty) + delta);
      renderItems(); renderSum();
      return;
    }

    var cat = t.closest('[data-ordcat]');
    if (cat) { S.cat = cat.getAttribute('data-ordcat'); renderCats(); renderAddList(); return; }

    var pick = t.closest('[data-ordpick]');
    if (pick) { S.pick = pick.getAttribute('data-ordpick'); renderPick(); renderSum(); return; }

    var pay = t.closest('[data-ordpay]');
    if (pay) { S.pay = pay.getAttribute('data-ordpay') || ''; renderPick(); renderSum(); return; }

    var fo = t.closest('[data-ordfirst]');
    if (fo) { S.firstOrder = !S.firstOrder; renderOpt(); renderSum(); return; }

    var again = t.closest('[data-ordagain]');
    if (again) {
      var h = S.hist[Number(again.getAttribute('data-ordagain'))];
      if (!h) return;
      var rows = [];
      if (h.frameName || h.framePrice) {
        rows.push({
          id: h.frameId || null, name: h.frameName || '镜架', price: num(h.framePrice),
          qty: 1, itemType: 'FRAME', hist: true
        });
      }
      if (h.lensName || h.lensPrice) {
        rows.push({
          id: h.lensId || null, name: h.lensName || '镜片', price: num(h.lensPrice),
          qty: 1, itemType: 'LENS', hist: true
        });
      }
      if (!rows.length) { setMsg('err', '这单没有商品快照，手工选品'); renderSum(); return; }
      S.rows = rows;
      S.msg = null;
      renderItems(); renderSum();
      return;
    }

    var reset = t.closest('[data-ordagain2]');
    if (reset) {
      var keepMid = S.mid;
      S = blank();
      if (keepMid) loadMember(keepMid); else renderAll();
      return;
    }

    var sub = t.closest('[data-ordsubmit]');
    if (sub) { submit(); return; }

    // 蓝牙打印（v1.0.7）：开单成功卡片里的「打印配镜单」
    var pr = t.closest('[data-ordprint]');
    if (pr) { if (window.LcPrint) window.LcPrint.printDoc(buildPrintDoc()); return; }
    var prdev = t.closest('[data-ordprdev]');
    if (prdev) { if (window.LcPrint) window.LcPrint.chooseDevice(); return; }
  });

  document.addEventListener('input', function (e) {
    var t = e.target;
    if (!t || !t.getAttribute) return;
    var a;
    if ((a = t.getAttribute('data-ordname')) !== null) { S.name = t.value; return; }
    if ((a = t.getAttribute('data-ordphone')) !== null) { S.phone = t.value; return; }
    if ((a = t.getAttribute('data-ordrx')) !== null) { S.rx[a] = t.value; scheduleRxSave(); return; }
    if ((a = t.getAttribute('data-ordprice')) !== null) {
      var pi = Number(a);
      if (S.rows[pi]) { S.rows[pi].price = t.value; renderSum(); }
      return;
    }
    if ((a = t.getAttribute('data-ordqi')) !== null) {
      var ii = Number(a);
      if (S.rows[ii]) { S.rows[ii].qty = t.value; renderSum(); }
      return;
    }
    if ((a = t.getAttribute('data-orddiscount')) !== null) { S.discount = t.value; renderSum(); return; }
    if ((a = t.getAttribute('data-ordfee')) !== null) { S.fee = t.value; renderSum(); return; }
    if ((a = t.getAttribute('data-ordaddr')) !== null) { S.addr[a] = t.value; return; }
    if ((a = t.getAttribute('data-ordkw')) !== null) {
      S.kw = t.value;
      if (S._kwTimer) clearTimeout(S._kwTimer);
      S._kwTimer = setTimeout(function () {
        // 先按本地已加载的 30 件过滤；关键词再走一次接口缩小范围
        renderAddList();
        loadProducts(S.kw);
      }, 300);
      return;
    }
  });

  document.addEventListener('screen:enter', function (e) {
    var d = e && e.detail;
    if (!d || d.id !== 'order') return;
    openOrder(d.params);
  });

  /* ---------- 启动 ---------- */

  S = blank();
  if (window.__screenId === 'order') openOrder(window.__screenParams || {});
})();
