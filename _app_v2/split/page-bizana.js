/* split-src/page-bizana.js —— 经营分析（s-bizana）接线，2026-11-09 第 2 批第 8 屏
 *
 * 为什么单独成文件而不塞进 page-biz.js：biz 页那一份是「目录 + 批次横幅」逻辑，
 * 经营分析是取数渲染，两者生命周期与数据源都不同（同 page-scan / page-fin 的分法）。
 *
 * 数据源：GET /merchant/api/app/board/stats → MerchantBoardStatsController.statsFor()
 *   与 PC「全渠道运营控制大屏」**同一个方法**，所以两处数字必然一致（不存在第二套口径）。
 *
 * 三条硬约束（规矩 295 / 297 / 302）：
 *   · 后端没有数据来源的 KPI 面板**根本不输出**，前端不做「凑满 60 块」的补位；
 *   · 接口没回来的项显示「—」，绝不填 0 或看起来像真的数字；
 *   · 页脚明说哪些块没搬（App 只渲染接口实际返回的块）。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var ST = { data: null, err: false, loading: false, tab: 'kpi' };

  function el(id) { return document.getElementById(id); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }

  /* 分组中文名：键来自后端，改键名不会让界面变成英文，但也别在这里造不存在的组 */
  var TABS = [
    { k: 'kpi', cn: '概览' },
    { k: 'ranks', cn: '排行' },
    { k: 'tables', cn: '明细' },
    { k: 'charts', cn: '走势' }
  ];

  /* 区块标题：后端 key → 人话。未登记的 key 原样显示（宁可难看，不可瞎编一个名字） */
  var BLOCK_CN = {
    storeRank: '门店业绩', tryRank: '试戴设备', guideRank: '导购业绩', contentRank: '内容产出',
    stockAlert: '库存预警', stockAlertDetail: '库存预警明细',
    orderTable: '最近订单', guideTable: '导购', inventoryTable: '进销存',
    marketingTable: '内容发布', financeTable: '结算单', agentTable: '数字员工任务', logTable: '系统日志',
    chartTrend: '订单与营收走势', chartTryRecord: '试戴记录走势', chartStoreCompare: '门店对比',
    chartChannel: '订单来源', chartOrderChannel: '订单渠道', chartOrderType: '订单类型',
    chartIncomeType: '订单类型金额', chartRefund: '退款状态', chartPlatform: '各平台上架',
    chartCategory: '商品品类', chartInventory: '库存分布', chartRevenue: '营收走势',
    chartFunnel: '转化漏斗', chartContentFlow: '内容流水', chartVideoEffect: '视频效果',
    chartComment: '评价评分', chartOutType: '出入库类型', chartFlow: '资金流',
    chartMarketing: '营销活动', chartMktChannel: '订单渠道', chartAgentStatus: '任务状态',
    chartAgentLoad: 'Agent 负载', chartErrorLog: '错误日志', chartSystem: '系统指标'
  };
  function blockCn(k) { return BLOCK_CN[k] || k; }

  /* ---------- 概览：KPI 卡片 ---------- */

  function renderKpi(kpi) {
    var box = el('banaPane');
    if (!box) return;
    var keys = [], k;
    for (k in kpi) if (kpi.hasOwnProperty(k)) keys.push(k);
    if (!keys.length) {
      box.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '这家店还没有可统计的经营数据<br><span style="font-size:11px">有订单/试戴/流水后这里会自己出现</span></div>';
      return;
    }
    var html = '<div class="bana-kpi" style="display:grid;grid-template-columns:repeat(2,1fr);gap:8px">';
    for (var i = 0; i < keys.length; i++) {
      var v = kpi[keys[i]];
      var main = (v && v.length) ? v[0] : '—';
      var sub = (v && v.length > 1) ? v[1] : '';
      html += '<div class="block" style="margin:0;padding:10px 11px">' +
        '<div style="font-size:11px;color:var(--sub)">' + esc(keys[i]) + '</div>' +
        '<div class="mono" style="font-size:17px;font-weight:600;margin:2px 0 1px">' + esc(main) + '</div>' +
        (sub ? '<div style="font-size:10px;color:var(--sub-2);line-height:1.45">' + esc(sub) + '</div>' : '') +
        '</div>';
    }
    box.innerHTML = html + '</div>' +
      '<div style="font-size:10.5px;color:var(--sub-2);margin:8px 2px 0;line-height:1.6">' +
      '共 ' + keys.length + ' 项，全部来自真实接口；没有数据来源的指标不会出现在这里。</div>';
  }

  /* ---------- 排行：name + val + 占比条 ---------- */

  function renderRanks(ranks) {
    var box = el('banaPane');
    if (!box) return;
    var html = '', shown = 0;
    for (var key in ranks) {
      if (!ranks.hasOwnProperty(key)) continue;
      var list = ranks[key];
      if (!list || !list.length) continue;
      shown++;
      html += '<div class="grp"><b>' + esc(blockCn(key)) + '</b><em>' + list.length + ' 条</em></div><div class="block">';
      for (var i = 0; i < list.length; i++) {
        var it = list[i] || {};
        var pct = Number(it.pct);
        if (isNaN(pct)) pct = 0;
        html += '<div class="bar-row">' +
          '<span class="nm" style="flex:0 0 34%;width:auto;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">' + esc(it.name || '—') + '</span>' +
          '<span class="tr"><i style="width:' + Math.max(0, Math.min(pct, 100)) + '%"></i></span>' +
          '<span class="pt" style="width:auto;flex:0 0 auto;min-width:52px">' + esc(it.val || '—') + '</span>' +
          '</div>';
      }
      html += '</div>';
    }
    box.innerHTML = shown ? html :
      '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">暂无排行数据</div>';
  }

  /* ---------- 明细：后端给什么列就显示什么 ---------- */

  var COL_CN = {
    no: '单号', name: '名称', title: '标题', store: '门店', cnt: '数量', amount: '金额',
    commission: '佣金', net: '净额', status: '状态', time: '时间', platform: '平台',
    agent: '岗位', tokens: 'tokens', kind: '类型', level: '级别', msg: '内容'
  };

  function renderTables(tables) {
    var box = el('banaPane');
    if (!box) return;
    var html = '', shown = 0;
    for (var key in tables) {
      if (!tables.hasOwnProperty(key)) continue;
      var rows = tables[key];
      if (!rows || !rows.length) continue;
      shown++;
      html += '<div class="grp"><b>' + esc(blockCn(key)) + '</b><em>' + rows.length + ' 条</em></div>';
      for (var i = 0; i < rows.length; i++) {
        var r = rows[i] || {}, line = [], k;
        for (k in r) {
          if (!r.hasOwnProperty(k) || r[k] === null || r[k] === '') continue;
          line.push('<span class="meta">' + esc(COL_CN[k] || k) + ' ' + esc(r[k]) + '</span>');
        }
        html += '<div class="lr" style="display:block;cursor:default;padding:9px 11px">' +
          '<div style="display:flex;gap:8px;flex-wrap:wrap;font-size:11.5px;line-height:1.7">' +
          line.join('') + '</div></div>';
      }
    }
    box.innerHTML = shown ? html :
      '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">暂无明细</div>';
  }

  /* ---------- 走势：饼图摊成占比条，轴图摊成横向条（不引图表库） ---------- */

  function renderCharts(charts) {
    var box = el('banaPane');
    if (!box) return;
    var html = '', shown = 0;
    for (var key in charts) {
      if (!charts.hasOwnProperty(key)) continue;
      var c = charts[key];
      if (!c) continue;
      var title = c.title || blockCn(key);
      var items = [];
      if (c.kind === 'pie') {
        items = c.items || [];
      } else if (c.kind === 'axis') {
        var xs = c.x || [], ys = (c.series && c.series[0]) || [];
        for (var i = 0; i < xs.length; i++) {
          items.push({ name: xs[i], value: ys[i] });
        }
      }
      if (!items.length) continue;
      shown++;
      var max = 0;
      for (var j = 0; j < items.length; j++) {
        var vv = Math.abs(Number(items[j].value) || 0);
        if (vv > max) max = vv;
      }
      html += '<div class="grp"><b>' + esc(title) + '</b><em>' + items.length + ' 项</em></div><div class="block">';
      for (var m = 0; m < items.length; m++) {
        var it = items[m] || {};
        var val = Number(it.value) || 0;
        var pct = max > 0 ? Math.round(Math.abs(val) * 100 / max) : 0;
        html += '<div class="bar-row">' +
          '<span class="nm" style="flex:0 0 34%;width:auto;white-space:nowrap;overflow:hidden;text-overflow:ellipsis" title="">' + esc(it.name == null ? '—' : it.name) + '</span>' +
          '<span class="tr"><i style="width:' + pct + '%"></i></span>' +
          '<span class="pt" style="width:auto;flex:0 0 auto;min-width:40px">' + esc(val) + '</span>' +
          '</div>';
      }
      html += '</div>';
    }
    box.innerHTML = shown ? html :
      '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">暂无走势数据</div>';
  }

  /* ---------- 顶部时间/口径 ---------- */

  function renderTop(d) {
    var at = el('banaAt');
    var cnt = el('banaCnt');
    if (at) at.textContent = (d.generatedAt ? '截至 ' + d.generatedAt : '实时统计');
    if (cnt) {
      var n = 0, k;
      if (d.kpi) for (k in d.kpi) if (d.kpi.hasOwnProperty(k)) n++;
      cnt.textContent = n ? n + ' 项指标' : '';
    }
    var scope = el('banaScope');
    if (scope) {
      var s = d.scope || {};
      scope.textContent = s.storeName ? ('维度：' + s.storeName) : '维度：本店';
    }
  }

  function renderTabs() {
    var bar = el('banaTab');
    if (!bar) return;
    var html = '';
    for (var i = 0; i < TABS.length; i++) {
      html += '<button data-bana="' + TABS[i].k + '"' +
        (ST.tab === TABS[i].k ? ' class="on"' : '') + '>' + TABS[i].cn + '</button>';
    }
    if (bar.innerHTML !== html) bar.innerHTML = html;
  }

  function renderPane() {
    if (!ST.data) return;
    var d = ST.data;
    if (ST.tab === 'kpi') return renderKpi(d.kpi || {});
    if (ST.tab === 'ranks') return renderRanks(d.ranks || {});
    if (ST.tab === 'tables') return renderTables(d.tables || {});
    return renderCharts(d.charts || {});
  }

  function renderNote() {
    var note = el('banaNote');
    if (!note) return;
    note.innerHTML = '与电脑端「全渠道运营控制大屏」同源（同一个统计方法，两处数字必然一致）。' +
      'App 只渲染接口实际返回的指标与面板：大屏上依赖电脑端专有数据的块在手机上不出现，' +
      '不补 0、不凑数。接口没回来的项显示「—」。';
  }

  /* ---------- 三态 ---------- */

  function render() {
    renderTabs();
    var pane = el('banaPane');
    if (ST.err) {
      if (pane) pane.innerHTML =
        '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '经营数据没拉到<br><span style="font-size:11px">可能是网络问题，也可能是当前账号无权查看（限店长/管理员）</span>' +
        '<div style="margin-top:12px"><button class="btn sm ghost" data-bana-act="reload">重试</button></div></div>';
      if (el('banaAt')) el('banaAt').textContent = '—';
      return;
    }
    if (ST.loading && !ST.data) {
      if (pane) pane.innerHTML =
        '<div class="block" style="text-align:center;padding:26px 14px;font-size:12px;color:var(--sub)">正在统计经营数据…</div>';
      return;
    }
    renderPane();
  }

  function load() {
    if (ST.loading) return;
    ST.loading = true;
    ST.err = false;
    render();
    AppApi.boardStats().then(function (r) {
      ST.loading = false;
      if (!r || !r.success) {
        ST.err = true;
        render();
        toast((r && r.error) || (r && r.message) || '经营数据没拉到');
        return;
      }
      ST.data = r;
      renderTop(r);
      renderNote();
      render();
    }).catch(function () {
      ST.loading = false;
      ST.err = true;
      render();
      toast('经营数据没拉到，检查网络');
    });
  }

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var tab = t.closest('#s-bizana [data-bana]');
    if (tab) {
      e.preventDefault();
      var k = tab.getAttribute('data-bana');
      if (k && k !== ST.tab) { ST.tab = k; render(); }
      return;
    }
    var rl = t.closest('#s-bizana [data-bana-act="reload"]');
    if (rl) { e.preventDefault(); load(); }
    var rf = t.closest('#s-bizana [data-act="bana-refresh"]');
    if (rf) { e.preventDefault(); if (ST.data) { ST.data = null; } load(); }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'bizana') return;
    renderNote();
    if (ST.data === null && !ST.err) load(); else render();
  });

  /* 深链直接落在 #s-bizana（screen:enter 在脚本加载前已广播）→ 补一次 */
  var scr = el('s-bizana');
  if (scr && scr.classList && scr.classList.contains('on')) {
    renderNote();
    if (ST.data === null && !ST.err) load(); else render();
  }
})();
