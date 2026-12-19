/**
 * 折扣（s-discount）—— 第 2 批第 12 屏
 * 2026-11-09 接真数据，接口 MerchantAppDiscountController（/merchant/api/app/discounts*）
 *
 * ═══════════════════════════════════════════════════════════════════════════
 * 这屏两个页签的**成熟度差得很远**，页面必须把这个差别说清楚，
 * 否则门店会以为「配了就生效」—— 那比不做更糟。
 *
 * ① 多副折扣（lc_multi_discount）：**只能看，不能改**。
 *    全仓 grep "MultiDiscount" 只有四处：实体、仓储、后台 CRUD、经营大屏数条数。
 *    **开单与结算代码从不读这张表** ⇒ 配多少档都不影响一笔成交。
 *    所以这屏不提供「＋ 新建 / 改这一档」：给一个改了不生效的开关，
 *    门店会以为活动已经在跑，然后拿订单金额来问「为什么没打折」。
 *    生产实测 2026-11-09：这张表 **0 行**。空态要如实显示，不能摆三条假阶梯。
 *
 * ② 首单折扣（lc_first_order_discount）：**真生效**，可改。
 *    链路：ApiOrderController（线上商城）+ OrderService（门店开单）两处都读它。
 *    判定 = enabled=1 且（endTime 为空 或 未过期），与 PC 的 isActive() 逐字一致。
 *
 * ⚠️ 「生效中」三个字**一律用服务端返回的 stateText**，前端不自己拼。
 *    生产实测这家店 enabled=1 但 end_time=2026-10-31 23:59，**已过期 9 天**。
 *    预览稿写的是「生效中 · 截止 2026-12-31」，那是假数据。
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

  var S = {
    tab: 'multi',      // multi | first
    data: null,
    err: false,
    loading: false,
    saving: false,
    // 表单草稿：用户改了但没保存时，切页签回来不能丢
    draft: null
  };

  function el(id) { return document.getElementById(id); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  /* 浅拷贝。不用 Object.assign —— 全项目其余脚本一次都没用过它，
     套壳 WebView 里有老安卓，为五个字段赌一个 API 不划算。 */
  function clone(o) {
    var r = {};
    if (o) for (var k in o) if (Object.prototype.hasOwnProperty.call(o, k)) r[k] = o[k];
    return r;
  }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  /** request() 把后端 400 的 {error} 原样返回，统一取可读文案 */
  function msgOf(r, dft) { return (r && (r.error || r.message)) || dft; }

  /* 折扣率补两位小数。
     库里是 decimal(4,2) / decimal(5,2)，存的是 0.80、0.90，
     但 Jackson 序列化 BigDecimal 会把尾零去掉 → 前端拿到的是 0.8、0.9。
     直接显示就变成「0.8 = 8 折」「count=2 · discountPercent=0.9」，
     和后台、和小票上的 0.90 不一致，核对的人会以为存坏了。
     注意 config 那一栏是**展示**，不参与计算，补零不影响任何金额。 */
  function dec2(v) {
    if (v === null || v === undefined || v === '') return null;
    var n = Number(v);
    return isNaN(n) ? String(v) : n.toFixed(2);
  }

  function load() {
    S.loading = true;
    S.err = false;
    render();
    AppApi.discounts().then(function (r) {
      S.loading = false;
      if (!r || r.success !== true) {
        S.err = true;
        S.data = null;
        render();
        return;
      }
      S.data = r;
      S.draft = null;          // 拉到新数据就丢掉旧草稿，避免「显示 A 存 B」
      render();
    }, function () {
      S.loading = false; S.err = true; render();
    });
  }

  // ------------------------------------------------------------------
  // 渲染
  // ------------------------------------------------------------------

  function render() {
    var tab = el('dsTab');
    if (tab) {
      var btns = tab.querySelectorAll('[data-dsk]');
      for (var i = 0; i < btns.length; i++) {
        var on = btns[i].getAttribute('data-dsk') === S.tab;
        if (on) btns[i].classList.add('on'); else btns[i].classList.remove('on');
      }
    }
    var pm = el('dsPaneMulti');
    var pf = el('dsPaneFirst');
    if (pm) pm.style.display = S.tab === 'multi' ? '' : 'none';
    if (pf) pf.style.display = S.tab === 'first' ? '' : 'none';

    if (S.tab === 'multi') renderMulti(); else renderFirst();
  }

  // ---------- 页签一：多副折扣（只读） ----------
  function renderMulti() {
    var box = el('dsMulti');
    if (!box) return;
    if (S.loading && !S.data) { box.innerHTML = '<div class="mempty">正在读折扣配置…</div>'; return; }
    if (S.err) {
      box.innerHTML = '<div class="mempty">没读到折扣配置<span>检查网络后重试</span></div>' +
        '<div class="inline-in" style="margin-top:10px"><button data-dsact="reload">重新加载</button></div>';
      return;
    }

    var m = S.data.multi || {};
    var list = m.list || [];
    var h = '';

    // ---- 三格概览：第三格是「—」而不是 0，因为订单表没有这个字段 ----
    h += '<div class="radar">' +
      '<div><div class="k">规则</div><div class="v">' + (m.total || 0) + '<small>条</small></div>' +
      '<div class="d">' + ((m.activeCount || 0) + ' 档生效') + '</div></div>' +
      '<div><div class="k">生效档</div><div class="v">' + (m.activeCount || 0) + '<small>档</small></div>' +
      '<div class="d">按副数取一档</div></div>' +
      '<div><div class="k">命中订单</div><div class="v">—</div>' +
      '<div class="d dn">结算未接入</div></div>' +
      '</div>';

    // ---- 「配了不生效」的横幅：这是本页最重要的一句话 ----
    h += '<div class="gap" style="border-style:solid; border-color:var(--amber); background:var(--amber-soft); margin-top:10px">' +
      '<div class="hh"><b>配了也不打折</b><span class="tag amber"><i></i>未接入结算</span></div>' +
      '<p>开单与结算代码没有读这张表，只有经营大屏在数规则条数。' +
      '在这里配阶梯<b>不会影响任何一笔成交金额</b>；要让折扣真生效，' +
      '得先在开单的折扣计算处按购买副数匹配档位、再乘折扣率。' +
      '所以这一页只给你看，不给改 —— 免得以为活动已经在跑。</p></div>';

    // ---- 阶梯 ----
    h += '<div class="grp"><b>阶梯</b><em>按副数取一档</em></div>';
    if (!list.length) {
      h += '<div class="block"><div class="mempty" style="padding:21px 12px">本店还没配阶梯' +
        '<span>配了也暂不生效，见上面说明</span></div></div>';
    } else {
      h += '<div class="block" style="padding:4px 14px">';
      for (var i = 0; i < list.length; i++) {
        var d = list[i];
        h += '<div class="item-row" style="padding:10px 0">' +
          '<span class="nm"><b>' + esc(d.count) + ' ' + esc(d.unit) + ' ' + esc(d.percentCn) + '</b>' +
          '<small>count=' + esc(d.count) + ' · discountPercent=' + esc(dec2(d.discountPercent)) + '</small></span>' +
          '<span style="flex:none; display:flex; align-items:center; gap:6px">' +
          (d.active ? '<span class="tag jade"><i></i>ACTIVE</span>'
                    : '<span class="tag ghost"><i></i>' + esc(d.status || '—') + '</span>') +
          '</span></div>';
      }
      h += '</div>';
    }

    // ---- 命中量为什么是「—」：把依据写出来，不让人猜 ----
    var hits = S.data.hits || {};
    h += '<div class="grp"><b>命中</b><em>真实成交</em></div>' +
      '<div class="block" style="padding:12px 14px"><div style="font-size:12px; line-height:1.9">' +
      '多副折扣命中订单：<b class="mono">' + esc(hits.multiOrders == null ? '—' : hits.multiOrders) + '</b><br>' +
      '<span style="font-size:11px; color:var(--sub-2)">' +
      esc(hits.multiReason || '订单表没有多副折扣字段，无法统计') +
      '。「—」表示<b>没有数据源</b>，不是「查过了没有」。</span>' +
      '</div></div>';

    box.innerHTML = h;
  }

  // ---------- 页签二：首单折扣（可改） ----------
  function f() {
    // 生效中的优先显示草稿，否则显示服务端值
    if (S.draft) return S.draft;
    var d = (S.data && S.data.first) || {};
    return {
      enabled: d.enabled === 1 ? 1 : 0,
      discountRate: d.discountRate == null ? '' : String(dec2(d.discountRate)),
      endTime: d.endTimeInput || '',
      noticeEnabled: d.noticeEnabled === 1 ? 1 : 0,
      noticeText: d.noticeText || ''
    };
  }

  function renderFirst() {
    var box = el('dsFirst');
    if (!box) return;
    if (S.loading && !S.data) { box.innerHTML = '<div class="mempty">正在读首单折扣…</div>'; return; }
    if (S.err) {
      box.innerHTML = '<div class="mempty">没读到首单折扣<span>检查网络后重试</span></div>' +
        '<div class="inline-in" style="margin-top:10px"><button data-dsact="reload">重新加载</button></div>';
      return;
    }

    var d = S.data.first || {};
    var v = f();
    // 状态徽章配色：生效 jade / 已停用 ghost / 已过期 amber / 未配置 ghost
    var tagCls = d.stateKey === 'ACTIVE' ? 'jade' : (d.stateKey === 'EXPIRED' ? 'amber' : 'ghost');
    var rateCn = d.rateCn || '—';

    var h = '';

    // ---- 深色状态卡：状态一律取服务端 stateText ----
    h += '<div class="block" style="padding:14px; background:var(--ink); border-color:var(--ink); color:var(--paper)">' +
      '<div style="display:flex; align-items:baseline; gap:9px">' +
      '<span class="tag ' + tagCls + '" style="flex:none"><i></i>' + esc(d.stateText || '—') + '</span>' +
      '<span style="font-size:11.5px; color:rgba(244,241,233,.62); margin-left:auto">新客首单自动打折</span>' +
      '</div>' +
      '<div style="display:flex; align-items:baseline; gap:10px; margin-top:9px">' +
      // letter-spacing 收紧：30px 等宽字体里小数点和数字各占一格，
      // 不收紧会看成「0 . 8 0」（本地截图第一版就是这样）
      '<span style="font-family:var(--mono); font-size:30px; font-weight:600; letter-spacing:-.02em">' +
      esc(dec2(d.discountRate) === null ? '—' : dec2(d.discountRate)) + '</span>' +
      '<span style="font-size:12.5px; color:rgba(244,241,233,.72)">= ' + esc(rateCn) +
      (d.endTime ? ' · 截止 ' + esc(d.endTime) : ' · 长期有效') + '</span>' +
      '</div>' +
      '<div style="font-size:11.5px; color:rgba(244,241,233,.66); margin-top:7px; line-height:1.6">' +
      esc(d.reason || '') + '</div>' +
      '</div>';

    // ---- 真实命中量：这个数是能从订单字段算出来的，所以给真值 ----
    var hits = S.data.hits || {};
    h += '<div class="grp"><b>命中</b><em>真实成交</em></div>' +
      '<div class="block" style="padding:12px 14px"><div style="font-size:12px; line-height:1.9">' +
      '吃到首单折扣的订单：<b class="mono">' + esc(hits.firstOrders == null ? '—' : hits.firstOrders) + '</b> 单<br>' +
      '累计让利：<b class="mono">' + (F.money(hits.firstAmount) === null ? '—'
        : F.money(hits.firstAmount)) + '</b>' +
      '<div style="font-size:11px; color:var(--sub-2); margin-top:5px">' +
      '按订单里的 first_order_discount 字段统计，不是估算。</div>' +
      '</div></div>';

    // ---- 可编辑表单 ----
    h += '<div class="grp"><b>配置</b><em>改完点保存</em></div>' +
      '<div class="block" style="padding:12px 14px">' +
      rowSw('启用首单折扣', 'swEnabled', v.enabled === 1) +
      rowInput('折扣率', 'inRate', v.discountRate, '0.01 ~ 0.99，0.80 表示 8 折') +
      rowInput('到期时间', 'inEnd', v.endTime, '留空 = 长期有效') +
      rowSw('首页展示公告', 'swNotice', v.noticeEnabled === 1) +
      '<div style="margin-top:10px">' +
      '<div style="font-size:11.5px; color:var(--sub); margin-bottom:5px">公告文案</div>' +
      '<textarea id="inNotice" rows="3" style="width:100%; box-sizing:border-box; font:inherit; font-size:12.5px;' +
      ' padding:9px 10px; border:1px solid var(--line); border-radius:8px; background:var(--card);' +
      ' color:var(--ink); line-height:1.6; resize:vertical">' + esc(v.noticeText) + '</textarea>' +
      '<div style="font-size:11px; color:var(--sub-2); margin-top:5px; line-height:1.6">' +
      '最多 200 字。顾客看到的会再自动追加活动截止时间。</div>' +
      '</div>' +
      '</div>';

    // ---- 顾客实际看到的公告：生效才给，不生效说明为什么 ----
    h += '<div class="grp"><b>小程序 / 官网首页公告</b><em>顾客看到的原文</em></div>' +
      '<div class="block" style="padding:12px 14px">' +
      (d.noticePreview
        ? '<div style="font-size:12.5px; line-height:1.8">' + esc(d.noticePreview) + '</div>' +
          '<div style="font-size:11px; color:var(--sub-2); margin-top:6px">' +
          '截止时间由后端自动追加，小程序 / 官网 / 后台三端同一份文案。</div>'
        : '<div class="mempty" style="padding:15px 6px">现在不会展示公告' +
          '<span>' + esc(d.stateKey === 'ACTIVE' ? '公告开关是关的' : '活动没生效，公告也不展示') + '</span></div>') +
      '</div>';

    // ---- 生效判定：把三段条件写出来，门店能自己对 ----
    h += '<div class="grp"><b>生效判定</b><em>三段都要真</em></div>' +
      '<div class="block" style="padding:12px 14px"><div style="font-size:12px; line-height:1.95">' +
      // 写「打开」而不是「是开的」：这是**条件**不是现状陈述，
      // 开关关着时读「① 启用开关是开的」会像在说「现在是开的」。
      '① 启用开关打开<br>' +
      '② 到期时间为空，或还没到<br>' +
      '③ 顾客是本店首单（有过成交就不再打折）' +
      '<div style="font-size:11px; color:var(--sub-2); margin-top:6px">' +
      '三条缺一条就不打折。折扣率只接受 0.01 ~ 0.99，填 80 会被拒。</div>' +
      '</div></div>';

    // ---- 两套规则的关系：预览稿写「别叠加」，代码里确实没做互斥校验 ----
    h += '<div class="gap"><div class="hh"><b>和多副折扣的关系</b>' +
      '<span class="tag amber"><i></i>别叠加</span></div>' +
      '<p>首单折扣与多副折扣是两套规则，同一单只应走一个。' +
      '代码里还没有互斥校验，而且多副折扣目前根本没接入结算，' +
      '所以现在只可能吃到首单折扣。</p></div>';

    // ---- 保存 ----
    // ⚠️ 不能用 class="btn block"：.block 是**卡片**类（background:var(--card) 白底、
    // border、padding、margin-bottom），和 .btn 同为单类选择器且定义在后面，
    // 直接把深色底盖成白底；文字色 #fffdf8 不受影响 → 白字白底，按钮整个看不见。
    // 全项目就这一处这么写，说明 .btn.block{width:100%} 是从来没被验证过的死规则。
    // 要撑满就显式给宽度（.btn 是 flex:1，只在 flex 容器里管用）。
    h += '<div style="margin:14px 0 6px">' +
      '<button class="btn" style="width:100%" data-dsact="save"' + (S.saving ? ' disabled' : '') + '>' +
      (S.saving ? '保存中…' : '保存首单折扣') + '</button></div>';

    box.innerHTML = h;
    bindForm(v);
    if (S.draft) markDirty();
  }

  function rowSw(label, id, on) {
    return '<div style="display:flex; align-items:center; gap:10px; padding:9px 0;' +
      ' border-bottom:1px solid var(--line-2)">' +
      '<span style="flex:1; font-size:12.5px; color:var(--ink)">' + esc(label) + '</span>' +
      '<button class="sw' + (on ? ' on' : '') + '" id="' + id + '" data-dssw="' + id + '"></button>' +
      '</div>';
  }

  function rowInput(label, id, val, eg) {
    return '<div style="padding:9px 0; border-bottom:1px solid var(--line-2)">' +
      '<div style="font-size:11.5px; color:var(--sub); margin-bottom:5px">' + esc(label) + '</div>' +
      '<input id="' + id + '" value="' + esc(val) + '" style="width:100%; box-sizing:border-box;' +
      ' height:36px; border:1px solid var(--line); border-radius:8px; background:var(--card);' +
      ' padding:0 10px; font:inherit; font-size:12.5px; font-family:var(--mono); color:var(--ink)">' +
      '<div style="font-size:11px; color:var(--sub-2); margin-top:4px">' + esc(eg) + '</div>' +
      '</div>';
  }

  /** 输入即改草稿：切到另一个页签再回来不能丢 */
  function bindForm(v) {
    ['inRate', 'inEnd', 'inNotice'].forEach(function (id) {
      var n = el(id);
      if (!n) return;
      n.addEventListener('input', function () {
        S.draft = S.draft || clone(v);
        if (id === 'inRate') S.draft.discountRate = n.value;
        if (id === 'inEnd') S.draft.endTime = n.value;
        if (id === 'inNotice') S.draft.noticeText = n.value;
        markDirty();
      });
    });
  }

  function markDirty() {
    var btn = document.querySelector('#s-discount [data-dsact="save"]');
    if (btn && !S.saving) btn.textContent = '保存首单折扣（有改动未保存）';
  }

  // ------------------------------------------------------------------
  // 交互
  // ------------------------------------------------------------------

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;

    // 页签切换
    var tabBtn = t.closest('#s-discount [data-dsk]');
    if (tabBtn) {
      e.preventDefault();
      var k = tabBtn.getAttribute('data-dsk');
      if (k && k !== S.tab) { S.tab = k; render(); }
      return;
    }

    // 开关：点了即改草稿，不直接提交（避免误触改线上活动）
    var sw = t.closest('#s-discount [data-dssw]');
    if (sw) {
      e.preventDefault();
      var id = sw.getAttribute('data-dssw');
      var on = !sw.classList.contains('on');
      if (on) sw.classList.add('on'); else sw.classList.remove('on');
      S.draft = S.draft || clone(f());
      if (id === 'swEnabled') S.draft.enabled = on ? 1 : 0;
      if (id === 'swNotice') S.draft.noticeEnabled = on ? 1 : 0;
      markDirty();
      return;
    }

    var act = t.closest('#s-discount [data-dsact]');
    if (!act) return;
    e.preventDefault();
    var a = act.getAttribute('data-dsact');
    if (a === 'reload') { load(); return; }
    if (a === 'save') { save(); return; }
  });

  function save() {
    if (S.saving) return;
    var v = f();

    // 前端先校验一遍，省一次往返；后端还有同一套校验（不信任前端）
    var rate = String(v.discountRate == null ? '' : v.discountRate).trim();
    if (!rate) { toast('请填折扣率，例如 0.80'); return; }
    var rn = Number(rate);
    if (!isFinite(rn) || rn <= 0 || rn >= 1) {
      toast('折扣率要填 0.01~0.99（0.80 = 8 折）');
      return;
    }

    S.saving = true;
    renderFirst();
    AppApi.saveFirstOrderDiscount({
      enabled: v.enabled ? 1 : 0,
      discountRate: rate,
      endTime: v.endTime || '',
      noticeEnabled: v.noticeEnabled ? 1 : 0,
      noticeText: v.noticeText || ''
    }).then(function (r) {
      S.saving = false;
      if (!r || r.success !== true) {
        toast(msgOf(r, '保存失败，请重试'));
        renderFirst();
        return;
      }
      // 用服务端回的值覆盖本地：不自己算「刚存了应该是生效中」——
      // 状态判定只有后端那一处（规矩 309）
      if (S.data && r.first) S.data.first = r.first;
      S.draft = null;
      renderFirst();
      toast(r.first && r.first.stateText
        ? ('已保存 · 当前' + r.first.stateText)
        : '已保存');
    }, function () {
      S.saving = false;
      renderFirst();
      toast('保存失败，检查网络');
    });
  }

  // ------------------------------------------------------------------
  // 进入 / 深链
  // ------------------------------------------------------------------

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'discount') return;
    // 深链可以指定页签：#s-discount&tab=first
    var p = e.detail.params || {};
    if (p.tab === 'first' || p.tab === 'multi') S.tab = p.tab;
    if (!S.data && !S.loading) load();
    else render();
  });

  var scr = el('s-discount');
  if (scr && scr.classList && scr.classList.contains('on')) {
    var p0 = window.__screenParams || {};
    if (p0.tab === 'first' || p0.tab === 'multi') S.tab = p0.tab;
    load();
  }
})();
