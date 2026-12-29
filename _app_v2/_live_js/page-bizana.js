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

  var ST = { data: null, err: false, loading: false, tab: 'kpi',
             deep: null, deepErr: false, deepLoading: false, deepRange: 30 };

  function el(id) { return document.getElementById(id); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }

  /* 分组中文名：键来自后端，改键名不会让界面变成英文，但也别在这里造不存在的组 */
  var TABS = [
    { k: 'kpi', cn: '概览' },
    { k: 'deep', cn: '诊断' },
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

  /* ---------- 诊断：履约负债 / 转化漏斗 / 品类 / 顾客分层 / 沉睡名单 / 风险预警 / 走势
   *  2026-11-30 新增，对齐门店后台「经营分析」的决策向面板：
   *  老板在手机上要看的不是 60 个数字，而是「钱收了多少没交付、人还有多少没回来、今天该打给谁」。
   *  数据源 GET /merchant/api/app/analytics/deep（MerchantAppAnalyticsController）。 */

  function deepKpiGrid(kpi) {
    var html = '<div style="display:grid;grid-template-columns:repeat(2,1fr);gap:8px">', k;
    for (k in kpi) {
      if (!kpi.hasOwnProperty(k)) continue;
      var v = kpi[k], main = (v && v.length) ? v[0] : '—', sub = (v && v.length > 1) ? v[1] : '';
      html += '<div class="block" style="margin:0;padding:10px 11px">' +
        '<div style="font-size:11px;color:var(--sub)">' + esc(k) + '</div>' +
        '<div class="mono" style="font-size:17px;font-weight:600;margin:2px 0 1px">' + esc(main) + '</div>' +
        (sub ? '<div style="font-size:10px;color:var(--sub-2);line-height:1.45">' + esc(sub) + '</div>' : '') +
        '</div>';
    }
    return html + '</div>';
  }

  function renderDeep() {
    var box = el('banaPane');
    if (!box) return;
    if (ST.deepErr) {
      box.innerHTML = '<div class="block" style="text-align:center;padding:22px 14px;font-size:12px;color:var(--sub)">' +
        '诊断数据没拉到<br><span style="font-size:11px">可能是网络问题，也可能是当前账号无权查看（限店长/管理员）</span>' +
        '<div style="margin-top:12px"><button class="btn sm ghost" data-drange="reload">重试</button></div></div>';
      return;
    }
    if (ST.deepLoading && !ST.deep) {
      box.innerHTML = '<div class="block" style="text-align:center;padding:26px 14px;font-size:12px;color:var(--sub)">正在统计诊断数据…</div>';
      return;
    }
    var d = ST.deep;
    if (!d) { loadDeep(); return; }

    var R = ST.deepRange, html = '';

    /* 区间切换 */
    html += '<div style="display:flex;gap:6px;margin:2px 0 8px">';
    var RS = [[7, '近 7 天'], [30, '近 30 天'], [0, '全部']];
    for (var i = 0; i < RS.length; i++) {
      var on = (RS[i][0] === R);
      html += '<button class="btn sm ' + (on ? '' : 'ghost') + '" data-drange="' + RS[i][0] + '" style="flex:1;padding:6px 0;font-size:11.5px">' + RS[i][1] + '</button>';
    }
    html += '</div>';

    /* 风险预警放最前面：先看完必须处理的，再看数 */
    if (d.risks && d.risks.length) {
      html += '<div class="grp"><b>风险预警</b><em>' + d.risks.length + ' 项</em></div><div class="block">';
      for (var q = 0; q < d.risks.length; q++) {
        var rk = d.risks[q] || {};
        html += '<div style="padding:7px 0;border-bottom:1px dashed var(--line)">' +
          '<div style="display:flex;justify-content:space-between;gap:8px">' +
          '<span style="font-size:12.5px;font-weight:600;color:#c0392b">' + esc(rk.title) + '</span>' +
          '<span class="mono" style="font-size:12.5px">' + esc(rk.value) + '</span></div>' +
          (rk.desc ? '<div style="font-size:10.5px;color:var(--sub-2);line-height:1.5;margin-top:2px">' + esc(rk.desc) + '</div>' : '') +
          '</div>';
      }
      html += '</div>';
    }

    /* KPI */
    if (d.kpi) html += deepKpiGrid(d.kpi);

    /* 履约负债 */
    var li = d.liability;
    if (li) {
      html += '<div class="grp"><b>履约负债</b><em>已收款 · 待交付</em></div><div class="block">' +
        '<div style="display:grid;grid-template-columns:repeat(3,1fr);gap:8px;text-align:center">' +
        '<div><div style="font-size:10.5px;color:var(--sub)">已收预收</div><div class="mono" style="font-size:14px;font-weight:600">' + esc(li.received) + '</div></div>' +
        '<div><div style="font-size:10.5px;color:var(--sub)">已履约</div><div class="mono" style="font-size:14px;font-weight:600">' + esc(li.done) + '</div></div>' +
        '<div><div style="font-size:10.5px;color:var(--sub)">待履约</div><div class="mono" style="font-size:14px;font-weight:600;color:#c0392b">' + esc(li.pending) + '</div></div>' +
        '</div>' +
        '<div style="font-size:10.5px;color:var(--sub-2);margin-top:8px;line-height:1.6">' +
        '待交付 ' + esc(li.pendingCnt) + ' 单，占已收款 ' + esc(li.ratio) + '。这部分是欠顾客的，不是利润。</div>' +
        '</div>';
    }

    /* 转化漏斗 */
    if (d.funnel && d.funnel.length) {
      html += '<div class="grp"><b>转化漏斗</b><em>' + d.funnel.length + ' 层</em></div><div class="block">';
      for (var f = 0; f < d.funnel.length; f++) {
        var L = d.funnel[f] || {}, pv = Number(L.pct) || 0;
        html += '<div class="bar-row">' +
          '<span class="nm" style="flex:0 0 32%;width:auto;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">' + esc(L.name) + '</span>' +
          '<span class="tr"><i style="width:' + Math.max(0, Math.min(pv, 100)) + '%"></i></span>' +
          '<span class="pt" style="width:auto;flex:0 0 auto;min-width:64px">' + esc(L.value) + ' · ' + pv + '%</span>' +
          '</div>';
        if (L.note) html += '<div style="font-size:10px;color:var(--sub-2);margin:-2px 0 6px 2px">' + esc(L.note) + '</div>';
      }
      html += '</div>';
    }

    /* 品类表现 */
    if (d.cats && d.cats.length) {
      html += '<div class="grp"><b>品类表现</b><em>' + d.cats.length + ' 类</em></div><div class="block">';
      for (var c = 0; c < d.cats.length; c++) {
        var ct = d.cats[c] || {};
        var zero = Number(ct.cnt) === 0;   // 在售但本期没卖动：照样列出，灰一点，不显示 ¥0.00
        var meta2 = zero
          ? ('本期无成交' + (ct.sku ? ' · 在售 ' + ct.sku + ' 款' : ''))
          : (ct.cnt + ' 单 · 客单 ' + ct.avg + ' · 取镜率 ' + ct.pickRate);
        html += '<div class="lr" style="display:block;cursor:default;padding:8px 0;border-bottom:1px dashed var(--line)">' +
          '<div style="display:flex;justify-content:space-between;gap:8px">' +
          '<b style="font-size:12.5px;' + (zero ? 'color:var(--sub-2);font-weight:500' : '') + '">' + esc(ct.name) + '</b>' +
          '<span class="mono" style="font-size:12.5px;' + (zero ? 'color:var(--sub-2)' : '') + '">' + esc(ct.amt) + '</span></div>' +
          '<div style="font-size:10.5px;color:var(--sub-2);margin-top:2px">' + esc(meta2) + '</div></div>';
      }
      html += '</div>';
    }

    /* 顾客分层 */
    var sg = d.seg;
    if (sg) {
      html += '<div class="grp"><b>顾客分层</b><em>按成交单数</em></div><div class="block">' +
        '<div style="display:grid;grid-template-columns:repeat(2,1fr);gap:8px;text-align:center">' +
        '<div><div style="font-size:10.5px;color:var(--sub)">成交顾客</div><div class="mono" style="font-size:15px;font-weight:600">' + esc(sg.buyers) + '</div></div>' +
        '<div><div style="font-size:10.5px;color:var(--sub)">复购顾客</div><div class="mono" style="font-size:15px;font-weight:600">' + esc(sg.repeat) + '</div></div>' +
        '<div><div style="font-size:10.5px;color:var(--sub)">复购率</div><div class="mono" style="font-size:15px;font-weight:600">' + esc(sg.repeatRate) + '</div></div>' +
        '<div><div style="font-size:10.5px;color:var(--sub)">60 天未成交</div><div class="mono" style="font-size:15px;font-weight:600">' + esc(sg.sleeping) + '</div></div>' +
        '</div>' +
        '<div style="font-size:10.5px;color:var(--sub-2);margin-top:8px;line-height:1.6">' +
        '一单客 ' + esc(sg.once) + ' 人 · 人均 ' + esc(sg.avgOrders) + ' 单。一单客是最值得拉复购的一层。</div>' +
        '</div>';
    }

    /* 沉睡名单 */
    if (d.sleepers && d.sleepers.length) {
      html += '<div class="grp"><b>沉睡顾客名单</b><em>最近 ' + d.sleepers.length + ' 位</em></div><div class="block">';
      for (var s = 0; s < d.sleepers.length; s++) {
        var sl = d.sleepers[s] || {};
        html += '<div style="display:flex;align-items:center;gap:8px;padding:8px 0;border-bottom:1px dashed var(--line)">' +
          '<div style="flex:1;min-width:0"><b style="font-size:12.5px">' + esc(sl.name) + '</b>' +
          '<div style="font-size:10.5px;color:var(--sub-2);margin-top:1px">' + esc(sl.phone) + ' · 上次 ' + esc(sl.lastAt) + ' · 已 ' + esc(sl.days) + ' 天</div></div>' +
          (sl.phone && sl.phone !== '—'
            ? '<a class="btn sm ghost" href="tel:' + esc(sl.phone) + '" style="padding:5px 10px;font-size:11px;text-decoration:none">电话</a>'
            : '') +
          '</div>';
      }
      html += '</div>';
    }

    /* 走势 */
    var tr = d.trend;
    if (tr && tr.labels && tr.labels.length) {
      var mx = 0, i2;
      for (i2 = 0; i2 < tr.orders.length; i2++) { var ov = Number(tr.orders[i2]) || 0; if (ov > mx) mx = ov; }
      html += '<div class="grp"><b>下单走势</b><em>' + tr.labels.length + ' 天</em></div><div class="block">';
      for (i2 = 0; i2 < tr.labels.length; i2++) {
        var p2 = mx > 0 ? Math.round((Number(tr.orders[i2]) || 0) * 100 / mx) : 0;
        html += '<div class="bar-row">' +
          '<span class="nm" style="flex:0 0 32%;width:auto">' + esc(tr.labels[i2]) + '</span>' +
          '<span class="tr"><i style="width:' + p2 + '%"></i></span>' +
          '<span class="pt" style="width:auto;flex:0 0 auto;min-width:44px">' + (tr.orders[i2] || 0) + ' 单</span>' +
          '</div>';
      }
      html += '</div>';
    }

    html += '<div style="font-size:10.5px;color:var(--sub-2);margin:8px 2px 0;line-height:1.6">' +
      '口径：成交含已支付/待处理/加工中/已发货/已完成，不含未支付、取消、退款；已履约＝已到店取镜。' +
      '本页「成交金额」只算有效成交，概览里的「累计交易额」含取消与未支付，两者口径不同、不可直接相加。' +
      '品类按镜架档案归类；没有档案的老单按名称归类（太阳镜/墨镜→太阳镜，老花/渐进→老花镜，儿童→儿童镜，运动→运动镜），其余计入近视镜。' +
      '当前区间截至 ' + esc(d.generatedAt) + '。</div>';

    box.innerHTML = html;
  }

  function loadDeep() {
    if (ST.deepLoading) return;
    ST.deepLoading = true;
    ST.deepErr = false;
    renderDeep();
    AppApi.deepStats(ST.deepRange).then(function (r) {
      ST.deepLoading = false;
      if (!r || r.success === false) {
        ST.deepErr = true;
        renderDeep();
        toast((r && r.error) || '诊断数据没拉到');
        return;
      }
      ST.deep = r;
      renderDeep();
    }).catch(function () {
      ST.deepLoading = false;
      ST.deepErr = true;
      renderDeep();
      toast('诊断数据没拉到，检查网络');
    });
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
    if (ST.tab === 'deep') return renderDeep();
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
      '「诊断」页是另一套口径：只算有效成交（不含取消/未支付/退款），成交金额会比这里的累计交易额小，两者不可直接对比。' +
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
    if (rl) { e.preventDefault(); load(); return; }
    var dr = t.closest('#s-bizana [data-drange]');
    if (dr) {
      e.preventDefault();
      var dv = dr.getAttribute('data-drange');
      if (dv === 'reload') { ST.deep = null; loadDeep(); return; }
      var dn = parseInt(dv, 10);
      if (!isNaN(dn) && dn !== ST.deepRange) { ST.deepRange = dn; ST.deep = null; loadDeep(); }
      return;
    }
    var rf = t.closest('#s-bizana [data-act="bana-refresh"]');
    if (rf) { e.preventDefault(); if (ST.data) { ST.data = null; } ST.deep = null; load(); }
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
