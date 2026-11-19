/**
 * 经营页第二批 · 盲盒 / 装修 / 知遇会员 4 屏 —— 2026-11-19
 *
 * 接管：s-box / s-boxdraw / s-deco / s-charge
 *
 * 后端端点（全部 GET，只读）：
 *   GET /merchant/api/app/blind-boxes            → s-box（A1，盲盒列表）
 *   GET /merchant/api/app/blind-boxes/{id}/prizes → s-box（A2，盲盒奖品，跨店拒绝）
 *   GET /merchant/api/app/blind-box-records       → s-box（A3，抽取记录）
 *   GET /merchant/api/app/decorations             → s-deco（A4，装修方案）
 *   GET /merchant/api/app/zy/overview             → s-charge（A7，知遇会员概览）
 *
 * s-charge 的六子态**不新建端点**（规格 §2 尾注），复用既有真端点：
 *   withdraw → AppApi.fissionWithdraws   pay    → AppApi.payments
 *   settle   → AppApi.settlements + AppApi.financeOverview
 *   members  → AppApi.searchMember       fission → AppApi.boardStats（裂变 KPI）
 *   （无 zt）→ AppApi.zyOverview
 * 子态由 `params.zt` 决定（壳的 EXTRA_ATTRS 含 data-zt，会作为 screen:enter 的 params.zt 传进来）。
 *
 * ═══════════════════════════════════════════════════════════════════════════
 * 四条真值口径（照第一批 page-mktops.js 的规矩）
 *
 * ① 状态中文一律用服务端 statusCn，前端不自己拼「进行中」/「已过期」。
 * ② 空态用服务端 emptyReason 原文；生产实查盲盒三表全 0 行 ⇒ **上线就是真实空态**，
 *    绝不摆三条假奖品。
 * ③ 金额 / 数量照服务端原值显示，null 显示「—」，不补 0、不四舍五入。
 * ④ 403（角色不足）原样贴服务端 message，不按角色字符串预判、不假装加载成功。
 *
 * ⚠️ 顶栏假按钮处置（规格 §7 待决 8）：
 *    `data-bxact="pause"`（暂停活动）/ `data-bxact="replay"`（重播）**已从 markup 去掉** ——
 *    它们全仓零 JS 消费、且盲盒开奖接口没有 HTTP 出口，点了不会发生任何事。
 *    不留在界面上当死按钮。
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

  var CFG = {
    box:     { screen: 's-box',     box: 'bxList', title: '开盲盒' },
    boxdraw: { screen: 's-boxdraw', box: 'bdList', title: '开盒瞬间' },
    deco:    { screen: 's-deco',    box: 'dcList', title: '店铺装修' },
    charge:  { screen: 's-charge',  box: 'zyPane', title: '知遇会员' }
  };
  var ID2KEY = { box: 'box', boxdraw: 'boxdraw', deco: 'deco', charge: 'charge' };

  var S = {
    box:     { data: null, loading: false, err: '', prizes: null, prizeErr: '', prizeBoxId: '' },
    boxdraw: { data: null, loading: false, err: '' },
    deco:    { data: null, loading: false, err: '' },
    charge:  { data: null, loading: false, err: '', zt: '', sub: null, subErr: '' }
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

  function reloadBtn(key, label) {
    return '<div class="inline-in" style="margin-top:10px; justify-content:center">' +
      '<button data-bzact="reload" data-bzkey="' + esc(key) + '" style="flex:none">' +
      esc(label) + '</button></div>';
  }

  function foot(r, extra) {
    var h = '';
    if (extra) h += extra;
    if (r && r.scopeNote) h += '<div class="menote">' + esc(r.scopeNote) + '</div>';
    h += '<div class="menote">金额与数量都是库里原值，没有做四舍五入或补零；' +
      '显示「—」表示后台这个字段是空的，不是 0。</div>';
    return h;
  }

  // ------------------------------------------------------------------
  // 渲染 ①：s-box 开盲盒（A1 列表 + A2 奖品 + A3 记录）
  // ------------------------------------------------------------------
  function renderBox() {
    var key = 'box';
    var cfg = CFG[key];
    var box = el(cfg.box);
    if (!box) return;
    var st = S[key];
    var r = st.data;

    if (st.loading && !r) {
      box.innerHTML = '<div class="mempty">正在读开盲盒数据…' +
        '<span>只显示本店真实记录</span></div>';
      return;
    }
    if (st.err) {
      box.innerHTML = '<div class="mempty">数据没拉到 · 重试<span>' + esc(st.err) +
        '</span></div>' + reloadBtn(key, '重新加载');
      return;
    }

    var h = '';

    /* ---- A1 盲盒列表 ---- */
    h += '<div class="grp"><b>盲盒活动</b><em id="bxCnt">—</em></div>';
    if (!r || r.hasData === false || !rows(r).length) {
      h += '<div class="mempty">' +
        esc((r && r.emptyReason) || '本店还没有配置开盲盒活动') +
        '<span>' + esc((r && r.scopeNote) || '可在电脑端商家后台创建') + '</span></div>' +
        reloadBtn(key, '刷新');
    } else {
      var boxes = rows(r);
      h += '<div class="radar">' +
        '<div><div class="k">盲盒</div><div class="v">' + esc(dash(r.total)) +
          '<small>个</small></div><div class="d">本店全部</div></div>' +
        '<div><div class="k">状态 ACTIVE</div><div class="v">' + esc(dash(r.activeCount)) +
          '<small>个</small></div><div class="d">后台状态</div></div>' +
        '<div><div class="k">奖品总数</div><div class="v">' +
          esc(dash(sumField(boxes, 'prizeCount'))) + '<small>个</small></div>' +
          '<div class="d">全部盲盒合计</div></div>' +
        '</div>';
      for (var i = 0; i < boxes.length; i++) {
        var b = boxes[i];
        h += '<div class="block">' +
          '<div class="bh"><b>' + esc(b.title || '未命名盲盒') + '</b>' +
          '<span class="rt"><span class="tag ' +
          (b.statusCn === '进行中' ? 'jade' : (b.statusCn === '已过期' ? 'amber' : 'ghost')) +
          '"><i></i>' + esc(b.statusCn || '—') + '</span></span></div>' +
          (b.description ? '<div style="font-size:12px; line-height:1.7; color:var(--sub)">' +
            esc(b.description) + '</div>' : '') +
          kv('起止时间', dash(b.startTime) + ' ~ ' + dash(b.endTime), true) +
          kv('最低消费', money(b.minOrderAmount), true) +
          kv('每人最多', dash(b.maxOpenPerPerson) + ' 次', true) +
          kv('奖品 / 记录', dash(b.prizeCount) + ' / ' + dash(b.recordCount), true) +
          kv('后台状态', dash(b.status), true) +
          (b.statusNote ? '<div class="menote" style="margin:8px 0 0">' +
            esc(b.statusNote) + '</div>' : '') +
          '<div class="inline-in" style="margin-top:10px">' +
          '<button data-bzact="prizes" data-bzid="' + esc(b.id) + '">' +
          '看奖品（' + esc(dash(b.prizeCount)) + '）</button></div>' +
          '</div>';
      }
    }

    /* ---- A2 奖品（点「看奖品」后加载）---- */
    h += '<div id="bxPrizes"></div>';

    /* ---- A3 抽取记录 ---- */
    h += '<div class="grp"><b>抽取记录</b><em id="bxRecN">—</em></div>' +
      '<div id="bxRecords"></div>';

    h += foot(r, '<div class="gap"><div class="hh"><b>这一屏能做什么</b>' +
      '<span class="tag ghost"><i></i>只读</span></div>' +
      '<p>开盲盒是<b>顾客</b>参与的活动：下单达标后抽一次奖，奖品当场抵或线上自动送。' +
      'App 这一屏只能<b>看</b>本店的盲盒配置、奖品和抽取记录；' +
      '「暂停活动」「重播开盒」这些按钮已移除 —— 开奖接口还没有 HTTP 出口，' +
      '做成按钮点了也不会发生任何事。</p></div>');

    box.innerHTML = h;

    var cnt = el('bxCnt');
    if (cnt && r) cnt.textContent = r.total ? String(r.total) : '—';
    renderPrizes();
    loadRecords();
  }

  function sumField(list, field) {
    var sum = 0, any = false;
    for (var i = 0; i < list.length; i++) {
      var v = Number(list[i][field]);
      if (!isNaN(v) && isFinite(v)) { sum += v; any = true; }
    }
    return any ? sum : null;
  }

  /** A2 奖品：只有点了「看奖品」才拉（不预拉一堆用不上的请求） */
  function renderPrizes() {
    var box = el('bxPrizes');
    if (!box) return;
    var st = S.box;
    if (!st.prizes && !st.prizeErr) { box.innerHTML = ''; return; }
    if (st.prizeErr) {
      box.innerHTML = '<div class="mempty">奖品没拉到<span>' + esc(st.prizeErr) +
        '</span></div>';
      return;
    }
    var r = st.prizes;
    var h = '<div class="grp"><b>奖品</b><em>' + esc(dash(r.total)) + ' 个</em></div>';
    if (!r || r.hasData === false || !rows(r).length) {
      h += '<div class="mempty">' +
        esc((r && r.emptyReason) || '这个盲盒还没有配置奖品') +
        '<span>奖品在电脑端商家后台配置</span></div>';
    } else {
      h += '<div class="block" style="padding:10px 14px">';
      var list = rows(r);
      for (var i = 0; i < list.length; i++) {
        var p = list[i];
        h += '<div class="item-row" style="padding:8px 0">' +
          '<span class="nm"><b>' + esc(p.prizeName || '未命名奖品') + '</b>' +
          '<small>' + esc(dash(p.prizeTypeCn)) +
          (p.prizeValue != null ? ' · 面值 ' + esc(money(p.prizeValue)) : '') +
          (p.probability != null ? ' · 概率 ' + esc(String(p.probability)) : '') +
          ' · ' + esc(dash(p.usedQuantity)) + '/' + esc(dash(p.totalQuantity)) +
          '</small></span>' +
          '<span style="flex:none"><span class="tag ' +
          (p.statusCn === '可抽取' ? 'jade' : 'ghost') + '"><i></i>' +
          esc(p.statusCn || '—') + '</span></span></div>';
      }
      h += '</div>';
    }
    box.innerHTML = h;
  }

  function loadPrizes(id) {
    var st = S.box;
    st.prizeErr = '';
    st.prizes = null;
    st.prizeBoxId = String(id);
    AppApi.blindBoxPrizes(id).then(function (r) {
      if (st.prizeBoxId !== String(id)) return;
      if (!r || r.success !== true) {
        st.prizes = null;
        st.prizeErr = msgOf(r, '奖品没拉到');
      } else {
        st.prizes = r;
      }
      renderPrizes();
    }, function () {
      if (st.prizeBoxId !== String(id)) return;
      st.prizes = null;
      st.prizeErr = '奖品没拉到（检查网络）';
      renderPrizes();
    });
  }

  /** A3 抽取记录：随列表一起拉（一次请求，不逐行查） */
  function loadRecords() {
    var box = el('bxRecords');
    if (!box) return;
    AppApi.blindBoxRecords().then(function (r) {
      if (!r || r.success !== true) {
        box.innerHTML = '<div class="mempty">记录没拉到<span>' +
          esc(msgOf(r, '检查网络后重试')) + '</span></div>';
        var n = el('bxRecN');
        if (n) n.textContent = '—';
        return;
      }
      var n = el('bxRecN');
      if (n) n.textContent = r.total ? String(r.total) : '—';
      if (r.hasData === false || !rows(r).length) {
        box.innerHTML = '<div class="mempty" style="padding:18px 10px">' +
          esc(r.emptyReason || '本店还没有开盲盒记录') +
          '<span>顾客开盒后才会产生记录</span></div>';
        return;
      }
      var h = '<div class="block" style="padding:10px 14px">';
      var list = rows(r);
      for (var i = 0; i < list.length; i++) {
        var rec = list[i];
        h += '<div class="item-row" style="padding:8px 0">' +
          '<span class="nm"><b>' + esc(rec.prizeName || '（无奖品名）') + '</b>' +
          '<small>' + esc(dash(rec.prizeTypeCn)) +
          ' · ' + esc(dash(rec.claimedAt || rec.createdAt)) + '</small></span>' +
          '<span style="flex:none"><span class="tag ghost"><i></i>' +
          esc(rec.statusCn || '—') + '</span></span></div>';
      }
      h += '</div>';
      box.innerHTML = h;
    }, function () {
      box.innerHTML = '<div class="mempty">记录没拉到<span>检查网络后重试</span></div>';
    });
  }

  // ------------------------------------------------------------------
  // 渲染 ②：s-boxdraw 开盒瞬间（档D —— 只换如实批次说明）
  // ------------------------------------------------------------------
  function renderBoxdraw() {
    var box = el(CFG.boxdraw.box);
    if (!box) return;
    box.innerHTML = '<div class="block" style="padding:14px">' +
      '<div class="bh"><b>开盒瞬间</b>' +
      '<span class="tag ghost"><i></i>第 4 批承接</span></div>' +
      '<div style="font-size:12.5px; line-height:1.85">' +
      '这一屏是<b>顾客开盒那一瞬间</b>的动画与开奖结果，属于顾客端承接，' +
      '排在第 4 批。' +
      '原因很实在：<b>开奖接口还没有 HTTP 出口</b>（后台的 openBox 只有服务层方法，' +
      '没有对外接口），现在做出来必然是假动画 —— 顾客看到一个假的开奖过程，' +
      '比看不到更糟。</div>' +
      '<div class="menote" style="margin:8px 0 0">' +
      '店员在 App 里能看的，是开盲盒的配置、奖品和抽取记录（在「开盲盒」屏）。</div>' +
      '</div>';
  }

  // ------------------------------------------------------------------
  // 渲染 ③：s-deco 店铺装修（A4）
  // ------------------------------------------------------------------
  function renderDeco() {
    var key = 'deco';
    var cfg = CFG[key];
    var box = el(cfg.box);
    if (!box) return;
    var st = S[key];
    var r = st.data;

    if (st.loading && !r) {
      box.innerHTML = '<div class="mempty">正在读店铺装修数据…' +
        '<span>只显示本店真实记录</span></div>';
      return;
    }
    if (st.err) {
      box.innerHTML = '<div class="mempty">数据没拉到 · 重试<span>' + esc(st.err) +
        '</span></div>' + reloadBtn(key, '重新加载');
      return;
    }

    var h = '<div class="grp"><b>装修方案</b><em id="dcCnt2">—</em></div>';
    if (!r || r.hasData === false || !rows(r).length) {
      h += '<div class="mempty">' +
        esc((r && r.emptyReason) || '本店还没有配置店铺装修方案') +
        '<span>' + esc((r && r.scopeNote) || '可在电脑端商家后台配置') + '</span></div>' +
        reloadBtn(key, '刷新');
    } else {
      h += '<div class="radar">' +
        '<div><div class="k">方案</div><div class="v">' + esc(dash(r.total)) +
          '<small>套</small></div><div class="d">本店全部</div></div>' +
        '<div><div class="k">已发布</div><div class="v">' + esc(dash(r.publishedCount)) +
          '<small>套</small></div><div class="d">后台状态</div></div>' +
        '<div><div class="k">当前生效</div><div class="v" style="font-size:15px">' +
          (r.currentId == null ? '无' : '#' + esc(dash(r.currentId))) +
          '</div><div class="d">优先已发布</div></div>' +
        '</div>';
      var list = rows(r);
      for (var i = 0; i < list.length; i++) {
        var d = list[i];
        h += '<div class="block">' +
          '<div class="bh"><b>' + esc(d.templateName || '未命名方案') + '</b>' +
          '<span class="rt"><span class="tag ' +
          (d.statusCn === '已发布' ? 'jade' : 'ghost') + '"><i></i>' +
          esc(d.statusCn || '—') + '</span></span></div>' +
          kv('主色 / 辅色', dash(d.primaryColor) + ' / ' + dash(d.secondaryColor), true) +
          kv('背景色', dash(d.backgroundColor), true) +
          kv('Banner / Logo',
            (d.bannerImage ? '有' : '无') + ' / ' + (d.logoImage ? '有' : '无'), false) +
          kv('首页模块', d.homeModules ? '已配置' : '未配置', false) +
          kv('创建时间', dash(d.createdAt), true) +
          kv('发布时间', dash(d.publishedAt), true) +
          (d.isCurrent === true ? '<div class="menote" style="margin:8px 0 0">' +
            '<b>当前生效</b>：优先取已发布方案，没有已发布才回落最近一条。</div>' : '') +
          '</div>';
      }
    }

    h += foot(r, '<div class="gap"><div class="hh"><b>只接了装修方案列表</b>' +
      '<span class="tag amber"><i></i>子页签未接</span></div>' +
      '<p>目录里「店铺模板 / 页面装修 / 图片空间 / 店铺配置」四个入口统一落到这一屏。' +
      '它们没有四个独立的数据源 —— 装修方案表里只有一份布局 JSON 和一份首页模块 JSON，' +
      '拆成四页签就只能是四个空壳。装修的编辑与发布仍在电脑端商家后台。</p></div>');

    box.innerHTML = h;

    var c1 = el('dcCnt');
    var c2 = el('dcCnt2');
    if (r) {
      if (c1) c1.textContent = r.total ? String(r.total) + ' 套' : '';
      if (c2) c2.textContent = r.total ? String(r.total) : '—';
    }
  }

  // ------------------------------------------------------------------
  // 渲染 ④：s-charge 知遇会员（六子态）
  // ------------------------------------------------------------------
  function renderCharge() {
    var key = 'charge';
    var cfg = CFG[key];
    var box = el(cfg.box);
    if (!box) return;
    var st = S[key];

    if (st.loading && !st.data && !st.sub) {
      box.innerHTML = '<div class="mempty">正在读知遇会员数据…' +
        '<span>只显示本店真实记录</span></div>';
      return;
    }
    if (st.err) {
      box.innerHTML = '<div class="mempty">数据没拉到 · 重试<span>' + esc(st.err) +
        '</span></div>' + reloadBtn(key, '重新加载');
      return;
    }

    var zt = st.zt || '';
    var h = '<div class="grp"><b>' + esc(ztCn(zt)) + '</b><em>只读</em></div>';

    /* 子态：走既有真端点，不新建 */
    if (zt && st.sub) {
      h += renderSub(zt, st.sub);
    } else if (zt && st.subErr) {
      h += '<div class="mempty">数据没拉到 · 重试<span>' + esc(st.subErr) + '</span></div>' +
        reloadBtn(key, '重新加载');
    } else if (!zt) {
      /* 无 zt：A7 知遇会员概览 */
      var r = st.data;
      if (!r || r.hasData === false) {
        h += '<div class="mempty">' +
          esc((r && r.emptyReason) || '本店还没有知遇会员裂变数据') +
          '<span>' + esc((r && r.scopeNote) || '可在电脑端商家后台查看') + '</span></div>' +
          reloadBtn(key, '刷新');
      } else {
        h += '<div class="radar">' +
          '<div><div class="k">待审提现</div><div class="v">' +
            esc(dash(r.pendingWithdrawCount)) + '<small>笔</small></div>' +
            '<div class="d">金额 ' + esc(money(r.pendingWithdrawAmount)) + '</div></div>' +
          '<div><div class="k">裂变会员</div><div class="v">' + esc(dash(r.memberCount)) +
            '<small>人</small></div><div class="d">本店累计</div></div>' +
          '<div><div class="k">数据口径</div><div class="v" style="font-size:15px">本店</div>' +
            '<div class="d">裂变与提现</div></div>' +
          '</div>';
        h += foot(r, '<div class="gap"><div class="hh"><b>这一屏是 6 个子态之一</b>' +
          '<span class="tag ghost"><i></i>按入口切</span></div>' +
          '<p>提现审核在<b>提现审核</b>屏（真的发起微信商家转账，不在这一屏）；' +
          '收款流水、对账单、会员储值各有各的真端点，这里不重复造。</p></div>');
      }
    }
    box.innerHTML = h;
  }

  function ztCn(zt) {
    if (zt === 'withdraw') return '提现记录';
    if (zt === 'pay') return '收款流水';
    if (zt === 'settle') return '分润结算';
    if (zt === 'members') return '会员名单';
    if (zt === 'fission') return '裂变拉新';
    return '知遇会员';
  }

  /**
   * 六个子态的渲染：每段只显示该子态真实有的数据；
   * 没有数据的给 hasData:false + 人话原因，不摆空壳。
   */
  function renderSub(zt, r) {
    var h = '';
    if (zt === 'withdraw') {
      var list = rows(r);
      h += '<div class="radar">' +
        '<div><div class="k">提现笔数</div><div class="v">' + esc(dash(r.total)) +
          '<small>笔</small></div><div class="d">本店记录</div></div>' +
        '<div><div class="k">待审</div><div class="v">' + esc(dash(r.pendingCount)) +
          '<small>笔</small></div><div class="d">金额 ' +
          esc(money(r.pendingAmount)) + '</div></div>' +
        '<div><div class="k">打款</div><div class="v" style="font-size:15px">提现审核屏</div>' +
          '<div class="d">不在本屏</div></div>' +
        '</div>';
      if (!list.length) {
        h += '<div class="mempty">本店还没有提现申请</div>';
      } else {
        h += '<div class="block" style="padding:10px 14px">';
        for (var i = 0; i < list.length; i++) {
          var w = list[i];
          h += '<div class="item-row" style="padding:8px 0">' +
            '<span class="nm"><b>' + esc(money(w.amount)) + '</b>' +
            '<small>' + esc(dash(w.statusCn || w.status)) +
            ' · ' + esc(dash(w.createdAt)) +
            (w.feeAmount != null ? ' · 手续费 ' + esc(money(w.feeAmount)) : '') +
            '</small></span>' +
            '</div>';
        }
        h += '</div>';
      }
      h += '<div class="menote">这一屏只读列表。打款与驳回在「提现审核」屏，' +
        '那边才是真的发起微信商家转账。</div>';
      return h;
    }

    if (zt === 'pay') {
      var pays = rows(r.list || []);
      h += '<div class="radar">' +
        '<div><div class="k">实收</div><div class="v" style="font-size:17px">' +
          esc(money(r.summary && r.summary.paidTotal)) + '</div>' +
          '<div class="d">全店累计</div></div>' +
        '<div><div class="k">笔数</div><div class="v">' +
          esc(dash(r.summary && r.summary.paidCount)) + '<small>笔</small></div>' +
          '<div class="d">已收款</div></div>' +
        '<div><div class="k">待支付</div><div class="v">' +
          esc(dash(r.summary && r.summary.pendingCount)) + '<small>笔</small></div>' +
          '<div class="d">已发起未付</div></div>' +
        '</div>';
      if (!pays.length) {
        h += '<div class="mempty">这个筛选下没有收款记录</div>';
      } else {
        h += '<div class="block" style="padding:10px 14px">';
        for (var j = 0; j < pays.length; j++) {
          var p = pays[j];
          h += '<div class="item-row" style="padding:8px 0">' +
            '<span class="nm"><b>' + esc(money(p.amount)) + '</b>' +
            '<small>' + esc(dash(p.platform)) +
            (p.customer ? ' · ' + esc(p.customer) : '') +
            ' · ' + esc(dash(p.at)) + '</small></span>' +
            '<span style="flex:none"><span class="tag jade"><i></i>' +
            esc(p.status || '—') + '</span></span></div>';
        }
        h += '</div>';
      }
      h += '<div class="menote">这里显示收款记录明细；扫码收款码在「收款流水」屏，' +
        '那边是真正的扫码收款入口。</div>';
      return h;
    }

    if (zt === 'settle') {
      /* 复用 AppApi.settlements()：返回 {summary{allCount,paidCount,netPaidTotal}, list[]}。
         它的 summary 是「已结算净额合计」（PENDING 不进合计，那是还没到手的数）——
         所以这里只报这三个真字段，不编「本月待结」。 */
      var sm = r.summary || {};
      var stl = rows(r.list || []);
      h += '<div class="radar">' +
        '<div><div class="k">已结算净额</div><div class="v" style="font-size:17px">' +
          esc(money(sm.netPaidTotal)) + '</div><div class="d">PAID 合计</div></div>' +
        '<div><div class="k">已结算</div><div class="v">' + esc(dash(sm.paidCount)) +
          '<small>期</small></div><div class="d">共 ' + esc(dash(sm.allCount)) + ' 期</div></div>' +
        '<div><div class="k">待结算</div><div class="v">' +
          esc(dash(Number(sm.allCount || 0) - Number(sm.paidCount || 0))) +
          '<small>期</small></div><div class="d">还没到手</div></div>' +
        '</div>';
      h += '<div class="grp"><b>结算单</b><em>' + stl.length + ' 期</em></div>';
      if (!stl.length) {
        h += '<div class="mempty">平台还没给本店出账单</div>';
      } else {
        h += '<div class="block" style="padding:10px 14px">';
        for (var s = 0; s < stl.length; s++) {
          var st = stl[s];
          h += '<div class="item-row" style="padding:8px 0">' +
            '<span class="nm"><b>' + esc(dash(st.no)) + '</b>' +
            '<small>' + esc(dash(st.period)) + ' · ' + esc(dash(st.orderCount)) +
            ' 单 · 佣金 ' + esc(dash(st.commissionAmount)) + '</small></span>' +
            '<span style="flex:none; display:flex; align-items:center; gap:6px">' +
            '<span class="pr">' + esc(money(st.netAmount)) + '</span>' +
            '<span class="tag ghost"><i></i>' + esc(dash(st.status)) + '</span></span></div>';
        }
        h += '</div>';
      }
      h += '<div class="menote">对账单由平台按 lc_settlement 出，' +
        '门店端不能改、不能补；金额错了走申诉，不改账单本身。' +
        '佣金与平台费是合同系数（后台 ai.brand.* 之外的结算配置），不是每笔单独算再相加。</div>';
      return h;
    }

    if (zt === 'members') {
      /* 复用 AppApi.searchMember('')：返回 {list[], total, isRecent}。
         会员的成交统计在「顾客消费明细」屏（AppApi.customerList），这里不重复算。 */
      var ms = rows(r.list || []);
      h += '<div class="radar">' +
        '<div><div class="k">会员</div><div class="v">' + esc(dash(r.total)) +
          '<small>人</small></div><div class="d">本店</div></div>' +
        '<div><div class="k">本页</div><div class="v">' + esc(dash(ms.length)) +
          '<small>人</small></div><div class="d">最多 20 条</div></div>' +
        '<div><div class="k">成交统计</div><div class="v" style="font-size:15px">另屏</div>' +
          '<div class="d">顾客消费明细</div></div>' +
        '</div>';
      if (!ms.length) {
        h += '<div class="mempty">本店还没有会员记录</div>';
      } else {
        h += '<div class="block" style="padding:10px 14px">';
        for (var k = 0; k < ms.length; k++) {
          var m = ms[k];
          h += '<div class="item-row" style="padding:8px 0">' +
            '<span class="nm"><b>' + esc(m.name || m.phone || '（未留名）') + '</b>' +
            '<small>' + esc(F.phone(m.phone)) +
            (m.lastVisitAt ? ' · 最近到店 ' + esc(String(m.lastVisitAt).slice(0, 16)) : '') +
            '</small></span>' +
            '<span style="flex:none"><span class="tag ghost"><i></i>' +
            esc(dash(m.memberLevel)) + '</span></span></div>';
        }
        h += '</div>';
      }
      h += '<div class="menote">会员的储值与积分在「会员中心」看；' +
        '这一屏只列本店会员名单（最多 20 条）。</div>';
      return h;
    }

    if (zt === 'fission') {
      /* 复用 AppApi.boardStats()：返回 {kpi{名称:[值, 副文案]}, ...}，
         与 PC「全渠道运营控制大屏」同一份取数代码，两处数字必然对得上。
         这一段是「裂变拉新」，所以只取 KPI 里与裂变有关的几项 ——
         把「今日交易额」「客单价」这些跟裂变无关的也列进来，等于换个标题骗人。 */
      var kpi = r.kpi || {};
      var keys = Object.keys(kpi);
      var picked = [];
      for (var kk = 0; kk < keys.length; kk++) {
        if (keys[kk].indexOf('裂变') >= 0) picked.push(keys[kk]);
      }
      h += '<div class="grp"><b>裂变 KPI</b><em>' + picked.length + ' 项</em></div>';
      if (!picked.length) {
        h += '<div class="mempty">暂时没有可汇总的裂变数据' +
          '<span>其它经营指标在「经营分析」屏</span></div>';
      } else {
        h += '<div class="block" style="padding:10px 14px">';
        for (var q = 0; q < picked.length; q++) {
          var val = kpi[picked[q]];
          var v0 = Array.isArray(val) ? val[0] : val;
          var v1 = Array.isArray(val) ? val[1] : '';
          h += kv(picked[q], dash(v0) + (v1 ? ' · ' + esc(String(v1)) : ''), true);
        }
        h += '</div>';
      }
      h += '<div class="menote">数字与 PC「全渠道运营控制大屏」同源，口径一致；' +
        '提现打款在「提现审核」屏（那里才真的发起微信商家转账）。</div>';
      return h;
    }

    return '<div class="mempty">这个子态暂时没有内容</div>';
  }

  /** 子态取数：走既有真端点 */
  function loadSub(zt) {
    var st = S.charge;
    st.sub = null;
    st.subErr = '';
    st.loading = true;
    renderCharge();
    if (!zt) { st.loading = false; renderCharge(); return; }

    var p;
    if (zt === 'withdraw') {
      p = AppApi.fissionWithdraws({});
    } else if (zt === 'pay') {
      p = AppApi.payments('ALL', 1, 30);
    } else if (zt === 'settle') {
      p = AppApi.settlements();
    } else if (zt === 'members') {
      p = AppApi.searchMember('');
    } else if (zt === 'fission') {
      p = AppApi.boardStats();
    } else {
      renderCharge();
      return;
    }

    p.then(function (r) {
      st.loading = false;
      if (!r || r.success !== true) {
        st.sub = null;
        st.subErr = msgOf(r, '数据没拉到 · 重试');
      } else {
        st.sub = r;
      }
      renderCharge();
    }, function () {
      st.loading = false;
      st.sub = null;
      st.subErr = '数据没拉到 · 重试（检查网络）';
      renderCharge();
    });
  }

  // ------------------------------------------------------------------
  // 取数
  // ------------------------------------------------------------------
  function load(key) {
    var cfg = CFG[key];
    var st = S[key];
    if (!cfg || !st) return;
    if (key === 'boxdraw') { renderBoxdraw(); return; }
    if (key === 'charge') {
      /* 有 zt 的子态走自己的端点（withdraw/pay/settle/members/fission），
         不必再拉一次概览 —— 门店现场 4G，一次多余请求就多一次转圈。
         只有无 zt 的落地页才用 /zy/overview。 */
      if (st.zt) { loadSub(st.zt); return; }
    }
    if (st.loading) return;
    st.loading = true;
    st.err = '';
    renderFor(key);
    var p;
    if (key === 'box') {
      p = AppApi.blindBoxes();
    } else if (key === 'deco') {
      p = AppApi.decorations();
    } else {
      p = AppApi.zyOverview();
    }
    p.then(function (r) {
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
    if (key === 'box') renderBox();
    else if (key === 'boxdraw') renderBoxdraw();
    else if (key === 'deco') renderDeco();
    else if (key === 'charge') renderCharge();
  }

  // ------------------------------------------------------------------
  // 交互
  // ------------------------------------------------------------------
  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var btn = t.closest('[data-bzact]');
    if (!btn) return;
    e.preventDefault();
    var act = btn.getAttribute('data-bzact');
    var key = btn.getAttribute('data-bzkey');
    if (act === 'reload') {
      if (key === 'charge') { loadSub(S.charge.zt); }
      else if (key) { load(key); }
      return;
    }
    if (act === 'prizes') {
      var id = btn.getAttribute('data-bzid');
      if (id) loadPrizes(id);
      return;
    }
  });

  // ------------------------------------------------------------------
  // 进入 / 深链
  // ------------------------------------------------------------------
  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail) return;
    var key = ID2KEY[e.detail.id];
    if (!key) return;
    var params = e.detail.params || {};
    if (key === 'charge') {
      /* 六子态由 params.zt 决定（壳的 EXTRA_ATTRS 含 data-zt） */
      S.charge.zt = params.zt || '';
      load('charge');
      return;
    }
    load(key);
  });

  /* 深链直接落屏时补一次 */
  var p0 = window.__screenParams || {};
  for (var k in CFG) {
    if (!Object.prototype.hasOwnProperty.call(CFG, k)) continue;
    var scr = el(CFG[k].screen);
    if (scr && scr.classList && scr.classList.contains('on')) {
      if (k === 'charge') {
        S.charge.zt = p0.zt || '';
        load('charge');
      } else {
        load(k);
      }
    }
  }
})();
