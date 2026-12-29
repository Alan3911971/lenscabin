/**
 * 经营首页（s-biz）—— 第 2 批第 13 屏，2026-11-09 接真数据
 *
 * ═══════════════════════════════════════════════════════════════════════════
 * 为什么这一屏最该接：它是 biz 页的**默认屏**，店长点底栏「经营」第一眼看到的就是它。
 * 拆页之前它是预览稿硬编码：¥8,420 / 今日 63 单 / 2,140 位会员 / 待结 ¥880 /
 * 今日 41 人 / 2 笔待审 / 对账差异 1 笔 ¥0.01 / GEO 巡检差 1 次 预计 ¥0.9。
 * 其中「对账差异」和「GEO 巡检」两条连数据源都不存在（平台账单 T+1 未接入、
 * GEO 是 API 采样值不承诺次数与费用），比单纯的数字过期更危险 —— 会让人以为
 * 系统已经算过一笔账。
 *
 * **零新增后端接口**：四个接口全部已上线，本屏只是消费方。
 *   · GET /merchant/api/app/todo                     → 四组待办计数（全角色）
 *   · GET /merchant/api/app/fission/withdraws       → 提现待打款（全角色）
 *   · GET /merchant/api/app/board/stats             → 经营 KPI（**限 MANAGER**）
 *   · GET /merchant/api/app/my                      → 身份（用于说明文案）
 *
 * 三条硬约束（沿用 page-home.js 铁律 + 规矩 295/297/302/309）：
 *   ① **不造数**：接口取不到的指标一律「—」并写明原因，绝不补 0 或留预览稿数字；
 *   ② **同源**：经营分析入口的「今日交易额 / 今日订单数」直接取 board/stats 的 kpi，
 *      与点进去的 s-bizana 是**同一个 Map**，两处数字必然一致，不存在第二套口径；
 *   ③ **服务端裁决状态**：board/stats 限店长，导购进默认屏会拿到 403/失败。
 *      这里不自己按 role 字符串猜权限（role 写法有历史差异，猜错会把店长也挡掉），
 *      一律以接口返回的 success 为准，静默降级成「店长可见」，不弹错误 toast ——
 *      导购每次进经营页都弹一个「加载失败」是最没必要的惊吓。
 *
 * 预览稿里被删除的假数据，在页脚逐条写明原因（不能静默删掉让人以为功能没了）。
 * ═══════════════════════════════════════════════════════════════════════════
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  function dash(v) { return (v === null || v === undefined || v === '') ? '—' : String(v); }
  function num(v) { var n = Number(v); return isFinite(n) ? n : 0; }

  /* 四组待办口径与工作台 page-home.js 的 SEGS 逐字一致（同一个 /todo 接口），
     两处数字必然对得上。seg 是 orders 屏的状态页签，点进去直接落在对应筛选。 */
  var SEGS = [
    { k: 'pendingDelivery', label: '待发货', seg: 'ship', ic: '发', tag: 'amber' },
    { k: 'readyPickup', label: '待取镜', seg: 'order', ic: '取', tag: 'jade' },
    { k: 'pendingProcess', label: '待加工', seg: 'process', ic: '加', tag: 'steel' },
    { k: 'refundReview', label: '退费待审', seg: 'refund', ic: '退', tag: 'seal' }
  ];

  var S = {
    loading: false,          // 整轮请求防重
    todo: null, todoErr: false,
    fis: null, fisErr: false,
    board: null,
    boardState: 'idle'       // idle | loading | ok | unavailable
  };

  function counts() { return (S.todo && S.todo.counts) || {}; }

  /** board kpi 的 [0] 是后端格式化好的字符串（已带 ¥ / 千分位），前端不要再格式化一次 */
  function kpi(name) {
    var d = S.board;
    if (!d || !d.kpi) return null;
    var v = d.kpi[name];
    return (v && v.length) ? v[0] : null;
  }

  // ------------------------------------------------------------------
  // 经营分析入口：今日交易额 / 今日订单数
  // ------------------------------------------------------------------
  function renderHead() {
    var a = el('bzAmt'), o = el('bzOrd');
    if (S.boardState === 'ok') {
      if (a) a.textContent = dash(kpi('今日交易额'));
      if (o) o.textContent = '今日 ' + dash(kpi('今日订单数')) + ' 单';
    } else if (S.boardState === 'loading') {
      if (a) a.textContent = '—';
      if (o) o.textContent = '读取中…';
    } else {
      if (a) a.textContent = '—';
      if (o) o.textContent = S.boardState === 'unavailable' ? '店长可见' : '今日 — 单';
    }
  }

  // ------------------------------------------------------------------
  // AI 常驻带（拆页后是空 div）：四格真待办
  // ------------------------------------------------------------------
  function renderAibar() {
    var box = el('aibar');
    if (!box) return;
    var c = counts(), h = '';
    /* 2026-12-01：原来固定把第 0 格刷成深蓝（待发货），0 件也高亮，
       而真正堆着 58 件的待加工是白底。改成取数量最大的那格；全 0 都不高亮。 */
    var maxI = -1, maxV = -1;
    for (var k0 = 0; k0 < SEGS.length; k0++) {
      var vv = S.todo ? c[SEGS[k0].k] : null;
      if (typeof vv === 'number' && vv > maxV) { maxV = vv; maxI = k0; }
    }
    for (var i = 0; i < SEGS.length; i++) {
      var s = SEGS[i];
      var v = S.todo ? c[s.k] : null;
      var n = (v === null || v === undefined) ? '—' : String(v);
      var pri = (i === maxI && maxV > 0) ? ' pri' : '';
      h += '<div class="g' + pri + '" data-go="orders" data-seg="' + s.seg + '">' +
        '<span class="n">' + esc(n) + '</span>' +
        '<span class="l">' + esc(s.label) + '</span></div>';
    }
    box.innerHTML = h;
  }

  // ------------------------------------------------------------------
  // 知遇会员六格：只有「分红待结 / 裂变新增 / 提现待审」有真数据源
  // ------------------------------------------------------------------
  function renderZy() {
    var sub = el('bzZySub');
    // 「297 入会」是预览稿写死的，去掉；「6 项后台管理」是功能项数，与 s-all 目录一致，保留
    if (sub) sub.textContent = '6 项后台管理';

    var mem = el('bzMem'), inn = el('bzIn'), div = el('bzDiv'),
      fis = el('bzFis'), wd = el('bzWd');

    // 顾客接口 /members 空关键词只回最近 20 条（后端硬截断，total=list.size()），
    // **不是全店总数** —— 拿它当「会员档案 N 位」会把 2,140 显示成 20，比留「—」更糟。
    if (mem) mem.textContent = '—';
    if (inn) inn.textContent = '—';

    if (div) {
      div.textContent = S.boardState === 'ok' ? dash(kpi('297分红待结')) : '—';
    }
    if (fis) {
      // ★ board 的「裂变新增」是**本月**新增，不是今日。预览稿写「今日 41 人」，
      //   照抄会把月度累计说成当天 —— 文案必须跟着口径改。
      var n = (S.boardState === 'ok') ? kpi('裂变新增') : null;
      fis.textContent = (n === null) ? '—' : ('本月 ' + n + ' 人');
    }
    if (wd) {
      var p = (S.fis && S.fis.pendingCount !== undefined) ? S.fis.pendingCount : null;
      wd.textContent = (p === null) ? '—' : (p + ' 笔待审');
    }
  }

  // ------------------------------------------------------------------
  // 今日需要你决定：只列真实待办，条数由数据算
  // ------------------------------------------------------------------
  function decideRows() {
    var rows = [], c = counts(), i, s, v;
    if (S.todo) {
      for (i = 0; i < SEGS.length; i++) {
        s = SEGS[i]; v = num(c[s.k]);
        if (v <= 0) continue;
        rows.push({
          html: '<button class="entry" data-go="orders" data-seg="' + s.seg + '">' +
            '<span class="ic ' + (s.tag === 'seal' ? 'seal' : '') + '">' + s.ic + '</span>' +
            '<span class="tx"><b>' + esc(s.label) + ' ' + v + ' 单</b>' +
            '<small>点进单据按状态筛选</small></span>' +
            '<span class="tag ' + s.tag + '"><i></i>待处理</span></button>'
        });
      }
    }
    // 提现审核（s-cash）是第 2 批未接屏，不能给一个跳进去是静态横幅的假入口；
    // 这里只呈现计数，并说明去哪处理（与工作台 fissionSection 的差别：那边给 data-go=cash）。
    var pend = (S.fis && S.fis.pendingCount !== undefined) ? num(S.fis.pendingCount) : 0;
    if (pend > 0) {
      rows.push({
        html: '<div class="entry"><span class="ic steel">提</span>' +
          '<span class="tx"><b>提现待打款 ' + pend + ' 笔</b>' +
          '<small>提现审核请用电脑端操作</small></span>' +
          '<span class="tag amber"><i></i>待处理</span></div>'
      });
    }
    // 内容待审：board kpi 口径是「待审 + 审核中」，在副标题里写明，不冒充「待我审」。
    var audit = (S.boardState === 'ok') ? num(kpi('待审核内容')) : 0;
    if (audit > 0) {
      rows.push({
        html: '<button class="entry" data-go="pipe">' +
          '<span class="ic">稿</span>' +
          '<span class="tx"><b>内容 ' + audit + ' 篇待发布</b>' +
          '<small>待审 + 审核中 · 数字员工流水线</small></span>' +
          '<span class="tag jade"><i></i>待发布</span></button>'
      });
    }
    return rows;
  }

  function renderDecide() {
    var box = el('bzDecide'), n = el('bzTodoN');
    if (!box) return;
    if (S.loading) {
      if (n) n.textContent = '—';
      box.innerHTML = '<div class="block" style="padding:14px;text-align:center;color:var(--sub);font-size:12px">正在读取待办…</div>';
      return;
    }
    var rows = decideRows(), h = '';
    for (var i = 0; i < rows.length; i++) h += rows[i].html;
    // ★ 分组计数与列表严格 1:1（有几条待办就写几）。
    //   早一版按工作台口径算「单数总和」，漏掉了内容待审条 —— 空态下会出现
    //   「今日需要你决定 0」下面却列着一条「内容 2 篇待发布」的自相矛盾（本地截图抓到）。
    //   单数信息已经在每条标题里写了，这里不需要再重复汇总一次。
    if (n) n.textContent = String(rows.length);
    if (!h) {
      h = '<div class="block" style="padding:16px 14px;text-align:center;color:var(--sub);font-size:12.5px">' +
        '现在没有需要你决定的事<br><span style="font-size:11px">新单、退款、提现会自动出现在这里</span></div>';
    }
    box.innerHTML = h;
  }

  // ------------------------------------------------------------------
  // 页脚：口径说明 + 被删掉的预览稿假数据逐条交代
  // ------------------------------------------------------------------
  function renderNote() {
    var box = el('bzNote');
    if (!box) return;
    var l = [];
    l.push('本页复用四个已有接口（未新增后端）：待办聚合 /todo、提现列表、经营大屏 /board/stats（店长权限）、身份 /my。');
    l.push('「今日交易额 / 今日订单数」与「经营分析」屏是同一个接口，两处必然一致。');
    l.push('「会员档案 / 入会会员」App 没有总数接口（顾客接口只给最近 20 条，不是全店总数），显示「—」；' +
      '「裂变新增」是本月口径，不是今日。');
    l.push('预览稿的「对账差异 1 笔 ¥0.01」已删：平台账单 T+1 未接入，不做差异比对；' +
      '「GEO 巡检差 1 次 · 预计 ¥0.9」已删：GEO 是 API 口径采样值，不承诺巡检次数与费用。');
    if (S.boardState === 'unavailable') {
      l.push('经营大屏指标当前不可读（店长权限或接口未返回），已按「—」显示，不影响待办。');
    }
    var h = '<div class="hh"><b>数据口径</b><span class="tag ghost"><i></i>' +
      esc(S.loading ? '读取中' : '照实') + '</span></div>';
    for (var i = 0; i < l.length; i++) {
      h += '<p style="margin:0 0 6px;font-size:10.5px;line-height:1.6;color:var(--sub)">' + esc(l[i]) + '</p>';
    }
    h += '<button class="btn" style="width:100%;margin-top:4px" data-bzact="reload">' +
      (S.loading ? '读取中…' : '重新读取') + '</button>';
    box.innerHTML = h;
  }

  function render() {
    renderHead();
    renderAibar();
    renderZy();
    renderDecide();
    renderNote();
  }

  // ------------------------------------------------------------------
  // 取数：四个请求彼此独立，任何一个挂了都不挡其它块
  // ------------------------------------------------------------------
  function load() {
    if (S.loading) return;
    S.loading = true;
    S.todo = null; S.todoErr = false;
    S.fis = null; S.fisErr = false;
    S.board = null; S.boardState = 'loading';
    render();

    var left = 4;
    function done() { left--; if (left <= 0) { S.loading = false; render(); } }

    AppApi.todo().then(function (r) {
      if (r && r.success) S.todo = r; else S.todoErr = true;
      done();
    }, function () { S.todoErr = true; done(); });

    AppApi.fissionWithdraws({ status: 'PENDING' }).then(function (r) {
      if (r && r.success) S.fis = r; else S.fisErr = true;
      done();
    }, function () { S.fisErr = true; done(); });

    // /my 只用于说明当前身份，取不到不影响任何数字（身份字段不参与本屏计算）
    AppApi.my().then(done, done);

    // ★ 限 MANAGER 的接口：导购会拿到 403 / success:false，按「店长可见」静默降级。
    //    不按 role 字符串预判，避免 role 写法差异把店长误挡（状态一律服务端裁决，规矩 309）。
    AppApi.boardStats().then(function (r) {
      if (r && r.success === true && r.kpi) {
        S.board = r; S.boardState = 'ok';
      } else {
        S.boardState = 'unavailable';
      }
      done();
    }, function () { S.boardState = 'unavailable'; done(); });
  }

  // ------------------------------------------------------------------
  // 交互：页脚「重新读取」+ 每次进屏只重渲染（不重复打四个接口）
  // ------------------------------------------------------------------
  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var act = t.closest('[data-bzact]');
    if (!act) return;
    if (act.getAttribute('data-bzact') === 'reload') {
      e.preventDefault();
      if (!S.loading) load();
      else toast('还在读取，稍等一下');
    }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'biz') return;
    if (!S.todo && !S.loading && S.boardState === 'idle') load();
    else render();
  });

  // s-biz 是 biz 页默认屏（class="screen on"），脚本加载时就得拉，不能等 screen:enter
  var scr = el('s-biz');
  if (scr && scr.classList && scr.classList.contains('on')) load();
})();
