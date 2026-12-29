/**
 * 经营页 3 个营销屏（s-coupon / s-seckill / s-groupbuy）接真数据 —— 2026-11-19
 *
 * 后端：MerchantAppMarketingController 三个只读 GET
 *   GET /merchant/api/app/coupons      → {success, storeId, hasData, total, activeCount,
 *                                        runningCount, list[], emptyReason, scopeNote, …}
 *   GET /merchant/api/app/flash-sales  → {…, runningCount, list[], …}
 *   GET /merchant/api/app/group-buys   → {…, runningCount, list[], …}
 * 方法登记在 app-core.js 的 AppApi 里（request() 统一带 Bearer token + API_BASE + 401 兜底）。
 *
 * ═══════════════════════════════════════════════════════════════════════════
 * 四条真值口径（照 page-discount.js / page-pricezone.js 的规矩）
 *
 * ① 状态中文一律用服务端 statusCn / statusNote，**前端不自己拼「进行中」**。
 *    statusCn 是「后台状态 + 当前时间是否落在 [start,end]」算出来的；
 *    库里状态不会到点自动变，于是会有「status=ACTIVE 但已过期」，
 *    这时后端给的是「已过期」+ running:false，页面照抄，不替它圆成「在跑」。
 * ② 空态用服务端 emptyReason 原文，绝不留「功能开发中」，也绝不摆三条假活动。
 *    失败态「数据没拉到 · 重试」+ 可点重新加载（复用 .mempty / .inline-in 既有类）。
 * ③ 金额 / 数量 / 时间全部照服务端原值显示，null 显示「—」，**不补 0、不四舍五入**。
 *    Fmt.money() 对 0 会给「¥0.00」（那是真 0，不是没数据）；只有 null 才给「—」。
 * ④ 403（角色不足）由拦截器返回 {success:false,code:403,message:…}，
 *    失败态原样贴 message，不按角色字符串预判、不假装加载成功。
 *
 * ⚠️ 顶栏「＋ 新建」按钮的 markup 按交付物要求保持不动，但 screens.js 里那个
 *    「功能开发中，敬请期待」的 toast 会误导（这一屏已经接了真数据，只是写操作还在 PC）。
 *    下面用**捕获阶段**拦一次，换成一句真话；不改 screens.js（它是生成产物，
 *    且带历史手工补丁，禁止触碰）。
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

  /* 三屏各自的 DOM 容器 / 接口 / 文案。容器 id 与 biz.html 一一对应。 */
  var CFG = {
    coupon:   { screen: 's-coupon',   box: 'cpList', api: 'coupons',    title: '优惠券', label: '券模板' },
    seckill:  { screen: 's-seckill',  box: 'fsList', api: 'flashSales', title: '秒杀',   label: '秒杀场次' },
    groupbuy: { screen: 's-groupbuy', box: 'gbList', api: 'groupBuys',  title: '拼团',   label: '拼团活动' }
  };
  var ID2KEY = { coupon: 'coupon', seckill: 'seckill', groupbuy: 'groupbuy' };

  /* 每屏独立状态：切屏重拉、互不覆盖；loading 防连点，err 存服务端原文 */
  var S = {
    coupon:   { data: null, loading: false, err: '', mktt: '' },
    seckill:  { data: null, loading: false, err: '', mktt: '' },
    groupbuy: { data: null, loading: false, err: '', mktt: '' }
  };

  // ------------------------------------------------------------------
  // 小工具
  // ------------------------------------------------------------------
  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  function dash(v) { return (v === null || v === undefined || v === '') ? '—' : String(v); }
  function money(v) { var m = F.money(v); return m === null ? '—' : m; }
  function rows(r) { return (r && r.list) || []; }
  function msgOf(r, dft) { return (r && (r.message || r.error)) || dft; }

  function kv(k, v, mono) {
    return '<div class="kv"><span class="k">' + esc(k) + '</span>' +
      '<span class="v' + (mono ? ' mono' : '') + '">' + esc(v) + '</span></div>';
  }

  /** 状态徽章：颜色只按服务端给的字面值/running 选，不产生新的状态词 */
  function statusTag(item) {
    var cn = (item && item.statusCn) ? String(item.statusCn) : '—';
    var on = !!(item && (item.running === true || cn === '进行中'));
    var cls = on ? 'jade'
      : ((cn === '已过期' || cn === '未开始' || cn === '已暂停') ? 'amber' : 'ghost');
    return '<span class="tag ' + cls + '"><i></i>' + esc(cn) + '</span>';
  }

  function cardHead(title, item) {
    return '<div class="bh"><b>' + esc(dash(title)) + '</b>' +
      '<span class="rt">' + statusTag(item) + '</span></div>';
  }

  function noteRow(item) {
    if (!item || !item.statusNote) return '';
    return '<div class="menote" style="margin:8px 0 0">' + esc(item.statusNote) + '</div>';
  }

  function period(a, b) {
    return dash(a) + ' ~ ' + (b ? dash(b) : '不限');
  }

  function reloadBtn(key, label) {
    return '<div class="inline-in" style="margin-top:10px; justify-content:center">' +
      '<button data-mkact="reload" data-mkkey="' + esc(key) + '" style="flex:none">' +
      esc(label) + '</button></div>';
  }

  /** 三格概览。第三格的数据时间取服务端 generatedAt 的 HH:mm，不取本机时间 */
  function summary(cfg, r, countLabel, countValue) {
    var tm = String(r.generatedAt || '').slice(11, 16) || '—';
    return '<div class="radar">' +
      '<div><div class="k">总数</div><div class="v">' + esc(dash(r.total)) +
        '<small>条</small></div><div class="d">本店全部记录</div></div>' +
      '<div><div class="k">' + esc(countLabel) + '</div><div class="v">' +
        esc(dash(countValue)) + '</div><div class="d">服务端汇总</div></div>' +
      '<div><div class="k">数据时间</div><div class="v" style="font-size:15px">' +
        esc(tm) + '</div><div class="d">' + (r.truncated ? '仅前 200 条' : '未截断') +
        '</div></div>' +
      '</div>';
  }

  /** 列表下方的口径说明：状态判定规则 + 服务端 scopeNote 原文 */
  function foot(r) {
    var h = '<div class="gap"><div class="hh"><b>状态口径</b>' +
      '<span class="tag ghost"><i></i>服务端判定</span></div>' +
      '<p>「进行中」「已过期」「未开始」这些字由后端按 后台状态 + 当前时间是否落在' +
      '开始/结束时间内 算出来，App 不自己拼。结束时间为空按「不限」处理。' +
      '库里状态不会到点自动变，所以会出现「状态仍是 ACTIVE、但已过结束时间」——' +
      '这时显示「已过期」且不算运行中，请到电脑端后台把活动改成已结束。</p></div>';
    if (r.scopeNote) h += '<div class="menote">' + esc(r.scopeNote) + '</div>';
    h += '<div class="menote">金额与数量都是库里原值，没有做四舍五入或补零；' +
      '显示「—」表示后台这个字段是空的，不是 0。</div>';
    return h;
  }

  /**
   * 目录里有两条子入口（data-mktt="coupon:rec" / "groupbuy:mgr"）名字写的是
   * 「优惠券记录 / 领取与核销明细」「拼团管理 / 成团进度」，但本批只接了主表。
   * 壳会把 data-mktt 作为 screen:enter 的 params.mktt 带进来 —— 这里如实说明，
   * 不把「券模板」冒充成「领取记录」、不把「活动主表」冒充成「团实例」。
   */
  function subNote(key) {
    var mk = S[key].mktt || '';
    if (key === 'coupon' && mk === 'coupon:rec') {
      return '<div class="gap"><div class="hh"><b>这一屏现在给的是什么</b>' +
        '<span class="tag amber"><i></i>只接了模板</span></div>' +
        '<p>目录里这条叫「优惠券记录」，但本批只接了券模板（lc_coupon）。' +
        '领取与核销明细在 lc_coupon_record，App 还没接，请到电脑端后台看。' +
        '下面列的是券模板，不是领取记录。</p></div>';
    }
    if (key === 'groupbuy' && mk === 'groupbuy:mgr') {
      return '<div class="gap"><div class="hh"><b>这一屏现在给的是什么</b>' +
        '<span class="tag amber"><i></i>只接了主表</span></div>' +
        '<p>目录里这条叫「拼团管理」，但本批只接了拼团活动主表（lc_group_buy）。' +
        '每个团的成团进度在 lc_group_buy_instance，App 还没接，请到电脑端后台看。' +
        '下面列的是活动主表，「已成团」取主表字段。</p></div>';
    }
    return '';
  }

  /**
   * 非正常态（加载中 / 失败 / 空）统一在这里出 HTML。
   * 返回 null 表示有数据，交给各自的 renderXxx 画列表。
   */
  function shell(key, cfg) {
    var st = S[key];
    var r = st.data;
    if (st.loading) {
      return '<div class="mempty">正在读' + esc(cfg.title) + '数据…' +
        '<span>只显示本店真实记录</span></div>';
    }
    if (st.err) {
      return '<div class="mempty">数据没拉到 · 重试<span>' + esc(st.err) + '</span></div>' +
        reloadBtn(key, '重新加载');
    }
    if (!r || r.hasData === false || !rows(r).length) {
      var why = (r && r.emptyReason) || ('本店还没有配置' + cfg.title);
      return '<div class="mempty">' + esc(why) +
        '<span>' + esc((r && r.scopeNote) || '可在电脑端商家后台创建') + '</span></div>' +
        reloadBtn(key, '刷新');
    }
    return null;
  }

  // ------------------------------------------------------------------
  // 取数：进屏无条件重拉，不缓存（后台可能刚改过状态）
  // ------------------------------------------------------------------
  function load(key) {
    var cfg = CFG[key];
    var st = S[key];
    if (!cfg || !st || st.loading) return;
    st.loading = true;
    st.err = '';
    renderFor(key);
    AppApi[cfg.api]().then(function (r) {
      st.loading = false;
      if (!r || r.success !== true) {
        st.data = null;
        st.err = msgOf(r, '数据没拉到 · 重试');
        renderFor(key);
        return;
      }
      st.data = r;
      renderFor(key);
    }, function () {
      st.loading = false;
      st.data = null;
      st.err = '数据没拉到 · 重试（检查网络）';
      renderFor(key);
    });
  }

  function renderFor(key) {
    if (key === 'coupon') renderCoupons();
    else if (key === 'seckill') renderFlashSales();
    else if (key === 'groupbuy') renderGroupBuys();
  }

  // ------------------------------------------------------------------
  // 渲染 ①：优惠券
  // ------------------------------------------------------------------
  function renderCoupons() {
    var key = 'coupon';
    var cfg = CFG[key];
    var box = el(cfg.box);
    if (!box) return;
    var pre = shell(key, cfg);
    if (pre !== null) { box.innerHTML = pre; return; }

    var r = S[key].data;
    var items = rows(r);
    var h = subNote(key) + summary(cfg, r, '状态 ACTIVE', r.activeCount);
    h += '<div class="grp"><b>' + esc(cfg.label) + '</b><em>' + items.length + ' 条</em></div>';

    for (var i = 0; i < items.length; i++) {
      var c = items[i];
      var total = Number(c.totalQty);
      var qtyText = (!isFinite(total) || total <= 0)
        ? ('不限量 · 已发 ' + dash(c.issuedQty) + ' 张')
        : (dash(c.issuedQty) + ' / ' + total + ' 张');

      h += '<div class="block">' + cardHead(c.name || '未命名优惠券', c) +
        kv('类型', dash(c.typeCn), false) +
        kv('券号', dash(c.couponNo), true) +
        kv('优惠金额', money(c.amount), true) +
        kv('使用门槛', money(c.minAmount), true);
      /* 折扣券的力度在 discount_rate 上，discount_amount 可能为空。
         照原值展示，不做「0.85 → 8.5 折」这类自行换算（口径由后台定义）。 */
      if (c.discountRate !== null && c.discountRate !== undefined && c.discountRate !== '') {
        h += kv('折扣率', dash(c.discountRate), true);
      }
      h += kv('发放 / 总量', qtyText, true) +
        kv('已使用', dash(c.usedQty) + ' 张', true) +
        kv('每人限领', dash(c.limitPerPerson) + ' 张', true) +
        kv('起止时间', period(c.startTime, c.endTime), true) +
        kv('后台状态', dash(c.status), true) +
        noteRow(c) +
        '</div>';
    }
    h += foot(r);
    box.innerHTML = h;
  }

  // ------------------------------------------------------------------
  // 渲染 ②：秒杀
  // ------------------------------------------------------------------
  function renderFlashSales() {
    var key = 'seckill';
    var cfg = CFG[key];
    var box = el(cfg.box);
    if (!box) return;
    var pre = shell(key, cfg);
    if (pre !== null) { box.innerHTML = pre; return; }

    var r = S[key].data;
    var items = rows(r);
    var h = subNote(key) + summary(cfg, r, '运行中', r.runningCount);
    h += '<div class="grp"><b>' + esc(cfg.label) + '</b><em>' + items.length + ' 场</em></div>';

    for (var i = 0; i < items.length; i++) {
      var f = items[i];
      h += '<div class="block">' + cardHead(f.productName || '未指定商品', f) +
        kv('活动号', dash(f.activityNo), true) +
        kv('原价', money(f.originalPrice), true) +
        kv('秒杀价', money(f.seckillPrice), true) +
        kv('总库存', dash(f.totalStock), true) +
        kv('已售 / 锁定', dash(f.soldStock) + ' / ' + dash(f.lockedStock), true) +
        kv('剩余', dash(f.stockLeft), true) +
        kv('每人限购', dash(f.limitPerPerson), true) +
        kv('起止时间', period(f.startTime, f.endTime), true) +
        kv('运行中', f.running === true ? '是' : '否', false) +
        kv('后台状态', dash(f.status), true) +
        noteRow(f) +
        '<div class="menote" style="margin:8px 0 0">剩余 = 总库存 − 已售 − 锁定；' +
        '出现负数说明后台三个库存字段对不上，不是 App 算错。</div>' +
        '</div>';
    }
    h += foot(r);
    box.innerHTML = h;
  }

  // ------------------------------------------------------------------
  // 渲染 ③：拼团
  // ------------------------------------------------------------------
  function renderGroupBuys() {
    var key = 'groupbuy';
    var cfg = CFG[key];
    var box = el(cfg.box);
    if (!box) return;
    var pre = shell(key, cfg);
    if (pre !== null) { box.innerHTML = pre; return; }

    var r = S[key].data;
    var items = rows(r);
    var h = subNote(key) + summary(cfg, r, '运行中', r.runningCount);
    h += '<div class="grp"><b>' + esc(cfg.label) + '</b><em>' + items.length + ' 个</em></div>';

    for (var i = 0; i < items.length; i++) {
      var g = items[i];
      h += '<div class="block">' + cardHead(g.productName || '未指定商品', g) +
        kv('活动号', dash(g.activityNo), true) +
        kv('原价', money(g.originalPrice), true) +
        kv('拼团价', money(g.groupPrice), true) +
        kv('成团人数', dash(g.groupSize) + ' 人', true) +
        kv('已成团', dash(g.formedGroups), true) +
        kv('团数上限', dash(g.maxGroups), true) +
        kv('关联订单', dash(g.orderCount), true) +
        kv('成交额', money(g.saleAmount), true) +
        kv('起止时间', period(g.startTime, g.endTime), true) +
        kv('运行中', g.running === true ? '是' : '否', false) +
        kv('后台状态', dash(g.status), true) +
        noteRow(g) +
        '</div>';
    }
    h += foot(r);
    box.innerHTML = h;
  }

  // ------------------------------------------------------------------
  // 交互
  // ------------------------------------------------------------------

  /* 「＋ 新建」：markup 不动，但把 screens.js 的「功能开发中」toast 换成真话。
     捕获阶段先拦 + stopPropagation，冒泡阶段的 screens.js 委托就拿不到这个事件。
     不改 screens.js —— 它是生成产物且带历史手工补丁，禁止触碰。 */
  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var btn = t.closest('#s-coupon [data-mknew], #s-seckill [data-mknew], #s-groupbuy [data-mknew]');
    if (!btn) return;
    e.preventDefault();
    e.stopPropagation();
    toast('新建 / 编辑活动请到电脑端商家后台 · App 这一屏只做查询');
  }, true);

  /* 失败态 / 空态的「重新加载」「刷新」按钮 */
  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var btn = t.closest('[data-mkact="reload"]');
    if (!btn) return;
    e.preventDefault();
    var key = btn.getAttribute('data-mkkey');
    if (key && CFG[key]) load(key);
  });

  // ------------------------------------------------------------------
  // 进入 / 深链
  // ------------------------------------------------------------------
  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail) return;
    var key = ID2KEY[e.detail.id];
    if (!key) return;
    var p = e.detail.params || {};
    S[key].mktt = p.mktt || '';
    load(key);
  });

  /* 深链直接落在 #s-coupon / #s-seckill / #s-groupbuy 时，
     screen:enter 已在本脚本加载前广播过 → 按当前 .on 的屏补一次。 */
  var p0 = window.__screenParams || {};
  for (var k in CFG) {
    if (!Object.prototype.hasOwnProperty.call(CFG, k)) continue;
    var scr = el(CFG[k].screen);
    if (scr && scr.classList && scr.classList.contains('on')) {
      S[k].mktt = p0.mktt || '';
      load(k);
    }
  }
})();
