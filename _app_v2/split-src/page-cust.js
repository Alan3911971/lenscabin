/**
 * 顾客消费明细（s-revcust）+ 消费凭证（s-recdetail）—— 第 2 批第 10/11 屏
 * 2026-11-09 接真数据，接口 MerchantAppCustomerController（/merchant/api/app/customers*）
 *
 * ═══════════════════════════════════════════════════════════════════════════
 * 口径（写之前在生产库核过，别照抄预览稿）
 *
 * ① **归因键是手机号，不是 member_id**。
 *    生产实测：13851918986 这个手机号同时挂在 4 个 member_id 上
 *    （32 主账号 28 单 / 0 散客 6 单 / 1 测试单 / 34 1 单）。按 member_id 聚合会把
 *    同一个人拆成 4 行，店长第一眼就会认定「数据错了」。店长认的是人，人是手机号。
 *    member_id 只用来取会员等级做标签。
 *
 * ② **无手机号的订单不丢弃**。它们聚成一条 cid=NOPHONE，显示「未留联系方式」。
 *    丢掉会让「顾客合计」对不上营收明细的累计收款 —— 对不上比不好看严重。
 *
 * ③ **金额与状态口径与财务概览同源**（规矩 309）：lc_spectacle_order.total_amount +
 *    status IN (PAID, COMPLETED, SHIPPED)。不用 actual_pay_amount —— 它在
 *    PENDING_PROCESS 单上只有 200 而 total 是 3,575（是定金不是货款）。
 *    退款按 lc_store_refund **全部状态**求和（申请口径），与财务对账页一致。
 *
 * ④ **预览稿的三个东西砍掉了**：顶部「导出」（没有导出接口）、凭证页的「打印小票」
 *    （没有打印接口）、「发起退费」（App 只做申请，退费在电脑端退款管理）。
 *    留个点不动的按钮比没有更糟。
 * ═══════════════════════════════════════════════════════════════════════════
 */

/* ══════════════════════════════════════════════════════════════════════════
 * 一、顾客消费明细 s-revcust —— 两种状态共用一个屏
 *
 *   · 不带 cid 进来（从「全部功能」目录点）：**本店顾客列表**，按消费额降序
 *   · 带 cid 进来（列表点一行）：**单个顾客的明细**（汇总 + 支付方式 + 流水）
 *
 * 为什么不做成两个屏：预览稿设计里这屏本来就是「某个人的明细」，列表态是
 * 我加的入口 —— 没有入口的屏等于没上线（目录能点进去但只能看到空壳）。
 * 两种态共用一个屏，是因为壳的 activate() 对同一屏重新广播 screen:enter 时
 * 会带新 params，用 params.cid 有无来切态最省事，也天然支持深链
 * （#s-revcust&cid=13851918986 直接落到某个人）。
 * ══════════════════════════════════════════════════════════════════════════ */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var C = {
    mode: 'list',          // list | detail
    cid: null,
    page: 1,
    size: 20,
    list: null,            // 列表态数据（含 summary）
    rows: [],              // 列表态已加载行（分页累加）
    detail: null,          // 明细态数据
    err: false,
    dErr: false,
    loading: false,
    dLoading: false
  };

  function el(id) { return document.getElementById(id); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function num(v) { var n = Number(v); return isNaN(n) ? 0 : n; }

  /** 后端时间形如 2026-09-03 12:00:00.0 —— 只留到日/时分 */
  function dayOf(v) {
    if (!v) return '';
    var s = String(v).replace('T', ' ').slice(0, 10);
    return s.slice(5);           // 09-03
  }

  var PAY_CN = {
    WECHAT: '微信', ALIPAY: '支付宝', CASH: '现金', CARD: '刷卡',
    UNKNOWN: '未记方式'
  };
  var LEVEL_CN = {
    NORMAL: '普通会员', SILVER: '银卡', GOLD: '金卡',
    VIP: 'VIP', DIAMOND: '钻石'
  };
  var RST = {
    PAID: { cn: '已付', cls: 'jade' },
    COMPLETED: { cn: '已完成', cls: 'jade' },
    SHIPPED: { cn: '已发货', cls: 'jade' },
    SUBMITTED: { cn: '已提交', cls: 'amber' },
    APPROVED: { cn: '已审核', cls: 'jade' },
    RETURN_SHIPPED: { cn: '已寄回', cls: 'amber' },
    REJECTED: { cn: '已驳回', cls: 'seal' }
  };
  function stCn(s) { return (RST[s] || {}).cn || s || '—'; }
  function stCls(s) { return (RST[s] || {}).cls || 'ghost'; }
  function lvCn(v) { return LEVEL_CN[v] || v || ''; }

  /* ───────────── 列表态 ───────────── */

  function renderListHead(s) {
    var box = el('rcHead');
    if (!box) return;
    s = s || {};
    box.innerHTML =
      '<div class="block" style="background:var(--ink);color:var(--paper);border-color:var(--ink)">' +
        '<div style="font-size:11.5px;color:rgba(244,241,233,.6)">本店顾客 · ' +
          num(s.customers) + ' 人 · ' + num(s.orders) + ' 单</div>' +
        '<div style="display:flex;align-items:baseline;gap:10px;margin:3px 0 3px">' +
          '<div style="font-family:var(--mono);font-size:30px;font-weight:600">' +
            F.money0(s.amount) + '</div>' +
          '<div style="font-size:11px;color:rgba(244,241,233,.66)">消费合计</div>' +
        '</div>' +
        '<div style="font-family:var(--mono);font-size:11px;color:rgba(244,241,233,.62)">' +
          '退款 ' + num(s.refundCount) + ' 笔 ' + F.money0(s.refund).replace('¥', '') +
          ' · 净额 ' + F.money0(s.net).replace('¥', '') + '</div>' +
      '</div>';
  }

  function custRow(x) {
    var nm = x.name ? esc(x.name) : (x.cid === 'NOPHONE' ? '未留联系方式' : '未记姓名');
    var sub = [];
    if (x.phone) sub.push(x.phone); else sub.push('无手机号');
    sub.push(num(x.orders) + ' 单');
    if (num(x.refundCount) > 0) sub.push('退款 ' + num(x.refundCount) + ' 笔');
    if (x.lastAt) sub.push('最近 ' + dayOf(x.lastAt));
    var lv = lvCn(x.memberLevel);
    return '<div class="revrow" data-go="revcust" data-cid="' + esc(x.cid) + '" style="cursor:pointer">' +
      '<div class="rr1"><span class="who">' + nm + ' <i class="wch">›</i></span>' +
      '<span class="amt mono">' + F.money0(x.amount).replace('¥', '') + '</span></div>' +
      '<div class="rr2">' +
      (lv ? '<span class="tag jade"><i></i>' + esc(lv) + '</span>' : '') +
      '<span class="meta mono">' + esc(sub.join(' · ')) + '</span></div>' +
      '</div>';
  }

  function renderList() {
    var box = el('rcList');
    var n = el('rcN');
    var t = el('rcListT');
    var grp = el('rcPayGrp');
    var pay = el('rcPay');
    var crumb = el('rcCrumb');
    if (crumb) crumb.innerHTML = '';
    if (grp) grp.style.display = 'none';
    if (pay) { pay.style.display = 'none'; pay.innerHTML = ''; }
    if (t) t.textContent = '顾客';
    if (!box) return;
    if (n) n.textContent = C.list && C.list.total ? (C.list.total + ' 人') : '';

    if (C.err) {
      box.innerHTML = errBlock('顾客列表没拉到', 'reload');
      return;
    }
    if (C.loading && !C.rows.length) {
      box.innerHTML = loadingBlock('正在拉顾客列表…');
      return;
    }
    if (!C.rows.length) {
      box.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;' +
        'font-size:12px;color:var(--sub)">本店还没有成交过的顾客' +
        '<br><span style="font-size:11px">开单时填了手机号或选了会员，这里就会有记录</span></div>';
      return;
    }
    var html = C.rows.map(custRow).join('');
    if (C.rows.length < num((C.list || {}).total)) {
      html += '<div style="text-align:center;margin:12px 0 4px">' +
        '<button class="btn sm ghost" data-rcact="more">加载更多（已 ' + C.rows.length + ' / ' +
        num(C.list.total) + '）</button></div>';
    }
    box.innerHTML = html;
  }

  /* ───────────── 明细态 ───────────── */

  function renderDetailHead(h) {
    var box = el('rcHead');
    if (!box) return;
    h = h || {};
    var nm = h.name ? esc(h.name) : (h.cid === 'NOPHONE' ? '未留联系方式' : '未记姓名');
    var lv = lvCn(h.memberLevel);
    var sub = [];
    if (h.phone) sub.push(h.phone);
    if (h.firstAt) sub.push('首次 ' + dayOf(h.firstAt));
    if (h.lastAt) sub.push('最近 ' + dayOf(h.lastAt));
    box.innerHTML =
      '<div class="block" style="background:var(--ink);color:var(--paper);border-color:var(--ink)">' +
        '<div style="font-size:14.5px;font-weight:650">' + nm +
          (lv ? ' <span class="tag jade" style="margin-left:4px"><i></i>' + esc(lv) + '</span>' : '') +
        '</div>' +
        '<div style="font-size:11px;color:rgba(244,241,233,.62);margin-top:2px">' +
          esc(sub.join(' · ') || '—') + '</div>' +
        '<div style="font-family:var(--mono);font-size:28px;font-weight:600;margin:8px 0 2px">' +
          F.money0(h.amount) + '</div>' +
        '<div style="font-size:11px;color:rgba(244,241,233,.62)">' +
          num(h.orders) + ' 单消费' +
          (num(h.refundCount) > 0
            ? ' · 退款 ' + num(h.refundCount) + ' 笔 ' + F.money0(h.refund).replace('¥', '') +
              ' · 净 ' + F.money0(h.net).replace('¥', '')
            : ' · 无退款') +
        '</div>' +
      '</div>';
  }

  function renderDetailPay(byPay) {
    var box = el('rcPay');
    var grp = el('rcPayGrp');
    if (!box) return;
    var keys = [], k;
    for (k in (byPay || {})) if (byPay.hasOwnProperty(k)) keys.push(k);
    if (!keys.length) {
      if (grp) grp.style.display = 'none';
      box.style.display = 'none';
      box.innerHTML = '';
      return;
    }
    keys.sort(function (a, b) { return num(byPay[b].amount) - num(byPay[a].amount); });
    if (grp) {
      grp.style.display = '';
      var em = el('rcPayEm');
      if (em) em.textContent = '按笔数';
    }
    box.className = 'ledger';
    box.style.display = 'grid';
    // 列数：≤3 类按数量铺，≥4 类用 2×2。
    // 为什么不是「最多 3 列」：4 类时 3 列会剩一个孤格挂在第二行左边，比 2×2 更难看；
    // 为什么不是 4 列：4 列每格约 90px，¥6820.03 这种六位数加上「微信 18 笔」撑破屏
    // （本地截图复现过最右一格被切）。
    // ⚠️ 必须用 minmax(0,1fr) 而不是 1fr —— 1fr 的隐式 min-width 是 auto，
    //    等宽数字会顶住列宽，列再多也照样溢出。
    var cols = keys.length >= 4 ? 2 : keys.length;
    box.style.gridTemplateColumns = 'repeat(' + cols + ', minmax(0, 1fr))';
    box.innerHTML = keys.map(function (key) {
      var one = byPay[key] || {};
      return '<div><div class="n">' + F.money0(one.amount).replace('¥', '') + '</div>' +
        '<div class="l">' + esc(PAY_CN[key] || key) + ' ' + num(one.count) + ' 笔</div></div>';
    }).join('');
  }

  function flowRow(x) {
    var isRefund = x.kind === 'REFUND';
    var amt = F.money(x.amount);
    var who = x.item ? esc(x.item) : (isRefund ? '退款申请' : '订单');
    var meta = [];
    if (x.orderNo) meta.push('单 ' + x.orderNo);
    if (x.platform) meta.push(PAY_CN[x.platform] || x.platform);
    if (x.at) meta.push(dayOf(x.at));
    if (x.staff) meta.push(x.staff);
    return '<div class="revrow" data-go="recdetail" data-cid="' + esc(C.cid || '') +
      '" data-kind="' + esc(x.kind) + '" data-rid="' + esc(x.id) + '" style="cursor:pointer">' +
      '<div class="rr1"><span class="who">' + who + ' <i class="wch">›</i></span>' +
      '<span class="amt mono" style="color:' + (isRefund ? 'var(--seal)' : 'var(--ink)') + '">' +
      (amt === null ? '—' : (isRefund ? '−' : '') + amt.replace('¥', '')) + '</span></div>' +
      '<div class="rr2"><span class="tag ' + (isRefund ? 'seal' : 'jade') + '"><i></i>' +
      (isRefund ? '退款' : '开单') + '</span>' +
      '<span class="tag ' + stCls(x.status) + '"><i></i>' + esc(stCn(x.status)) + '</span>' +
      '<span class="meta mono">' + esc(meta.join(' · ')) + '</span></div></div>';
  }

  function renderDetail() {
    var d = C.detail;
    var box = el('rcList');
    var n = el('rcN');
    var t = el('rcListT');
    var crumb = el('rcCrumb');
    if (crumb) {
      crumb.innerHTML = '<button class="btn sm ghost" data-go="revcust" ' +
        'style="margin:0 0 8px">‹ 全部顾客</button>';
    }
    if (t) t.textContent = '消费明细';
    if (!box) return;
    if (C.dErr) {
      renderDetailHead(null);
      box.innerHTML = errBlock('这位顾客的明细没拉到', 'dreload');
      if (n) n.textContent = '';
      return;
    }
    if (C.dLoading && !d) {
      renderDetailHead(null);
      box.innerHTML = loadingBlock('正在拉消费明细…');
      if (n) n.textContent = '';
      return;
    }
    if (!d) return;
    renderDetailHead(d.head);
    renderDetailPay(d.byPay);
    var list = d.list || [];
    if (n) n.textContent = list.length ? (list.length + ' 笔') : '';
    if (!list.length) {
      box.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;' +
        'font-size:12px;color:var(--sub)">这个顾客还没有成交记录</div>';
      return;
    }
    var html = list.map(flowRow).join('');
    if (list.length >= 200) {
      html += '<div style="text-align:center;margin:12px 0 4px;font-size:11px;color:var(--sub)">' +
        '只显示最近 200 笔，更早的到电脑端查</div>';
    }
    box.innerHTML = html;
  }

  /* ───────────── 公共块 ───────────── */

  function errBlock(msg, act) {
    return '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
      esc(msg) + '<br><span style="font-size:11px">可能是网络问题，也可能是当前账号无权查看' +
      '（限店长/管理员）</span>' +
      '<div style="margin-top:12px"><button class="btn sm ghost" data-rcact="' + act + '">重试</button></div></div>';
  }
  function loadingBlock(msg) {
    return '<div class="block" style="text-align:center;padding:26px 14px;font-size:12px;color:var(--sub)">' +
      esc(msg) + '</div>';
  }

  function renderNote() {
    var note = el('rcNote');
    if (!note) return;
    note.innerHTML =
      '<div class="hh"><b>按人归因，不按账号</b><span class="tag ghost"><i></i>只读</span></div>' +
      '<p>同一个人可能有多个账号（小程序 / 线上商城 / 门店会员），这里<b>按手机号把人合成一个</b>，' +
      '否则同一位顾客会被拆成好几行。<br>' +
      '消费额取门店开单的<b>订单金额</b>（含已付/已完成/已发货），退款取退款台账' +
      '<b>全部状态的申请金额</b>（未审核的也在里面），与「财务概览」「财务对账」同一口径。<br>' +
      '没填手机号也没选会员的单会归到「未留联系方式」—— 不隐藏，否则顾客合计和收款合计对不上。' +
      '<b>这屏只读</b>，退费与改单都在电脑端。</p>';
  }

  /* ───────────── 数据 ───────────── */

  function loadList(more) {
    if (C.loading) return;
    C.loading = true;
    C.err = false;
    if (!more) { C.page = 1; C.rows = []; }
    renderList();
    AppApi.customerList('', C.page, C.size).then(function (r) {
      C.loading = false;
      if (!r || !r.success) {
        C.err = true;
        renderList();
        toast((r && r.message) || '顾客列表没拉到');
        return;
      }
      C.list = r;
      var add = r.list || [];
      C.rows = more ? C.rows.concat(add) : add;
      renderListHead(r.summary);
      renderList();
    }).catch(function () {
      C.loading = false;
      C.err = true;
      renderList();
      toast('顾客列表没拉到，检查网络');
    });
  }

  function loadDetail() {
    if (C.dLoading) return;
    C.dLoading = true;
    C.dErr = false;
    renderDetail();
    AppApi.customerDetail(C.cid).then(function (r) {
      C.dLoading = false;
      if (!r || !r.success) {
        C.dErr = true;
        renderDetail();
        toast((r && r.message) || '明细没拉到');
        return;
      }
      C.detail = r;
      renderDetail();
    }).catch(function () {
      C.dLoading = false;
      C.dErr = true;
      renderDetail();
      toast('明细没拉到，检查网络');
    });
  }

  function enter(params) {
    var cid = params && params.cid;
    if (cid) {
      C.mode = 'detail';
      if (cid !== C.cid) { C.cid = cid; C.detail = null; C.dErr = false; loadDetail(); }
      else if (C.detail) renderDetail(); else if (!C.dErr) loadDetail();
      return;
    }
    C.mode = 'list';
    C.cid = null;
    C.detail = null;
    if (C.list === null && !C.err) loadList(false);
    else { renderListHead(C.list && C.list.summary); renderList(); }
  }

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var more = t.closest('#s-revcust [data-rcact="more"]');
    if (more) { e.preventDefault(); C.page = C.page + 1; loadList(true); return; }
    var rl = t.closest('#s-revcust [data-rcact="reload"]');
    if (rl) { e.preventDefault(); loadList(false); return; }
    var dr = t.closest('#s-revcust [data-rcact="dreload"]');
    if (dr) { e.preventDefault(); loadDetail(); }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'revcust') return;
    renderNote();
    enter(e.detail.params);
  });

  /* 深链直接落在 #s-revcust（screen:enter 在脚本加载前已广播）→ 补一次 */
  var scr = el('s-revcust');
  if (scr && scr.classList && scr.classList.contains('on')) {
    renderNote();
    enter(window.__screenParams || {});
  }
})();

/* ══════════════════════════════════════════════════════════════════════════
 * 二、消费凭证 s-recdetail —— 一笔订单或一笔退款
 *
 * 这三条刻意不做：
 *   · 「打印小票」：没有打印接口（PC 的打印走本地打印机，App 调不到）；
 *   · 「发起退费」：App 的退款申请入口在「营收明细」的退款流程里，这屏是凭证查看，
 *     两个地方都能发起退款会让人重复提交；
 *   · 「看这位顾客」保留 —— 它是唯一能从这里回到顾客明细的路，且只是导航不写数据。
 * ══════════════════════════════════════════════════════════════════════════ */
(function () {
  'use strict';
  if (!AppToken.get()) return;
  var F = AppFmt;

  var R = { kind: null, id: null, data: null, err: false, loading: false };

  function el(id) { return document.getElementById(id); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function num(v) { var n = Number(v); return isNaN(n) ? 0 : n; }

  var PAY_CN = {
    WECHAT: '微信', ALIPAY: '支付宝', CASH: '现金', CARD: '刷卡', UNKNOWN: '未记方式'
  };
  var RST = {
    PAID: { cn: '已付', cls: 'jade' },
    COMPLETED: { cn: '已完成', cls: 'jade' },
    SHIPPED: { cn: '已发货', cls: 'jade' },
    SUBMITTED: { cn: '已提交 · 待审核', cls: 'amber' },
    APPROVED: { cn: '已审核', cls: 'jade' },
    RETURN_SHIPPED: { cn: '已寄回', cls: 'amber' },
    REJECTED: { cn: '已驳回', cls: 'seal' }
  };
  var RTY = { RETURN: '退货退款', EXCHANGE: '换货', REFUND: '仅退款' };

  function dt(v) {
    if (!v) return '—';
    return String(v).replace('T', ' ').slice(0, 16);
  }
  function kv(k, v, mono) {
    return '<div class="kv"><span class="k">' + esc(k) + '</span>' +
      '<span class="v' + (mono ? ' mono' : '') + '">' + v + '</span></div>';
  }

  function render() {
    var head = el('rdHead');
    var body = el('rdBody');
    var acts = el('rdActs');
    if (acts) acts.innerHTML = '';
    if (!head || !body) return;

    if (R.err) {
      head.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;' +
        'color:var(--sub)">凭证没拉到<br><span style="font-size:11px">可能是网络问题，' +
        '也可能这笔不属于当前门店</span><div style="margin-top:12px">' +
        '<button class="btn sm ghost" data-rdact="reload">重试</button></div></div>';
      body.innerHTML = '';
      return;
    }
    if (R.loading && !R.data) {
      head.innerHTML = '<div class="block" style="text-align:center;padding:26px 14px;font-size:12px;' +
        'color:var(--sub)">正在拉凭证…</div>';
      body.innerHTML = '';
      return;
    }
    if (!R.data) {
      head.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;' +
        'color:var(--sub)">没有指定凭证<br><span style="font-size:11px">' +
        '从「顾客消费明细」点一笔进来</span></div>';
      body.innerHTML = '';
      return;
    }

    var d = R.data;
    var h = d.head || {};
    var isRefund = d.kind === 'REFUND';
    var st = RST[h.status] || { cn: h.status || '—', cls: 'ghost' };
    var amt = F.money(h.amount);

    head.innerHTML =
      '<div class="block" style="background:var(--ink);color:var(--paper);border-color:var(--ink)">' +
        '<div style="font-size:11.5px;color:rgba(244,241,233,.62)">' +
          (isRefund ? '退款凭证' : '消费凭证') + ' · ' + esc(st.cn) + '</div>' +
        '<div style="font-family:var(--mono);font-size:30px;font-weight:600;margin:3px 0 4px">' +
          (amt === null ? '—' : (isRefund ? '−' : '') + amt.replace('¥', '')) + '</div>' +
        '<div style="font-size:11px;color:rgba(244,241,233,.62)">' +
          esc(isRefund ? (RTY[h.refundType] || h.refundType || '退款') +
            (h.afterSaleType ? ' · ' + h.afterSaleType : '')
            : (h.customer || '未记姓名')) + '</div>' +
      '</div>';

    // 退款凭证不能显示「单号 = 订单号」：lc_store_refund 自身没有业务单号，
    // 后端 join 出来的 orderNo 就是原单号，两行显示同一个值是重复且误导
    // （本地截图第一版就是这样：单号与原单号一模一样）。退款这边显示「退款单 #id」。
    var html = '<div class="grp"><b>凭证</b><em>逐笔可查</em></div>' +
      '<div class="block" style="padding:6px 14px">' +
      (isRefund
        ? kv('退款单', '#' + esc(R.id), true)
        : kv('单号', esc(h.orderNo || '—'), true)) +
      kv('时间', esc(dt(h.at)), true) +
      kv('顾客', esc(h.customer || '未记姓名') +
        (h.phone ? ' <span class="mono" style="color:var(--sub-2)">' + esc(h.phone) + '</span>' : '')) +
      kv(isRefund ? '退款渠道' : '收款方式',
        '<b>' + esc(PAY_CN[h.platform] || h.platform || '—') + '</b>') +
      (h.staff ? kv('经手', esc(h.staff)) : '') +
      (h.channel ? kv('渠道', esc(h.channel)) : '') +
      '</div>';

    if (isRefund) {
      if (h.reason) {
        html += '<div class="grp"><b>退款原因</b><em>顾客填写</em></div>' +
          '<div class="block" style="padding:10px 14px;font-size:12px;line-height:1.6">' +
          esc(h.reason) + '</div>';
      }
      html += '<div class="grp"><b>原单</b><em>这笔钱退自哪一单</em></div>' +
        '<div class="block" style="padding:6px 14px">' +
        kv('原单号', esc(h.orderNo || '—'), true) +
        kv('原单金额', h.orderAmount == null ? '—' : (F.money0(h.orderAmount).replace('¥', '')), true) +
        kv('原单方式', esc(PAY_CN[h.orderPay] || h.orderPay || '—')) +
        (h.orderStaff ? kv('原单经手', esc(h.orderStaff)) : '') +
        '</div>';
    } else {
      var items = d.items || [];
      var rows = '';
      for (var i = 0; i < items.length; i++) {
        var it = items[i] || {};
        var p = F.money(it.price);
        if (!it.name && p === null) continue;          // 加工费为空时不占一行
        // 没有名称的项（加工费）不要补「—」占位：占位符紧挨金额会读成负号
        // （本地截图里显示成「加工费 — 20.00」，看着像减了 20 块）
        rows += kv(it.label || '',
          (it.name ? esc(it.name) + ' ' : '') +
          (p === null ? '' : '<span class="mono">' + p.replace('¥', '') + '</span>'), false);
      }
      html += '<div class="grp"><b>明细</b><em>本单</em></div>' +
        '<div class="block" style="padding:6px 14px">' +
        (rows || kv('明细', '未记组件', false)) +
        (num(d.discount) > 0
          ? kv('优惠', '<b style="color:var(--seal)">−' +
            F.money0(d.discount).replace('¥', '') + '</b>')
          : '') +
        kv('合计', '<b class="mono">' + (F.money(d.total) === null ? '—'
          : F.money(d.total).replace('¥', '')) + '</b>', false) +
        '</div>';
    }

    html += '<div class="gap"><div class="hh"><b>口径</b><span class="tag ghost"><i></i>只读</span></div>' +
      '<p>这是消费凭证，不是订单编辑页：金额、抵扣、收款方式都从这笔交易<b>原样读出来</b>，' +
      'App 不改任何字段。<br>' +
      '退款只代表<b>申请已提交</b>，钱是否真退出去要看审核状态与退款渠道，' +
      '审核与打款都在电脑端「交易管理 → 退款管理」。</p></div>';

    body.innerHTML = html;

    if (acts && d.cid) {
      acts.innerHTML = '<button class="btn" data-go="revcust" data-cid="' +
        esc(d.cid) + '">看这位顾客</button>';
    }
  }

  function load() {
    if (!R.kind || !R.id) { render(); return; }
    if (R.loading) return;
    R.loading = true;
    R.err = false;
    render();
    AppApi.customerReceipt(R.kind, R.id).then(function (r) {
      R.loading = false;
      if (!r || !r.success) {
        R.err = true;
        render();
        toast((r && r.message) || '凭证没拉到');
        return;
      }
      R.data = r;
      render();
    }).catch(function () {
      R.loading = false;
      R.err = true;
      render();
      toast('凭证没拉到，检查网络');
    });
  }

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var rl = t.closest('#s-recdetail [data-rdact="reload"]');
    if (rl) { e.preventDefault(); load(); }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'recdetail') return;
    var p = e.detail.params || {};
    var kind = p.kind || null;
    var id = p.rid || null;
    if (!kind || !id) { R.kind = null; R.id = null; R.data = null; R.err = false; render(); return; }
    if (R.kind === kind && String(R.id) === String(id) && R.data) { render(); return; }
    R.kind = kind;
    R.id = id;
    R.data = null;
    load();
  });

  var scr = el('s-recdetail');
  if (scr && scr.classList && scr.classList.contains('on')) {
    var p0 = window.__screenParams || {};
    if (p0.kind && p0.rid) { R.kind = p0.kind; R.id = p0.rid; load(); } else render();
  }
})();
