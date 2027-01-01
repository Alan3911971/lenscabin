/* split-src/page-erp.js —— 进销存（s-erp）接真数据（第 2 批第 2 屏，2026-11-09）
 *
 * 数据源两个，都已存在或本轮新增：
 *   GET /merchant/api/app/inventory/orders?type=IN|OUT|PD   本轮新增
 *       → IN: lc_inbound_order / OUT: lc_outbound_order / PD: lc_stocktake
 *   GET /merchant/api/app/products?size=100                 已有（本轮给返回体补了 safetyStock）
 *       → 「库存」页签：账面数 vs 安全库存
 *
 * ★ 五条边界（写之前逐条核过源码 + 生产库，不是推测）：
 *   1. **只读，不提供确认/驳回/完成**。预览稿的入库卡上有「确认入库 · 上架」「驳回」两个按钮，
 *      但确认入库要同时写库存与成本，链路在 PC 端 MerchantInboundController；
 *      App 端一个写接口都没有。放上去就是点了没反应的假按钮，所以这屏只显示状态，
 *      并在页脚写明「确认去电脑端」。宁可少一个按钮，不做假交互。
 *   2. **金额是成本金额**（lc_inbound_order.total_amount），不是售价。
 *      后端整节限 OPERATOR（不含 GUIDE 导购）——成本口径不该给导购看。
 *   3. **NULL 显示「—」**。生产上 lc_inbound_order 有历史单 total_qty 为空，
 *      不能显示成「0 件」；0 和「没填」是两件事。
 *   4. **出库单必须绑单据**：加工领用绑订单号、报损绑报损单。party 为空就如实显示
 *      「未绑单据」——这是数据问题，不该被 UI 藏起来。
 *   5. **「库存」页签是目录里「库存总览」的落点**（data-ertab="stock"）。
 *      安全库存在 lc_merchant_product.safety_stock，生产 11 个在售商品全部有值（5~30），
 *      所以这一屏不需要新接口，只要把 safetyStock 加进 /products 的返回体。
 *
 * 生产实况（store 1，2026-11-09 实测）：入库 3 单（1 已入库 / 2 待确认）、
 * 出库 0 单、盘点 0 单。所以空态必须能区分「真的是 0 条」与「加载失败」。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var TYPES = { in: 'IN', out: 'OUT', pd: 'PD', stock: 'STOCK' };
  var TABS = ['in', 'out', 'pd', 'stock'];
  var state = {
    tab: 'in',
    pendOnly: false,                            // 目录「待确认入库」data-erpseg="pend"
    data: { in: null, out: null, pd: null, stock: null },   // null=没拉过；数组=已拉
    err: { in: false, out: false, pd: false, stock: false },
    patched: false
  };

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }

  function stName(s) {
    switch (String(s || '')) {
      case 'PENDING': return '待确认';
      case 'APPROVED': return '已入库';
      case 'REJECTED': return '已驳回';
      case 'CANCELLED': return '已取消';
      case 'DRAFT': return '草稿';
      case 'IN_PROGRESS': return '进行中';
      case 'COMPLETED': return '已完成';
      default: return s || '—';
    }
  }

  function stCls(s) {
    if (s === 'APPROVED' || s === 'COMPLETED') return 'jade';
    if (s === 'PENDING' || s === 'IN_PROGRESS') return 'amber';
    if (s === 'DRAFT') return 'steel';
    return 'ghost';
  }

  function kindName(k) {
    var m = {
      PURCHASE: '采购入库', TRANSFER: '调拨', RETURN: '退货入库',
      STOCKTAKE_PROFIT: '盘盈入库', AI_AUTO: 'AI 录入',
      SALE: '销售出库', STOCKTAKE_LOSS: '盘亏出库', DAMAGE: '报损'
    };
    return m[String(k || '')] || (k || '');
  }

  /* ---------- 首屏静态件改造（幂等，只在进屏时跑一次） ----------
   * 1. 这屏已经接了真数据，别再挂「设计稿数据 / 数字不能用于对账」的横幅。
   * 2. 页脚那段「进销存的后端真相」是上一版写的推断，其中「入库/出库没有接口」
   *    已经不成立，改由 JS 用实测口径重写（生成期已换成空容器 #erNote）。
   * 3. 目录里「库存总览」跳到 data-ertab="stock"，但预览稿的 segbar 只有入库/出库/盘点，
   *    少了这个页签就会「点了没反应」。按钮在这里补，不放进生成器——
   *    它属于运行时壳改造，和 page-scan 改标题同一个手法。
   */
  function patchShell() {
    if (state.patched) return;
    var scr = el('s-erp');
    if (!scr) return;

    var bar = scr.querySelector('.dgbar');
    if (bar && bar.parentNode) bar.parentNode.removeChild(bar);

    var tab = el('erTab');
    if (tab && !tab.querySelector('button[data-ert="stock"]')) {
      var b = document.createElement('button');
      b.setAttribute('data-ert', 'stock');
      b.textContent = '库存';
      tab.appendChild(b);
    }

    var note = el('erNote');
    if (note) {
      note.innerHTML =
        '<div class="hh"><b>入库和盘点能在手机上收尾</b><span class="tag ghost"><i></i>照实</span></div>' +
        '<p>列表读 <code>lc_inbound_order</code> / <code>lc_outbound_order</code> / <code>lc_stocktake</code>；' +
        '「库存」读 <code>lc_merchant_product.stock</code> 与 <code>safety_stock</code>。<br>' +
        '<b>入库单点「确认入库」</b>才把货加进账面库存；<b>盘点单点「完成盘点」</b>按实盘数覆盖账面库存。' +
        '这两个动作都会直接改库存，点之前先核对件数。<br>' +
        '<b>出库单在手机上只读</b>：出库确认在电脑端做，确认后账面库存才扣减；出库必须绑加工单或报损单才追得到账实差，没有单据的空挂出库不做。<br>' +
        '金额是<b>成本金额</b>不是售价；导购（GUIDE）看不到这一屏。</p>';
    }

    state.patched = true;
  }

  /* ---------- 单据卡 ---------- */

  function cardHtml(x) {
    var qtyTxt = (x.qty === null || x.qty === undefined) ? '—' : (x.qty + ' 件');
    var amt = F.money(x.amount);
    var meta = ['共 ' + qtyTxt];
    if (amt !== null) meta.push('成本 ' + amt);
    if (x.itemCount) meta.push(x.itemCount + ' 种商品');
    meta.push('操作人 ' + F.dash(x.by));
    meta.push(F.ago(x.at));

    var head;
    if (state.tab === 'out') {
      head = (x.party
        ? '<span class="tag ' + (x.kind === 'DAMAGE' ? 'seal' : 'steel') + '"><i></i>' +
          esc(kindName(x.kind)) + '</span> <b>关联 ' + esc(x.party) + '</b>'
        : '<span class="tag seal"><i></i>' + esc(kindName(x.kind) || '出库') + '</span> <b>未绑单据</b>');
    } else if (state.tab === 'pd') {
      head = '<span class="tag steel"><i></i>' + esc(x.party || '盘点') + '</span> ' +
        '<span class="mono" style="font-size:11px">' + esc(x.no) + '</span>';
    } else {
      head = '<b>' + esc(x.party || '供应商未填') + '</b> · ' +
        '<span class="mono" style="font-size:11px">' + esc(x.no) + '</span>';
    }

    var diffHtml = '';
    if (state.tab === 'pd' && x.diff !== null && x.diff !== undefined) {
      var d = Number(x.diff);
      diffHtml = d === 0
        ? ' · <span style="color:var(--jade)">账实一致</span>'
        : ' · <span style="color:' + (d > 0 ? 'var(--seal)' : 'var(--steel)') + '">差异 ' +
          (d > 0 ? '+' + d : String(d)) + ' 件</span>';
    }

    /* 落地动作（2026-11-15 新增）：入库 PENDING → 确认入库；盘点 DRAFT → 完成盘点。
       在此之前这两张单在 App 里只能看，真要动账面库存必须回电脑端。
       只给「待处理」状态出按钮，已完成/已驳回不出现（后端也会拒重复提交）。 */
    var acts = '';
    if (x.id !== null && x.id !== undefined) {
      if (state.tab === 'in' && x.status === 'PENDING') {
        acts = '<div style="margin-top:9px"><button class="btn sm" data-inbconf="' + x.id + '">' +
          '确认入库</button></div>';
      } else if (state.tab === 'pd' && x.status === 'DRAFT') {
        acts = '<div style="margin-top:9px"><button class="btn sm" data-pdconf="' + x.id + '">' +
          '完成盘点</button></div>';
      }
    }

    return '<div class="block" style="padding:12px 14px; margin-bottom:8px">' +
      '<div class="kv"><span class="k">' + head + '</span>' +
        '<span class="tag ' + stCls(x.status) + '"><i></i>' + esc(stName(x.status)) + '</span></div>' +
      (x.itemsText
        ? '<div style="font-size:12px; color:var(--ink-2); margin-top:4px; line-height:1.7">' +
          esc(x.itemsText) + '</div>'
        : '<div style="font-size:12px; color:var(--sub-2); margin-top:4px">这张单没有明细</div>') +
      '<div style="font-size:11px; color:var(--sub-2); margin-top:3px">' +
        esc(meta.join(' · ')) + diffHtml + '</div>' +
      acts +
      '</div>';
  }

  /* ---------- 库存行 ----------
   * 安全库存为空时不能说「健康」也不能说「低」——那是「没设阈值」，
   * 和「库存充足」是两件事，所以单独一档。
   */
  function stockRow(x) {
    var stock = (x.stock === null || x.stock === undefined) ? null : Number(x.stock);
    var safe = (x.safetyStock === null || x.safetyStock === undefined) ? null : Number(x.safetyStock);
    var rt, cls;
    if (stock === null) { rt = '未填库存'; cls = 'ghost'; }
    else if (safe === null) { rt = '未设安全库存'; cls = 'steel'; }
    else if (stock <= 0) { rt = '缺货'; cls = 'seal'; }
    else if (stock < safe) { rt = '低于安全库存'; cls = 'seal'; }
    else { rt = '正常'; cls = 'jade'; }

    var sub = '账面 ' + (stock === null ? '—' : stock) +
      ' · 安全 ' + (safe === null ? '—' : safe) +
      (x.productNo ? ' · ' + x.productNo : '');

    return '<div class="item-row"><span class="nm">' + esc(x.name || ('商品#' + x.id)) +
      '<small>' + esc(sub) + '</small></span>' +
      '<span class="tag ' + cls + '"><i></i>' + esc(rt) + '</span></div>';
  }

  function emptyHtml() {
    if (state.tab === 'out') {
      return '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '本店还没有出库单<br>' +
        '<span style="font-size:11px">出库要绑加工单或报损单，目前只在电脑端建</span></div>';
    }
    if (state.tab === 'pd') {
      return '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '本店还没有盘点单<br>' +
        '<span style="font-size:11px">盘点可以在这台手机上扫码建单</span>' +
        '<div style="margin-top:12px"><button class="btn" data-go="scan">去扫码盘点</button></div></div>';
    }
    if (state.tab === 'stock') {
      return '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '没有在售商品<br><span style="font-size:11px">库存页只统计上架商品</span></div>';
    }
    return '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
      '本店还没有入库单<br>' +
      '<span style="font-size:11px">在「手动建单」或「文本解析建单」创建，建完会出现在这里</span></div>';
  }

  function render() {
    var box = el('erPane');
    if (!box) return;

    var btns = document.querySelectorAll('#erTab button[data-ert]');
    for (var i = 0; i < btns.length; i++) {
      btns[i].classList.toggle('on', btns[i].getAttribute('data-ert') === state.tab);
    }

    var cnt = el('erCnt');
    var key = state.tab;
    var list = state.data[key];

    if (state.err[key]) {
      if (cnt) cnt.textContent = '—';
      box.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '数据没拉到<br><span style="font-size:11px">这不等于「没有单据」，是请求失败了</span>' +
        '<div style="margin-top:12px"><button class="btn sm ghost" data-eract="reload">重试</button></div></div>';
      return;
    }

    if (list === null) {
      if (cnt) cnt.textContent = '';
      box.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">正在拉数据…</div>';
      return;
    }

    /* 库存页签：按「离安全线多远」升序，缺货与低库存自然浮到顶部 */
    if (key === 'stock') {
      var rows = list.slice().sort(function (a, b) {
        var sa = (a.stock === null || a.stock === undefined) ? 1e9 : Number(a.stock);
        var sb = (b.stock === null || b.stock === undefined) ? 1e9 : Number(b.stock);
        var ta = (a.safetyStock === null || a.safetyStock === undefined) ? 1e9 : Number(a.safetyStock);
        var tb = (b.safetyStock === null || b.safetyStock === undefined) ? 1e9 : Number(b.safetyStock);
        return (sa - ta) - (sb - tb);
      });
      var low = 0;
      for (var k = 0; k < rows.length; k++) {
        var st0 = rows[k].stock, sf0 = rows[k].safetyStock;
        if (st0 !== null && st0 !== undefined && sf0 !== null && sf0 !== undefined && Number(st0) < Number(sf0)) low++;
      }
      if (cnt) cnt.textContent = rows.length ? (low ? low + ' 个低于安全库存' : rows.length + ' 个在售') : '无在售商品';
      box.innerHTML = '<div class="grp"><b>账面库存</b><em>账面 vs 安全库存</em></div>' +
        (rows.length
          ? '<div class="block" style="padding:4px 14px">' + rows.map(stockRow).join('') + '</div>'
          : emptyHtml()) +
        (rows.length
          ? '<div style="font-size:11px; color:var(--sub-2); line-height:1.6; margin:10px 2px 0">' +
            '只统计上架商品，账面数就是 <code>merchant_product.stock</code>。' +
            '安全库存为「—」表示没设阈值，不是库存充足。改库存去电脑端。</div>'
          : '');
      return;
    }

    /* 单据页签：目录「待确认入库」进来只显示 PENDING，可一键看全部 */
    var shown = list;
    if (state.pendOnly && key === 'in') {
      shown = list.filter(function (x) { return x.status === 'PENDING'; });
    }

    var pend = 0;
    for (var j = 0; j < list.length; j++) {
      if (list[j].status === 'PENDING' || list[j].status === 'DRAFT') pend++;
    }
    if (cnt) {
      if (!list.length) {
        cnt.textContent = key === 'in' ? '无入库单' : (key === 'out' ? '无出库单' : '无盘点单');
      } else {
        cnt.textContent = pend ? pend + ' 单待处理' : list.length + ' 单';
      }
    }

    var grpTitle, grpSub;
    if (state.pendOnly && key === 'in') {
      grpTitle = '待确认入库';
      grpSub = shown.length + ' 单';
    } else if (key === 'in') {
      grpTitle = '入库单'; grpSub = '供应商 / 数量 / 成本';
    } else if (key === 'out') {
      grpTitle = '出库单'; grpSub = '加工领用 / 报损';
    } else {
      grpTitle = '盘点单'; grpSub = '账面 vs 实盘';
    }

    var head = '<div class="grp"><b>' + grpTitle + '</b><em>' + grpSub + '</em>' +
      (state.pendOnly && key === 'in' ? '<a href="#" data-eract="all">看全部 ›</a>' : '') + '</div>';

    var emptyTxt = (state.pendOnly && key === 'in')
      ? '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '没有待确认的入库单</div>'
      : emptyHtml();

    box.innerHTML = head +
      (shown.length ? shown.map(cardHtml).join('') : emptyTxt) +
      (shown.length
        ? '<div style="font-size:11px; color:var(--sub-2); line-height:1.6; margin:10px 2px 0">' +
          '入库点「确认入库」、盘点点「完成盘点」后才改账面库存，点之前先核对件数。</div>'
        : '');
  }

  /* ---------- 加载 ---------- */

  function load(tab) {
    if (!tab) tab = state.tab;
    var key = tab;
    state.data[key] = null;
    state.err[key] = false;
    render();

    var req = (key === 'stock')
      ? AppApi.products('', 100).then(function (r) {
          if (!r || !r.success) return r;
          // /products 按镜架/镜片分组返回，库存页要的是平铺的完整列表
          r.list = (r.frames || []).concat(r.lenses || []);
          return r;
        })
      : AppApi.inventoryOrders(TYPES[key], 30);

    req.then(function (r) {
      if (!r || !r.success) {
        state.err[key] = true;
        state.data[key] = [];
        if (key === state.tab) render();
        toast((r && r.message) || '数据没拉到');
        return;
      }
      state.data[key] = (r.list || []).filter(function (x) { return x && typeof x === 'object'; });
      if (key === state.tab) render();
    }).catch(function () {
      state.err[key] = true;
      state.data[key] = [];
      if (key === state.tab) render();
      toast('数据没拉到，检查网络');
    });
  }

  function goTab(want, pendOnly) {
    if (!TYPES[want]) return;
    state.tab = want;
    state.pendOnly = !!pendOnly;
    var sc = document.querySelector('#s-erp .scroll');
    if (sc) sc.scrollTop = 0;
    if (state.data[want] === null) load(want); else render();
  }

  /* ---------- 事件 ---------- */

  /* ---------- 落地动作：确认入库 / 完成盘点（2026-11-15 新增）----------
   * 两个动作都会**直接改账面库存**，所以都要先让店员在站内弹层点头。
   * 不用 window.confirm：WebView 缺 WebChromeClient 时它直接返回 false，
   * 真机上会表现为「点了没反应」（app-core 的 AppConfirm 就是为这个场景加的）。
   * 成功后一律 load(state.tab) 重拉，不就地改本地状态 —— 库里才是准的。
   */
  function doConfirmInbound(id, btn) {
    function go() {
      if (btn) { btn.disabled = true; btn.textContent = '提交中…'; }
      AppApi.confirmInbound(id).then(function (r) {
        if (!r || !r.success) {
          if (btn) { btn.disabled = false; btn.textContent = '确认入库'; }
          toast((r && r.message) || '入库失败');
          return;
        }
        toast(r.message || '已入库');
        load(state.tab);
      }).catch(function () {
        if (btn) { btn.disabled = false; btn.textContent = '确认入库'; }
        toast('网络异常，未提交');
      });
    }
    if (typeof window.AppConfirm === 'function') {
      window.AppConfirm({
        title: '确认入库',
        message: '确认后这批货会加到账面库存，单据变「已入库」。\n入错了要再走一张反单，先核对件数。',
        okText: '确认入库'
      }).then(function (ok) { if (ok) go(); });
    } else {
      go();
    }
  }

  function doCompleteStocktake(id, btn) {
    function go() {
      if (btn) { btn.disabled = true; btn.textContent = '提交中…'; }
      AppApi.completeStocktake(id, {}).then(function (r) {
        if (!r || !r.success) {
          if (btn) { btn.disabled = false; btn.textContent = '完成盘点'; }
          toast((r && r.message) || '完成盘点失败');
          return;
        }
        toast(r.message || '盘点已完成');
        load(state.tab);
      }).catch(function () {
        if (btn) { btn.disabled = false; btn.textContent = '完成盘点'; }
        toast('网络异常，未提交');
      });
    }
    if (typeof window.AppConfirm === 'function') {
      window.AppConfirm({
        title: '完成盘点',
        message: '确认后按实盘数覆盖账面库存，单据变「已完成」。\n' +
          '已完成的盘点单不能再点一次（会把这期间的销售又抹回去）。',
        okText: '完成盘点',
        danger: true
      }).then(function (ok) { if (ok) go(); });
    } else {
      go();
    }
  }

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;

    var tb = t.closest('#erTab button[data-ert]');
    if (tb) {
      goTab(tb.getAttribute('data-ert'), false);
      return;
    }

    var all = t.closest('#s-erp [data-eract="all"]');
    if (all) { e.preventDefault(); state.pendOnly = false; render(); return; }

    var rl = t.closest('#s-erp [data-eract="reload"]');
    if (rl) { e.preventDefault(); load(); return; }

    // 落地动作（2026-11-15）：库存会变，先过站内确认弹层
    var inb = t.closest('#s-erp [data-inbconf]');
    if (inb) { e.preventDefault(); doConfirmInbound(inb.getAttribute('data-inbconf'), inb); return; }

    var pd = t.closest('#s-erp [data-pdconf]');
    if (pd) { e.preventDefault(); doCompleteStocktake(pd.getAttribute('data-pdconf'), pd); return; }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'erp') return;
    patchShell();
    var p = e.detail.params || {};
    var tab = p.ertab;
    if (TABS.indexOf(tab) >= 0 && tab !== state.tab) {
      state.tab = tab;
      state.pendOnly = false;
      if (state.data[tab] === null) load(tab); else render();
      return;
    }
    state.pendOnly = (p.erpseg === 'pend');
    if (state.data[state.tab] === null) load(state.tab); else render();
  });

  /* 深链直接落在 #s-erp（screen:enter 在脚本加载前已广播）→ 补一次 */
  var scr = el('s-erp');
  if (scr && scr.classList && scr.classList.contains('on')) {
    patchShell();
    if (state.data[state.tab] === null) load(state.tab); else render();
  }
})();
