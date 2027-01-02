/* split-src/page-erpnew.js —— 手动建单（s-erpnew）接真实 App 写接口
 * 2026-11-09 第 2 批最后 3 屏之一。
 *
 * 数据源（全部走 app-core.js 登记的路径，本文件不另造 URL）：
 *   读  GET  /merchant/api/app/products?size=200     本店在售商品（frames + lenses，含 stock/barcode/productNo）
 *   写  POST /merchant/api/app/inventory/inbound     {supplierName, remark, items:[{productId,qty,unitPrice}]}
 *       POST /merchant/api/app/inventory/outbound    {outboundType, relatedOrderNo, remark, items:[{productId,qty}]}
 *       POST /merchant/api/app/stocktake            {stocktakeType, items:[{productId,actualQty}]}
 *
 * ★ 五条边界（照后端契约逐条写，不是推测）：
 *   1. 服务端 message 一律**原样回显**：失败时 success:false 且 message 是服务端原文，
 *      前端不许改写、不许吞掉、不许「好心」替换成自己的话。成功也只用服务端 message。
 *   2. 入库提交后状态是 PENDING（App 进销存点「确认入库」才入账），前端不推断「刚建完应该已入库」。
 *   3. 出库**关联单据由服务端强校验**：relatedOrderNo 只给「必填提示」，前端不预判
 *      「应该可以」，也不在本地硬拦；服务端拒绝时把它的 message 原文回显。
 *   4. 盘点复用 createStocktake，**只建 DRAFT、不改账面数**；systemQty/diff 由后端重算，
 *      前端只传 actualQty（与 s-scan 同一条链路）。
 *   5. 页面里不写死任何业务数字：行数、账面数、计数全部来自接口或在本地按输入算。
 *
 * ★ s-aierp 的「确认生成单据」复用本文件导出的 window.AppErpDoc.submit()，
 *   两屏走的是**同一条落库路径**，不是各写一份建单分派。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var SIZE = 200;                       // /products 无分页，显式拉大；仍可能被截断，会如实提示
  var DOC = { in: 'IN', out: 'OUT', pd: 'PD' };
  var TABS = ['in', 'out', 'pd'];
  var TITLE = { in: '新建入库单', out: '新建出库单', pd: '新建盘点单' };

  /* 出库类型（2026-11-16）：与电脑端 outbound-create.html 的下拉逐项一致，
     改一处必须改两处（PC 三处列表模板也要同步 PROCESS_USE）。 */
  var OUTBOUND_TYPES = [
    { v: 'PROCESS_USE', t: '加工领用' },
    { v: 'SALE', t: '销售出库' },
    { v: 'TRANSFER', t: '调拨出库' },
    { v: 'STOCKTAKE_LOSS', t: '盘亏出库' },
    { v: 'DAMAGE', t: '损耗出库' }
  ];

  var S = {
    tab: 'in',
    products: [],                     // 平铺去重后的本店商品
    prodState: 'idle',                // idle | loading | ok | err
    prodMsg: '',
    items: [],                        // {pid, name, code, stock, qty, unitPrice}
    dup: {},                          // pid -> 出现次数（>1 即重复行）
    form: {
      inboundType: 'PURCHASE', supplierName: '', purchaser: '', remark: '',
      outboundType: '', relatedOrderNo: '', stocktakeType: 'RANDOM'
    },
    meta: null,                       // 入库单头元信息（GET /inventory/inbound/meta）
    busy: false,
    result: null,                     // {ok, text, orderNo, status}
    view: 'form',                     // 入库/出库双视图：form=新建单据，list=单据列表
    orders: null,                     // 当前单据列表缓存（GET /inventory/orders?type=IN|OUT）
    ordersErr: false,
    ordersPendOnly: false,
    pickId: '',                       // 带图选品卡片当前选中商品 ID
    pickKw: '',                       // 选品搜索词
    patched: false,
    entryPatched: false
  };

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  function doc() { return DOC[S.tab] || 'IN'; }
  /** 服务端原文优先；只有服务端完全没给文案时才用兜底 */
  function msgOf(r, dft) { return (r && (r.message || r.error)) || dft; }
  function num(v, dft) {
    var n = Number(v);
    return (isNaN(n) || !isFinite(n)) ? dft : n;
  }
  function sumQty() {
    var t = 0;
    for (var i = 0; i < S.items.length; i++) t += num(S.items[i].qty, 0);
    return t;
  }
  function sumText() {
    return S.items.length + ' 行 · 合计 ' + sumQty() + ' 件';
  }
  function sumAmount() {
    var t = 0;
    for (var i = 0; i < S.items.length; i++) {
      var p = num(S.items[i].unitPrice, NaN);
      if (!isNaN(p) && isFinite(p)) t += p * num(S.items[i].qty, 0);
    }
    return t;
  }
  function moneyText(v) {
    return '¥' + (isNaN(v) || !isFinite(v) ? 0 : v).toFixed(2);
  }
  function sumAmountText() {
    return sumText() + ' · 入库成本 ' + moneyText(sumAmount());
  }
  function recomputeDup() {
    var m = {};
    for (var i = 0; i < S.items.length; i++) {
      var k = String(S.items[i].pid);
      m[k] = (m[k] || 0) + 1;
    }
    S.dup = m;
  }
  function hasDup() {
    for (var k in S.dup) {
      if (Object.prototype.hasOwnProperty.call(S.dup, k) && S.dup[k] > 1) return true;
    }
    return false;
  }
  function firstDupPair() {
    var first = {};
    for (var i = 0; i < S.items.length; i++) {
      var k = String(S.items[i].pid);
      if (first[k] !== undefined) return { a: first[k] + 1, b: i + 1 };
      first[k] = i;
    }
    return null;
  }

  /* ------------------------------------------------------------------
   * 同一落库路径：s-aierp 也调这里。
   * body 由调用方按 docType 组好（三种单据的 items 字段形状不同）。
   * ------------------------------------------------------------------ */
  var AppErpDoc = {
    submit: function (docType, body) {
      if (docType === 'IN') return AppApi.createInbound(body);
      if (docType === 'OUT') return AppApi.createOutbound(body);
      return AppApi.createStocktake(body);       // PD
    },
    message: msgOf
  };
  window.AppErpDoc = AppErpDoc;

  /* ---------- 首屏静态件改造（幂等） ---------- */
  function patchShell() {
    if (S.patched) return;
    var scr = el('s-erpnew');
    if (!scr) return;

    // 已接真数据，不再挂「设计稿数据 / 数字不能用于对账」横幅（生成器已不注入，这里兜底）
    var bar = scr.querySelector('.dgbar');
    if (bar && bar.parentNode) bar.parentNode.removeChild(bar);

    S.patched = true;
  }

  /* 按当前页签只给一句「下一步」，不把三套规则堆给店员 */
  function patchNote() {
    var note = el('newNote');
    if (!note) return;
    var tip = S.tab === 'in'
      ? (S.view === 'list'
        ? '这里只查单据；确认入库请到「进销存 → 待确认入库」，库存才会增加。'
        : '提交后到「进销存 → 待确认入库」点「确认入库」，库存才会增加；本页「入库单」可查刚建的单。')
      : (S.tab === 'out'
        ? (S.view === 'list'
          ? '这里只查出库单；出库确认在电脑端做，确认前账面库存不变。'
          : '出库需关联真实订单或报损单，提交后可在「出库单」查到；出库确认在电脑端做。')
        : '提交后只是草稿，到「进销存 · 盘点」点「完成盘点」才会覆盖账面库存。');
    note.innerHTML = '<div class="hh"><b>下一步</b></div><p>' + tip + '</p>';
  }

  /* s-erp（进销存列表）原来靠预览稿演示脚本在 #erPane 里塞「手动建单 / AI 录入」两个按钮，
     拆页时演示脚本被剥掉 ⇒ 这两屏在真 App 里没有入口，等于白接。
     这里在 s-erp 的 #erPane 之外补一条静态动作条（page-erp.js 只重画 #erPane，不会冲掉它），
     不放进生成器：这是运行时壳改造，和 page-scan.js 改标题同一个手法。 */
  function patchEntry() {
    if (S.entryPatched) return;
    var erp = el('s-erp');
    if (!erp) return;
    var scroll = erp.querySelector('.scroll');
    if (!scroll || scroll.querySelector('[data-newentry]')) return;
    var row = document.createElement('div');
    row.setAttribute('data-newentry', '1');
    row.setAttribute('style', 'display:flex;gap:8px;margin:10px 2px 0');
    row.innerHTML =
      '<button class="btn ghost" style="flex:1" data-go="erpnew">手动建单</button>' +
      '<button class="btn ghost" style="flex:1" data-go="aierp">文本解析建单</button>';
    scroll.appendChild(row);
    S.entryPatched = true;
  }

  /* ---------- 商品列表 ---------- */
  function loadProducts() {
    if (S.prodState === 'loading') return;
    S.prodState = 'loading';
    S.prodMsg = '';
    render();
    AppApi.products('', SIZE).then(function (r) {
      if (!r || !r.success) {
        S.prodState = 'err';
        S.prodMsg = msgOf(r, '商品列表没拉到');
        render();
        return;
      }
      var all = (r.frames || []).concat(r.lenses || []);
      if (!r.frames && !r.lenses && r.list) all = r.list;   // 兼容平铺返回体
      var seen = {}, list = [];
      for (var i = 0; i < all.length; i++) {
        var p = all[i];
        if (!p || p.id === undefined || p.id === null) continue;
        var id = String(p.id);
        if (seen[id]) continue;
        seen[id] = 1;
        var rawCost = (p.costPrice === null || p.costPrice === undefined) ? '' : String(p.costPrice);
        var costNum = rawCost === '' ? NaN : Number(rawCost);
        var costOk = !isNaN(costNum) && isFinite(costNum) && costNum > 0;
        list.push({
          id: p.id,
          name: p.name || ('商品#' + id),
          code: p.barcode || p.productNo || '',
          stock: (p.stock === null || p.stock === undefined) ? null : Number(p.stock),
          // 门店可见结算价（2026-12-03 口径：不下发总部成本价），与电脑端进价默认口径对齐
          costPrice: costOk ? costNum.toFixed(2) : '',
          costMissing: !costOk,
          image: p.image || p.mainImage || ''
        });
      }
      S.products = list;
      S.pickId = list.length ? String(list[0].id) : '';
      S.prodState = 'ok';
      // 接口无分页：返回条数刚好等于 size 时就可能被截断，如实说，不假装「全店商品都在这」
      S.prodMsg = (all.length >= SIZE)
        ? '本次取回 ' + all.length + ' 条，可能已被截断；找不到商品请用条码 / 货号搜'
        : '';
      render();
    }).catch(function (e) {
      S.prodState = 'err';
      S.prodMsg = '网络异常：' + ((e && e.message) || '未知错误');
      render();
    });
  }

  function productById(pid) {
    var k = String(pid);
    for (var i = 0; i < S.products.length; i++) {
      if (String(S.products[i].id) === k) return S.products[i];
    }
    return null;
  }

  /* 入库单头元信息：服务器日期 / 采购人 / 员工 / 历史供应商 / 本门店仓 / 四类入库方式 */
  function loadInboundMeta() {
    if (!AppApi.inboundMeta) return;
    AppApi.inboundMeta().then(function (r) {
      if (r && r.success) { S.meta = r; render(); }
    }).catch(function () { /* 元信息失败不阻塞建单，前端用默认口径 */ });
  }

  /* ---------- 渲染小件 ---------- */
  function resultHtml() {
    if (!S.result) return '';
    var r = S.result;
    var extra = '';
    if (r.ok && (r.orderNo || r.status)) {
      extra = '<div style="font-size:11px;color:var(--sub);margin-top:6px;line-height:1.6">' +
        (r.orderNo ? '单号 <span class="mono">' + esc(r.orderNo) + '</span>' : '') +
        (r.status ? ' · 状态 <span class="mono">' + esc(r.status) + '</span>' : '') +
        '</div>';
    }
    var link = '';
    if (r.ok) {
      // 入库/出库提交后直接落到本页对应单据列表，不必再跳进销存找单据
      link = (S.tab === 'in' || S.tab === 'out')
        ? '<div style="margin-top:8px"><button class="btn sm ghost" data-e5view="list">查看' +
          (S.tab === 'in' ? '入库单' : '出库单') + ' ›</button></div>'
        : '<div style="margin-top:8px"><button class="btn sm ghost" data-go="erp" data-ertab="' +
          esc(S.tab) + '">去进销存看单据 ›</button></div>';
    }
    return '<div class="block" style="padding:11px 13px;margin-bottom:9px;border-color:' +
      (r.ok ? 'var(--jade-soft)' : '#e6d6ac') + ';background:' +
      (r.ok ? 'var(--jade-soft)' : 'var(--amber-soft)') + '">' +
      '<div style="font-size:12px;line-height:1.7;color:' + (r.ok ? 'var(--ink)' : '#6b4d10') + '">' +
      (r.ok ? '<span class="tag jade"><i></i>已提交</span> '
            : '<span class="tag amber"><i></i>未提交</span> ') +
      esc(r.text) + '</div>' + extra + link +
      '<div style="margin-top:8px"><button class="btn sm ghost" data-newact="dismiss">知道了</button></div>' +
      '</div>';
  }

  function prodStateHtml() {
    if (S.prodState === 'loading') {
      return '<div class="block" style="padding:14px;text-align:center;font-size:12px;color:var(--sub)">' +
        '正在读本店商品…</div>';
    }
    if (S.prodState === 'err') {
      return '<div class="block" style="padding:14px;text-align:center;font-size:12px;color:var(--sub)">' +
        esc(S.prodMsg) +
        '<div style="margin-top:10px"><button class="btn sm ghost" data-newact="reload">重新加载</button></div></div>';
    }
    if (S.prodMsg) return '<div class="menote">' + esc(S.prodMsg) + '</div>';
    return '';
  }

  function fieldHtml(label, key, val, ph, hint, numeric) {
    return '<div style="padding:9px 0;border-bottom:1px solid var(--line-2)">' +
      '<div style="font-size:11.5px;color:var(--sub);margin-bottom:5px">' + esc(label) + '</div>' +
      '<input data-nf="' + esc(key) + '"' + (numeric ? ' inputmode="decimal"' : '') +
      ' value="' + esc(val) + '" placeholder="' + esc(ph) + '"' +
      ' style="width:100%;box-sizing:border-box;height:36px;border:1px solid var(--line);' +
      'border-radius:8px;background:var(--card);padding:0 10px;font:inherit;font-size:12.5px;color:var(--ink)">' +
      (hint ? '<div style="font-size:11px;color:var(--sub-2);margin-top:4px;line-height:1.6">' +
        esc(hint) + '</div>' : '') +
      '</div>';
  }

  function selectHtml(label, key, val, opts, hint) {
    return '<div style="padding:9px 0;border-bottom:1px solid var(--line-2)">' +
      '<div style="font-size:11.5px;color:var(--sub);margin-bottom:5px">' + esc(label) + '</div>' +
      '<select data-nf="' + esc(key) + '" style="width:100%;box-sizing:border-box;height:40px;' +
      'border:1px solid var(--line);border-radius:8px;background:var(--card);padding:0 10px;' +
      'font:inherit;font-size:12.5px;color:var(--ink)">' + opts + '</select>' +
      (hint ? '<div style="font-size:11px;color:var(--sub-2);margin-top:4px;line-height:1.6">' +
        esc(hint) + '</div>' : '') + '</div>';
  }
  function readonlyHtml(label, val, hint) {
    return '<div style="padding:9px 0;border-bottom:1px solid var(--line-2)">' +
      '<div style="font-size:11.5px;color:var(--sub);margin-bottom:5px">' + esc(label) + '</div>' +
      '<div style="height:40px;display:flex;align-items:center;padding:0 10px;box-sizing:border-box;' +
      'border:1px solid var(--line);border-radius:8px;background:var(--e5-canvas);' +
      'font-size:12.5px;color:var(--e5-ink-2)">' + esc(val) + '</div>' +
      (hint ? '<div style="font-size:11px;color:var(--sub-2);margin-top:4px;line-height:1.6">' +
        esc(hint) + '</div>' : '') + '</div>';
  }

  function formHtml() {
    var h = '<div class="grp"><b>单据信息</b><em>提交前可改</em></div>' +
      '<div class="block" style="padding:2px 14px">';
    if (S.tab === 'in') {
      var meta = S.meta || {};
      var types = meta.inboundTypes || [
        { value: 'PURCHASE', label: '采购入库' }, { value: 'TRANSFER', label: '调拨入库' },
        { value: 'RETURN', label: '退货入库' }, { value: 'STOCKTAKE_PROFIT', label: '盘盈入库' }
      ];
      var curType = S.form.inboundType || 'PURCHASE';
      var typeOpts = types.map(function (t) {
        return '<option value="' + esc(t.value) + '"' + (curType === t.value ? ' selected' : '') + '>' +
          esc(t.label) + '</option>';
      }).join('');
      var staff = meta.staff || [];
      var curBuyer = S.form.purchaser || '';
      var buyerOpts = '<option value="">默认当前账号' +
        (meta.purchaser ? '（' + esc(meta.purchaser) + '）' : '') + '</option>' +
        staff.map(function (n) {
          return '<option value="' + esc(n) + '"' + (curBuyer === n ? ' selected' : '') + '>' +
            esc(n) + '</option>';
        }).join('');
      var suppliers = meta.suppliers || [];
      var wh = meta.warehouse || {};
      var whName = wh.warehouseName || '本门店仓';
      var today = meta.todayText || '';
      var purchase = curType === 'PURCHASE';
      h += readonlyHtml('入库单号', '保存后自动生成', '');
      h += selectHtml('入库方式', 'inboundType', curType, typeOpts,
        purchase ? '采购入库必须填写供应商；调拨 / 退货 / 盘盈可不填' : '调拨 / 退货 / 盘盈入库可不填供应商');
      h += '<div style="padding:9px 0;border-bottom:1px solid var(--line-2)">' +
        '<div style="font-size:11.5px;color:var(--sub);margin-bottom:5px">供应商' +
        (purchase ? ' <span style="color:#b4461f">*</span>' : '') + '</div>' +
        '<input data-nf="supplierName" list="newSupplierHistory" value="' + esc(S.form.supplierName) +
        '" placeholder="' + (purchase ? '采购入库必填，可选历史供应商' : '可留空，可选历史供应商') +
        '" autocomplete="off" style="width:100%;box-sizing:border-box;height:40px;' +
        'border:1px solid var(--line);border-radius:8px;background:var(--card);padding:0 10px;' +
        'font:inherit;font-size:12.5px;color:var(--ink)">' +
        '<datalist id="newSupplierHistory">' + suppliers.map(function (s) {
          return '<option value="' + esc(s) + '"></option>';
        }).join('') + '</datalist></div>';
      h += selectHtml('采购人', 'purchaser', curBuyer, buyerOpts, '默认当前登录店员');
      h += readonlyHtml('入库仓库', whName + '（门店仓）', '门店入库记入本门店仓');
      h += readonlyHtml('制单日期', today || '以服务器保存时间为准', '以服务器保存时间为准');
      h += fieldHtml('备注', 'remark', S.form.remark, '如：供应商批次、送货单号、验收说明', '', false);
      h += '<div style="font-size:11px;color:var(--sub-2);line-height:1.6;padding:6px 0 2px">' +
        '进价默认取商品结算价（未维护需手填），入库成本由服务端按「进价 × 数量」重算；' +
        '保存后为待确认，到「进销存 · 待确认入库」确认后库存才会增加。</div>';
    } else if (S.tab === 'out') {
      /* 2026-11-16（P2-4）：出库类型从手打英文改成下拉。
       * 原来是 placeholder「如 SALE / DAMAGE」的自由输入——店员手打枚举必错，
       * 而且加工领料根本没有对应类型，只能错填 SALE，出库台账口径就脏了。
       * 取值与电脑端 outbound-create.html 同一套（新增的 PROCESS_USE 也已同步 PC
       * 的 outbounds / overview / product-detail 三处列表），改一处必须改两处。 */
      var ot = S.form.outboundType || 'SALE';   // 空值沿用后端默认 SALE，不悄悄变成第一项
      h += '<div style="padding:9px 0;border-bottom:1px solid var(--line-2)">' +
        '<div style="font-size:11.5px;color:var(--sub);margin-bottom:5px">出库类型</div>' +
        '<select data-nf="outboundType" style="width:100%;box-sizing:border-box;height:36px;' +
        'border:1px solid var(--line);border-radius:8px;background:var(--card);padding:0 10px;' +
        'font:inherit;font-size:12.5px;color:var(--ink)">' +
        OUTBOUND_TYPES.map(function (o) {
          return '<option value="' + o.v + '"' + (ot === o.v ? ' selected' : '') + '>' +
            o.t + '（' + o.v + '）</option>';
        }).join('') +
        '</select>' +
        '<div style="font-size:11px;color:var(--sub-2);margin-top:4px;line-height:1.6">' +
        '与电脑端同一套口径。加工领用绑订单号、报损绑报损单号 —— 出库绑单据由服务端强校验，' +
        '为空或无效时服务端会拒绝，原文会回显在这里。</div></div>';
      h += fieldHtml('关联单据号', 'relatedOrderNo', S.form.relatedOrderNo,
        '加工领用绑订单号 / 报损绑报损单号',
        '必填提示：出库绑单据由服务端强校验；为空或无效时服务端会拒绝，原文会回显在这里。', false);
      h += fieldHtml('备注', 'remark', S.form.remark, '可留空', '', false);
    } else {
      h += '<div style="padding:9px 0;border-bottom:1px solid var(--line-2)">' +
        '<div style="font-size:11.5px;color:var(--sub);margin-bottom:5px">盘点方式</div>' +
        '<select data-nf="stocktakeType" style="width:100%;box-sizing:border-box;height:36px;' +
        'border:1px solid var(--line);border-radius:8px;background:var(--card);padding:0 10px;' +
        'font:inherit;font-size:12.5px;color:var(--ink)">' +
        '<option value="RANDOM"' + (S.form.stocktakeType === 'RANDOM' ? ' selected' : '') + '>抽盘</option>' +
        '<option value="FULL"' + (S.form.stocktakeType === 'FULL' ? ' selected' : '') + '>全盘</option>' +
        '</select>' +
        '<div style="font-size:11px;color:var(--sub-2);margin-top:4px;line-height:1.6">' +
        '提交后只是盘点草稿，不改账面数；下面的「实盘数」就是提交值。提交后到「进销存 · 盘点」点完成盘点，账面数才按实盘覆盖。</div></div>';
    }
    return h + '</div>';
  }

  function optionsHtml() {
    if (!S.products.length) {
      return '<option value="">' + (S.prodState === 'ok' ? '本店没有可用商品' : '商品列表未就绪') + '</option>';
    }
    var h = '';
    for (var i = 0; i < S.products.length; i++) {
      var p = S.products[i];
      var label = p.name + (p.code ? ' · ' + p.code : '') +
        (p.stock === null ? '' : ' · 账面 ' + p.stock);
      h += '<option value="' + esc(p.id) + '">' + esc(label) + '</option>';
    }
    return h;
  }

  function rowHtml(it, i) {
    var isIn = S.tab === 'in';
    var qLabel = S.tab === 'pd' ? '实盘数' : '数量';
    var dup = S.dup[String(it.pid)] > 1;
    var inputStyle = 'width:66px;height:32px;text-align:center;border:1px solid var(--line);' +
      'border-radius:8px;font-family:var(--mono);font-size:13px;color:var(--ink);background:var(--card)';
    return '<div class="item-row" data-nrow="' + i + '" style="flex-wrap:wrap;align-items:center">' +
      '<span class="nm" style="flex:1 1 100%">' + esc(it.name) +
        '<small>' + esc(it.code || '无条码') +
        (it.stock === null ? '' : ' · 账面 ' + it.stock) + '</small></span>' +
      '<span style="font-size:11px;color:var(--sub);flex:none">' + esc(qLabel) + '</span>' +
      '<input type="number" min="1" step="1" inputmode="numeric" data-nq="' + i + '"' +
        ' value="' + esc(it.qty) + '" style="' + inputStyle + '">' +
      (isIn
        ? '<span style="font-size:11px;color:var(--sub);flex:none">进价</span>' +
          '<input type="number" min="0" step="0.01" inputmode="decimal" data-np="' + i + '"' +
          ' value="' + esc(it.unitPrice) + '" placeholder="0.00" style="' +
          inputStyle.replace('width:66px', 'width:78px') + '">' +
          '<span class="e5-sub">小计 ' + moneyText(
            (it.unitPrice === '' || it.unitPrice === null || it.unitPrice === undefined)
              ? 0 : num(it.unitPrice, 0) * num(it.qty, 0)) + '</span>'
        : '') +
      '<button class="btn sm ghost" data-ndel="' + i + '"' +
        ' style="height:32px;min-height:32px;padding:0 10px;margin-left:auto">删</button>' +
      (dup
        ? '<div style="flex:1 1 100%;font-size:11px;color:#b4461f;line-height:1.6">' +
          '同一商品出现多次，请合并数量或删掉重复行后再提交</div>'
        : '') +
      '</div>';
  }

  /* 带图选品卡片：商品主图 + 名称 + 账面库存，缺图/破图回退首字角标 */
  function filterProducts() {
    var kw = (S.pickKw || '').trim().toLowerCase();
    if (!kw) return S.products;
    return S.products.filter(function (p) {
      return ((p.name || '') + ' ' + (p.code || '')).toLowerCase().indexOf(kw) >= 0;
    });
  }
  function pickCardsHtml() {
    var shown = filterProducts();
    if (!shown.length) return '<div class="e5-pickempty">没有匹配的商品，换个关键词试试</div>';
    if (!String(S.pickId || '') || !shown.some(function (p) { return String(p.id) === String(S.pickId); })) {
      S.pickId = String(shown[0].id);
    }
    return shown.map(function (p) {
      var sel = String(p.id) === String(S.pickId);
      var badge = esc((p.name || '商').slice(0, 1));
      var img = p.image
        ? '<img src="' + esc(p.image) + '" alt="" loading="lazy" onerror="this.remove()">'
        : '';
      return '<button type="button" class="e5-pickcard' + (sel ? ' on' : '') +
        '" data-e5pick="' + esc(p.id) + '" aria-pressed="' + (sel ? 'true' : 'false') + '">' +
        '<span class="e5-pickimg">' + badge + img + '</span>' +
        '<span class="e5-picktx">' + esc(p.name) +
        '<small>' + (p.stock === null || p.stock === undefined ? '库存 —' : '库存 ' + p.stock) +
        (p.code ? ' · ' + esc(p.code) : '') + '</small>' +
        '<small class="e5-pickcost">' +
        (p.costMissing ? '待填进价' : '进价 ' + moneyText(Number(p.costPrice))) + '</small>' +
        '</span>' +
        (S.tab === 'in'
          ? '<span class="e5-pickplus" data-e5add="' + esc(p.id) +
            '" aria-label="添加 ' + esc(p.name) + '">＋</span>'
          : '') +
        '</button>';
    }).join('');
  }

  function itemsHtml() {
    var h = '<div class="grp"><b>商品明细</b><em id="newSum">' +
      esc(S.tab === 'in' ? sumAmountText() : sumText()) + '</em></div>' +
      '<div class="block" style="padding:10px 14px">';
    h += '<input id="newPickKw" class="e5-picksearch" type="search" placeholder="搜商品名 / 条码 / 货号" value="' +
      esc(S.pickKw) + '">';
    h += '<div id="newPick" role="listbox" aria-label="选择商品">' + pickCardsHtml() + '</div>';
    h += '<div style="display:flex;gap:8px;align-items:center;margin-top:10px">' +
      '<button class="btn sm" data-newact="add"' +
      (S.prodState !== 'ok' || !S.products.length ? ' disabled' : '') + '>＋ 添加选中商品</button></div>';
    if (!S.items.length) {
      h += '<div class="mempty" style="padding:18px 6px">还没有商品行' +
        '<span>点上方商品图卡选中，再点「＋ 添加选中商品」；数量与' +
        (S.tab === 'in' ? '单价' : '实盘数') + '按实际填写</span></div>';
    } else {
      h += S.items.map(rowHtml).join('');
    }
    if (S.tab === 'in') {
      h += '<div class="e5-total"><span>合计数量 <b>' + sumQty() + ' 件</b></span>' +
        '<span>入库成本 <b>' + moneyText(sumAmount()) + '</b></span></div>';
    }
    return h + '</div>';
  }

  /* ---------- 单据列表（入库/出库双视图，GET /inventory/orders?type=IN|OUT） ---------- */
  function orderCard(x, isIn) {
    var ok = x.status === 'APPROVED';
    var pend = x.status === 'PENDING';
    var st = ok ? '<span class="e5-ord-st ok">' + (isIn ? '已入库' : '已出库') + '</span>'
      : '<span class="e5-ord-st pend">' + esc(pend ? '待确认' : (x.status || '')) + '</span>';
    var meta = [];
    if (x.party) meta.push((isIn ? '供应商 ' : '关联单据 ') + x.party);
    if (x.qty !== null && x.qty !== undefined) meta.push('共 ' + x.qty + ' 件');
    if (x.amount !== null && x.amount !== undefined) meta.push('成本 ¥' + Number(x.amount).toFixed(2));
    if (x.itemCount !== null && x.itemCount !== undefined) meta.push(x.itemCount + ' 种商品');
    if (x.by) meta.push('操作人 ' + x.by);
    if (x.at) meta.push(String(x.at).slice(0, 16).replace('T', ' '));
    return '<div class="e5-ord">' +
      '<div class="e5-ord-hd"><span class="e5-ord-no">' + esc(x.no || ('单据#' + x.id)) + '</span>' + st + '</div>' +
      '<div class="e5-ord-body">' + esc(x.itemsText || '—') + '</div>' +
      '<div class="e5-ord-meta">' + esc(meta.join(' · ')) + '</div>' +
      '</div>';
  }

  function ordersHtml() {
    var isIn = S.tab === 'in';
    var label = isIn ? '入库单' : '出库单';
    var pend = 0;
    var list = S.orders || [];
    for (var i = 0; i < list.length; i++) if (list[i].status === 'PENDING') pend++;
    var shown = S.ordersPendOnly
      ? list.filter(function (x) { return x.status === 'PENDING'; })
      : list;
    var head = '<div class="grp"><b>' + label + '</b><em>' +
      (pend ? pend + ' 单待确认 · 共 ' + list.length + ' 单' : '共 ' + list.length + ' 单') + '</em></div>';
    var bar = '<div class="e5-ordbar">' +
      '<button type="button" data-e5filter="all" class="' + (S.ordersPendOnly ? '' : 'on') + '">全部</button>' +
      '<button type="button" data-e5filter="pend" class="' + (S.ordersPendOnly ? 'on' : '') + '">待确认</button>' +
      '<button type="button" data-e5new>＋ 新建' + label + '</button></div>';
    /* 本页只读查单；确认入库（改账面库存）统一在「进销存 → 待确认入库」做，
       出库确认在电脑端做，都不混入新建单据页。入口置顶常驻，不埋在长列表底部。 */
    var foot = '<div class="e5-ord-foot"><button type="button" class="btn sm ghost" ' +
      'data-go="erp" data-ertab="' + (isIn ? 'in' : 'out') + '">' +
      (isIn ? '去进销存确认入库 ›' : '去进销存看出库单 ›') + '</button></div>';
    if (S.ordersErr) {
      return head + foot + bar + '<div class="e5-ord" style="text-align:center;color:var(--e5-ink-2)">' +
        '单据没拉到<div style="margin-top:8px"><button class="btn sm ghost" data-e5reload>重试</button></div></div>';
    }
    if (S.orders === null) {
      return head + foot + bar + '<div class="e5-ord" style="text-align:center;color:var(--e5-ink-2)">正在拉单据…</div>';
    }
    if (!shown.length) {
      return head + foot + bar + '<div class="e5-ord" style="text-align:center;color:var(--e5-ink-2)">' +
        (S.ordersPendOnly ? '没有待确认的' + label : '还没有' + label + '，点「＋ 新建' + label + '」创建') + '</div>';
    }
    return head + foot + bar + shown.map(function (x) { return orderCard(x, isIn); }).join('');
  }

  function loadOrders() {
    S.orders = null;
    S.ordersErr = false;
    render();
    AppApi.inventoryOrders(doc(), 30).then(function (r) {
      if (!r || r.success !== true) {
        S.ordersErr = true;
        S.orders = [];
        render();
        toast((r && r.message) || '单据没拉到');
        return;
      }
      S.orders = (r.list || []).filter(function (x) { return x && typeof x === 'object'; });
      render();
    }).catch(function (e) {
      S.ordersErr = true;
      S.orders = [];
      render();
      toast('网络异常：' + ((e && e.message) || '未知错误'));
    });
  }

  function actionsHtml() {
    var label = S.busy ? '保存中…'
      : (S.tab === 'in' ? '保存入库单' : (S.tab === 'out' ? '提交出库单' : '提交盘点单'));
    // ⚠️ 不能用 class="btn block"：.block 是卡片类（白底 + border），
    //    同为单类选择器且定义在后面，会把深色底盖成白底 → 白字白底（坑 #253）。
    return '<div style="margin:14px 0 6px">' +
      '<button class="btn" style="width:100%" data-newact="submit"' +
      (S.busy || S.prodState !== 'ok' ? ' disabled' : '') + '>' + esc(label) + '</button></div>';
  }

  function render() {
    patchShell();
    patchNote();
    patchEntry();
    var isIn = S.tab === 'in';
    var isDual = isIn || S.tab === 'out';
    var listMode = isDual && S.view === 'list';
    var label = isIn ? '入库单' : '出库单';
    var scr = el('s-erpnew');
    if (scr && scr.classList) {
      scr.classList.toggle('e5-list-mode', listMode);
      scr.classList.toggle('e5-other-doc', !isDual);
    }
    var vb = el('newViewBar');
    if (vb) {
      var vbs = vb.querySelectorAll('button[data-e5view]');
      for (var v = 0; v < vbs.length; v++) {
        var vw = vbs[v].getAttribute('data-e5view');
        vbs[v].classList.toggle('on', vw === (listMode ? 'list' : 'form'));
        if (isDual) vbs[v].textContent = vw === 'list' ? label : ('新建' + label);
      }
    }
    var btns = document.querySelectorAll('#newTab button[data-newdoc]');
    for (var i = 0; i < btns.length; i++) {
      btns[i].classList.toggle('on', btns[i].getAttribute('data-newdoc') === S.tab);
    }
    var t = el('newTitle');
    if (t) t.textContent = listMode ? label : TITLE[S.tab];
    var ai = el('newAi');
    if (ai) ai.setAttribute('data-doc', S.tab);   // 改用文本解析时带上当前单据类型

    var box = el('newBody');
    if (!box) return;
    box.innerHTML = listMode
      ? ordersHtml()
      : (resultHtml() + prodStateHtml() + formHtml() + itemsHtml() + actionsHtml());
  }

  /* ---------- 提交 ---------- */
  function buildBody() {
    var items = [];
    for (var i = 0; i < S.items.length; i++) {
      var it = S.items[i];
      if (S.tab === 'pd') items.push({ productId: it.pid, actualQty: num(it.qty, 0) });
      else if (S.tab === 'in') {
        items.push({ productId: it.pid, qty: num(it.qty, 0), unitPrice: num(it.unitPrice, 0) });
      } else items.push({ productId: it.pid, qty: num(it.qty, 0) });
    }
    if (S.tab === 'in') {
      return {
        strict: true,
        inboundType: S.form.inboundType || 'PURCHASE',
        supplierName: S.form.supplierName,
        purchaser: S.form.purchaser,
        remark: S.form.remark,
        items: items
      };
    }
    if (S.tab === 'out') {
      return {
        outboundType: S.form.outboundType, relatedOrderNo: S.form.relatedOrderNo,
        remark: S.form.remark, items: items
      };
    }
    return { stocktakeType: S.form.stocktakeType || 'RANDOM', items: items };
  }

  function addPick(pid) {
    var p = productById(pid);
    if (!p) { toast('这个商品不在列表里，请重新加载'); return; }
    S.items.push({
      pid: p.id, name: p.name, code: p.code, stock: p.stock,
      qty: 1, unitPrice: p.costPrice || ''
    });
    recomputeDup();
    render();
  }

  function submit() {
    if (S.busy) return;
    if (!S.items.length) { toast('请至少添加一行商品'); return; }
    if (S.tab === 'in' && (S.form.inboundType || 'PURCHASE') === 'PURCHASE'
        && !String(S.form.supplierName || '').trim()) {
      toast('采购入库必须填写供应商'); return;
    }
    var i, q;
    for (i = 0; i < S.items.length; i++) {
      q = num(S.items[i].qty, 0);
      if (!(q > 0)) { toast('第 ' + (i + 1) + ' 行数量要大于 0'); return; }
      if (S.tab === 'in') {
        var pr = S.items[i].unitPrice;
        if (pr === '' || pr === null || pr === undefined || !(num(pr, -1) >= 0)) {
          toast('「' + S.items[i].name + '」未维护进价，请手填进价'); return;
        }
      }
    }
    recomputeDup();
    if (hasDup()) {
      var pair = firstDupPair();
      toast(pair ? ('第 ' + pair.a + ' 行和第 ' + pair.b + ' 行是同一商品，请合并数量或删掉一行')
                 : '有重复商品行，请合并数量或删掉一行');
      render();
      return;
    }
    S.busy = true;
    render();
    AppErpDoc.submit(doc(), buildBody()).then(function (r) {
      S.busy = false;
      var text = msgOf(r, '提交完成，但服务端没有返回说明');
      if (!r || r.success !== true) {
        // 失败：服务端 message 原文留在卡片里 + toast，表单保留不清空，方便改完重提
        S.result = { ok: false, text: text };
        render();
        toast(text);
        return;
      }
      S.result = { ok: true, text: text, orderNo: r.orderNo, status: r.status };
      // 成功才清空表单：单据类型留在当前页签，其余字段与商品行全部复位
      S.items = [];
      S.dup = {};
      S.form = {
        inboundType: 'PURCHASE', supplierName: '', purchaser: '', remark: '',
        outboundType: '', relatedOrderNo: '', stocktakeType: 'RANDOM'
      };
      // 入库/出库提交成功直接落到对应单据列表，单据立刻可见（只读查单，确认动作在进销存/电脑端）
      if (S.tab === 'in' || S.tab === 'out') {
        S.view = 'list';
        loadOrders();
      } else {
        render();
      }
      toast(text);
    }).catch(function (e) {
      S.busy = false;
      // catch 是网络层失败，服务端根本没有返回 message：明确标注来源，不冒充服务端原文
      S.result = { ok: false, text: '网络异常，请求没发出去：' + ((e && e.message) || '未知错误') };
      render();
      toast(S.result.text);
    });
  }

  /* ---------- 事件 ---------- */
  document.addEventListener('input', function (e) {
    var t = e.target;
    if (!t || !t.getAttribute) return;
    if (t.id === 'newPickKw') {
      S.pickKw = t.value;
      var pickBox = el('newPick');
      if (pickBox) pickBox.innerHTML = pickCardsHtml();
      return;
    }
    var nf = t.getAttribute('data-nf');
    if (nf !== null) { S.form[nf] = t.value; return; }
    var nq = t.getAttribute('data-nq');
    if (nq !== null) {
      var i = Number(nq);
      if (S.items[i]) S.items[i].qty = t.value;
      var sum = el('newSum');
      if (sum) sum.textContent = S.tab === 'in' ? sumAmountText() : sumText();
      syncSubtotal(i);
      syncTotalBar();
      return;
    }
    var np = t.getAttribute('data-np');
    if (np !== null) {
      var j = Number(np);
      if (S.items[j]) S.items[j].unitPrice = t.value;
      var sum2 = el('newSum');
      if (sum2) sum2.textContent = S.tab === 'in' ? sumAmountText() : sumText();
      syncSubtotal(j);
      syncTotalBar();
    }
  });

  function syncSubtotal(i) {
    var row = document.querySelector('#s-erpnew [data-nrow="' + i + '"]');
    var sub = row && row.querySelector('.e5-sub');
    var it = S.items[i];
    if (!sub || !it) return;
    var v = (it.unitPrice === '' || it.unitPrice === null || it.unitPrice === undefined)
      ? 0 : num(it.unitPrice, 0) * num(it.qty, 0);
    sub.textContent = '小计 ' + moneyText(v);
  }
  function syncTotalBar() {
    var bar = document.querySelector('#s-erpnew .e5-total');
    if (!bar) return;
    var bs = bar.querySelectorAll('b');
    if (bs.length >= 2) {
      bs[0].textContent = sumQty() + ' 件';
      bs[1].textContent = moneyText(sumAmount());
    }
  }

  // select 的取值用 change（input 在部分老 WebView 的 <select> 上不触发）
  document.addEventListener('change', function (e) {
    var t = e.target;
    if (!t || !t.getAttribute) return;
    var nf = t.getAttribute('data-nf');
    if (nf !== null) S.form[nf] = t.value;
  });

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;

    // 入库双视图：列表 / 新建
    var v = t.closest('#s-erpnew [data-e5view]');
    if (v) {
      e.preventDefault();
      var wantView = v.getAttribute('data-e5view');
      if (wantView !== 'list' && wantView !== 'form') return;
      S.view = wantView;
      if (wantView === 'list') loadOrders(); else render();
      return;
    }
    var newBtn = t.closest('#s-erpnew [data-e5new]');
    if (newBtn) { e.preventDefault(); S.view = 'form'; render(); return; }
    var flt = t.closest('#s-erpnew [data-e5filter]');
    if (flt) {
      e.preventDefault();
      S.ordersPendOnly = flt.getAttribute('data-e5filter') === 'pend';
      render();
      return;
    }
    var rld = t.closest('#s-erpnew [data-e5reload]');
    if (rld) { e.preventDefault(); loadOrders(); return; }
    // 商品卡右下「＋」直接加入明细（与电脑端商品池点「＋」一致）
    var qa = t.closest('#s-erpnew [data-e5add]');
    if (qa) {
      e.preventDefault();
      addPick(qa.getAttribute('data-e5add'));
      return;
    }
    var pc = t.closest('#s-erpnew [data-e5pick]');
    if (pc) {
      e.preventDefault();
      S.pickId = pc.getAttribute('data-e5pick');
      render();
      return;
    }

    // 删行要先判：删按钮只有 data-ndel，没有 data-newact，
    // 放在 data-newact 的早退之后会永远点不动。
    var del = t.closest('#s-erpnew [data-ndel]');
    if (del) {
      e.preventDefault();
      var k = Number(del.getAttribute('data-ndel'));
      if (k >= 0 && k < S.items.length) {
        S.items.splice(k, 1);
        recomputeDup();
        render();
      }
      return;
    }

    var tb = t.closest('#newTab button[data-newdoc]');
    if (tb) {
      e.preventDefault();
      var want = tb.getAttribute('data-newdoc');
      if (TABS.indexOf(want) < 0 || want === S.tab) return;
      S.tab = want;
      S.view = 'form';
      S.orders = null;
      S.ordersPendOnly = false;
      S.items = [];
      S.dup = {};
      S.result = null;
      S.form = {
        inboundType: 'PURCHASE', supplierName: '', purchaser: '', remark: '',
        outboundType: '', relatedOrderNo: '', stocktakeType: 'RANDOM'
      };
      render();
      if (want === 'in') loadInboundMeta();
      return;
    }

    var act = t.closest('#s-erpnew [data-newact]');
    if (!act) return;
    e.preventDefault();
    var a = act.getAttribute('data-newact');
    if (a === 'reload') { loadProducts(); return; }
    if (a === 'dismiss') { S.result = null; render(); return; }
    if (a === 'add') {
      if (!S.pickId) { toast('请先选一个商品'); return; }
      addPick(S.pickId);
      return;
    }
    if (a === 'submit') { submit(); return; }
  });

  /* 壳改造不依赖「进过 s-erpnew」：脚本一加载就把 s-erp 的入口补上，
     否则用户停在进销存列表时永远看不到这两屏的入口（两屏等于白接）。 */
  patchShell();
  patchEntry();

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'erpnew') return;
    var p = e.detail.params || {};
    var want = p.doc || p.newdoc;
    S.view = 'form';
    if (TABS.indexOf(want) >= 0 && want !== S.tab) {
      S.tab = want;
      S.orders = null;
      S.ordersPendOnly = false;
      S.items = [];
      S.dup = {};
      S.result = null;
    }
    render();
    if (S.prodState === 'idle' || S.prodState === 'err') loadProducts();
    loadInboundMeta();
  });

  /* 深链直接落在 #s-erpnew 时，screen:enter 已在脚本加载前广播过 → 补一次 */
  var scr = el('s-erpnew');
  if (scr && scr.classList && scr.classList.contains('on')) {
    var p0 = window.__screenParams || {};
    var w0 = p0.doc || p0.newdoc;
    S.view = 'form';
    if (TABS.indexOf(w0) >= 0) S.tab = w0;
    render();
    loadProducts();
    loadInboundMeta();
  }
})();
