/* split-src/page-fin.js —— 收款流水（s-paylist）接真数据（第 2 批第 3 屏，2026-11-09）
 *
 * 数据源：GET /merchant/api/app/payments?status=&page=&size=（本轮新增）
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
