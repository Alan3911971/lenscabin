/* 知遇会员·入会会员「会员详情」页内面板（merchant 端，真实数据，青绿 v3）
 * 2026-12-20 像素君：由底部浮层升级为页内详情面板，视觉改用青绿 v3 主题变量。
 * 数据接口不变：/merchant/fission/members/{id} -> FissionMemberDetail
 */
(function () {
  function money(n) { n = (n == null ? 0 : Number(n)); return '¥' + n.toFixed(2); }
  function pct(n) { return Math.max(0, Math.min(100, n == null ? 0 : Number(n))); }
  function num(n) { return n == null ? 0 : Number(n); }
  var WD_STATUS = { PENDING: '待处理', PROCESSING: '打款中', PAID: '已完成', REJECTED: '已退回', SUCCESS: '已完成', FAIL: '失败' };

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

  // ===== 详情面板渲染（青绿 v3） =====
  function render(d) {
    var back = d.returnedCost ? '已回本' : (num(d.directCount) >= 1 ? '还差 ' + Math.max(0, (2 - num(d.directCount))) + ' 人回本' : '未直推');
    var initial = (d.name || '会').trim().charAt(0);

    var ledger = '';
    if (!d.rewardLedger || !d.rewardLedger.length) {
      ledger = '<div class="fm-empty" style="padding:18px 8px"><i class="fas fa-receipt"></i>还没有直推奖励记录<small style="display:block;margin-top:6px">顾客分享 → 好友购买活动商品付款成功后自动结算</small></div>';
    } else {
      d.rewardLedger.forEach(function (r) {
        ledger += '<li><span class="fm-l-n">第 ' + r.seq + ' 人<small>返 ' + pct(r.pct) + '%</small></span><span class="fm-l-v">+' + money(r.amount) + '</span></li>';
      });
      ledger += '<li class="fm-total"><span class="fm-l-n"><b>合计</b><small>' + back + '</small></span><span class="fm-l-v">+' + money(d.directEarned) + '</span></li>';
    }
    ledger = '<ul class="fm-ledger">' + ledger + '</ul>';

    var wds = '';
    if (!d.withdraws || !d.withdraws.length) {
      wds = '<div class="fm-empty" style="padding:18px 8px"><i class="fas fa-wallet"></i>没有提现记录<small style="display:block;margin-top:6px">顾客在小程序「我的钱包」发起，门店端仅审核</small></div>';
    } else {
      wds = '<ul class="fm-ledger">';
      d.withdraws.forEach(function (w) {
        var st = WD_STATUS[w.status] || w.status;
        var paid = w.status === 'PAID' || w.status === 'SUCCESS';
        wds += '<li><span class="fm-l-n">' + money(w.amount) + '<small>' + st + ' · ' + (w.realName || '-') + ' · ' + (w.createdAt ? String(w.createdAt).substring(0, 10) : '-') + '</small></span>' +
          '<span class="fm-l-v' + (paid ? '' : ' zero') + '">' + st + '</span></li>';
      });
      wds += '</ul>';
    }

    return '' +
      '<div class="fm-detail-head">' +
        '<div class="fm-avatar">' + initial + '</div>' +
        '<div class="fm-head-main">' +
          '<div class="fm-head-name">' + (d.name || '-') + '<span class="fm-badge">' + (d.planName || '知遇会员') + '</span></div>' +
          '<div class="fm-head-sub">' + (d.phone || '未填写手机号') + ' · 入会 ' + (d.joinedAt ? String(d.joinedAt).substring(0, 10) : '-') + '</div>' +
        '</div>' +
        '<button type="button" class="fm-head-back" onclick="switchFmTab(\'list\')"><i class="fas fa-arrow-left me-1"></i>返回列表</button>' +
      '</div>' +

      '<div class="fm-stats">' +
        '<div class="fm-stat"><div class="fm-stat-lbl">会员余额</div><div class="fm-stat-val is-accent">' + money(d.balance) + '</div><div class="fm-stat-desc">未提现</div></div>' +
        '<div class="fm-stat"><div class="fm-stat-lbl">到店消费</div><div class="fm-stat-val">' + money(d.consumed) + '</div><div class="fm-stat-desc">订单求和</div></div>' +
        '<div class="fm-stat"><div class="fm-stat-lbl">直推已得</div><div class="fm-stat-val">' + money(d.directEarned) + '</div><div class="fm-stat-desc">' + back + ' · 参照入会价 ' + money(d.price) + '</div></div>' +
      '</div>' +

      '<div class="fm-grid">' +
        '<div>' +
          '<div class="fm-card">' +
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
          '<div class="fm-card">' +
            '<div class="fm-card-hd"><h4><i class="fas fa-receipt"></i>直推奖励台账</h4><em>入会价 ' + money(d.price) + ' × 比例</em></div>' +
            '<div class="fm-card-bd">' + ledger + '</div>' +
          '</div>' +
        '</div>' +
        '<div>' +
          '<div class="fm-card">' +
            '<div class="fm-card-hd"><h4><i class="fas fa-wallet"></i>提现申请</h4><em>门店端审核</em></div>' +
            '<div class="fm-card-bd">' + wds + '</div>' +
          '</div>' +
          '<div class="fm-card">' +
            '<div class="fm-card-hd"><h4><i class="fas fa-circle-info"></i>结算说明</h4></div>' +
            '<div class="fm-card-bd" style="font-size:13px;color:var(--text-2);line-height:1.8">' +
              '入会、直推结算、成团与分红解锁均由小程序自动完成。会员在「我的钱包」发起提现后，门店端审核通过即由微信商家账号转账。' +
              '<div style="margin-top:12px"><a class="btn btn-sm btn-outline-secondary" href="/merchant/withdrawals"><i class="fas fa-arrow-right me-1"></i>前往审核提现</a></div>' +
            '</div>' +
          '</div>' +
        '</div>' +
      '</div>' +

      '<div class="fm-detail-foot"><i class="fas fa-shield-alt"></i>数据口径：余额与直推数来自 lc_fission_member，逐笔奖励来自 lc_fission_reward，提现来自 lc_fission_withdraw，到店消费为关联订单求和。本页仅供门店查看与审核提现。</div>';
  }

  // ===== 打开详情：切到面板并异步拉取 =====
  function openDetail(id) {
    switchFmTab('detail');
    var body = document.getElementById('fmDetailBody');
    if (!body) return;
    body.innerHTML = '<div class="fm-empty"><i class="fas fa-spinner fa-spin"></i>加载中…</div>';
    fetch('/merchant/fission/members/' + id, { credentials: 'same-origin' })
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

  // 页面加载：URL 带 tab=detail 时切到详情面板（内容需另行点击会员加载）
  (function () {
    try {
      if (new URL(window.location.href).searchParams.get('tab') === 'detail') switchFmTab('detail');
    } catch (e) {}
  })();
})();
