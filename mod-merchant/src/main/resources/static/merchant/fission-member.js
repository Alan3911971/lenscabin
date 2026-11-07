/* 知遇会员·入会会员分润明细浮层（merchant 端，真实数据） */
(function () {
  var WD = 'https://cdn.jsdelivr.net/npm/bootstrap@5.3.3/dist/js/bootstrap.bundle.min.js';
  if (!window.bootstrap && window.jQuery === undefined && !document.querySelector('script[src*="bootstrap.bundle"]')) {
    var s = document.createElement('script'); s.src = WD; document.head.appendChild(s);
  }

  function money(n) {
    n = n == null ? 0 : Number(n);
    return '¥' + n.toFixed(2);
  }
  function pct(n) { return n == null ? 0 : Number(n); }

  var WD_STATUS = { PENDING: '待处理', PROCESSING: '打款中', PAID: '已完成', REJECTED: '已退回', SUCCESS: '已完成', FAIL: '失败' };

  function render(d) {
    var back = d.returnedCost ? '已回本' : (d.directCount >= 1 ? '还差 ' + (2 - d.directCount) + ' 人回本' : '未直推');
    var teamOn = d.teamUnlocked ? 'on' : 'off';
    var divOn = d.dividendUnlocked ? 'on seal' : 'off';
    var wdOn = d.returnedCost ? 'on' : 'off';

    var ledger = '';
    if (!d.rewardLedger || !d.rewardLedger.length) {
      ledger = '<div class="zy-rw"><span class="n">还没有直推<small>顾客分享 → 好友买活动商品付款成功 → 这一单结算</small></span><span class="v zero">¥0.00</span></div>';
    } else {
      d.rewardLedger.forEach(function (r) {
        ledger += '<div class="zy-rw"><span class="n">第 ' + r.seq + ' 人<small>返 ' + pct(r.pct) + '%</small></span><span class="v">+' + money(r.amount) + '</span></div>';
      });
      ledger += '<div class="zy-rw"><span class="n"><b>合计</b> <small>' + back + '</small></span><span class="v">+' + money(d.directEarned) + '</span></div>';
    }

    var wds = '';
    if (!d.withdraws || !d.withdraws.length) {
      wds = '<div class="zy-rw"><span class="n" style="color:#7c828a;font-size:12px">没有提现记录<small>顾客在小程序「我的钱包」发起，门店端只审核</small></span></div>';
    } else {
      d.withdraws.forEach(function (w) {
        wds += '<div class="zy-rw"><span class="n">' + money(w.amount) + '<small>' + (WD_STATUS[w.status] || w.status) + ' · ' + (w.realName || '-') + '</small></span>' +
          '<span class="v ' + (w.status === 'PAID' || w.status === 'SUCCESS' ? '' : 'zero') + '">' + (w.status === 'PENDING' ? '待处理' : (w.status === 'REJECTED' ? '已退回' : '已完成')) + '</span></div>';
      });
    }

    return '' +
      '<div class="zy-h"><b>' + (d.name || '-') + '</b><em>' + (d.planName || '知遇会员') + ' · 入会 ' + (d.joinedAt ? d.joinedAt.substring(0, 10) : '-') + '</em><button data-zyshut="1">收起</button></div>' +
      '<div class="zy-list-inner">' +
      '<div class="zy-nums">' +
        '<div><div class="k">会员余额</div><div class="v">' + money(d.balance) + '</div><div class="d">未提现</div></div>' +
        '<div><div class="k">到店消费</div><div class="v">' + money(d.consumed) + '</div><div class="d">订单求和</div></div>' +
        '<div><div class="k">直推已得</div><div class="v">' + money(d.directEarned) + '</div><div class="d">' + back + '</div></div>' +
      '</div>' +
      '<div class="zy-sec"><div class="st">直推与成团<em>小程序自动结算</em></div>' +
        '<div class="zy-bar"><i style="width:' + pct(d.directProgressPct) + '%"></i></div>' +
        '<div class="zy-hint">直推 ' + d.directCount + ' / ' + d.dividendThresholdInvites + ' 人解锁分红 · 满 ' + d.dividendThresholdInvites + ' 人解锁分红</div>' +
        '<div class="zy-chips">' +
          '<span class="zy-chip ' + teamOn + '"><b>成团</b>' + d.teamCount + ' / ' + d.teamSize + ' 团</span>' +
          '<span class="zy-chip ' + divOn + '"><b>分红</b>' + (d.dividendUnlocked ? '已解锁' : '未解锁') + '</span>' +
          '<span class="zy-chip ' + wdOn + '"><b>提现</b>' + (d.returnedCost ? '可提现' : '未达门槛') + '</span>' +
        '</div>' +
      '</div>' +
      '<div class="zy-sec"><div class="st">直推奖励<em>¥' + (d.price || 297) + ' × 比例</em></div>' + ledger + '</div>' +
      '<div class="zy-sec"><div class="st">提现申请<em>lc_fission_withdraw</em></div>' + wds + '</div>' +
      '<div class="zy-acts"><a class="btn btn-primary" href="/merchant/withdrawals">去审核提现</a></div>' +
      '<div class="zy-foot">入会、直推结算、成团滑落都由小程序自动完成。会员在「我的钱包」发起提现后，门店端审核通过即用微信商家账号转账给用户。奖励台账在 lc_fission_member / lc_fission_reward，门店 App 仅查看与审核提现。</div>' +
      '</div>';
  }

  function open(id) {
    var sheet = document.getElementById('zySheet');
    var body = document.getElementById('zyBody');
    if (!sheet || !body) return;
    body.innerHTML = '加载中…';
    sheet.classList.add('show');
    fetch('/merchant/fission/members/' + id, { credentials: 'same-origin' })
      .then(function (r) { return r.json(); })
      .then(function (d) { body.innerHTML = render(d); })
      .catch(function () { body.innerHTML = '<div class="zy-foot">加载失败，请重试</div>'; });
  }
  function close() {
    var sheet = document.getElementById('zySheet');
    if (sheet) sheet.classList.remove('show');
  }

  document.addEventListener('click', function (e) {
    var row = e.target.closest('tr[data-member-id]');
    if (row) { e.preventDefault(); open(row.getAttribute('data-member-id')); return; }
    var link = e.target.closest('a[href*="/merchant/fission/members/"]');
    if (link && link.getAttribute('href').indexOf('/merchant/fission/members/') === 0 && link.getAttribute('href').lastIndexOf('/') > 25) {
      e.preventDefault();
      open(link.getAttribute('href').split('/').pop());
      return;
    }
    if (e.target.id === 'zySheet' || e.target.closest('[data-zyshut]')) { e.preventDefault(); close(); }
  });
  document.addEventListener('keydown', function (e) { if (e.key === 'Escape') close(); });
})();
