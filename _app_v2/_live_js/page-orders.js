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
    orderCache: {},        // 本页订单缓存（detail 渲染用，key = id）
    refundCache: {}        // 售后单缓存（审核弹层用，key = id）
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
    // 只有「已退款」是钱出去了、要盯的异常；「已取消」是顾客/店员主动放弃，
    // 用中性的 ghost，别跟退款一样标红——一屏红点会让人分不清哪单真出了问题。
    if (st === 'REFUNDED') return 'seal';
    if (st === 'CANCELLED') return 'ghost';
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
      /* 已发货的单在订单段就能签收（发货段只查「待交付」，发货后那张单就出了发货段，
         不放这里的话店员找不到签收入口） */
      '<div class="t-acts">' +
      (o.status === 'SHIPPED'
        ? '<button class="btn sm" data-sign="' + o.id + '">确认签收</button>' : '') +
      '<button class="btn ghost sm" data-go="detail" data-oid="' + o.id + '">看详情</button></div>' +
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
      '<div class="t-acts">' +
      '<button class="btn sm" data-proc="' + o.id + '">处理</button>' +
      '<button class="btn ghost sm" data-proc-open="' + o.id + '">去加工</button>' +
      '<button class="btn ghost sm" data-go="detail" data-oid="' + o.id + '">看详情</button></div>' +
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
    /* 动作按钮（2026-11-15 新增）：
       - 快递单 → 「确认发货」，直接接 POST /merchant/api/app/ship（接口早就写好，
         但在此之前 App 一个入口都没有，发货段只能干看）；
       - 自取单 → 「确认取镜」，后端还没有把订单写成 COMPLETED 的接口（P1 待补），
         点了明确说明去电脑端核销，不放一个点了没反应的假按钮。
       ★ 按钮必须在 data-oid 的 div 里，靠事件委托里「先判按钮再判卡片」的顺序
         避免同时跳详情，所以这里不要再给按钮加 data-go。 */
    var act = pickup
      ? '<button class="btn ghost sm" data-pickup="' + o.id + '">确认取镜</button>'
      : '<button class="btn sm" data-ship="' + o.id + '">确认发货</button>';
    return '<div class="ticket" data-go="detail" data-oid="' + o.id + '">' +
      '<div class="t-top"><div class="t-who">' +
      '<div class="t-name">' + esc(o.consumerName || '散客') +
      ' <span class="tag ' + tagCls(o.status) + '"><i></i>' + F.orderStatus(o.status) + '</span></div>' +
      '<div class="t-sub">' + esc(o.orderNo) + ' · ' + fmtTime(o.createdAt) + '</div></div>' +
      '<div class="t-amt">' + (F.money(o.actualPayAmount != null ? o.actualPayAmount : o.totalAmount) || '—') + '</div></div>' +
      '<div class="spec">' + spec + '</div>' +
      '<div class="t-acts">' + act +
      '<button class="btn ghost sm" data-go="detail" data-oid="' + o.id + '">看详情</button></div>' +
      '</div>';
  }

  function refundCard(x) {
    var spec = '<span class="warn">' + esc(x.reason || '未填原因') + '</span>';
    if (x.relatedOrderNo) spec += '<span>原单 <b>' + esc(x.relatedOrderNo) + '</b></span>';
    var cls = x.status === 'SUBMITTED' ? 'amber' : (x.status === 'COMPLETED' ? 'steel' : (x.status === 'REJECTED' ? 'seal' : 'ghost'));
    /* 整张卡可点（2026-11-15 新增）：之前卡片没有绑定，待审 3 单点了完全没反应。
       现在打开售后处理弹层，按状态给「通过 / 驳回 / 确认收货」。
       ★ 不给卡片加 data-oid：那张缓存是订单，售后单要自己的 id。 */
    return '<div class="ticket" data-refund="' + x.id + '">' +
      '<div class="t-top"><div class="t-who">' +
      '<div class="t-name">' + esc(x.customerName || '顾客') +
      ' <span class="tag ' + cls + '"><i></i>' + F.refundStatus(x.status) + '</span></div>' +
      '<div class="t-sub">' + (x.orderNo ? esc(x.orderNo) : '无关联单') + ' · ' + fmtTime(x.createdAt) + '</div></div>' +
      '<div class="t-amt"><small>退</small>' + (F.money(x.refundAmount) || '—') + '</div></div>' +
      '<div class="spec">' + spec + '</div>' +
      '<div class="t-acts">' +
      (x.status === 'SUBMITTED' ? '<button class="btn sm" data-refund="' + x.id + '">去处理</button>'
        : (x.status === 'APPROVED' || x.status === 'RETURN_SHIPPED'
          ? '<button class="btn sm" data-refund="' + x.id + '">确认收货</button>' : '')) +
      '</div>' +
      '</div>';
  }

  /* ---------- 动作弹层（发货 / 售后审核）----------
     2026-11-15 新增。后端这两个接口早就写好了
     （MerchantAppWriteController#ship 与 #auditRefund，连状态机、防重复退款、
     脱敏手机号拦截都在），但 App 一个入口都没有 —— 真机上发货段的单只能看，
     退款待审的 3 单点了完全没反应。

     弹层复用 .memask / .mecard（「我的」改密弹层同款）：不新开页面，
     也不新增 CSS 类 —— 样式表带 ?v= 版本戳，多改一个文件就多一处发布风险。 */

  function toast(msg) { if (window.AppToast) window.AppToast(msg, 2800); }

  function closeMask() {
    var m = el('ordMask');
    if (m && m.parentNode) m.parentNode.removeChild(m);
  }

  function openMask(html) {
    closeMask();
    var d = document.createElement('div');
    d.className = 'memask';
    d.id = 'ordMask';
    d.innerHTML = '<div class="mecard">' + html + '</div>';
    document.body.appendChild(d);
    d.addEventListener('click', function (e) {
      if (e.target === d || (e.target.closest && e.target.closest('[data-omclose]'))) closeMask();
    });
    return d;
  }

  /** 取输入框的值（弹层里的控件都是动态创建，没有全局引用） */
  function v(id) { var n = el(id); return n ? String(n.value || '').trim() : ''; }

  /** select 没有 .mecard input 的样式，这里内联一套，避免动 CSS */
  var SEL_STYLE = 'width:100%;box-sizing:border-box;height:42px;border:1px solid var(--line);'
    + 'border-radius:9px;background:var(--card);color:var(--ink);font-size:14px;padding:0 10px;';

  /** 常用快递公司（只是输入提示，不限制手填：小门店用区域快递很正常） */
  var EXPRESS_COMPANIES = ['顺丰速运', '京东物流', '中通快递', '圆通速递', '韵达快递',
    '申通快递', '极兔速递', '中国邮政EMS', '德邦快递'];

  /* 与后端 ALLOWED_AFTER_SALE / ALLOWED_REFUND_TYPE 逐项对应，改一处必须改两处 */
  var AFTER_SALE_CN = {
    ONLY_REFUND: '仅退款', RETURN_REFUND: '退货退款', REMAKE: '重做',
    REPAIR: '维修', LENS_CHANGE: '换镜片', CARE: '售后保养'
  };
  var REFUND_DIR_CN = { RETURN: '退货', EXCHANGE: '换货', REFUND: '退款' };

  function openShip(id) {
    var o = state.orderCache[id];
    if (!o) { toast('这单信息还没加载，下拉刷新后再点'); return; }

    // 自取单不该从「发货」进来；真进来了就转去取镜弹层，别在发货框里填快递单号
    if (isPickup(o)) { openComplete(id, true); return; }

    var phone = o.receiverPhone || '';
    if (phone.indexOf('*') >= 0) phone = '';   // 脱敏号不能用来发快递，留空让店员重填

    openMask('<h3>确认发货</h3>' +
      '<p>' + esc(o.orderNo || '') + ' · ' + esc(o.consumerName || '散客') +
      ' · 实收 ' + (F.money(o.actualPayAmount) || '—') + '</p>' +
      '<label>快递公司</label>' +
      '<input id="shCompany" list="shCompanies" value="' + esc(o.expressCompany || '') + '" placeholder="如 顺丰速运">' +
      '<datalist id="shCompanies">' + EXPRESS_COMPANIES.map(function (c) {
        return '<option value="' + c + '"></option>';
      }).join('') + '</datalist>' +
      '<label>快递单号</label>' +
      '<input id="shNo" value="' + esc(o.expressNo || '') + '" placeholder="手填运单号">' +
      '<label>收件人</label>' +
      '<input id="shName" value="' + esc(o.receiverName || '') + '">' +
      '<label>收件手机号</label>' +
      '<input id="shPhone" type="tel" value="' + esc(phone) + '" placeholder="11 位手机号，快递靠它联系顾客">' +
      '<label>收件地址</label>' +
      '<input id="shAddr" value="' + esc(o.receiverAddress || '') + '">' +
      '<label>备注（可留空，会写进订单备注）</label>' +
      '<input id="shNote">' +
      '<div class="mebtn"><button class="btn ghost" data-omclose="1">取消</button>' +
      '<button class="btn" id="shGo">确认发货</button></div>');

    el('shGo').addEventListener('click', function () {
      var company = v('shCompany');
      var no = v('shNo');
      // 前端先拦一遍只为省一次往返；服务端仍会再校验，它才是权威
      if (!company) { toast('请填写快递公司'); return; }
      if (!no) { toast('请填写快递单号'); return; }
      var btn = el('shGo');
      btn.disabled = true; btn.textContent = '提交中…';
      AppApi.ship({
        orderId: Number(id),
        expressCompany: company,
        expressNo: no,
        receiverName: v('shName'),
        receiverPhone: v('shPhone'),
        receiverAddress: v('shAddr'),
        remark: v('shNote')
      }).then(function (r) {
        if (!r || !r.success) {
          btn.disabled = false; btn.textContent = '确认发货';
          toast((r && r.message) || '发货失败');   // 服务端原文原样展示，不改写
          return;
        }
        closeMask();
        toast(r.message || '已发货');
        loadSeg(false);      // 状态变了就重拉本段，不就地猜「现在应该是已发货」
      }).catch(function () {
        btn.disabled = false; btn.textContent = '确认发货';
        toast('网络异常，未提交');
      });
    });
  }

  /**
   * 确认取镜 / 确认签收（2026-11-15 新增）。
   *
   * <p>后端状态机里一直有 COMPLETED，但全仓没有任何入口能写进去 —— 加工到 READY、
   * 快递发出置 SHIPPED 之后就断了。真机上顾客把眼镜拿走了，这单还是「待交付」，
   * 会员消费记录也不会多一条。这次补了 POST /orders/{id}/complete 接上这一环。
   *
   * <p>取镜码只做「填了就必须对」的软校验：门店日常是当面交付，
   * 强制扫码反而多一步；顾客带了小票就填，填错会被后端拦住。
   */
  function openComplete(id, pickup) {
    var o = state.orderCache[id];
    if (!o) { toast('这单信息还没加载，下拉刷新后再点'); return; }
    var title = pickup ? '确认取镜' : '确认签收';

    openMask('<h3>' + title + '</h3>' +
      '<p>' + esc(o.orderNo || '') + ' · ' + esc(o.consumerName || '散客') +
      ' · 实收 ' + (F.money(o.actualPayAmount) || '—') + '</p>' +
      (pickup && o.pickupCode ? '<p>订单取镜码 <b>' + esc(o.pickupCode) + '</b></p>' : '') +
      '<p>' + (pickup
        ? '确认顾客已把眼镜取走。确认后这单变「已完成」，并从加工段移出。'
        : '确认顾客已签收。确认后这单变「已完成」。') + '</p>' +
      (pickup
        ? '<label>取镜码（可不填）</label>' +
          '<input id="cpCode" placeholder="顾客带小票就填，没有就空着">'
        : '') +
      '<label>备注（可留空）</label><input id="cpNote">' +
      '<div class="mebtn"><button class="btn ghost" data-omclose="1">取消</button>' +
      '<button class="btn" id="cpGo">' + title + '</button></div>');

    var btn = el('cpGo');
    btn.addEventListener('click', function () {
      btn.disabled = true; btn.textContent = '提交中…';
      AppApi.completeOrder(Number(id), {
        pickupCode: pickup ? v('cpCode') : '',
        remark: v('cpNote')
      }).then(function (r) {
        if (!r || !r.success) {
          btn.disabled = false; btn.textContent = title;
          toast((r && r.message) || '操作失败');
          return;
        }
        closeMask();
        toast(r.message || '已完成');
        loadSeg(false);
      }).catch(function () {
        btn.disabled = false; btn.textContent = title;
        toast('网络异常，未提交');
      });
    });
  }

  /* 加工状态顺序：与后端 PROCESSING_STATUS_PROGRESS 的键逐项一致
     （PRESCRIPTION_PENDING 10 / PENDING 20 / PROCESSING 50 / QC 80 / READY 100）。
     只用来排下拉顺序，不拿它算进度 —— 百分比是后端字段，前端不猜。 */
  var PROC_FLOW = ['PRESCRIPTION_PENDING', 'PENDING', 'PROCESSING', 'QC', 'READY'];

  /**
   * 加工处理弹层。
   *
   * <p>后端三个接口（assign / outsource / params）早就写好了，而且 assign 本身就支持
   * {@code processingStatus} 推进状态、口径与电脑端 /merchant/processing/update-status
   * 完全一致（2026-10-21 修过一个「传了 processingStatus 却静默不生效」的 P0）。
   * 但 App 一个入口都没有：加工段 61 单（待加工 54）在手机上根本推不动，
   * 详情页整页无按钮 —— 这是这次真机走查里最卡业务的一处。
   *
   * <p>加工参数（磨边机编号 / 中心厚 / 边缘厚）本弹层不接：那是工位级参数，
   * 店员在手机上填容易填错，且不影响这单能不能往下走。要做的话单独一屏，
   * 已登记在补全清单里。
   */
  function openProcess(id) {
    var o = state.orderCache[id];
    if (!o) { toast('这单加工信息还没加载，下拉刷新后再点'); return; }
    var cur = o.processingStatus || '';

    var opts = PROC_FLOW.map(function (k) {
      return '<option value="' + k + '"' + (k === cur ? ' selected' : '') + '>' +
        F.procStatus(k) + '</option>';
    }).join('');

    openMask('<h3>加工处理</h3>' +
      '<p>' + esc(o.orderNo || '') + ' · ' + esc(o.consumerName || '散客') +
      ' · 当前 <b>' + F.procStatus(cur) + '</b>' +
      (o.processorName ? ' · 加工师 ' + esc(o.processorName) : '') + '</p>' +
      '<label>加工师</label>' +
      '<input id="prName" value="' + esc(o.processorName || '') + '" placeholder="谁在做这单；留空表示不改">' +
      '<label>工费（元）</label>' +
      '<input id="prWage" type="number" step="0.01" value="' +
        esc(o.processWage != null ? o.processWage : '') + '" placeholder="留空表示不改">' +
      '<label>推进到</label>' +
      '<select id="prStatus" style="' + SEL_STYLE + '">' + opts + '</select>' +
      '<div class="mebtn"><button class="btn ghost" data-omclose="1">取消</button>' +
      '<button class="btn" id="prGo">保存并推进</button></div>' +
      '<label style="margin-top:16px">外发加工</label>' +
      '<p style="margin:0 0 6px">当前：' +
        (o.outsourced ? '已外发给 ' + esc(o.outsourcedTo || '（未填外发方）') : '本店加工') + '</p>' +
      (o.outsourced
        ? '<div class="mebtn"><button class="btn ghost" id="prNoOut">取消外发，改回本店</button></div>'
        : '<input id="prTo" placeholder="外发方（加工厂 / 作坊名）">' +
          '<input id="prCost" type="number" step="0.01" placeholder="外发成本（元）">' +
          '<input id="prWhy" placeholder="外发原因（如 本店没有磨边机）">' +
          '<div class="mebtn"><button class="btn" id="prOut">标记外发</button></div>'));

    var goBtn = el('prGo');
    goBtn.addEventListener('click', function () {
      var name = v('prName');
      var wageRaw = v('prWage');
      var st = el('prStatus') ? el('prStatus').value : '';
      var body = { orderId: Number(id) };
      var changed = [];
      if (name && name !== (o.processorName || '')) { body.processorName = name; changed.push('加工师'); }
      if (wageRaw !== '') {
        var wage = Number(wageRaw);
        if (isNaN(wage) || wage < 0) { toast('工费要填 0 或正数'); return; }
        if (o.processWage == null || Number(o.processWage) !== wage) {
          body.processWage = wage; changed.push('工费');
        }
      }
      if (st && st !== cur) { body.processingStatus = st; changed.push('状态→' + F.procStatus(st)); }
      // 后端对「什么都没改」会直接报错，前端先挡一次省往返
      if (!changed.length) { toast('没有改动：加工师、工费、状态都和原来一样'); return; }

      goBtn.disabled = true; goBtn.textContent = '提交中…';
      AppApi.assignProcessor(body).then(function (r) {
        if (!r || !r.success) {
          goBtn.disabled = false; goBtn.textContent = '保存并推进';
          toast((r && r.message) || '保存失败');
          return;
        }
        closeMask();
        toast(r.message || '已保存');
        loadSeg(false);
      }).catch(function () {
        goBtn.disabled = false; goBtn.textContent = '保存并推进';
        toast('网络异常，未提交');
      });
    });

    var outBtn = el('prOut');
    if (outBtn) {
      outBtn.addEventListener('click', function () {
        var to = v('prTo'), cost = v('prCost'), why = v('prWhy');
        if (!to) { toast('请填写外发方'); return; }
        if (cost === '' || isNaN(Number(cost)) || Number(cost) < 0) { toast('请填写外发成本'); return; }
        if (!why) { toast('请填写外发原因'); return; }
        outBtn.disabled = true; outBtn.textContent = '提交中…';
        AppApi.outsource({
          orderId: Number(id), outsourced: true,
          outsourcedTo: to, outsourceCost: Number(cost), outsourceReason: why
        }).then(function (r) {
          if (!r || !r.success) {
            outBtn.disabled = false; outBtn.textContent = '标记外发';
            toast((r && r.message) || '外发失败');
            return;
          }
          closeMask();
          toast(r.message || '已标记外发');
          loadSeg(false);
        }).catch(function () {
          outBtn.disabled = false; outBtn.textContent = '标记外发';
          toast('网络异常，未提交');
        });
      });
    }

    var noOutBtn = el('prNoOut');
    if (noOutBtn) {
      noOutBtn.addEventListener('click', function () {
        noOutBtn.disabled = true; noOutBtn.textContent = '提交中…';
        AppApi.outsource({ orderId: Number(id), outsourced: false }).then(function (r) {
          if (!r || !r.success) {
            noOutBtn.disabled = false; noOutBtn.textContent = '取消外发，改回本店';
            toast((r && r.message) || '操作失败');
            return;
          }
          closeMask();
          toast(r.message || '已改回本店加工');
          loadSeg(false);
        }).catch(function () {
          noOutBtn.disabled = false; noOutBtn.textContent = '取消外发，改回本店';
          toast('网络异常，未提交');
        });
      });
    }
  }

  function submitAudit(body, btn) {
    var txt = btn.textContent;
    btn.disabled = true; btn.textContent = '提交中…';
    AppApi.auditRefund(body).then(function (r) {
      if (!r || !r.success) {
        btn.disabled = false; btn.textContent = txt;
        toast((r && r.message) || '处理失败');
        return;
      }
      closeMask();
      toast(r.message || '已处理');
      loadSeg(false);
    }).catch(function () {
      btn.disabled = false; btn.textContent = txt;
      toast('网络异常，未提交');
    });
  }

  function openRefund(id) {
    var x = state.refundCache[id];
    if (!x) { toast('这单售后还没加载，下拉刷新后再点'); return; }

    var info = '<p>' + esc(x.customerName || '顾客') +
      ' · 退 ' + (F.money(x.refundAmount) || '—') + ' · ' + F.refundStatus(x.status) + '</p>' +
      '<div class="gdrow"><span>原单</span><span>' + esc(x.relatedOrderNo || '无关联单') + '</span></div>' +
      '<div class="gdrow"><span>原单实付</span><span>' + (F.money(x.relatedActualPayAmount) || '—') + '</span></div>' +
      '<div class="gdrow"><span>售后类型</span><span>' + esc(AFTER_SALE_CN[x.afterSaleType] || x.afterSaleType || '未填') + '</span></div>' +
      '<div class="gdrow"><span>处理方向</span><span>' + esc(REFUND_DIR_CN[x.refundType] || x.refundType || '未填') + '</span></div>' +
      '<div class="gdrow"><span>申请原因</span><span>' + esc(x.reason || '未填') + '</span></div>' +
      (x.rejectReason ? '<div class="gdrow"><span>驳回原因</span><span>' + esc(x.rejectReason) + '</span></div>' : '') +
      (x.returnExpressNo
        ? '<div class="gdrow"><span>退货单号</span><span>' + esc((x.returnExpressCompany || '') + ' ' + x.returnExpressNo) + '</span></div>'
        : '');

    if (x.status === 'SUBMITTED') {
      openMask('<h3>售后审核</h3>' + info +
        '<label>退款金额</label>' +
        '<input id="rfAmt" type="number" step="0.01" value="' +
          esc(x.refundAmount != null ? x.refundAmount : (x.relatedActualPayAmount != null ? x.relatedActualPayAmount : '')) + '">' +
        '<label>售后类型</label><select id="rfAfter" style="' + SEL_STYLE + '">' +
          Object.keys(AFTER_SALE_CN).map(function (k) {
            return '<option value="' + k + '">' + AFTER_SALE_CN[k] + '</option>';
          }).join('') + '</select>' +
        '<label>处理方向</label><select id="rfDir" style="' + SEL_STYLE + '">' +
          Object.keys(REFUND_DIR_CN).map(function (k) {
            return '<option value="' + k + '">' + REFUND_DIR_CN[k] + '</option>';
          }).join('') + '</select>' +
        '<label>驳回原因（点「驳回」时必填）</label>' +
        '<input id="rfReject" placeholder="写清为什么不受理，顾客能看见">' +
        '<div class="mebtn"><button class="btn ghost" id="rfNo">驳回</button>' +
        '<button class="btn" id="rfOk">通过</button></div>');

      // 回填这单原本申的类型/方向（下拉默认选第一项，店员多半不会改）
      var sa = el('rfAfter');
      if (sa && x.afterSaleType && AFTER_SALE_CN[x.afterSaleType]) sa.value = x.afterSaleType;
      var sd = el('rfDir');
      if (sd && x.refundType && REFUND_DIR_CN[x.refundType]) sd.value = x.refundType;

      el('rfOk').addEventListener('click', function () {
        var amt = v('rfAmt');
        if (amt === '' || isNaN(Number(amt)) || Number(amt) < 0) { toast('请填写退款金额'); return; }
        submitAudit({
          refundId: Number(id), action: 'APPROVE',
          refundAmount: Number(amt),
          afterSaleType: el('rfAfter').value,
          refundType: el('rfDir').value
        }, el('rfOk'));
      });

      el('rfNo').addEventListener('click', function () {
        var why = v('rfReject');
        if (!why) { toast('驳回必须写明原因'); return; }
        submitAudit({ refundId: Number(id), action: 'REJECT', rejectReason: why }, el('rfNo'));
      });
      return;
    }

    if (x.status === 'APPROVED' || x.status === 'RETURN_SHIPPED') {
      openMask('<h3>确认收货</h3>' + info +
        '<p>顾客已寄回（或已送回）商品。确认收到后，系统按支付方式完成退款结算' +
        '（余额直接退回储值、券退回账户、微信/现金部分需要到收款渠道原路退）。</p>' +
        '<div class="mebtn"><button class="btn ghost" data-omclose="1">取消</button>' +
        '<button class="btn" id="rfRecv">确认收货</button></div>');
      el('rfRecv').addEventListener('click', function () {
        submitAudit({ refundId: Number(id), action: 'RECEIVE' }, el('rfRecv'));
      });
      return;
    }

    // 已完成 / 已驳回：只读，不给动作（后端也会拒绝重复审核）
    openMask('<h3>售后详情</h3>' + info +
      '<div class="mebtn"><button class="btn" data-omclose="1">关闭</button></div>');
  }

  /* ---------- 段渲染 ---------- */

  function renderSeg(counts) {
    var seg = el('billSeg');
    if (!seg) return;
    seg.innerHTML = SEG_DEF.map(function (s) {
      var c = counts[s.k];
      /* 没加载过的段（加工/发货/退款/评论）本来就没有计数，
         以前一律显示「—」，五个签挂四个破折号看着像界面坏了 —— 现在干脆不显示。
         真为 0 的段给一个淡灰 0，跟「没数据」区分开。 */
      var num = (c === undefined || c === null) ? '' : c;
      var zero = (Number(c) === 0);
      var cnt = (num === '') ? ''
        : ' <span class="c' + (zero ? ' zero' : '') + '">' + num + '</span>';
      return '<button data-b="' + s.k + '" class="' + (s.k === state.seg ? 'on' : '') + '">' +
        s.n + cnt + '</button>';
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
      list.forEach(function (x) { state.refundCache[x.id] = x; });   // 审核弹层用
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
    /* 动作按钮必须先于卡片判断：它们都嵌在 data-oid / data-refund 的卡片里，
       顺序反了就会先跳详情（或跳去一个错屏），弹层永远打不开。 */
    var shipBtn = e.target.closest ? e.target.closest('[data-ship]') : null;
    if (shipBtn) { openShip(shipBtn.getAttribute('data-ship')); return; }
    /* 加工段的处理按钮（2026-11-15 新增）：串在 data-oid 卡片里，同样必须先于卡片判断 */
    var procBtn = e.target.closest ? e.target.closest('[data-proc]') : null;
    if (procBtn) { openProcess(procBtn.getAttribute('data-proc')); return; }
    /* 加工段「去加工」→ 直达加工台页（拍备料照/派单送厂所在页），
       补新首页与旧待办壳之间的入口断层。必须早于卡片 data-oid 判断。 */
    var procOpenBtn = e.target.closest ? e.target.closest('[data-proc-open]') : null;
    if (procOpenBtn) {
      var pid = procOpenBtn.getAttribute('data-proc-open');
      var pu = 'processing.html' + (pid ? '?id=' + encodeURIComponent(pid) : '');
      if (window.AppGo) window.AppGo(pu); else location.href = pu;
      return;
    }
    var pickBtn = e.target.closest ? e.target.closest('[data-pickup]') : null;
    if (pickBtn) { openComplete(pickBtn.getAttribute('data-pickup'), true); return; }
    var signBtn = e.target.closest ? e.target.closest('[data-sign]') : null;
    if (signBtn) { openComplete(signBtn.getAttribute('data-sign'), false); return; }
    var rfBtn = e.target.closest ? e.target.closest('[data-refund]') : null;
    if (rfBtn) { openRefund(rfBtn.getAttribute('data-refund')); return; }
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


/* ---------- v18：订单详情插入「实收」大字摘要 ---------- */
(function () {
  function kvOf(root, label) {
    var hit = null;
    [].forEach.call(root.querySelectorAll('.kv'), function (kv) {
      var k = kv.querySelector('.k');
      if (!hit && k && (k.textContent || '').trim() === label) hit = kv;
    });
    return hit;
  }
  function decorate(body) {
    if (!body || body.dataset.v18) return;
    var first = body.querySelector('.ticket');
    if (!first) return;
    body.dataset.v18 = '1';
    var paid = kvOf(body, '实收');
    var total = kvOf(body, '商品合计');
    if (paid) paid.classList.add('hi');
    var val = paid ? (paid.querySelector('.v') || {}).textContent : '';
    if (val) {
      var bar = document.createElement('div');
      bar.className = 'sum-amt';
      var cmp = total ? (total.querySelector('.v') || {}).textContent : '';
      bar.innerHTML = '<em>实收</em><b>' + val.trim() + '</b>' +
        (cmp && cmp.trim() !== val.trim() ? '<s>原价 ' + cmp.trim() + '</s>' : '');
      first.appendChild(bar);
    }
  }
  var body = document.getElementById('dtBody');
  if (!body) return;
  if (window.MutationObserver) {
    new MutationObserver(function () { decorate(body); }).observe(body, { childList: true });
  }
  decorate(body);
})();
