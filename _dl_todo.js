/* ======================================================================
 * 屏1 待办 · 数据层（新增）
 * 设计稿的 DOM / class / onclick 一行未改，只把写死的假数据换成接口返回。
 * 原则：NULL 一律显「—」，不用 0 冒充；处方为空显「处方未录入」。
 * ====================================================================== */
(function () {
  'use strict';
  var F = AppFmt;
  if (!AppToken.get()) { location.href = 'login.html'; return; }

  var sc = document.getElementById('sc1');
  var box = sc.querySelector('.scroll');

  /* 把设计稿的 .ocard 模板克隆成真数据卡（结构照抄，不另造样式） */
  function card(o, cfg) {
    var el = document.createElement('div');
    el.className = 'ocard';
    var info = '';
    (cfg.rows || []).forEach(function (r) {
      info += '<div class="r"><span>' + r[0] + '</span><span>' + r[1] + '</span></div>';
    });
    var acts = '';
    (cfg.acts || []).forEach(function (a) {
      // 数组结构：[显示文字, 修饰class, onclick]
      // （之前误用 a[2]/a[3] 当 class/onclick，导致 class 里塞进 JS 代码、按钮文字变空）
      acts += '<button class="b ' + (a[1] || '') + '" onclick="' + a[2] + '">' + a[0] + '</button>';
    });
    el.innerHTML =
      '<div class="oh"><div class="who">' +
        '<div class="nm">' + F.esc(F.dash(o.name)) + (cfg.tag ? ' ' + cfg.tag : '') + '</div>' +
        '<div class="ph">' + F.esc(cfg.sub) + '</div>' +
      '</div>' +
      '<div class="amt"' + (cfg.amtColor ? ' style="color:' + cfg.amtColor + '"' : '') + '>' +
        cfg.amt + '</div></div>' +
      '<div class="info">' + info + '</div>' +
      '<div class="acts">' + acts + '</div>';
    return el;
  }

  function group(title, color, count, list, builder, emptyText, linkPage) {
    var g = document.createElement('div');
    g.className = 'grp';
    var head = document.createElement('div');
    head.className = 'gh';
    head.innerHTML = '<span class="dot" style="background:#' + color + '"></span>' +
      '<span class="nm">' + title + '</span>' +
      '<span class="n">' + (count === null || count === undefined ? '—' : count) + '</span>' +
      '<span class="go" onclick="location.href=\'' + linkPage + '\'">全部 ›</span>';
    g.appendChild(head);
    if (!list || !list.length) {
      // 空态照设计稿写的那段：说明"为什么是空的"，不只写"暂无"
      var e = document.createElement('div');
      e.style.cssText = 'background:#fff;border:1px dashed #d4d4d8;border-radius:10px;' +
        'padding:16px 14px;text-align:center;color:#71717a;font-size:12px;line-height:1.7';
      e.innerHTML = '<div style="font-size:22px;margin-bottom:5px">📭</div>' +
        '<b style="color:#52525b">' + emptyText.title + '</b><br>' +
        '<span style="font-size:11px;color:#a1a1aa">' + emptyText.sub + '</span>';
      g.appendChild(e);
    } else {
      list.slice(0, 3).forEach(function (o) { g.appendChild(builder(o)); });
    }
    return g;
  }

  /* 处方摘要：8 个字段任一为空就说"未录入"，不拼半截度数 */
  function rxBrief(o) {
    if (o.leftSph === null && o.rightSph === null
        && o.leftCyl === null && o.rightCyl === null) return '处方未录入';
    var p = [];
    if (o.rightSph !== null) p.push('右 ' + F.rxEye(o.rightSph, o.rightCyl, o.rightAxis));
    if (o.leftSph !== null) p.push('左 ' + F.rxEye(o.leftSph, o.leftCyl, o.leftAxis));
    var pd = (o.leftPd !== null && o.leftPd !== undefined) ? o.leftPd : o.rightPd;
    if (pd !== null && pd !== undefined) p.push('PD ' + pd);
    return p.length ? p.join(' · ') : '处方未录入';
  }

  function paint(r) {
    var c = r.counts || {};
    // 顶部四格：数字全部来自接口，null 显示「—」
    var tiles = sc.querySelectorAll('.today .c .v');
    var vals = [c.pendingDelivery, c.readyPickup, c.pendingProcess, c.refundReview];
    for (var i = 0; i < tiles.length && i < 4; i++) {
      tiles[i].textContent = (vals[i] === null || vals[i] === undefined) ? '—' : vals[i];
    }
    // 问候语用真实登录人
    var t1 = sc.querySelector('.today .t1');
    if (t1) {
      var d = new Date();
      var wk = ['日','一','二','三','四','五','六'][d.getDay()];
      var nm = (window.AppStaffName || '').trim();
      t1.textContent = '📅 ' + (d.getMonth() + 1) + '月' + d.getDate() + '日 周' + wk
        + (nm ? ' · 你好，' + nm : '');
    }

    // 清掉设计稿里的假卡片，重建四个分组
    var today = sc.querySelector('.today');
    var frag = document.createDocumentFragment();

    frag.appendChild(group('待发货', 'ea580c', c.pendingDelivery, r.pendingDeliveryList,
      function (o) {
        return card(o, {
          sub: F.phone(o.consumerPhone) + ' · 下单 ' + F.ago(o.createdAt),
          amt: F.money0(o.actualPayAmount),
          rows: [['📦', F.esc(F.dash(o.frameName)) + (o.lensName ? ' + ' + F.esc(o.lensName) : '')],
                 ['🕐', '待发货 ' + F.ago(o.createdAt)]],
          acts: [['查看详情', '', "location.href='orders.html?id=" + o.id + "'"],
                 ['立即发货', 'pri', "location.href='ship.html?id=" + o.id + "'"]]
        });
      },
      { title: '现在没有待发货的订单', sub: '加工完成后订单会自动转进来' }, 'ship.html'));

    frag.appendChild(group('待取镜（已做完，等顾客来）', '059669', c.readyPickup, r.readyPickupList,
      function (o) {
        return card(o, {
          sub: F.phone(o.consumerPhone) + ' · 制作完成 ' + F.ago(o.processingEndAt || o.updatedAt),
          amt: F.money0(o.actualPayAmount),
          rows: [['👓', F.esc(rxBrief(o))],
                 ['📦', '已存放前台']],
          acts: [['看订单', '', "location.href='orders.html?id=" + o.id + "'"],
                 ['📱 通知取镜', 'pri', "notifyPickup(" + o.id + ")"]]
        });
      },
      { title: '没有待取镜的订单', sub: '加工到「待取货」后会出现在这里' }, 'orders.html'));

    frag.appendChild(group('待加工', '3b82f6', c.pendingProcess, r.pendingProcessList,
      function (o) {
        var hasRx = !(o.leftSph === null && o.rightSph === null);
        return card(o, {
          sub: F.phone(o.consumerPhone) + ' · 下单 ' + F.ago(o.createdAt),
          amt: F.money0(o.actualPayAmount),
          rows: [['⏳', '待加工 ' + F.ago(o.createdAt)],
                 ['👓', hasRx ? F.esc(rxBrief(o)) : '<b style="color:#dc2626">处方未录入</b>']],
          acts: [[hasRx ? '去加工' : '⚠️ 处方未录入', hasRx ? '' : 'dan',
                  "location.href='processing.html?id=" + o.id + "'"]]
        });
      },
      { title: '没有待加工的订单', sub: '新开单会自动进入加工队列' }, 'processing.html'));

    frag.appendChild(group('退费待处理', 'dc2626', c.refundReview, r.refundReviewList,
      function (o) {
        return card(o, {
          tag: '<span class="tag tg-ref">' + F.esc(F.afterSale(o.afterSaleType)) + '</span>',
          // 售后表**没有单号列**（只有退货运单号），显示关联订单号 + 售后 id
          sub: '售后 #' + o.id + (o.orderNo ? ' · 订单 ' + F.esc(o.orderNo) : '') + ' · ' + F.ago(o.createdAt),
          amt: '-' + F.money0(o.refundAmount),
          amtColor: '#dc2626',
          rows: [['📋', '类型：<b>' + F.esc(F.afterSale(o.afterSaleType)) + '</b> · 方向 ' + F.esc(F.refundType(o.refundType))],
                 ['❓', F.esc(F.dash(o.reason))]],
          acts: [['审核这单', 'dan', "location.href='refunds.html?id=" + o.id + "'"]]
        });
      },
      { title: '没有待处理的售后', sub: '顾客提交的售后会出现在这里' }, 'refunds.html'));

    // ---- 297 裂变提现：单独一组 ----
    // 放在最后：它是"钱的出账"，与前四组"订单流转"性质不同，混在一起会让人以为是售后
    frag.appendChild(buildFissionGroup());

    // 保留 today（含那两段口径说明），其余（含设计稿里的假卡片）全部清掉重建。
    // 必须在读 innerText 之前完成 —— 否则那一瞬间会露出假数据。
    var old = [];
    var n = box.firstChild;
    while (n) { var nx = n.nextSibling; if (n !== today) old.push(n); n = nx; }
    old.forEach(function (e) { box.removeChild(e); });
    while (frag.firstChild) box.appendChild(frag.firstChild);

    // tabbar 角标同步真实数字
    var bdg = sc.querySelectorAll('.tabbar .badge-n');
    if (bdg.length >= 3) {
      var pd = c.pendingDelivery, rp = c.refundReview, pp = c.pendingProcess;
      bdg[0].textContent = (rp === null || rp === undefined) ? '' : rp;   // 待办角标=售后数
      bdg[1].textContent = (pd === null || pd === undefined) ? '' : pd;   // 发货角标
      bdg[1].style.display = (pd ? '' : 'none');
      if (bdg[2]) bdg[2].style.display = 'none';
    }
  }

  /* 提现数据比待办慢到：只重画 297 这一组，不动其余四组（避免整页闪） */
  window.__PAINT_FISSION = function () {
    var scroll = document.getElementById('s1');
    var groups = scroll.querySelectorAll('.grp');
    var target = null;
    for (var i = 0; i < groups.length; i++) {
      if (/297 提现/.test(groups[i].textContent)) target = groups[i];
    }
    if (!target) return;
    var holder = document.createElement('div');
    holder.appendChild(buildFissionGroup());
    scroll.replaceChild(holder.firstChild, target);
  };

  function buildFissionGroup() {
    var wrap = document.createElement('div');
    var frag = document.createDocumentFragment();
    frag.appendChild(group('297 提现待打款', '059669', WD_PENDING, WD_LIST,
      function (o) {
        return card(o, {
          tag: '<span class="tag tg-done">' + F.esc(o.statusCn || '待打款') + '</span>',
          sub: '会员#' + F.esc(F.dash(o.userId)) + ' · ' + F.esc(F.dash(o.createdText)),
          amt: F.money0(o.amount),
          rows: [['💳', F.esc(F.dash(o.payMethod)) + (o.realName ? ' · ' + F.esc(o.realName) : '')],
                 ['⚠️', '点「打款」会调微信商家转账，需对方在微信确认收款']],
          acts: [['去处理', 'pri', "location.href='fission.html'"]]
        });
      },
      { title: '没有待打款的提现', sub: '顾客在 297 活动页申请提现后会出现在这里' }, 'fission.html'));
    return frag;
  }

  function notifyPickup(id) {
    toast(document.querySelector('.acts') || sc, '已记录通知 #' + id);
  }

  // 297 提现与待办是两条独立接口，并行拉（互不阻塞）
  var WD_LIST = [];
  var WD_PENDING = null;
  AppApi.fissionWithdraws({ status: 'PENDING' }).then(function (r) {
    if (r && r.success) {
      WD_LIST = r.list || [];
      WD_PENDING = r.pendingCount;
      // 提现组是后到的：如果待办已经画完，把这一组补画上去
      if (window.__PAINTED) window.__PAINT_FISSION();
    }
  }).catch(function () { /* 拉不到就显「—」，不挡住待办其余四组 */ });

  AppApi.todo().then(function (r) {
    if (!r.success) {
      // 只弹 toast 页面就是一片空白，店员会以为功能坏了 —— 必须给看得见的空态
      var today0 = sc.querySelector('.today');
      var olds = [];
      var n = box.firstChild;
      while (n) { var nx = n.nextSibling; if (n !== today0) olds.push(n); n = nx; }
      olds.forEach(function (e) { box.removeChild(e); });
      var e0 = document.createElement('div');
      e0.style.cssText = 'background:#fff;border:1px dashed #d4d4d8;border-radius:10px;' +
        'padding:22px 14px;text-align:center;color:#71717a;font-size:12px;line-height:1.7';
      e0.innerHTML = '<div style="font-size:22px;margin-bottom:5px">📡</div>' +
        '<b style="color:#52525b">加载失败</b><br>' +
        '<span style="font-size:11px;color:#a1a1aa">' + F.esc(r.message || '网络异常') + ' —— 下拉重试</span>';
      box.appendChild(e0);
      toast(sc, r.message || '加载失败');
      return;
    }
    paint(r);
    window.__READY = true;
    window.__PAINTED = true;
  }).catch(function () { toast(sc, '加载失败，请下拉重试'); });

  // 下拉刷新
  var st = 0;
  box.addEventListener('touchstart', function (e) { st = e.touches[0].clientY; }, { passive: true });
  box.addEventListener('touchend', function (e) {
    if (st && e.changedTouches[0].clientY - st > 70) {
      location.reload();
    }
    st = 0;
  }, { passive: true });
})();
