/* split-src/page-orders.js —— 单据五段接真数据（P0 第 2 屏）
 *
 * 数据源（全部走生产现成接口，铁律：无接口不造演示数据）：
 *   - 订单段  GET /merchant/api/app/orders                     真分页（P1-3 改造后）
 *   - 加工段  GET /merchant/api/app/processing                 真分页 + 状态分组 counts
 *   - 发货段  GET /merchant/api/app/orders?status=PENDING_DELIVERY（待交付：待发货 + 待自取）
 *   - 退款段  GET /merchant/api/app/refunds                    全量（后端未分页，没有 page/size 语义）
 *   - 评论段  接口未建 → 段计数「—」+ 空态说明，不上演示评论
 *
 * 交互：
 *   - 段切换（billSeg）→ 各段独立拉数、独立分页游标；
 *   - 订单段「筛选」(billFilter) → 展开关键词搜索（/orders 有 keyword 参数才做，
 *     预览稿的时间筛选/只看卡住没有接口支撑，不做假筛选）；
 *   - 卡片点按 → data-go="detail" 由 screens.js 激活 s-detail，本脚本按 data-oid
 *     从本页订单缓存渲染详情（深链直开 detail 时缓存为空 → 给空态出口，不拉假数）。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var SEG_DEF = [
    { k: 'order',   n: '订单' },
    { k: 'process', n: '加工' },
    { k: 'ship',    n: '发货' },
    { k: 'refund',  n: '退款' },
    { k: 'comment', n: '评论' }   // 接口未建，只做说明位
  ];
  var SIZE = 20;

  var state = {
    seg: 'order',          // 当前段
    kw: '',                // 订单段关键词（/orders keyword 参数）
    fbarOpen: false,
    pages: {},             // 每段分页游标 { page, total, hasMore }
    orderCache: {}         // 本页订单缓存（detail 渲染用，key = id）
  };

  /* ---------- 工具 ---------- */

  function fmtTime(iso) {
    if (!iso) return '—';
    var d = new Date(iso);
    if (isNaN(d.getTime())) return String(iso).replace('T', ' ').slice(0, 16);
    var now = new Date();
    var hm = ('0' + d.getHours()).slice(-2) + ':' + ('0' + d.getMinutes()).slice(-2);
    var same = now.getFullYear() === d.getFullYear();
    if (same && now.getMonth() === d.getMonth() && now.getDate() === d.getDate()) return '今天 ' + hm;
    var ymd = (d.getMonth() + 1) + '-' + ('0' + d.getDate()).slice(-2);
    return same ? ymd + ' ' + hm : d.getFullYear() + '-' + ymd;
  }

  function tagCls(st) {
    if (st === 'COMPLETED') return 'steel';
    if (st === 'REFUNDED' || st === 'CANCELLED') return 'seal';
    if (st === 'PROCESSING' || st === 'PENDING_PROCESS' || st === 'PENDING_DELIVERY') return 'amber';
    return 'ghost';
  }

  function el(id) { return document.getElementById(id); }

  function esc(s) { return F.esc(String(s == null ? '' : s)); }

  /* 取镜方式：后台写的是 STORE_PICKUP / EXPRESS（同 page-order.js 的 PICK_CN），
     历史数据里还留过 PICKUP 这种写法。这里两种都按门店自取认，其余走快递分支
     —— 2026-11-15 真机走查发现只判 'PICKUP' 时「到店自取」的单会显示成快递配送。 */
  function isPickup(o) {
    var m = o && o.pickupMethod;
    return m === 'STORE_PICKUP' || m === 'PICKUP';
  }

  /* 枚举转中文：只翻已知值，未知值原样显示（不猜、不吞） */
  var NODE_CN = { PROCESSING: '加工中', PENDING: '待接单', DONE: '已完工' };
  var PAY_CN = { WECHAT: '微信', ALIPAY: '支付宝', CASH: '现金', CARD: '银行卡', BALANCE: '储值余额' };

  function cn(map, v) {
    if (v == null || v === '') return null;
    return map[v] || String(v);
  }

  /* ---------- 卡片渲染（真实字段） ---------- */

  function orderCard(o) {
    var spec = '';
    if (o.frameName) spec += '<span>' + esc(o.frameName) + '</span>';
    if (o.lensName) spec += '<span>' + esc(o.lensName) + '</span>';
    if (isPickup(o)) spec += '<span>门店自取</span>';
    else if (o.deliveryMode === 'EXPRESS') spec += '<span>快递配送</span>';
    return '<div class="ticket" data-go="detail" data-oid="' + o.id + '">' +
      '<div class="t-top"><div class="t-who">' +
      '<div class="t-name">' + esc(o.consumerName || '散客') +
      ' <span class="tag ' + tagCls(o.status) + '"><i></i>' + F.orderStatus(o.status) + '</span></div>' +
      '<div class="t-sub">' + esc(o.orderNo) + ' · ' + fmtTime(o.createdAt) + '</div></div>' +
      '<div class="t-amt">' + (F.money(o.actualPayAmount != null ? o.actualPayAmount : o.totalAmount) || '—') + '</div></div>' +
      (spec ? '<div class="spec">' + spec + '</div>' : '') +
      '<div class="t-acts"><button class="btn ghost sm" data-go="detail" data-oid="' + o.id + '">看详情</button></div>' +
      '</div>';
  }

  function processCard(o) {
    var spec = '';
    if (o.frameName) spec += '<span>' + esc(o.frameName) + '</span>';
    if (o.lensName) spec += '<span>' + esc(o.lensName) + '</span>';
    if (o.processorName) spec += '<span>加工 <b>' + esc(o.processorName) + '</b></span>';
    /* 节点也要过中文表：生产只出现过 PROCESSING（1 单），其余 88 单为 NULL。
       未知值原样输出，不吞成「—」，免得把新节点类型藏起来。 */
    if (o.processingNode) spec += '<span>节点 <b>' + esc(cn(NODE_CN, o.processingNode)) + '</b></span>';
    var isOut = !!o.outsourced;
    return '<div class="ticket" data-go="detail" data-oid="' + o.id + '">' +
      '<div class="t-top"><div class="t-who">' +
      '<div class="t-name">' + esc(o.consumerName || '散客') +
      ' <span class="tag ' + (isOut ? 'ghost' : 'amber') + '"><i></i>' + F.procStatus(o.processingStatus) + '</span>' +
      (isOut ? '<span class="tag ghost"><i></i>外发</span>' : '') + '</div>' +
      '<div class="t-sub">' + esc(o.orderNo) + ' · ' + fmtTime(o.createdAt) + '</div></div>' +
      '<div class="t-amt">' + (F.money(o.actualPayAmount != null ? o.actualPayAmount : o.totalAmount) || '—') + '</div></div>' +
      (spec ? '<div class="spec">' + spec + '</div>' : '') +
      '<div class="t-acts"><button class="btn ghost sm" data-go="detail" data-oid="' + o.id + '">看详情</button></div>' +
      '</div>';
  }

  function shipCard(o) {
    var pickup = isPickup(o);
    var spec = '<span>' + (pickup ? '门店自取' : (o.expressCompany ? esc(o.expressCompany) : '快递待发')) + '</span>';
    if (!pickup && o.expressNo) spec += '<span>' + esc(o.expressNo) + '</span>';
    if (!pickup && o.receiverName) {
      spec += '<span>' + esc(o.receiverName) + ' ' + esc(o.receiverPhone || '') + '</span>';
    }
    if (!pickup && o.receiverAddress) spec += '<span class="warn">' + esc(o.receiverAddress) + '</span>';
    return '<div class="ticket" data-go="detail" data-oid="' + o.id + '">' +
      '<div class="t-top"><div class="t-who">' +
      '<div class="t-name">' + esc(o.consumerName || '散客') +
      ' <span class="tag ' + tagCls(o.status) + '"><i></i>' + F.orderStatus(o.status) + '</span></div>' +
      '<div class="t-sub">' + esc(o.orderNo) + ' · ' + fmtTime(o.createdAt) + '</div></div>' +
      '<div class="t-amt">' + (F.money(o.actualPayAmount != null ? o.actualPayAmount : o.totalAmount) || '—') + '</div></div>' +
      '<div class="spec">' + spec + '</div>' +
      '<div class="t-acts"><button class="btn ghost sm" data-go="detail" data-oid="' + o.id + '">看详情</button></div>' +
      '</div>';
  }

  function refundCard(x) {
    var spec = '<span class="warn">' + esc(x.reason || '未填原因') + '</span>';
    if (x.relatedOrderNo) spec += '<span>原单 <b>' + esc(x.relatedOrderNo) + '</b></span>';
    var cls = x.status === 'SUBMITTED' ? 'amber' : (x.status === 'COMPLETED' ? 'steel' : (x.status === 'REJECTED' ? 'seal' : 'ghost'));
    return '<div class="ticket">' +
      '<div class="t-top"><div class="t-who">' +
      '<div class="t-name">' + esc(x.customerName || '顾客') +
      ' <span class="tag ' + cls + '"><i></i>' + F.refundStatus(x.status) + '</span></div>' +
      '<div class="t-sub">' + (x.orderNo ? esc(x.orderNo) : '无关联单') + ' · ' + fmtTime(x.createdAt) + '</div></div>' +
      '<div class="t-amt"><small>退</small>' + (F.money(x.refundAmount) || '—') + '</div></div>' +
      '<div class="spec">' + spec + '</div>' +
      '</div>';
  }

  /* ---------- 段渲染 ---------- */

  function renderSeg(counts) {
    var seg = el('billSeg');
    if (!seg) return;
    seg.innerHTML = SEG_DEF.map(function (s) {
      var c = counts[s.k];
      // 评论段接口未建 → 计数位显示「—」，不能拿演示数冒充
      var num = (c === undefined) ? '—' : c;
      var zero = (c === 0);
      return '<button data-b="' + s.k + '" class="' + (s.k === state.seg ? 'on' : '') + '">' +
        s.n + ' <span class="c' + (zero ? ' zero' : '') + '">' + num + '</span></button>';
    }).join('');
  }

  function emptyHtml(seg) {
    if (seg === 'comment') {
      return '<div class="mempty">评论接口未建<br><span>评价/回访数据接口上线后这里接通 · 不放演示评论</span></div>';
    }
    var extra = state.kw ? ' · 关键词「' + esc(state.kw) + '」' : '';
    return '<div class="mempty">这一段没有单据' + extra + '<br><span>换个关键词，或回订单段看全部</span></div>';
  }

  function moreBtn() {
    return '<div class="t-acts" style="margin-top:10px"><button class="btn ghost block" data-more>加载更多</button></div>';
  }

  function renderList(html, hasMore) {
    var box = el('billList');
    if (!box) return;
    box.innerHTML = html + (hasMore ? moreBtn() : '');
  }

  function appendList(html) {
    var box = el('billList');
    if (!box) return;
    var more = box.querySelector('[data-more]');
    if (more && more.parentNode) more.parentNode.remove();
    box.insertAdjacentHTML('beforeend', html);
    if (state.pages[state.seg] && state.pages[state.seg].hasMore) {
      box.insertAdjacentHTML('beforeend', moreBtn());
    }
  }

  function loading() {
    var box = el('billList');
    if (box) box.innerHTML = '<div class="mempty">加载中…</div>';
  }

  function renderFbar() {
    var fb = el('billFbar');
    if (!fb) return;
    // 只在订单段提供关键词筛选（唯一有 keyword 参数的段）。
    // 预览稿的「时间筛选 / 只看卡住的」无接口支撑，不做假筛选。
    var show = state.fbarOpen && state.seg === 'order';
    fb.hidden = !show;
    if (show) {
      fb.innerHTML = '<input id="billKw" type="search" placeholder="搜订单号 / 顾客 / 手机 / 镜架镜片" value="' + esc(state.kw) + '"' +
        ' autocomplete="off"><button class="btn sm" id="billKwGo">搜</button>' +
        (state.kw ? '<button class="btn ghost sm" id="billKwClear">清空</button>' : '');
    }
  }

  /* ---------- 数据加载 ---------- */

  function loadOrderSeg(append) {
    var page = append ? (state.pages.order ? state.pages.order.page + 1 : 0) : 0;
    loading();
    AppApi.orders({
      page: page, size: SIZE,
      keyword: state.kw || undefined
    }).then(function (r) {
      if (!r.success) { renderList('<div class="mempty">' + esc(r.message || '加载失败') + '<br><span>稍后重试</span></div>'); return; }
      var list = r.list || [];
      list.forEach(function (o) { state.orderCache[o.id] = o; });
      var p = state.pages.order = { page: (r.page || 0), total: (r.total || 0) };
      p.hasMore = (p.page + 1) * (r.size || SIZE) < p.total;
      var html = list.length ? list.map(orderCard).join('') : emptyHtml('order');
      if (append) appendList(html); else renderList(html, p.hasMore);
      renderSeg(currentCounts());
    }).catch(function () {
      renderList('<div class="mempty">网络异常<br><span>稍后重试</span></div>');
    });
  }

  function loadShipSeg(append) {
    var page = append ? (state.pages.ship ? state.pages.ship.page + 1 : 0) : 0;
    loading();
    AppApi.orders({
      status: 'PENDING_DELIVERY', page: page, size: SIZE
    }).then(function (r) {
      if (!r.success) { renderList('<div class="mempty">' + esc(r.message || '加载失败') + '</div>'); return; }
      var list = r.list || [];
      list.forEach(function (o) { state.orderCache[o.id] = o; });
      var p = state.pages.ship = { page: (r.page || 0), total: (r.total || 0) };
      p.hasMore = (p.page + 1) * (r.size || SIZE) < p.total;
      var html = list.length ? list.map(shipCard).join('') : emptyHtml('ship');
      if (append) appendList(html); else renderList(html, p.hasMore);
      renderSeg(currentCounts());
    }).catch(function () {
      renderList('<div class="mempty">网络异常<br><span>稍后重试</span></div>');
    });
  }

  function loadProcessSeg(append) {
    var page = append ? (state.pages.process ? state.pages.process.page + 1 : 0) : 0;
    loading();
    AppApi.processing({ page: page, size: SIZE }).then(function (r) {
      if (!r.success) { renderList('<div class="mempty">' + esc(r.message || '加载失败') + '</div>'); return; }
      var list = r.list || [];
      list.forEach(function (o) { state.orderCache[o.id] = o; });
      var p = state.pages.process = { page: (r.page || 0), total: (r.total || 0) };
      p.hasMore = (p.page + 1) * (r.size || SIZE) < p.total;
      var html = list.length ? list.map(processCard).join('') : emptyHtml('process');
      if (append) appendList(html); else renderList(html, p.hasMore);
      // 加工段计数用接口自己的 total（口径 = processingStatus 非空且非 SHIPPED）
      renderSeg(currentCounts());
    }).catch(function () {
      renderList('<div class="mempty">网络异常<br><span>稍后重试</span></div>');
    });
  }

  function loadRefundSeg() {
    // /refunds 未分页（全量返回），没有「加载更多」
    loading();
    AppApi.refunds({}).then(function (r) {
      if (!r.success) { renderList('<div class="mempty">' + esc(r.message || '加载失败') + '</div>'); return; }
      var list = r.list || [];
      renderList(list.length ? list.map(refundCard).join('') : emptyHtml('refund'));
      state.pages.refund = { page: 0, total: (r.total != null ? r.total : list.length), hasMore: false };
      renderSeg(currentCounts());
    }).catch(function () {
      renderList('<div class="mempty">网络异常<br><span>稍后重试</span></div>');
    });
  }

  function loadSeg(append) {
    renderFbar();
    if (state.seg === 'comment') { renderList(emptyHtml('comment')); renderSeg(currentCounts()); return; }
    if (state.seg === 'process') return loadProcessSeg(append);
    if (state.seg === 'refund') return loadRefundSeg();
    if (state.seg === 'ship') return loadShipSeg(append);
    return loadOrderSeg(append);
  }

  /* ---------- 订单详情（s-detail，真实字段） ---------- */

  function kv(k, v, mono) {
    return '<div class="kv"><span class="k">' + k + '</span>' +
      '<span class="v' + (mono ? ' mono' : '') + '">' + (v == null || v === '' ? '—' : v) + '</span></div>';
  }

  function renderDetail(o) {
    var body = el('dtBody');
    var title = el('dtTitle');
    if (title) title.textContent = o.orderNo || '订单';
    if (!body) return;

    var h = '';
    h += '<div class="ticket">' +
      '<div class="t-top"><div class="t-who">' +
      '<div class="t-name">' + esc(o.consumerName || '散客') +
      ' <span class="tag ' + tagCls(o.status) + '"><i></i>' + F.orderStatus(o.status) + '</span></div>' +
      '<div class="t-sub">' + esc(o.orderNo) + ' · ' + fmtTime(o.createdAt) + '</div></div></div>' +
      kv('手机号', esc(o.consumerPhone), true) +
      kv('导购', esc(o.staffName)) +
      kv('订单来源', o.orderSource === 'ONLINE' ? '线上单' : '门店单') +
      kv('配送方式', isPickup(o) ? '门店自取' : '快递配送') +
      '</div>';

    if (o.frameName || o.lensName) {
      h += '<div class="ticket">' +
        '<div class="bh" style="margin-bottom:6px"><b>配镜处方</b></div>' +
        kv('镜架', esc(o.frameName) + (o.framePrice != null ? ' · ' + F.money(o.framePrice) : '')) +
        kv('镜片', esc(o.lensName) + (o.lensPrice != null ? ' · ' + F.money(o.lensPrice) : '')) +
        (o.lensSpecs ? kv('镜片规格', esc(o.lensSpecs)) : '') +
        '</div>';
    }

    h += '<div class="ticket">' +
      '<div class="bh" style="margin-bottom:6px"><b>加工进度</b></div>' +
      kv('加工状态', F.procStatus(o.processingStatus)) +
      kv('加工节点', esc(cn(NODE_CN, o.processingNode))) +
      kv('加工师', o.processorName ? esc(o.processorName) : null) +
      kv('加急', o.urgent ? '是' : '否') +
      '</div>';

    if (!isPickup(o)) {
      h += '<div class="ticket">' +
        '<div class="bh" style="margin-bottom:6px"><b>收货信息</b></div>' +
        kv('收件人', esc(o.receiverName) + (o.receiverPhone ? ' · ' + esc(o.receiverPhone) : '')) +
        kv('地址', esc(o.receiverAddress)) +
        kv('快递', o.expressCompany ? esc(o.expressCompany) + (o.expressNo ? ' · ' + esc(o.expressNo) : '') : null) +
        '</div>';
    }

    h += '<div class="ticket">' +
      '<div class="bh" style="margin-bottom:6px"><b>金额</b></div>' +
      kv('商品合计', F.money(o.totalAmount), true) +
      (o.discountAmount ? kv('优惠', '-' + F.money(o.discountAmount), true) : '') +
      kv('实收', F.money(o.actualPayAmount != null ? o.actualPayAmount : o.totalAmount), true) +
      kv('支付方式', esc(cn(PAY_CN, o.paymentMethod))) +
      (o.payTime ? kv('支付时间', fmtTime(o.payTime)) : '') +
      '</div>';

    if (o.notes) {
      h += '<div class="ticket">' +
        '<div class="bh" style="margin-bottom:6px"><b>备注</b></div>' +
        '<div class="rv">' + esc(o.notes) + '</div></div>';
    }

    body.innerHTML = h;
    body.scrollTop = 0;
  }

  function renderDetailEmpty() {
    var body = el('dtBody');
    var title = el('dtTitle');
    if (title) title.textContent = '订单';
    if (!body) return;
    // 深链/刷新直接落到 detail 时缓存为空——给出口，不静默空白
    body.innerHTML = '<div class="mempty">请从单据列表点进某一单<br><span>直接打开本屏没有订单上下文</span></div>' +
      '<div class="t-acts"><button class="btn ghost block" data-go="orders">回单据列表</button></div>';
  }

  /* ---------- 事件 ---------- */

  var segEl = el('billSeg');
  if (segEl) segEl.addEventListener('click', function (e) {
    var b = e.target.closest ? e.target.closest('button[data-b]') : null;
    if (!b) return;
    var k = b.getAttribute('data-b');
    if (k === state.seg) return;
    state.seg = k;
    state.fbarOpen = false;
    renderSeg(currentCounts());
    loadSeg(false);
    var sc = el('billList');
    if (sc && sc.parentNode) sc.parentNode.scrollTop = 0;
  });

  var filterEl = el('billFilter');
  if (filterEl) filterEl.addEventListener('click', function () {
    state.fbarOpen = !state.fbarOpen;
    renderFbar();
    var input = el('billKw');
    if (input && state.fbarOpen) input.focus();
  });

  var fbarEl = el('billFbar');
  if (fbarEl) {
    fbarEl.addEventListener('click', function (e) {
      if (e.target.id === 'billKwGo') {
        var input = el('billKw');
        if (input) { state.kw = input.value.trim(); loadOrderSeg(false); }
      } else if (e.target.id === 'billKwClear') {
        state.kw = '';
        renderFbar();
        loadOrderSeg(false);
      }
    });
    fbarEl.addEventListener('keydown', function (e) {
      if (e.key === 'Enter' && e.target.id === 'billKw') {
        state.kw = e.target.value.trim();
        loadOrderSeg(false);
      }
    });
  }

  document.addEventListener('click', function (e) {
    /* 放行台（#s-gate）两个按钮：2026-11-12 前是哑按钮（data-act 在全站 JS 里 0 处消费，
       点了零请求、零 toast、零报错）。但该屏不在 BATCH3 拦截名单内、入口又不置灰，
       用户从 AI 页 / 经营页能正常进到 —— 所以不能只靠「隐藏」了事，必须给明确说明：
       本屏数字是排版示例，放行与作废都还没有真接口。同页面「更多」dt-more 的处理是
       直接 display:none（预览稿菜单），但这两个按钮是顶栏与列表主操作，隐藏会让人
       以为屏坏了，故改为点击即说明。 */
    var gateBtn = e.target.closest ? e.target.closest('[data-act="gate-refresh"],[data-act="gate-void"]') : null;
    if (gateBtn) {
      var isVoid = gateBtn.getAttribute('data-act') === 'gate-void';
      var msg = isVoid
        ? '放行台开发中，敬请期待'
        : '放行台开发中，敬请期待';
      if (window.AppToast) window.AppToast(msg, 3200);
      return;
    }
    // 加载更多
    var more = e.target.closest ? e.target.closest('[data-more]') : null;
    if (more) { loadSeg(true); return; }
    // 订单卡 → 详情（data-go="detail" 由 screens.js 激活屏；这里渲染内容）
    var card = e.target.closest ? e.target.closest('[data-oid]') : null;
    if (card && card.getAttribute('data-go') === 'detail') {
      var o = state.orderCache[card.getAttribute('data-oid')];
      if (o) renderDetail(o);
    }
  });

  function currentCounts() {
    var c = {};
    ['order', 'process', 'ship', 'refund'].forEach(function (k) {
      if (state.pages[k]) c[k] = state.pages[k].total;
    });
    return c;
  }

  /* ---------- 启动 ---------- */

  // 工作台待办跳进来带 data-seg（screens.js 解析进 __screenParams），按段直开
  var initSeg = window.__screenParams && window.__screenParams.seg;
  if (initSeg && SEG_DEF.some(function (s) { return s.k === initSeg; })) {
    state.seg = initSeg;
  }

  // 「更多」是预览稿演示菜单（无接口支撑的动作），首版隐藏
  var dtMore = el('dtMore');
  if (dtMore) dtMore.style.display = 'none';

  renderSeg({});
  // 深链直开 detail：缓存空，给出口
  if (window.__screenId === 'detail') renderDetailEmpty();
  loadSeg(false);
})();
