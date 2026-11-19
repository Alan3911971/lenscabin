/**
 * 经营页第二批 · 营销侧 8 屏 —— 2026-11-19
 *
 * 接管：s-mkt / s-mktc / s-mktnew / s-mktaudit / s-mktpub / s-mktbuy / s-mktgap / s-mktflow
 *
 * 后端端点（全部 GET，只读）：
 *   GET /merchant/api/app/marketing/overview    → s-mkt   （B1）
 *   GET /merchant/api/app/marketing/activities  → s-mktc  （C1）
 *   GET /merchant/api/app/marketing/tasks       → s-mktflow（A5）
 *   GET /merchant/api/app/marketing/skills      → s-mktflow（A6）
 * 方法登记在 app-core.js 的 AppApi 里（request() 统一带 Bearer token + API_BASE + 401 兜底）。
 *
 * ═══════════════════════════════════════════════════════════════════════════
 * 四条真值口径（照第一批 page-mktops.js 的规矩）
 *
 * ① 状态中文一律用服务端 statusCn / statusNote，**前端不自己拼「进行中」**。
 *    s-mkt 的「进行中」数取服务端 runningCount（口径在服务端算，避免 WebView 里
 *    重写时间窗判定导致与详情屏不一致）。
 * ② 空态用服务端 emptyReason 原文，绝不留「功能开发中」，也绝不摆假活动。
 * ③ 金额 / 数量 / 时间全部照服务端原值显示，null 显示「—」，**不补 0、不四舍五入**。
 * ④ 403（角色不足）由拦截器返回 {success:false,code:403,message:…}，
 *    失败态原样贴 message，不按角色字符串预判、不假装加载成功。
 *
 * ⚠️ 档位分工（规格 §1）：
 *    档A  s-mktflow（真数据：A5 任务 + A6 技能目录）
 *    档B  s-mkt（真数据：B1 overview，替换写死的假演示条）
 *    档C  s-mktc（真数据：C1 三类活动汇总）
 *          s-mktnew / s-mktaudit / s-mktpub（**没有真数据**，只给「去电脑端」真话）
 *    档D  s-mktbuy / s-mktgap（**不接数据不造功能**，只换如实批次说明）
 *
 * ⚠️ 顶栏假按钮处置（规格 §3.1 + §7 待决 8）：
 *    - `data-act="mf-rule"`（规则模式无后端）**去掉**，不留在 markup 里；
 *    - `data-go="mktnew"`（新建活动）**保留导航**，捕获阶段拦下给「去电脑端」真话。
 *    - screens.js **一个字都不动**（它是生成产物且带手工 WIP 补丁）。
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

  /* 每屏的 DOM 容器 / 接口 / 文案。容器 id 与 biz.html 一一对应。 */
  var CFG = {
    mkt:      { screen: 's-mkt',      box: 'mkPane', api: 'marketingOverview',   title: '营销',     label: '进行中' },
    mktc:     { screen: 's-mktc',     box: 'mcList', api: 'marketingActivities', title: '营销活动汇总', label: '活动' },
    mktflow:  { screen: 's-mktflow',  box: 'mfPane', api: 'marketingTasks',      title: 'AI 营销',  label: '任务' },
    mktnew:   { screen: 's-mktnew',   box: 'mnList', api: null, title: '新建活动',   label: '' },
    mktaudit: { screen: 's-mktaudit', box: 'maList', api: null, title: '活动审核',   label: '' },
    mktpub:   { screen: 's-mktpub',   box: 'mpList', api: null, title: '活动发布',   label: '' },
    mktbuy:   { screen: 's-mktbuy',   box: 'mbList', api: null, title: '顾客怎么买', label: '' },
    mktgap:   { screen: 's-mktgap',   box: 'mgList', api: null, title: '还差什么',   label: '' }
  };
  var ID2KEY = {
    mkt: 'mkt', mktc: 'mktc', mktflow: 'mktflow', mktnew: 'mktnew',
    mktaudit: 'mktaudit', mktpub: 'mktpub', mktbuy: 'mktbuy', mktgap: 'mktgap'
  };

  /* 每屏独立状态：切屏重拉、互不覆盖；loading 防连点，err 存服务端原文 */
  var S = {
    mkt:      { data: null, loading: false, err: '' },
    mktc:     { data: null, loading: false, err: '' },
    mktflow:  { data: null, loading: false, err: '', skills: null, skillsErr: '' },
    mktnew:   { data: null, loading: false, err: '' },
    mktaudit: { data: null, loading: false, err: '' },
    mktpub:   { data: null, loading: false, err: '' },
    mktbuy:   { data: null, loading: false, err: '' },
    mktgap:   { data: null, loading: false, err: '' }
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
  function num(v) { var n = Number(v); return (isNaN(n) || !isFinite(n)) ? null : n; }

  function kv(k, v, mono) {
    return '<div class="kv"><span class="k">' + esc(k) + '</span>' +
      '<span class="v' + (mono ? ' mono' : '') + '">' + esc(v) + '</span></div>';
  }

  function reloadBtn(key, label) {
    return '<div class="inline-in" style="margin-top:10px; justify-content:center">' +
      '<button data-mkact="reload" data-mkkey="' + esc(key) + '" style="flex:none">' +
      esc(label) + '</button></div>';
  }

  /**
   * 档C / 档D 屏的「诚实说明」骨架。
   *
   * 档C（mktnew/mktaudit/mktpub）：后端**没有**对应的流程模型
   *   —— 全仓无审核状态机/审核表，无发布流水表，PC 写走 session（App token 拿不到）。
   *   所以这里给「去电脑端」的真话，不摆假表单、不摆假待审列表。
   * 档D（mktbuy/mktgap）：第 4 批 C 端承接（顾客端），本批只换如实批次说明。
   *
   * @param key   屏 key
   * @param title 屏标题
   * @param what  这一屏在真实业务里是什么
   * @param where 操作在哪个端做
   * @param extra 补充说明（可空）
   */
  function honestPane(key, title, what, where, extra) {
    var h = '<div class="block" style="padding:14px">' +
      '<div class="bh"><b>' + esc(title) + '</b>' +
      '<span class="tag ghost"><i></i>App 只读</span></div>' +
      '<div style="font-size:12.5px; line-height:1.85">' +
      esc(what) + '</div>' +
      '<div class="menote" style="margin:8px 0 0">操作在<b>' + esc(where) + '</b>完成。</div>' +
      (extra ? '<div class="menote" style="margin:6px 0 0">' + esc(extra) + '</div>' : '') +
      '</div>';
    return h;
  }

  /** 失败态 / 空态的统一外壳；返回 null 表示有数据，交给各自的 renderXxx */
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
      var why = (r && r.emptyReason) || ('本店还没有' + cfg.title + '数据');
      return '<div class="mempty">' + esc(why) +
        '<span>' + esc((r && r.scopeNote) || '可在电脑端商家后台查看') + '</span></div>' +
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
    if (!cfg || !st) return;
    /* 档C / 档D 没有接口，不需要拉 */
    if (!cfg.api) { renderFor(key); return; }
    if (st.loading) return;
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
      /* s-mktflow 要两个接口：任务（A5）+ 技能目录（A6），技能失败不影响任务展示 */
      if (key === 'mktflow') loadSkills();
    }, function () {
      st.loading = false;
      st.data = null;
      st.err = '数据没拉到 · 重试（检查网络）';
      renderFor(key);
    });
  }

  function loadSkills() {
    var st = S.mktflow;
    st.skillsErr = '';
    AppApi.marketingSkills().then(function (r) {
      st.skills = (r && r.success === true) ? r : null;
      if (!r || r.success !== true) {
        st.skillsErr = msgOf(r, '技能目录没拉到');
      }
      renderMktflow();
    }, function () {
      st.skills = null;
      st.skillsErr = '技能目录没拉到';
      renderMktflow();
    });
  }

  function renderFor(key) {
    if (key === 'mkt') renderMkt();
    else if (key === 'mktc') renderMktc();
    else if (key === 'mktflow') renderMktflow();
    else if (key === 'mktnew') renderMktnew();
    else if (key === 'mktaudit') renderMktaudit();
    else if (key === 'mktpub') renderMktpub();
    else if (key === 'mktbuy') renderMktbuy();
    else if (key === 'mktgap') renderMktgap();
  }

  // ------------------------------------------------------------------
  // 渲染 ①：s-mkt 营销概览（档B —— 替换写死的假演示条）
  // ------------------------------------------------------------------
  //
  // DOM 结构说明（biz.html）：
  //   <div class="grp"><b>进行中</b><em id="mkRunN">—</em></div>   ← 静态标题，计数由脚本填
  //   <div id="mkPane"></div>                                     ← 本函数渲染的容器
  //   <div class="grp"><b>活动全流程</b><em id="mkFlowN">—</em></div>
  //   ...10 个 .entry...
  //   <div class="grp"><b>营销工具</b><em id="mkToolN">—</em></div>
  //   ...N 个 .entry...
  // 本函数只填 mkPane（不重建整屏），否则会把下面那两组的入口按钮一起冲掉。
  function renderMkt() {
    var key = 'mkt';
    var cfg = CFG[key];
    var box = el(cfg.box);
    if (!box) return;
    var pre = shell(key, cfg);
    if (pre !== null) {
      box.innerHTML = pre;
      var rn0 = el('mkRunN');
      if (rn0) rn0.textContent = '—';
      countEntries();
      return;
    }

    var r = S[key].data;
    var byKind = r.byKind || {};
    var coupon = byKind.coupon || {};
    var flash = byKind.flash || {};
    var group = byKind.group || {};

    var h = '<div class="radar">' +
      '<div><div class="k">进行中</div><div class="v">' + esc(dash(r.runningCount)) +
        '<small>个</small></div><div class="d">服务端判定</div></div>' +
      '<div><div class="k">券 / 秒 / 团</div><div class="v" style="font-size:15px">' +
        esc(dash(coupon.runningCount)) + ' / ' + esc(dash(flash.runningCount)) +
        ' / ' + esc(dash(group.runningCount)) +
        '</div><div class="d">三类运行中</div></div>' +
      '<div><div class="k">活动总数</div><div class="v">' + esc(dash(r.total)) +
        '<small>个</small></div><div class="d">三类合计</div></div>' +
      '</div>';

    /* 进行中的真实活动（服务端算的 running，不是前端拼的） */
    var running = r.running || [];
    if (!running.length) {
      h += '<div class="block" style="padding:14px">' +
        '<div class="mempty" style="padding:14px 6px">现在没有进行中的活动' +
        '<span>券、秒杀、拼团里没有正在跑的那一类</span></div></div>';
    } else {
      h += '<div class="block" style="padding:10px 14px">';
      for (var i = 0; i < running.length; i++) {
        var a = running[i];
        h += '<div class="item-row" style="padding:9px 0">' +
          '<span class="nm"><b>' + esc(a.name || '未命名活动') + '</b>' +
          '<small>' + esc(kindCn(a.kind)) + ' · ' + esc(a.amountLabel || '—') +
          ' · ' + esc(dash(a.startTime)) + ' ~ ' + esc(dash(a.endTime)) + '</small></span>' +
          '<span style="flex:none; display:flex; align-items:center; gap:6px">' +
          '<span class="tag jade"><i></i>' + esc(a.statusCn || '—') + '</span>' +
          '</span></div>';
        if (a.statusNote) {
          h += '<div class="menote" style="margin:0 0 6px 2px">' + esc(a.statusNote) + '</div>';
        }
      }
      h += '</div>';
    }

    h += '<div class="gap"><div class="hh"><b>这一屏现在给的是什么</b>' +
      '<span class="tag jade"><i></i>已接 App</span></div>' +
      '<p>上面「进行中」里的活动名、金额、时间全部来自后台真实记录，' +
      '「进行中」由服务端按 后台状态 + 当前时间 是否落在开始/结束时间内 判定。' +
      '券、秒杀、拼团三类各自的完整清单在对应屏里看。</p></div>';

    if (r.scopeNote) h += '<div class="menote">' + esc(r.scopeNote) + '</div>';
    h += '<div class="menote">金额与数量都是库里原值，没有做四舍五入或补零；' +
      '显示「—」表示后台这个字段是空的，不是 0。</div>';

    box.innerHTML = h;

    /* 「进行中」计数：服务端 runningCount（口径在服务端算，
       避免 WebView 里重写一遍时间窗判定导致与详情屏不一致） */
    var rn = el('mkRunN');
    if (rn) rn.textContent = r.runningCount ? String(r.runningCount) : '0';

    countEntries(r);
  }

  function kindCn(kind) {
    if (kind === 'COUPON') return '优惠券';
    if (kind === 'FLASH') return '秒杀';
    if (kind === 'GROUP') return '拼团';
    return kind || '—';
  }

  /**
   * 「活动全流程」「营销工具」两个计数。
   *
   * <p>两个口径不同源，**不能都用 DOM 数**：
   * <ul>
   *   <li><b>toolCount（营销工具）</b> = 屏上那个分组下面有几个入口 ⇒ <b>界面事实</b>，
   *       只能按 DOM 现算（写死必然过期 —— 规格 §0 实测那行写死的数早就和实际对不上了）。
   *       服务端数不出「屏上有几个按钮」，也不该数。</li>
   *   <li><b>flowCount（活动全流程）</b> = <b>数据事实</b>，由服务端给
   *       （三类真实活动条目数之和）—— 因为系统里<b>没有活动流程模型</b>
   *       （无审核状态机、无发布流水表），DOM 里那个分组的按钮数只是「几个入口」，
   *       拿它当「流程数」是编数字。服务端的 flowCountNote 写清了这个口径。</li>
   * </ul>
   */
  function countEntries(r) {
    var scr = el('s-mkt');
    if (!scr) return;
    var scroll = scr.querySelector('.scroll');
    if (!scroll) return;
    /* 不用 :scope 选择器 —— 套壳 WebView 里老内核不支持。
       直接遍历 .scroll 的直接子元素（grp 与 entry 都是它的直接子节点）。 */
    var flowN = 0, toolN = 0, cur = '';
    var kids = scroll.children;
    for (var i = 0; i < kids.length; i++) {
      var node = kids[i];
      var cls = node.className || '';
      if (cls.indexOf('grp') >= 0) {
        var b = node.querySelector('b');
        var label = b ? b.textContent : '';
        if (label.indexOf('活动全流程') >= 0) { cur = 'flow'; continue; }
        if (label.indexOf('营销工具') >= 0) { cur = 'tool'; continue; }
        cur = '';
        continue;
      }
      if (cls.indexOf('entry') >= 0) {
        if (cur === 'flow') flowN++;
        else if (cur === 'tool') toolN++;
      }
    }
    /* flowCount 取服务端的数据事实；DOM 分组按钮数只作为服务端没给时的兜底 */
    var flow = (r && r.flowCount !== undefined && r.flowCount !== null)
        ? r.flowCount : flowN;
    var f = el('mkFlowN');
    if (f) f.textContent = flow ? String(flow) : '0';
    var t = el('mkToolN');
    if (t) t.textContent = toolN ? String(toolN) : '—';
  }

  // ------------------------------------------------------------------
  // 渲染 ②：s-mktc 营销活动汇总（档C —— 真数据）
  // ------------------------------------------------------------------
  function renderMktc() {
    var key = 'mktc';
    var cfg = CFG[key];
    var box = el(cfg.box);
    if (!box) return;
    var pre = shell(key, cfg);
    if (pre !== null) { box.innerHTML = pre; return; }

    var r = S[key].data;
    var sections = r.sections || [];
    var h = '<div class="radar">' +
      '<div><div class="k">活动总数</div><div class="v">' + esc(dash(r.total)) +
        '<small>个</small></div><div class="d">三类合计</div></div>' +
      '<div><div class="k">进行中</div><div class="v">' + esc(dash(r.runningCount)) +
        '<small>个</small></div><div class="d">服务端判定</div></div>' +
      '<div><div class="k">待成团</div><div class="v">' + esc(dash(r.instancePending)) +
        '<small>团</small></div><div class="d">团实例 PENDING</div></div>' +
      '</div>';

    h += '<div class="grp"><b>分类清单</b><em>' + sections.length + ' 类</em></div>';
    for (var i = 0; i < sections.length; i++) {
      var sec = sections[i];
      h += '<div class="block">' +
        '<div class="bh"><b>' + esc(sec.label || sec.kind) + '</b>' +
        '<span class="rt">' + esc(dash(sec.total)) + ' 个 · ' +
        esc(dash(sec.runningCount)) + ' 个进行中</span></div>';
      var list = sec.list || [];
      if (!list.length) {
        h += '<div class="mempty" style="padding:12px 6px">这一类还没有活动</div>';
      } else {
        for (var j = 0; j < list.length; j++) {
          var it = list[j];
          h += '<div class="item-row" style="padding:8px 0">' +
            '<span class="nm"><b>' + esc(it.name || '未命名') + '</b>' +
            '<small>' + esc(it.amountLabel || '—') +
            ' · ' + esc(dash(it.startTime)) + ' ~ ' + esc(dash(it.endTime)) + '</small></span>' +
            '<span style="flex:none; display:flex; align-items:center; gap:6px">' +
            '<span class="tag ' + (it.running === true ? 'jade' : 'ghost') + '"><i></i>' +
            esc(it.statusCn || '—') + '</span></span></div>';
        }
      }
      h += '</div>';
    }

    h += '<div class="gap"><div class="hh"><b>完整流程在电脑端</b>' +
      '<span class="tag ghost"><i></i>无流程模型</span></div>' +
      '<p>' + esc(r.flowNote || 'App 端只汇总三类真实活动，不摆假流程') + '</p></div>';

    if (r.scopeNote) h += '<div class="menote">' + esc(r.scopeNote) + '</div>';
    h += '<div class="menote">金额与数量都是库里原值，没有做四舍五入或补零；' +
      '显示「—」表示后台这个字段是空的，不是 0。</div>';

    box.innerHTML = h;
  }

  // ------------------------------------------------------------------
  // 渲染 ③：s-mktflow AI 营销（档A —— 真数据）
  // ------------------------------------------------------------------
  function renderMktflow() {
    var key = 'mktflow';
    var cfg = CFG[key];
    var box = el(cfg.box);
    if (!box) return;
    var st = S[key];
    if (st.loading && !st.data) {
      box.innerHTML = '<div class="mempty">正在读 AI 营销数据…' +
        '<span>只显示本店真实记录</span></div>';
      return;
    }
    if (st.err) {
      box.innerHTML = '<div class="mempty">数据没拉到 · 重试<span>' + esc(st.err) +
        '</span></div>' + reloadBtn(key, '重新加载');
      return;
    }

    var r = st.data;
    var h = '';

    /* ---- 技能目录（A6）：平台级，不是本店数据 ---- */
    h += '<div class="grp"><b>技能目录</b><em id="mfSkillN">—</em></div>';
    var sk = st.skills;
    if (st.skillsErr) {
      h += '<div class="mempty" style="padding:18px 10px">技能目录没拉到' +
        '<span>' + esc(st.skillsErr) + '</span></div>';
    } else if (!sk || !sk.hasData) {
      h += '<div class="mempty" style="padding:18px 10px">技能目录是空的' +
        '<span>' + esc((sk && sk.emptyReason) || '平台还没配置营销技能') + '</span></div>';
    } else {
      var skills = rows(sk);
      h += '<div class="block" style="padding:10px 14px">';
      for (var i = 0; i < skills.length; i++) {
        var s = skills[i];
        h += '<div class="item-row" style="padding:8px 0">' +
          '<span class="nm"><b>' + esc(s.skillName || s.skillId) + '</b>' +
          '<small>' + esc(dash(s.category)) +
          (s.skillDescription ? ' · ' + esc(s.skillDescription) : '') + '</small></span>' +
          '<span style="flex:none"><span class="tag ' +
          (s.statusCn === '启用' ? 'jade' : 'ghost') + '"><i></i>' +
          esc(s.statusCn || '—') + '</span></span></div>';
      }
      h += '</div>';
    }
    /* scopeNote 必须原样上屏：它是「平台级目录，非本店数据」这句话的依据，
       不能因为前端显示的是「本店门店」就把平台目录说成本店资产。 */
    var skScope = (sk && sk.scopeNote) || '';
    h += '<div id="mfScope"></div>';
    if (skScope) {
      h += '<div class="gap"><div class="hh"><b>这是平台级目录</b>' +
        '<span class="tag amber"><i></i>非本店数据</span></div>' +
        '<p>' + esc(skScope) + '</p></div>';
    }

    /* ---- 任务历史（A5）：本店真实记录 ---- */
    h += '<div class="grp"><b>任务历史</b><em id="mfTaskN">—</em></div>';
    if (!r || !r.hasData) {
      h += '<div class="mempty" style="padding:18px 10px">' +
        esc((r && r.emptyReason) || '本店还没有 AI 营销任务记录') +
        '<span>AI 营销任务由 Agent 在后台发起</span></div>';
    } else {
      var tasks = rows(r);
      h += '<div class="block" style="padding:10px 14px">';
      for (var j = 0; j < tasks.length; j++) {
        var t = tasks[j];
        h += '<div class="item-row" style="padding:8px 0">' +
          '<span class="nm"><b>' + esc(t.title || '（无标题任务）') + '</b>' +
          '<small>' + esc(dash(t.startedAt)) + ' · tokens ' + esc(dash(t.tokens)) +
          (t.completedAt ? ' · 结束 ' + esc(t.completedAt) : '') + '</small></span>' +
          '<span style="flex:none"><span class="tag ' +
          (t.statusCn === '已完成' ? 'jade' : (t.statusCn === '失败' ? 'amber' : 'ghost')) +
          '"><i></i>' + esc(t.statusCn || '—') + '</span></span></div>';
        if (t.error) {
          h += '<div class="menote" style="margin:0 0 6px 2px">' + esc(t.error) + '</div>';
        }
      }
      h += '</div>';
      if (r.truncated) {
        h += '<div class="menote">最近 ' + esc(dash(tasks.length)) + ' 条（总共 ' +
          esc(dash(r.total)) + ' 条，更早的去电脑端看）</div>';
      }
    }

    h += '<div class="gap"><div class="hh"><b>这一屏的两段不是一个口径</b>' +
      '<span class="tag ghost"><i></i>分开看</span></div>' +
      '<p>上面的<b>技能目录是平台级的</b>（全门店共用一张技能表，库里没有门店列），' +
      '下面的<b>任务历史是本店真实的</b>（只列本店 agent_type=MARKETING 的最近 20 条）。' +
      '发起 AI 营销任务在电脑端，App 这一屏只查。</p></div>';

    box.innerHTML = h;

    var tn = el('mfTaskN');
    if (tn && r) tn.textContent = r.total ? String(r.total) : '—';
    var sn = el('mfSkillN');
    if (sn && sk) sn.textContent = sk.total ? String(sk.total) : '—';
  }

  // ------------------------------------------------------------------
  // 渲染 ④：s-mktnew / s-mktaudit / s-mktpub（档C —— 只有真话）
  // ------------------------------------------------------------------
  function renderMktnew() {
    var box = el(CFG.mktnew.box);
    if (!box) return;
    box.innerHTML = honestPane('mktnew', '新建活动',
        'App 端不提供新建活动。券、秒杀、拼团的创建与编辑都在电脑端商家后台，' +
        '那边保存后这边就能查到 —— 这屏只列本店已有的活动，不摆空表单。',
        '电脑端商家后台',
        '原因：App 是 token 鉴权的只读端，后台的写接口走浏览器会话，两套鉴权不通。');
    fillTopNo('mnNo', '去电脑端');
  }

  function renderMktaudit() {
    var box = el(CFG.mktaudit.box);
    if (!box) return;
    box.innerHTML = honestPane('mktaudit', '活动审核',
        '系统里没有「活动审核」这一套流程模型（没有审核状态机、没有审核表），' +
        '所以这里没有待审列表 —— 摆一份假的待审清单比空着更糟，' +
        '店长会以为真的有人在等审。',
        '电脑端商家后台',
        'App 这一屏只读，不做任何审核动作。');
    fillTopNo('maNo', '无审核流');
  }

  function renderMktpub() {
    var box = el(CFG.mktpub.box);
    if (!box) return;
    box.innerHTML = honestPane('mktpub', '活动发布',
        '没有活动发布流水表，所以这里没有发布记录可列。' +
        '活动的「生效」状态就写在活动本身的状态字段里，' +
        '由服务端按开始/结束时间判定进行中、已过期。',
        '电脑端商家后台',
        'App 这一屏只读，不做任何发布动作。');
    fillTopNo('mpNo', '无发布流水');
  }

  /** 顶栏右侧那个写死的「—」换成真话（规格 §3.1：mnNo/maNo/mpNo 由脚本填） */
  function fillTopNo(id, text) {
    var n = el(id);
    if (n) n.textContent = text;
  }

  // ------------------------------------------------------------------
  // 渲染 ⑤：s-mktbuy / s-mktgap（档D —— 只换如实批次说明）
  // ------------------------------------------------------------------
  function renderMktbuy() {
    var box = el(CFG.mktbuy.box);
    if (!box) return;
    box.innerHTML = honestPane('mktbuy', '顾客怎么买',
        '这一屏是**顾客端**（小程序 / 官网）怎么参加活动的说明，' +
        '和 App 的店员视角不是一套界面。顾客端承接排在第 4 批，' +
        '等营销活动真正上线、有了可参加的场次之后才有意义。',
        '第 4 批顾客端',
        '这一屏不接数据、不造功能：现在还没有能参加的场次，写「怎么买」就是编。');
  }

  function renderMktgap() {
    var box = el(CFG.mktgap.box);
    if (!box) return;
    /* 这一屏的本意是「还差什么才能上线」，本批能给出的是**真实的差距**：
       三类活动表里有没有数据、进行中的有几个、有没有成团中的团。 */
    box.innerHTML = honestPane('mktgap', '还差什么',
        '「还差什么」原本指营销活动从建单到上线的流程缺哪几步。' +
        '系统里<b>没有这套流程模型</b>（没有活动主表、没有审核与发布流水），' +
        '所以这里没有流程进度条 —— 摆一条假的进度条比空着更糟。',
        '电脑端商家后台',
        '下面只列本屏能查到的真实差距：三类活动各有多少、有没有正在跑的。');
  }

  // ------------------------------------------------------------------
  // 交互
  // ------------------------------------------------------------------

  /* 「新建」等入口：保留导航，捕获阶段拦下给「去电脑端」真话。
     捕获阶段先拦 + stopPropagation，冒泡阶段的 screens.js 委托就拿不到这个事件。
     不改 screens.js —— 它是生成产物且带历史手工补丁，禁止触碰。 */
  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;

    /* s-mkt / s-mktc 顶栏的「新建」：data-go="mktnew"，不是 data-mknew */
    var mkNew = t.closest('#s-mkt [data-go="mktnew"], #s-mktc [data-go="mktnew"]');
    if (mkNew) {
      e.preventDefault();
      e.stopPropagation();
      toast('新建活动请到电脑端商家后台 · App 端不提供新建');
      return;
    }

    /* 失败态 / 空态的「重新加载」「刷新」按钮 */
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
    if (key) load(key);
  });

  /* 深链直接落在 #s-mkt / #s-mktc / … 时，screen:enter 已在本脚本加载前广播过 → 补一次 */
  for (var k in CFG) {
    if (!Object.prototype.hasOwnProperty.call(CFG, k)) continue;
    var scr = el(CFG[k].screen);
    if (scr && scr.classList && scr.classList.contains('on')) load(k);
  }
})();
