/* 知遇会员·入会会员「会员详情」页内面板（merchant 端，真实数据，青绿 v3）
 * 2026-12-20 像素君：由底部浮层升级为页内详情面板，视觉改用青绿 v3 主题变量。
 * 2026-12-20 二次：卡片/记录可点击继续操作——跳档案、就地审核提现、台账下钻、快捷操作区。
 * 数据接口：/merchant/fission/members/{id} -> FissionMemberDetail（已含 memberId/提现id/订单明细）
 */
(function () {
  function money(n) { n = (n == null ? 0 : Number(n)); return '¥' + n.toFixed(2); }
  function pct(n) { return Math.max(0, Math.min(100, n == null ? 0 : Number(n))); }
  function num(n) { return n == null ? 0 : Number(n); }
  function esc(s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]; }); }
  function dstr(t) { return t ? String(t).substring(0, 16).replace('T', ' ') : '-'; }
  var WD_STATUS = { PENDING: '待处理', PROCESSING: '打款中', PAID: '已完成', REJECTED: '已退回', APPROVED: '已通过', SUCCESS: '已完成', FAIL: '失败' };
  var cur = null; // 当前会员数据缓存

  // ===== 页内 Tab 切换 =====
  function switchFmTab(which) {
    var isDetail = (which === 'detail');
    var a = document.getElementById('fmTabList');
    var b = document.getElementById('fmTabDetail');
    var pList = document.getElementById('fmPanelList');
    var pDetail = document.getElementById('fmPanelDetail');
    if (a) { a.classList.toggle('active', !isDetail); a.setAttribute('aria-selected', String(!isDetail)); }
    if (b) { b.classList.toggle('active', isDetail); b.setAttribute('aria-selected', String(isDetail)); }
    if (pList) pList.style.display = isDetail ? 'none' : '';
    if (pDetail) pDetail.style.display = isDetail ? '' : 'none';
    try {
      var u = new URL(window.location.href);
      if (isDetail) u.searchParams.set('tab', 'detail'); else u.searchParams.delete('tab');
      history.replaceState(null, '', u.toString());
    } catch (e) {}
    if (isDetail) window.scrollTo({ top: 0, behavior: 'smooth' });
  }
  window.switchFmTab = switchFmTab;

  function toast(msg, err) {
    var t = document.getElementById('fmToast');
    if (!t) { t = document.createElement('div'); t.id = 'fmToast'; t.className = 'fm-toast'; document.body.appendChild(t); }
    t.textContent = msg; t.classList.toggle('err', !!err); t.classList.add('show');
    clearTimeout(t._tm); t._tm = setTimeout(function () { t.classList.remove('show'); }, 2600);
  }

  // ===== 详情面板渲染（青绿 v3 + 可点击操作） =====
  function render(d) {
    cur = d;
    var back = d.returnedCost ? '已回本' : (num(d.directCount) >= 1 ? '还差 ' + Math.max(0, (2 - num(d.directCount))) + ' 人回本' : '未直推');
    var initial = (d.name || '会').trim().charAt(0);
    var profileUrl = d.memberId ? '/merchant/stores/' + d.storeId + '/customers/' + d.memberId : '';

    // 直推奖励台账（逐笔可下钻）
    var ledger = '';
    if (!d.rewardLedger || !d.rewardLedger.length) {
      ledger = '<div class="fm-empty" style="padding:18px 8px"><i class="fas fa-receipt"></i>还没有直推奖励记录<small style="display:block;margin-top:6px">顾客分享 → 好友购买活动商品付款成功后自动结算</small></div>';
    } else {
      d.rewardLedger.forEach(function (r, i) {
        var drill = '<div class="fm-drill" id="fmDrillR' + i + '">' +
          '<div class="fm-drill-row"><span>结算比例</span><b>' + pct(r.pct) + '%</b></div>' +
          '<div class="fm-drill-row"><span>奖励金额</span><b>' + money(r.amount) + '</b></div>' +
          '<div class="fm-drill-row"><span>状态</span><b>' + esc(r.status || 'SETTLED') + '</b></div>' +
          '<div class="fm-drill-row"><span>结算时间</span><b>' + dstr(r.createdAt) + '</b></div>' +
          (r.orderId ? '<div class="fm-drill-row"><span>关联订单</span><b>#' + r.orderId + '</b></div>' : '') +
          '</div>';
        ledger += '<li class="fm-row-click" onclick="fmToggleDrill(' + i + ')"><span class="fm-l-n">第 ' + r.seq + ' 人<small>返 ' + pct(r.pct) + '% · 点开看明细</small></span><span class="fm-l-v">+' + money(r.amount) + ' <i class="fas fa-chevron-down" style="font-size:10px;opacity:.55"></i></span></li>' + drill;
      });
      ledger += '<li class="fm-total"><span class="fm-l-n"><b>合计</b><small>' + back + '</small></span><span class="fm-l-v">+' + money(d.directEarned) + '</span></li>';
    }
    ledger = '<ul class="fm-ledger">' + ledger + '</ul>';

    // 提现记录（待审核可就地通过/驳回）
    var wds = '';
    if (!d.withdraws || !d.withdraws.length) {
      wds = '<div class="fm-empty" style="padding:18px 8px"><i class="fas fa-wallet"></i>没有提现记录<small style="display:block;margin-top:6px">顾客在小程序「我的钱包」发起，门店端仅审核</small></div>';
    } else {
      wds = '<ul class="fm-ledger">';
      d.withdraws.forEach(function (w) {
        var st = WD_STATUS[w.status] || w.status || '-';
        var pending = (w.status === 'PENDING');
        var acts = '';
        if (pending && w.id) {
          acts = '<div class="fm-wd-acts" style="margin-top:6px">' +
            '<input type="text" id="fmReject_' + w.id + '" placeholder="驳回原因(选填)">' +
            '<button type="button" class="fm-act ok" onclick="fmAudit(' + w.id + ',\'approve\')"><i class="fas fa-check"></i>通过</button>' +
            '<button type="button" class="fm-act no" onclick="fmAudit(' + w.id + ',\'reject\')"><i class="fas fa-xmark"></i>驳回</button>' +
            '</div>';
        }
        wds += '<li><span class="fm-l-n">' + money(w.amount) + '<small>' + st + ' · ' + esc(w.realName || '-') + ' · ' + dstr(w.createdAt) + '</small>' + acts + '</span>' +
          '<span class="fm-l-v' + (pending ? '' : ' zero') + '">' + st + '</span></li>';
      });
      wds += '</ul>';
    }

    // 到店订单（可下钻）
    var od = '';
    if (!d.orders || !d.orders.length) {
      od = '<div class="fm-empty" style="padding:14px 8px"><i class="fas fa-bag-shopping"></i>暂无已支付订单</div>';
    } else {
      od = '<ul class="fm-ledger">';
      d.orders.forEach(function (o) {
        od += '<li><span class="fm-l-n">' + esc(o.orderNo || ('订单#' + o.id)) + '<small>' + dstr(o.payTime) + ' · ' + esc(o.status || '') + '</small></span><span class="fm-l-v">' + money(o.totalAmount) + '</span></li>';
      });
      od += '</ul>';
    }

    var profileClick = profileUrl ? (' onclick="window.location.href=\'' + profileUrl + '\'"') : '';
    var profileGo = profileUrl ? '<span class="fm-go"><i class="fas fa-arrow-up-right-from-square"></i>编辑档案</span>' : '';

    return '' +
      '<div class="fm-detail-head">' +
        '<div class="fm-avatar">' + esc(initial) + '</div>' +
        '<div class="fm-head-main fm-clickable"' + profileClick + ' title="点击前往会员档案">' +
          '<div class="fm-head-name">' + esc(d.name || '-') + '<span class="fm-badge">' + esc(d.planName || '知遇会员') + '</span>' + profileGo + '</div>' +
          '<div class="fm-head-sub">' + esc(d.phone || '未填写手机号') + ' · 入会 ' + dstr(d.joinedAt) + '</div>' +
        '</div>' +
        '<button type="button" class="fm-head-back" onclick="switchFmTab(\'list\')"><i class="fas fa-arrow-left me-1"></i>返回列表</button>' +
      '</div>' +

      '<div class="fm-stats">' +
        '<div class="fm-stat fm-clickable" onclick="fmGoWithdrawals()"><div class="fm-stat-lbl">会员余额</div><div class="fm-stat-val is-accent">' + money(d.balance) + '</div><div class="fm-stat-desc">未提现</div><span class="fm-stat-hint"><i class="fas fa-arrow-up-right-from-square"></i>查看提现审核</span></div>' +
        '<div class="fm-stat fm-clickable" onclick="fmToggleCard(\'fmOrdersCard\')"><div class="fm-stat-lbl">到店消费</div><div class="fm-stat-val">' + money(d.consumed) + '</div><div class="fm-stat-desc">订单求和</div><span class="fm-stat-hint"><i class="fas fa-chevron-down"></i>展开订单明细</span></div>' +
        '<div class="fm-stat fm-clickable" onclick="fmToggleCard(\'fmLedgerCard\')"><div class="fm-stat-lbl">直推已得</div><div class="fm-stat-val">' + money(d.directEarned) + '</div><div class="fm-stat-desc">' + back + ' · 参照入会价 ' + money(d.price) + '</div><span class="fm-stat-hint"><i class="fas fa-chevron-down"></i>展开奖励台账</span></div>' +
      '</div>' +

      '<div class="fm-grid">' +
        '<div>' +
          '<div class="fm-card" id="fmLedgerCard">' +
            '<div class="fm-card-hd"><h4><i class="fas fa-sitemap"></i>直推与成团</h4><em>小程序自动结算</em></div>' +
            '<div class="fm-card-bd">' +
              '<div class="fm-progress-row"><div class="fm-progress-lbl"><span>直推解锁分红</span><b>' + num(d.directCount) + ' / ' + num(d.dividendThresholdInvites) + ' 人</b></div>' +
                '<div class="fm-bar"><i style="width:' + pct(d.directProgressPct) + '%"></i></div></div>' +
              '<div class="fm-progress-row"><div class="fm-progress-lbl"><span>成团进度</span><b>' + num(d.teamCount) + ' / ' + num(d.teamSize) + ' 团</b></div>' +
                '<div class="fm-bar"><i style="width:' + pct(num(d.teamSize) ? (num(d.teamCount) / num(d.teamSize) * 100) : 0) + '%"></i></div></div>' +
              '<div class="fm-chips">' +
                '<div class="fm-chip ' + (d.teamUnlocked ? 'on' : '') + '"><b>成团</b><span>' + (d.teamUnlocked ? '已达成' : '未达成') + '</span></div>' +
                '<div class="fm-chip ' + (d.dividendUnlocked ? 'on' : '') + '"><b>分红</b><span>' + (d.dividendUnlocked ? '已解锁' : '未解锁') + '</span></div>' +
                '<div class="fm-chip ' + (d.returnedCost ? 'on' : '') + ' seal"><b>提现</b><span>' + (d.returnedCost ? '可提现' : '未达门槛') + '</span></div>' +
              '</div>' +
            '</div>' +
          '</div>' +
          '<div class="fm-card" id="fmOrdersCard">' +
            '<div class="fm-card-hd"><h4><i class="fas fa-bag-shopping"></i>到店订单明细</h4><em>点顶部「到店消费」展开</em></div>' +
            '<div class="fm-card-bd">' + od + '</div>' +
          '</div>' +
          '<div class="fm-card">' +
            '<div class="fm-card-hd"><h4><i class="fas fa-receipt"></i>直推奖励台账</h4><em>逐笔可点开</em></div>' +
            '<div class="fm-card-bd">' + ledger + '</div>' +
          '</div>' +
        '</div>' +
        '<div>' +
          '<div class="fm-card">' +
            '<div class="fm-card-hd"><h4><i class="fas fa-wallet"></i>提现申请</h4><em>待审核可就地处理</em></div>' +
            '<div class="fm-card-bd">' + wds + '</div>' +
          '</div>' +
          '<div class="fm-card">' +
            '<div class="fm-card-hd"><h4><i class="fas fa-circle-info"></i>结算说明</h4></div>' +
            '<div class="fm-card-bd" style="font-size:13px;color:var(--text-2);line-height:1.8">' +
              '入会、直推结算、成团与分红解锁均由小程序自动完成。会员在「我的钱包」发起提现后，门店端审核通过即由微信商家账号转账。' +
            '</div>' +
          '</div>' +
        '</div>' +
      '</div>' +

      '<div class="fm-quick">' +
        (profileUrl ? '<button type="button" class="fm-act" onclick="window.location.href=\'' + profileUrl + '\'"><i class="fas fa-address-card"></i>查看/编辑会员档案</button>' : '') +
        '<button type="button" class="fm-act" onclick="fmGoWithdrawals()"><i class="fas fa-wallet"></i>前往提现审核台</button>' +
        '<button type="button" class="fm-act" onclick="fmGoOrders()"><i class="fas fa-receipt"></i>查看关联订单</button>' +
        '<button type="button" class="fm-act" onclick="switchFmTab(\'list\')"><i class="fas fa-arrow-left"></i>返回列表</button>' +
      '</div>' +

      '<div class="fm-detail-foot"><i class="fas fa-shield-alt"></i>数据口径：余额与直推数来自 lc_fission_member，逐笔奖励来自 lc_fission_reward，提现来自 lc_fission_withdraw，到店消费为关联订单求和。本页仅供门店查看与审核提现。</div>';
  }

  // ===== 操作函数 =====
  window.fmToggleDrill = function (i) {
    var el = document.getElementById('fmDrillR' + i);
    if (el) el.classList.toggle('open');
  };
  window.fmToggleCard = function (id) {
    var el = document.getElementById(id);
    if (el) el.scrollIntoView({ behavior: 'smooth', block: 'center' });
  };
  window.fmGoWithdrawals = function () { window.location.href = '/merchant/withdrawals'; };
  window.fmGoOrders = function () { window.location.href = '/merchant/orders'; };

  // 就地审核提现（复用 merchant 现有 audit 接口）
  window.fmAudit = function (id, action) {
    var reason = '';
    if (action === 'reject') {
      var inp = document.getElementById('fmReject_' + id);
      reason = inp ? inp.value.trim() : '';
    }
    var body = 'action=' + encodeURIComponent(action) + (reason ? '&rejectReason=' + encodeURIComponent(reason) : '');
    fetch('/merchant/withdrawals/audit/' + id, {
      method: 'POST',
      credentials: 'same-origin',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: body,
      redirect: 'follow'
    }).then(function () {
      toast(action === 'approve' ? '已通过提现申请' : '已驳回提现申请');
      if (cur && cur.fissionMemberId) openDetail(cur.fissionMemberId, true);
    }).catch(function () { toast('操作失败，请重试', true); });
  };

  // ===== 打开详情：切到面板并异步拉取 =====
  function openDetail(id, silent) {
    switchFmTab('detail');
    var body = document.getElementById('fmDetailBody');
    if (!body) return;
    if (!silent) body.innerHTML = '<div class="fm-empty"><i class="fas fa-spinner fa-spin"></i>加载中…</div>';
    return fetch('/merchant/fission/members/' + id, { credentials: 'same-origin' })
      .then(function (r) { return r.json(); })
      .then(function (d) { body.innerHTML = render(d); })
      .catch(function () { body.innerHTML = '<div class="fm-empty"><i class="fas fa-exclamation-circle"></i>加载失败，请重试</div>'; });
  }
  window.openFmDetail = openDetail;

  document.addEventListener('click', function (e) {
    var row = e.target.closest('tr[data-member-id]');
    if (row) { e.preventDefault(); openDetail(row.getAttribute('data-member-id')); return; }
    var link = e.target.closest('a[href*="/merchant/fission/members/"]');
    if (link) {
      var href = link.getAttribute('href') || '';
      var m = href.match(/\/merchant\/fission\/members\/(\d+)$/);
      if (m) { e.preventDefault(); openDetail(m[1]); return; }
    }
  });

  (function () {
    try {
      if (new URL(window.location.href).searchParams.get('tab') === 'detail') switchFmTab('detail');
    } catch (e) {}
  })();
})();
