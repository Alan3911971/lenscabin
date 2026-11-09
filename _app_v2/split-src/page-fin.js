/* split-src/page-fin.js —— App 财务两屏接真数据（第 2 批，2026-11-09）
 *   · s-paylist 收款流水：GET /merchant/api/app/payments（本文件第一个 IIFE）
 *   · s-bills    对账单：  GET /merchant/api/app/settlements（文件末尾第二个 IIFE）
 *
 * 两个屏都在 biz.html、同一个数据域（门店收入）、同一个后端控制器
 * （MerchantAppFinanceController，整类限 MANAGER —— 金额是门店收入，导购不可见），
 * 所以共用一个文件；互不共享状态，各自独立 IIFE。
 *
 * ── s-paylist 收款流水 ──
 * 数据源：GET /merchant/api/app/payments?status=&page=&size=
 *   → lc_payment_record：微信 / 支付宝 / 现金 / 刷卡都写这张表，与 PC「消费流水」同口径。
 *
 * ★ 四条口径（写之前逐条核过生产库，不是推测）：
 *   1. **CREATED 是「已发起未支付」，不是收入**。生产 store 1 有 11 笔 WECHAT CREATED
 *      （顾客重复点付款码就会堆出来），混进合计会把「今日实收」吹高。
 *      合计只算 PAID；待支付 / 已退款各自单独计数，永远不进合计。
 *   2. **流水笔数 ≠ 订单数**。一笔订单可能有多条支付记录（发了两次付款码），
 *      所以这屏说「N 笔」不说「N 单」，两件事分开。
 *   3. **REFUNDED 显示为负数行**，不冲减已收合计 —— 退的是哪笔、退了多少，
 *      在列表里看得到，但「收过多少」的历史事实不变。
 *   4. **只读**。改金额 / 补单 / 拆单都在 PC 端；预览稿顶栏的「导出」按钮砍掉
 *      （App 没有导出接口，放了就是假按钮）。
 *
 * ★ 权限：后端整类限 MANAGER（店长/管理员）——金额是门店收入，导购看不到。
 *   普通店员进来会被 403 拒，本页按加载失败如实显示，不装「没有收款」。
 *
 * 生产实况（store 1，2026-11-09 实测）：28 笔 —— WECHAT 16（PAID 5 笔 ¥2442 / CREATED 11）、
 * ALIPAY 7（PAID 4 / CREATED 2 / REFUNDED 1 笔 ¥488）、CASH PAID 4 笔 ¥418、CARD PAID 1 笔 ¥100。
 * 所以空态要能区分「真 0 条」与「加载失败/无权限」。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  /* 状态 → 中文名/样式。CREATED 单独用 amber：它是「等顾客付」，不是「出问题」 */
  var STATUS = {
    ALL:      { cn: '全部',    cls: null },
    PAID:     { cn: '已收款',  cls: 'jade' },
    CREATED:  { cn: '待支付',  cls: 'amber' },
    REFUNDED: { cn: '已退款',  cls: 'seal' }
  };
  var PLATFORM = {
    WECHAT: '微信', ALIPAY: '支付宝', CASH: '现金', CARD: '刷卡'
  };

  var state = {
    status: 'ALL',        // ALL | PAID | CREATED | REFUNDED
    page: 1,
    list: [],             // 已加载的行（跨页累加）
    total: 0,
    summary: null,
    err: false,
    loading: false,
    patched: false
  };

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }

  function stName(s) { return (STATUS[s] || {}).cn || s || '—'; }
  function stCls(s) { return (STATUS[s] || {}).cls || 'ghost'; }
  function pfName(p) { return PLATFORM[String(p || '').toUpperCase()] || p || '—'; }

  /* ---------- 首屏静态件改造（幂等，只在进屏时跑一次） ----------
   * 1. 接了真数据 → 删「设计稿数据 / 不能用于对账」横幅。
   * 2. 预览稿这屏按「微信收款/支付宝收款…」分平台成屏，靠对账屏的 data-pm 跳转。
   *    真实现是一个列表 + 状态过滤（与后端 status 参数对齐），页签由 JS 补进 segbar。
   * 3. 页脚「按客人归集 / paymentMethod」那段是预览稿口径，与实际数据源
   *    （lc_payment_record 按笔流水）不一致 → 生成期已换成空容器 #plNote，这里重写。
   */
  function patchShell() {
    if (state.patched) return;
    var scr = el('s-paylist');
    if (!scr) return;

    var bar = scr.querySelector('.dgbar');
    if (bar && bar.parentNode) bar.parentNode.removeChild(bar);

    /* 分组标题「付款的客人」是预览稿「按客人归集」的口径，本页是按笔流水 —— 改掉，
     * 不然标题说客人、内容是流水，两头对不上 */
    var grps = scr.querySelectorAll('.grp > b');
    for (var g = 0; g < grps.length; g++) {
      if (grps[g].textContent === '付款的客人') grps[g].textContent = '流水明细';
    }

    var head = el('plHead');
    if (head && !el('plTab')) {
      var seg = document.createElement('div');
      seg.className = 'segbar';
      seg.id = 'plTab';
      seg.style.margin = '10px 0 0';
      var order = ['ALL', 'PAID', 'CREATED', 'REFUNDED'];
      for (var i = 0; i < order.length; i++) {
        var b = document.createElement('button');
        b.setAttribute('data-pst', order[i]);
        b.textContent = STATUS[order[i]].cn;
        seg.appendChild(b);
      }
      head.parentNode.insertBefore(seg, head);
    }

    var note = el('plNote');
    if (note) {
      note.innerHTML =
        '<div class="hh"><b>这屏是只读的</b><span class="tag ghost"><i></i>照实</span></div>' +
        '<p>数据源 <code>lc_payment_record</code>，与电脑端「消费流水」同口径：' +
        '微信 / 支付宝 / 现金 / 刷卡每一笔都在，退款单独成负数行。<br>' +
        '<b>合计只算已收款（PAID）</b>：待支付是顾客没付完的付款码，不算收入；' +
        '退款不冲减合计 —— 收过的钱是事实，退的每一笔在列表里都看得到。<br>' +
        '同一笔订单可能有多条记录（顾客重新扫码就多一条），所以这里数「笔」不数「单」。<br>' +
        '<b>改金额、补单、拆单都在电脑端</b>，App 不提供写操作；这屏限店长/管理员可见。</p>';
    }

    state.patched = true;
  }

  /* ---------- 汇总块（全店累计口径，不受分页与筛选影响） ---------- */

  function renderHead() {
    var s = state.summary;
    var box = el('plHead');
    if (!box) return;
    if (!s) {
      box.innerHTML = '<div class="block" style="text-align:center;padding:26px 14px;font-size:12px;color:var(--sub)">' +
        '汇总没拉到<span style="font-size:11px;display:block;margin-top:4px">下面的列表仍可能可用</span></div>';
      return;
    }
    var sub = [];
    if (s.pendingCount) sub.push('待支付 ' + s.pendingCount + ' 笔');
    if (Number(s.refundedCount) > 0) {
      sub.push('已退款 ' + F.money0(s.refundedTotal) + ' · ' + s.refundedCount + ' 笔');
    }
    box.innerHTML =
      '<div class="block" style="background:var(--ink);color:var(--paper);border-color:var(--ink)">' +
        '<div style="font-size:11.5px;color:rgba(244,241,233,.6)">累计已收（全店）</div>' +
        '<div style="font-family:var(--mono);font-size:30px;font-weight:600;margin:3px 0 2px">' +
          F.money0(s.paidTotal) + '</div>' +
        '<div style="display:flex;gap:16px;font-family:var(--mono);font-size:11px;color:rgba(244,241,233,.7)">' +
          '<span>' + s.paidCount + ' 笔已收</span>' +
          (sub.length ? '<span>' + sub.join('</span><span>') + '</span>' : '') +
          '<span style="margin-left:auto">共 ' + s.allCount + ' 笔</span>' +
        '</div>' +
      '</div>';
  }

  /* ---------- 流水行 ---------- */

  function rowHtml(x) {
    var neg = (x.status === 'REFUNDED');
    var amt = F.money(x.amount);
    var who = x.customer || '未关联客人';
    var meta = [];
    if (x.orderNo) meta.push('单 ' + x.orderNo);
    if (x.phone) meta.push(x.phone);
    meta.push(F.ago(x.at));

    return '<div class="revrow payrow" style="cursor:default">' +
      '<div class="rr1"><span class="who"><span class="tag steel" style="margin-right:6px"><i></i>' +
        esc(pfName(x.platform)) + '</span>' + esc(who) + '</span>' +
        '<span class="amt mono' + (neg ? ' neg' : '') + '">' + (neg ? '-' : '') +
        (amt === null ? '—' : amt.replace('¥', '')) + '</span></div>' +
      '<div class="rr2"><span class="tag ' + stCls(x.status) + '"><i></i>' + esc(stName(x.status)) + '</span>' +
        '<span class="meta mono">' + esc(meta.join(' · ')) + '</span></div>' +
      '</div>';
  }

  function render() {
    renderHead();

    var btns = document.querySelectorAll('#plTab button[data-pst]');
    for (var i = 0; i < btns.length; i++) {
      btns[i].classList.toggle('on', btns[i].getAttribute('data-pst') === state.status);
    }

    var cnt = el('plN');
    var box = el('plList');
    if (!box) return;

    if (state.err) {
      if (cnt) cnt.textContent = '—';
      box.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '流水没拉到<br><span style="font-size:11px">可能是网络问题，也可能是当前账号无权查看财务（限店长/管理员）</span>' +
        '<div style="margin-top:12px"><button class="btn sm ghost" data-plact="reload">重试</button></div></div>';
      return;
    }

    if (cnt) cnt.textContent = state.total ? (state.total + ' 笔') : '';

    if (state.loading && !state.list.length) {
      box.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">正在拉流水…</div>';
      return;
    }

    if (!state.list.length) {
      var hint = (state.status === 'CREATED')
        ? '没有「已发起未支付」的记录 —— 这是好事，说明没有顾客卡在付款码上'
        : '本店还没有这个状态下的收款记录';
      box.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        esc(hint) + '</div>';
      return;
    }

    var more = '';
    if (state.list.length < state.total) {
      more = '<div style="text-align:center;margin:10px 0 4px">' +
        '<button class="btn sm ghost" data-plact="more">' +
        (state.loading ? '正在拉…' : '加载更多（' + state.list.length + '/' + state.total + '）') +
        '</button></div>';
    }
    box.innerHTML = state.list.map(rowHtml).join('') + more;
  }

  /* ---------- 加载 ----------
   * reset=true 换过滤条件时清空重拉；false 为「加载更多」追加一页。
   * summary 全店口径与筛选无关，只在 reset 时拉（CREATED/PAID 不会增删彼此）。
   */
  function load(reset) {
    if (state.loading) return;
    state.loading = true;
    state.err = false;
    if (reset) { state.page = 1; state.list = []; state.total = 0; }
    render();   // 先把「正在拉流水…」的架子立起来，别让上一屏内容顶着

    AppApi.payments(state.status, state.page, 30).then(function (r) {
      state.loading = false;
      if (!r || !r.success) {
        state.err = true;
        render();
        toast((r && r.message) || '流水没拉到');
        return;
      }
      if (reset) state.summary = r.summary || null;
      state.total = Number(r.total || 0);
      var rows = (r.list || []).filter(function (x) { return x && typeof x === 'object'; });
      if (reset) state.list = rows; else state.list = state.list.concat(rows);
      render();
    }).catch(function () {
      state.loading = false;
      state.err = true;
      render();
      toast('流水没拉到，检查网络');
    });
  }

  function setStatus(st) {
    if (!STATUS[st] || st === state.status) return;
    state.status = st;
    var sc = document.querySelector('#s-paylist .scroll');
    if (sc) sc.scrollTop = 0;
    load(true);
  }

  /* ---------- 事件 ---------- */

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;

    var tb = t.closest('#plTab button[data-pst]');
    if (tb) { setStatus(tb.getAttribute('data-pst')); return; }

    var rl = t.closest('#s-paylist [data-plact="reload"]');
    if (rl) { e.preventDefault(); load(true); return; }

    var more = t.closest('#s-paylist [data-plact="more"]');
    if (more) {
      e.preventDefault();
      if (state.list.length < state.total) { state.page += 1; load(false); }
      return;
    }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'paylist') return;
    patchShell();
    var p = e.detail.params || {};
    var st = (p.seg || '').toUpperCase();
    if (STATUS[st] && st !== state.status) {
      state.status = st;
      load(true);
      return;
    }
    if (!state.list.length && !state.summary) load(true); else render();
  });

  /* 深链直接落在 #s-paylist（screen:enter 在脚本加载前已广播）→ 补一次 */
  var scr = el('s-paylist');
  if (scr && scr.classList && scr.classList.contains('on')) {
    patchShell();
    if (!state.list.length && !state.summary) load(true); else render();
  }
})();

/* ══════════════════════════════════════════════════════════════════════════
 * s-bills 对账单 —— GET /merchant/api/app/settlements（2026-11-09 第 2 批第 4 屏）
 *
 * ★ 三条口径（写之前核过 PC MerchantSettlementController 与生产库）：
 *   1. **对账单由平台出，门店只读**。金额错了走申诉，不改账单本身；
 *      佣金 / 平台费是月度整体乘系数，App 端原样展示四个金额，不重算。
 *   2. **「本月待结」不造数**。预览稿头部写着「本月待结 ¥54,982.60 · 12-03 出单」
 *      —— 平台出单之前门店根本不知道金额和日期，显示猜测值比对账更危险。
 *      当前月没单时，头部如实显示最近一期已出的单。
 *   3. **预览稿顶栏「导出」砍掉**（App 没有导出接口，导出回 PC）。
 *
 * 生产实况（store 1）：1 期 —— 2026-09 / PAID / 8 单 / 实收 ¥3347 /
 * 佣金 29.7% ¥994.06 / 平台费 ¥167.35 / 净额 ¥2185.59（2026-09-14 打款）。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var B = {
    data: null,     // null=没拉过；{summary,list}=已拉
    err: false,
    loading: false
  };

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }

  function stName(s) {
    switch (String(s || '')) {
      case 'PAID': return '已结算';
      case 'PENDING': return '待结算';
      default: return s || '—';
    }
  }
  function stCls(s) {
    return String(s) === 'PAID' ? 'jade' : 'amber';
  }

  /* 佣金比例：29.70 存的是「百分数值」，显示去掉多余的尾零（29.7% 而不是 29.70%） */
  function pct(v) {
    if (v === null || v === undefined) return null;
    var n = Number(v);
    if (isNaN(n)) return null;
    return String(parseFloat(n.toFixed(2))) + '%';
  }

  /* ---------- 头部汇总：最近一期 + 已结算净额合计 ---------- */

  function renderHead(s) {
    var box = el('blHead');
    if (!box) return;
    if (!s || !s.list || !s.list.length) {
      box.innerHTML = '<div class="block" style="text-align:center;padding:26px 14px;font-size:12px;color:var(--sub)">' +
        '平台还没有出过对账单<br><span style="font-size:11px">出单后会按月出现在这里，门店只读</span></div>';
      return;
    }
    var last = s.list[0];
    var sub = esc(stName(last.status)) +
      (last.paidAt ? ' · ' + esc(F.ago(last.paidAt)) + '打款' : '') +
      ' · 共 ' + s.allCount + ' 期 · 已结算净额合计 ' + F.money0(s.netPaidTotal);
    box.innerHTML =
      '<div class="block" style="background:var(--ink);color:var(--paper);border-color:var(--ink)">' +
        '<div style="font-size:11.5px;color:rgba(244,241,233,.6)">最近一期 · ' + esc(F.dash(last.period)) + '</div>' +
        '<div style="font-family:var(--mono);font-size:30px;font-weight:600;margin:3px 0 2px">' +
          F.money0(last.netAmount) + '</div>' +
        '<div style="font-size:11px;color:rgba(244,241,233,.7)">' + sub + '</div>' +
      '</div>';
  }

  /* ---------- 单期卡片：四个金额原样展示，不在 App 端重算 ---------- */

  function cardHtml(x) {
    function kv(k, v, strong) {
      return '<div class="kv"><span class="k">' + k + '</span><span class="v"' +
        (strong ? ' style="font-weight:600"' : '') + '>' + (v === null ? '—' : v) + '</span></div>';
    }
    var rate = pct(x.commissionRate);
    var foot = (x.paidAt ? esc(F.ago(x.paidAt)) + ' 已打款' : '出单 ' + esc(F.ago(x.createdAt))) +
      ' · ' + F.dash(x.orderCount) + ' 单' +
      (x.no ? ' · <span class="mono">' + esc(x.no) + '</span>' : '');
    return '<div class="block">' +
      '<div class="bh"><b>' + esc(F.dash(x.period)) + '</b>' +
        '<span class="tag ' + stCls(x.status) + '"><i></i>' + esc(stName(x.status)) + '</span></div>' +
      kv('实收', F.money(x.orderAmount)) +
      kv('佣金' + (rate ? ' ' + rate : ''), F.money(x.commissionAmount) ? '-' + F.money(x.commissionAmount).replace('¥', '') : null) +
      kv('平台费', F.money(x.platformFee) ? '-' + F.money(x.platformFee).replace('¥', '') : null) +
      kv('净额', F.money(x.netAmount), true) +
      (x.remark ? '<div style="font-size:11px;color:var(--sub);margin-top:5px;line-height:1.6">备注：' + esc(x.remark) + '</div>' : '') +
      '<div style="font-size:10.5px;color:var(--sub);margin-top:6px">' + foot + '</div>' +
      '</div>';
  }

  function render() {
    renderHead(B.data);
    var cnt = el('blN');
    var box = el('blList');
    if (!box) return;

    if (B.err) {
      if (cnt) cnt.textContent = '—';
      box.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '对账单没拉到<br><span style="font-size:11px">可能是网络问题，也可能是当前账号无权查看财务（限店长/管理员）</span>' +
        '<div style="margin-top:12px"><button class="btn sm ghost" data-blact="reload">重试</button></div></div>';
      return;
    }

    if (B.loading && !B.data) {
      if (cnt) cnt.textContent = '';
      box.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">正在拉对账单…</div>';
      return;
    }

    var list = (B.data && B.data.list) || [];
    if (cnt) cnt.textContent = list.length ? (list.length + ' 期') : '';
    if (!list.length) {
      box.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '还没有按月出的对账单<br><span style="font-size:11px">对账单由平台出，这里只读</span></div>';
      return;
    }
    box.innerHTML = list.map(cardHtml).join('') +
      '<div style="font-size:11px;color:var(--sub-2);line-height:1.6;margin:10px 2px 0">' +
      '佣金与平台费按月整体乘系数（与电脑端 /merchant/settlements 同口径），App 不重算。</div>';
  }

  function load() {
    if (B.loading) return;
    B.loading = true;
    B.err = false;
    render();
    AppApi.settlements().then(function (r) {
      B.loading = false;
      if (!r || !r.success) {
        B.err = true;
        render();
        toast((r && r.message) || '对账单没拉到');
        return;
      }
      B.data = r;
      render();
    }).catch(function () {
      B.loading = false;
      B.err = true;
      render();
      toast('对账单没拉到，检查网络');
    });
  }

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var rl = t.closest('#s-bills [data-blact="reload"]');
    if (rl) { e.preventDefault(); load(); }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'bills') return;
    if (B.data === null && !B.err) load(); else render();
  });

  /* 深链直接落在 #s-bills（screen:enter 在脚本加载前已广播）→ 补一次 */
  var scr = el('s-bills');
  if (scr && scr.classList && scr.classList.contains('on')) {
    if (B.data === null && !B.err) load(); else render();
  }
})();

/* ══════════════════════════════════════════════════════════════════════════
 * s-fin 财务概览 —— GET /merchant/api/app/finance/overview（2026-11-09 第 2 批第 5 屏）
 *
 * ★ 三条口径（写之前逐条核过生产库与 PC 两个控制器，不是推测）：
 *   1. **「今日实收」与「收入结构」是两个独立口径，不是一个数的两种切法**。
 *      今日实收看钱到没到（lc_payment_record，与收款流水同源，按平台分组，
 *      CREATED 不进实收）；收入结构看钱从哪类货来（订单 frame/lens/processingFee
 *      三组件）。两边对不上是正常的 —— 一笔今日收款可能对应上月开的单。
 *   2. **收入结构状态口径照抄 PC 工作台**（status IN PAID/COMPLETED/SHIPPED，
 *      期间按 createdAt）—— App 与 PC 两处数字必须能对上，不另起一套。
 *      总额与三项之差归「其他」：生产上差额来自组件为 NULL 的盲盒单/测试单，
 *      不硬塞进三类把占比做假。
 *   3. **「待处理」不造对账差异**。预览稿写「对账差异 1 笔 · 差 ¥0.01」——
 *      App 端还没有对账数据源（对账屏 s-rec 仍是静态件），编一个差异比留空更糟。
 *      换成真实可查的「已发起未支付 N 笔」（CREATED，全时段），点了跳收款流水的
 *      待支付过滤页签（data-seg 深链，进屏自动切好过滤）。
 *
 * 生产实况（store 1，2026-11-09 实测）：今日实收 ¥0（今天还没收款）；
 * 本月（2026-11）收入结构 0 单 —— 空态是常态，不是查询失败。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var PF = { data: null, err: false, loading: false };

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  function num(v) { var n = Number(v); return isNaN(n) ? 0 : n; }

  var CHANNEL = { WECHAT: '微信', ALIPAY: '支付宝', CASH: '现金', CARD: '刷卡' };

  /* ---------- 今日实收 hero：¥合计 + 分渠道 + 退款单列 ---------- */

  function renderHead(t) {
    var box = el('finHead');
    if (!box) return;
    if (!t) return;   // 概览没拉到时整屏走错误态，头部不单独兜底

    var ch = t.byChannel || {};
    var spans = [];
    for (var k in ch) {
      if (!ch.hasOwnProperty(k)) continue;
      spans.push('<span>' + esc(CHANNEL[k] || k) + ' ' +
        num(ch[k]).toFixed(0).replace('-', '−') + '</span>');
    }
    if (num(t.refundedCount) > 0) {
      spans.push('<span>退款 -' + num(t.refunded).toFixed(0) + '</span>');
    }
    if (!spans.length) spans.push('<span>暂无收款记录</span>');

    box.innerHTML =
      '<div class="block" style="background:var(--ink);color:var(--paper);border-color:var(--ink)">' +
        '<div style="font-size:11.5px;color:rgba(244,241,233,.6)">今日实收 · ' +
          (num(t.paidCount) > 0 ? t.paidCount + ' 笔' : '按到账时间') + '</div>' +
        '<div style="font-family:var(--mono);font-size:30px;font-weight:600;margin:3px 0 8px">' +
          F.money0(t.paid) + '</div>' +
        '<div style="display:flex;gap:18px;flex-wrap:wrap;font-family:var(--mono);font-size:11px;color:rgba(244,241,233,.7)">' +
          spans.join('') + '</div>' +
      '</div>';
  }

  /* ---------- 本月收入结构：四类占比条（其他只在 >0 时出现） ---------- */

  function barRow(name, cls, amt, denom) {
    var pct = denom > 0 ? Math.round(num(amt) / denom * 100) : 0;
    /* 占比四舍五入后合计可能 99%/101%，如实展示不加凑整修正 */
    return '<div class="bar-row"><span class="nm">' + name + '</span>' +
      '<span class="tr"><i' + (cls ? ' class="' + cls + '"' : '') +
      ' style="width:' + Math.min(pct, 100) + '%"></i></span>' +
      '<span class="pt">' + pct + '%</span></div>';
  }

  function renderStruct(m) {
    var cnt = el('finMonth');
    var box = el('finStruct');
    if (!box) return;
    if (!m) { if (cnt) cnt.textContent = ''; return; }

    if (cnt) cnt.textContent = m.ym ? (m.ym + ' · ' + num(m.orderCount) + ' 单') : '';

    var cats = [
      { name: '镜架', cls: '',  amt: m.frame },
      { name: '镜片', cls: 'jade', amt: m.lens },
      { name: '服务', cls: 'seal', amt: m.service }
    ];
    if (num(m.other) > 0) cats.push({ name: '其他', cls: '', amt: m.other });

    var denom = 0, i;
    for (i = 0; i < cats.length; i++) denom += num(cats[i].amt);

    if (num(m.orderCount) === 0 || denom <= 0) {
      box.innerHTML =
        '<div style="text-align:center;padding:16px 10px;font-size:12px;color:var(--sub);line-height:1.7">' +
        '本月还没有已收订单（PAID / 已完成 / 已发货口径）<br>' +
        '<span style="font-size:11px">镜架 / 镜片 / 加工费三项占比随订单累计生成</span></div>';
      return;
    }

    var html = '';
    for (i = 0; i < cats.length; i++) {
      html += barRow(cats[i].name, cats[i].cls, cats[i].amt, denom);
    }
    /* 每类的金额明细压在条形下面一行小字，占比看不见绝对值就容易误读 */
    html += '<div style="display:flex;gap:14px;flex-wrap:wrap;font-family:var(--mono);' +
      'font-size:10.5px;color:var(--sub);margin-top:2px">' +
      cats.map(function (c) {
        return '<span>' + c.name + ' ' + F.money0(c.amt).replace('¥', '') + '</span>';
      }).join('') +
      '<span style="margin-left:auto">合计 ' + F.money0(m.total).replace('¥', '') + '</span></div>';
    box.innerHTML = html;
  }

  /* ---------- 待处理：已发起未支付（真实可查，不是预览稿的对账差异） ---------- */

  function renderPend(p) {
    var cnt = el('finPendN');
    var box = el('finPend');
    if (!box) return;
    var n = p ? num(p.createdCount) : 0;
    if (cnt) cnt.textContent = n > 0 ? String(n) : '';
    if (n <= 0) {
      box.innerHTML =
        '<div class="block" style="text-align:center;padding:14px 10px;font-size:12px;color:var(--sub)">' +
        '没有顾客卡在付款码上</div>';
      return;
    }
    box.innerHTML =
      '<button class="entry" data-go="paylist" data-seg="CREATED">' +
        '<span class="ic amber">等</span>' +
        '<span class="tx"><b>' + n + ' 笔已发起未支付</b>' +
        '<small>顾客点过付款码但没付完 · 点开看明细</small></span>' +
        '<span class="tag amber"><i></i>待支付</span><span class="chev">›</span></button>';
  }

  /* ---------- 页脚口径 ---------- */

  function renderNote() {
    var note = el('finNote');
    if (!note) return;
    note.innerHTML =
      '<div class="hh"><b>这屏的两个数不能互相对</b><span class="tag ghost"><i></i>照实</span></div>' +
      '<p>「今日实收」按<b>到账时间</b>（<code>lc_payment_record</code>，与收款流水同源）——' +
      '昨天开的单今天到账，算今天；CREATED 不进实收。<br>' +
      '「收入结构」按<b>订单创建月</b>归集镜架 / 镜片 / 加工费（状态口径与电脑端工作台一致：' +
      '已支付 / 已完成 / 已发货），两边对不上是正常的，本来就不是同一个口径。<br>' +
      '对账差异不在这屏 —— App 端还没有对账数据源，编一个差异数字比留空更糟。<br>' +
      '<b>这屏只读</b>，改账都在电脑端；限店长/管理员可见。</p>';
  }

  /* ---------- 渲染总入口 ---------- */

  function render() {
    if (PF.err) {
      if (el('finMonth')) el('finMonth').textContent = '—';
      if (el('finPendN')) el('finPendN').textContent = '—';
      var h = el('finHead');
      if (h) h.innerHTML =
        '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '财务概览没拉到<br><span style="font-size:11px">可能是网络问题，也可能是当前账号无权查看财务（限店长/管理员）</span>' +
        '<div style="margin-top:12px"><button class="btn sm ghost" data-finact="reload">重试</button></div></div>';
      var s = el('finStruct');
      if (s) s.innerHTML = '';
      var p = el('finPend');
      if (p) p.innerHTML = '';
      return;
    }
    if (PF.loading && !PF.data) {
      if (el('finHead')) el('finHead').innerHTML =
        '<div class="block" style="text-align:center;padding:26px 14px;font-size:12px;color:var(--sub)">正在拉财务概览…</div>';
      return;
    }
    if (!PF.data) return;
    renderHead(PF.data.today);
    renderStruct(PF.data.month);
    renderPend(PF.data.pending);
  }

  function load() {
    if (PF.loading) return;
    PF.loading = true;
    PF.err = false;
    render();
    AppApi.financeOverview().then(function (r) {
      PF.loading = false;
      if (!r || !r.success) {
        PF.err = true;
        render();
        toast((r && r.message) || '财务概览没拉到');
        return;
      }
      PF.data = r;
      render();
    }).catch(function () {
      PF.loading = false;
      PF.err = true;
      render();
      toast('财务概览没拉到，检查网络');
    });
  }

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var rl = t.closest('#s-fin [data-finact="reload"]');
    if (rl) { e.preventDefault(); load(); }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'fin') return;
    renderNote();
    if (PF.data === null && !PF.err) load(); else render();
  });

  /* 深链直接落在 #s-fin（screen:enter 在脚本加载前已广播）→ 补一次 */
  var scr = el('s-fin');
  if (scr && scr.classList && scr.classList.contains('on')) {
    renderNote();
    if (PF.data === null && !PF.err) load(); else render();
  }
})();

/* ══════════════════════════════════════════════════════════════════════════
 * s-rec 财务对账 —— GET /merchant/api/app/finance/recon（2026-11-09 第 2 批第 6 屏）
 *
 * ★ 三条口径（写之前核过 PC /merchant/reconciliation 与生产 lc_store_refund）：
 *   1. **没有「平台账单 vs 系统」的逐笔差异** —— 平台账单不在库里（T+1 且未接入），
 *      预览稿那笔「微信 7,191.01 vs 系统 7,191.00 差 ¥0.01」是编的。不造差异：
 *      平台侧那半边整块不出现，页脚写明逐笔比对去电脑端。
 *   2. **退款是「申请口径」**：lc_store_refund 全部状态求和（SUBMITTED 未审核也计入），
 *      与 PC 对账页同源。页面必须写明 —— 否则店长会把未审的退款当已退的钱。
 *   3. **「标记已核」不存在**（连 PC 接口都没有）→ 预览稿按钮砍掉。这屏只读。
 *
 * 这屏的真实增量：退款申请台账（店长要跟的活：谁申请的、什么类型、审到哪一步）。
 * 生产实况（store 1，2026-11-09 实测）：16 笔 —— SUBMITTED 7 / APPROVED 3 /
 * COMPLETED 5 / RETURN_SHIPPED 1；类型 RETURN 9 / EXCHANGE 1 / REFUND 5 / 空 1。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var RC = { data: null, err: false, loading: false };

  function el(id) { return document.getElementById(id); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  function num(v) { var n = Number(v); return isNaN(n) ? 0 : n; }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }

  var CHANNEL = { WECHAT: '微信', ALIPAY: '支付宝', CASH: '现金', CARD: '刷卡' };
  /* 退款状态：RETURN_SHIPPED 是生产真实值（用户寄回快递了），预览稿没有它 */
  var RST = {
    SUBMITTED:      { cn: '已提交',   cls: 'amber' },
    APPROVED:       { cn: '已审核',   cls: 'jade' },
    RETURN_SHIPPED: { cn: '已寄回',   cls: 'amber' },
    COMPLETED:      { cn: '已完成',   cls: 'jade' },
    REJECTED:       { cn: '已驳回',   cls: 'seal' }
  };
  var RTY = { RETURN: '退货退款', EXCHANGE: '换货', REFUND: '仅退款' };

  function stName(s) { return (RST[s] || {}).cn || s || '—'; }
  function stCls(s) { return (RST[s] || {}).cls || 'ghost'; }

  /* ---------- hero：收款 − 退款申请 = 净收（全时段累计） ---------- */

  function renderHead(s) {
    var box = el('recHead');
    if (!box || !s) return;
    var unreviewed = num(s.refundCount) - num(s.refundDoneCount);
    box.innerHTML =
      '<div class="block" style="background:var(--ink);color:var(--paper);border-color:var(--ink)">' +
        '<div style="font-size:11.5px;color:rgba(244,241,233,.6)">系统侧累计 · ' +
          s.paidCount + ' 笔收款 − ' + s.refundCount + ' 笔退款申请</div>' +
        '<div style="display:flex;align-items:baseline;gap:10px;margin:3px 0 3px">' +
          '<div style="font-family:var(--mono);font-size:30px;font-weight:600">' +
            F.money0(s.netTotal) + '</div>' +
          '<div style="font-size:11px;color:rgba(244,241,233,.66)">净收（申请口径）</div>' +
        '</div>' +
        '<div style="font-family:var(--mono);font-size:11px;color:rgba(244,241,233,.62)">' +
          '收款 ' + F.money0(s.paidTotal).replace('¥', '') +
          ' − 退款 ' + F.money0(s.refundTotal).replace('¥', '') + '</div>' +
        '<div style="display:flex;gap:6px;flex-wrap:wrap;font-family:var(--mono);font-size:11px;' +
          'color:rgba(244,241,233,.7);margin-top:3px">' +
          (unreviewed > 0
            ? '<span style="color:#f0a99f">' + unreviewed + ' 笔退款待审</span>'
            : '<span>退款申请都已审结</span>') +
        '</div>' +
      '</div>';
  }

  /* ---------- 按收款方式对：系统侧分平台（只这一半，平台侧不存在） ---------- */

  function renderPay(s) {
    var way = el('recWay');
    var box = el('recPay');
    if (way) way.textContent = '系统侧 · 累计';
    if (!box || !s) return;
    var ch = s.byChannel || {};
    var keys = [], k;
    for (k in ch) if (ch.hasOwnProperty(k)) keys.push(k);
    if (!keys.length) {
      box.innerHTML = '<div class="lr"><span class="nm">—</span>' +
        '<span class="mid">还没有已收款记录</span><span class="amt"></span></div>';
      return;
    }
    var html = '';
    for (var i = 0; i < keys.length; i++) {
      html += '<div class="lr" style="cursor:default"><span class="nm">' +
        esc(CHANNEL[keys[i]] || keys[i]) + '</span>' +
        '<span class="mid mono">' + F.money0(ch[keys[i]]).replace('¥', '') + '</span>' +
        '<span class="amt mono" style="color:var(--ink-2)">系统记账</span></div>';
    }
    box.innerHTML = html;
  }

  /* ---------- 退款申请台账 ---------- */

  function refundRow(x) {
    var meta = [];
    if (x.orderNo) meta.push('单 ' + x.orderNo);
    if (x.phone) meta.push(x.phone);
    meta.push(F.ago(x.at));
    var ty = RTY[x.type] || x.type || '';
    var sub = [ty, x.afterSaleType].filter(Boolean).join(' · ');
    return '<div class="revrow payrow" style="cursor:default">' +
      '<div class="rr1"><span class="who">' + esc(x.customer || '未留姓名') + '</span>' +
      '<span class="amt mono">' + (F.money(x.amount) === null ? '—'
        : F.money(x.amount).replace('¥', '')) + '</span></div>' +
      '<div class="rr2"><span class="tag ' + stCls(x.status) + '"><i></i>' + esc(stName(x.status)) + '</span>' +
      (sub ? '<span class="meta">' + esc(sub) + '</span>' : '') +
      '<span class="meta mono">' + esc(meta.join(' · ')) + '</span></div>' +
      (x.reason ? '<div style="font-size:10.5px;color:var(--sub);margin-top:3px;line-height:1.5">' +
        '原因：' + esc(x.reason) + '</div>' : '') +
      '</div>';
  }

  function renderRefs(s) {
    var cnt = el('recRefN');
    var box = el('recRefs');
    if (!box || !s) return;
    var list = s.refunds || [];
    if (cnt) cnt.textContent = list.length ? (list.length + ' 笔') : '';
    if (!list.length) {
      box.innerHTML = '<div class="block" style="text-align:center;padding:20px 14px;' +
        'font-size:12px;color:var(--sub)">本店没有退款申请记录</div>';
      return;
    }
    box.innerHTML = list.map(refundRow).join('');
  }

  /* ---------- 页脚口径 ---------- */

  function renderNote() {
    var note = el('recNote');
    if (!note) return;
    note.innerHTML =
      '<div class="hh"><b>对账对的是系统这一半</b><span class="tag ghost"><i></i>只读</span></div>' +
      '<p>收款侧取 <code>lc_payment_record</code> 已收款（与收款流水、电脑端对账页同口径）；' +
      '退款侧取 <code>lc_store_refund</code> <b>全部状态的申请金额</b> —— 未审核的也在里面，' +
      '所以叫「申请口径」，别当成已经退出去的钱。<br>' +
      '微信 / 支付宝的平台账单<b>不在系统里</b>（T+1 出、未接入），逐笔比对要去电脑端做，' +
      'App 不假装能自动对、不造差异。<br>' +
      '审核退款也在电脑端（交易管理 → 退款管理）；<b>这屏只读</b>，限店长/管理员可见。</p>';
  }

  /* ---------- 渲染总入口 ---------- */

  function render() {
    if (RC.err) {
      var h = el('recHead');
      if (h) h.innerHTML =
        '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '对账汇总没拉到<br><span style="font-size:11px">可能是网络问题，也可能是当前账号无权查看财务（限店长/管理员）</span>' +
        '<div style="margin-top:12px"><button class="btn sm ghost" data-rcact="reload">重试</button></div></div>';
      if (el('recWay')) el('recWay').textContent = '—';
      if (el('recPay')) el('recPay').innerHTML = '';
      if (el('recRefN')) el('recRefN').textContent = '—';
      if (el('recRefs')) el('recRefs').innerHTML = '';
      return;
    }
    if (RC.loading && !RC.data) {
      if (el('recHead')) el('recHead').innerHTML =
        '<div class="block" style="text-align:center;padding:26px 14px;font-size:12px;color:var(--sub)">正在拉对账汇总…</div>';
      return;
    }
    if (!RC.data) return;
    renderHead(RC.data.summary);
    renderPay(RC.data.summary);
    renderRefs(RC.data);
  }

  function load() {
    if (RC.loading) return;
    RC.loading = true;
    RC.err = false;
    render();
    AppApi.financeRecon().then(function (r) {
      RC.loading = false;
      if (!r || !r.success) {
        RC.err = true;
        render();
        toast((r && r.message) || '对账汇总没拉到');
        return;
      }
      RC.data = r;
      render();
    }).catch(function () {
      RC.loading = false;
      RC.err = true;
      render();
      toast('对账汇总没拉到，检查网络');
    });
  }

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var rl = t.closest('#s-rec [data-rcact="reload"]');
    if (rl) { e.preventDefault(); load(); }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'rec') return;
    renderNote();
    if (RC.data === null && !RC.err) load(); else render();
  });

  /* 深链直接落在 #s-rec（screen:enter 在脚本加载前已广播）→ 补一次 */
  var scr = el('s-rec');
  if (scr && scr.classList && scr.classList.contains('on')) {
    renderNote();
    if (RC.data === null && !RC.err) load(); else render();
  }
})();

/* ===========================================================================
 * 营收明细（s-revdetail）—— 第 2 批第 7 屏，2026-11-09
 *
 * 口径三条（与 /finance/revenue 逐条对应，改一处必须同步另一处）：
 *   ① 来源只有两类是真的：收款（lc_payment_record PAID）/ 退款（lc_store_refund 申请口径）。
 *      预览稿的「会员储值」不上屏 —— lc_member_wallet / lc_wallet_transaction 生产 0 行。
 *   ② 归期按实际发生时间（paid_at，为空退回 created_at），不是订单创建时间。
 *   ③ 「今日实收」随筛选联动：ALL = 收款 − 退款（今日净收），PAY/REFUND 各自单算。
 * =========================================================================== */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var RV = { src: 'ALL', page: 1, size: 30, data: null, err: false, loading: false, rows: [] };

  function el(id) { return document.getElementById(id); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function num(v) { var n = Number(v); return isNaN(n) ? 0 : n; }

  var CHANNEL = { WECHAT: '微信', ALIPAY: '支付宝', CASH: '现金', CARD: '刷卡' };
  var KIND = { PAY: { cn: '收款', cls: 'jade' }, REFUND: { cn: '退款', cls: 'seal' } };
  var PST = {
    PAID: { cn: '已收', cls: 'jade' }, CREATED: { cn: '待支付', cls: 'amber' },
    REFUNDED: { cn: '已退', cls: 'seal' },
    SUBMITTED: { cn: '已提交', cls: 'amber' }, APPROVED: { cn: '已审核', cls: 'jade' },
    RETURN_SHIPPED: { cn: '已寄回', cls: 'amber' }, COMPLETED: { cn: '已完成', cls: 'jade' },
    REJECTED: { cn: '已驳回', cls: 'seal' }
  };
  function stCn(s) { return (PST[s] || {}).cn || s || '—'; }
  function stCls(s) { return (PST[s] || {}).cls || 'ghost'; }

  /* ---------- 头部：今日实收（随筛选联动） ---------- */

  function renderHead() {
    var d = RV.data;
    if (!d) return;
    var s = d.summary || {};
    var total, cnt, line;
    if (RV.src === 'PAY') {
      total = num(s.todayPaidTotal); cnt = num(s.todayPaidCount);
      line = '今日收款 · 已收款口径';
    } else if (RV.src === 'REFUND') {
      total = num(s.todayRefundTotal); cnt = num(s.todayRefundCount);
      line = '今日退款申请 · 申请口径';
    } else {
      total = num(s.todayNetTotal);
      cnt = num(s.todayPaidCount) + num(s.todayRefundCount);
      line = '今日净收 = 收款 − 退款申请';
    }
    var t = el('revTotal');
    if (t) t.textContent = F.money(total);
    var lb = el('revLabel');
    if (lb) lb.textContent = line;
    var c = el('revCnt');
    if (c) {
      var plat = s.todayByPlatform || {}, parts = [], k;
      for (k in plat) if (plat.hasOwnProperty(k)) {
        parts.push(CHANNEL[k] || k + ' ' + F.money0(plat[k].amount).replace('¥', ''));
      }
      c.textContent = '今日 ' + cnt + ' 笔' + (parts.length ? ' · ' + parts.join(' / ') : '') +
        ' · 累计已收 ' + F.money0(s.paidTotal) + '（' + num(s.paidCount) + ' 笔）';
    }
  }

  /* ---------- 明细行 ---------- */

  function rowHtml(x) {
    var kind = (KIND[x.kind] || {}).cn || x.kind;
    var kindCls = (KIND[x.kind] || {}).cls || 'ghost';
    var meta = [];
    if (x.orderNo) meta.push('单 ' + x.orderNo);
    if (x.phone) meta.push(x.phone);
    if (x.at) meta.push(F.ago(String(x.at).replace('T', ' ').slice(0, 19)));
    var amt = F.money(x.amount);
    // 整行可点 → 顾客消费明细（2026-11-09 第 2 批 s-revcust）。
    // cid 是后端回的手机号原文（没手机号的单是 NOPHONE 桶），只在壳里当跳转参数，
    // 页面上显示的仍是上面的 customer 姓名与脱敏 phone。
    var cid = x.cid || 'NOPHONE';
    return '<div class="revrow" data-go="revcust" data-cid="' + esc(cid) + '" style="cursor:pointer">' +
      '<div class="rr1"><span class="who">' + esc(x.customer || '未留姓名') + '</span>' +
      '<span class="amt mono" style="color:' + (x.kind === 'REFUND' ? 'var(--seal)' : 'var(--ink)') + '">' +
      (amt === null ? '—' : (x.kind === 'REFUND' ? '−' : '') + amt.replace('¥', '')) + '</span></div>' +
      '<div class="rr2"><span class="tag ' + kindCls + '"><i></i>' + esc(kind) + '</span>' +
      '<span class="tag ' + stCls(x.status) + '"><i></i>' + esc(stCn(x.status)) + '</span>' +
      '<span class="meta">' + esc(CHANNEL[x.platform] || x.platform || '—') + '</span>' +
      '<span class="meta mono">' + esc(meta.join(' · ')) + '</span></div>' +
      (x.desc ? '<div style="font-size:10.5px;color:var(--sub);margin-top:3px;line-height:1.5">' +
        esc(x.desc) + '</div>' : '') +
      '</div>';
  }

  function renderList() {
    var box = el('revList');
    var n = el('revN');
    if (!box) return;
    var d = RV.data || {};
    if (n) n.textContent = d.total ? (d.total + ' 笔') : '';
    if (RV.err) {
      box.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '明细没拉到<br><span style="font-size:11px">可能是网络问题，也可能是当前账号无权查看财务（限店长/管理员）</span>' +
        '<div style="margin-top:12px"><button class="btn sm ghost" data-rvact="reload">重试</button></div></div>';
      return;
    }
    if (RV.loading && !RV.rows.length) {
      box.innerHTML = '<div class="block" style="text-align:center;padding:26px 14px;font-size:12px;color:var(--sub)">正在拉营收明细…</div>';
      return;
    }
    if (!RV.rows.length) {
      box.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '这段时间没有' + (RV.src === 'REFUND' ? '退款申请' : (RV.src === 'PAY' ? '收款记录' : '营收记录')) +
        '<br><span style="font-size:11px">换一个来源看看，或到电脑端查历史流水</span></div>';
      return;
    }
    var html = RV.rows.map(rowHtml).join('');
    if (RV.rows.length < num((RV.data || {}).total)) {
      html += '<div style="text-align:center;margin:12px 0 4px">' +
        '<button class="btn sm ghost" data-rvact="more">加载更多（已 ' + RV.rows.length + ' / ' +
        num(RV.data.total) + '）</button></div>';
    }
    box.innerHTML = html;
  }

  function renderSrc() {
    var bar = el('revSrc');
    if (!bar) return;
    var bs = bar.querySelectorAll('button[data-src]');
    for (var i = 0; i < bs.length; i++) {
      var on = bs[i].getAttribute('data-src') === RV.src;
      if (on) bs[i].classList.add('on'); else bs[i].classList.remove('on');
    }
  }

  function renderNote() {
    var note = el('revNote');
    if (!note) return;
    note.innerHTML = '<div class="hh"><b>退费的真实链路</b><span class="tag ghost"><i></i>App 只发起</span></div>' +
      '<p>点一笔退款，App 只生成<b>退款申请</b>，钱不会当场退：后台「交易管理 → 退款管理」按' +
      '<code>ONLY_REFUND / RETURN_REFUND</code> 审核，审核通过才走退款。<br>' +
      '收款取 <code>lc_payment_record</code> 已收款、退款取 <code>lc_store_refund</code> 全部状态的申请金额，' +
      '与「财务概览」「财务对账」同一口径。归期按实际发生时间，不按订单创建时间。<br>' +
      '<b>点任意一行</b>可以看这笔钱属于哪位顾客；同一个人的多笔会合到一页。' +
      '<b>这屏只读</b>，限店长/管理员可见。</p>';
  }

  function load(more) {
    if (RV.loading) return;
    RV.loading = true;
    RV.err = false;
    if (!more) { RV.page = 1; RV.rows = []; }
    renderHead();
    renderList();
    AppApi.financeRevenue(RV.src, RV.page, RV.size).then(function (r) {
      RV.loading = false;
      if (!r || !r.success) {
        RV.err = true;
        renderList();
        toast((r && r.message) || '营收明细没拉到');
        return;
      }
      RV.data = r;
      var add = r.list || [];
      RV.rows = more ? RV.rows.concat(add) : add;
      renderHead();
      renderSrc();
      renderList();
    }).catch(function () {
      RV.loading = false;
      RV.err = true;
      renderList();
      toast('营收明细没拉到，检查网络');
    });
  }

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var src = t.closest('#s-revdetail #revSrc button[data-src]');
    if (src) {
      e.preventDefault();
      var v = src.getAttribute('data-src');
      if (v && v !== RV.src) { RV.src = v; load(false); }
      return;
    }
    var more = t.closest('#s-revdetail [data-rvact="more"]');
    if (more) { e.preventDefault(); RV.page = RV.page + 1; load(true); return; }
    var rl = t.closest('#s-revdetail [data-rvact="reload"]');
    if (rl) { e.preventDefault(); load(false); }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'revdetail') return;
    renderNote();
    if (RV.data === null && !RV.err) load(false); else { renderHead(); renderSrc(); renderList(); }
  });

  /* 深链直接落在 #s-revdetail（screen:enter 在脚本加载前已广播）→ 补一次 */
  var scr = el('s-revdetail');
  if (scr && scr.classList && scr.classList.contains('on')) {
    renderNote();
    if (RV.data === null && !RV.err) load(false); else { renderHead(); renderSrc(); renderList(); }
  }
})();
