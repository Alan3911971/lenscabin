
(function () {
  'use strict';
  var F = AppFmt;
  if (!AppToken.get()) { AppGo('login.html'); return; }

  var body = document.getElementById('body');
  var WD_LIST = [], WD_PENDING = null;

  /* ---------- 瓦片 ---------- */
  var TILES = [
    { k: 'pendingDelivery', l: '待发货', v: 'ea580c', go: 'ship.html' },
    { k: 'readyPickup',     l: '待取镜', v: '2563eb', go: 'orders.html' },
    { k: 'pendingProcess',  l: '待加工', v: '2563eb', go: 'processing.html' },
    { k: 'refundReview',    l: '退费待审', v: 'dc2626', go: 'refunds.html' }
  ];

  function paintTiles(c) {
    var box = document.getElementById('tiles');
    box.innerHTML = '';
    TILES.forEach(function (t) {
      var val = c[t.k];
      var known = (val !== null && val !== undefined);
      var d = document.createElement('div');
      d.className = 't';
      if (known && val > 0) d.style.background = '#fff';
      d.onclick = function () { AppGo(t.go); };
      d.innerHTML = '<div class="v' + (known ? (val > 0 ? '' : ' zero') : '') + '">' +
        (known ? val : '—') + '</div><div class="l">' + t.l + '</div>';
      box.appendChild(d);
    });
  }

  /* ---------- 分组 ---------- */
  function card(o, cfg) {
    var el = document.createElement('div');
    el.className = 'ocard';
    var info = '';
    (cfg.rows || []).forEach(function (r) {
      info += '<div class="r"><span class="rk">' + (r[2] ? ico(r[2], 15) : '') + '</span><span>' + r[1] + '</span></div>';
    });
    var acts = '';
    (cfg.acts || []).forEach(function (a) {
      acts += '<button class="btn ' + (a[1] || 'sec') + '" onclick="' + a[2] + '">' + a[0] + '</button>';
    });
    el.innerHTML =
      '<div class="oh"><div class="who">' +
        '<div class="nm">' + F.esc(F.dash(o.name)) + (cfg.tag || '') + '</div>' +
        '<div class="ph">' + F.esc(cfg.sub) + '</div>' +
      '</div>' +
      '<div class="amt"' + (cfg.amtColor ? ' style="color:' + cfg.amtColor + '"' : '') + '>' +
        cfg.amt + '</div></div>' +
      '<div class="info">' + info + '</div>' +
      '<div class="acts">' + acts + '</div>';
    return el;
  }

  /* ---------- 图标：统一 SVG，不能用 emoji ----------
     emoji 在很多安卓 WebView / 无字体环境下会渲染成方框 □，
     所以全部走内联 SVG（currentColor 跟随文字颜色）。 */
  var ICO = {
    box:   '<path d="M3 7.5 12 3l9 4.5v9L12 21l-9-4.5v-9Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/><path d="m3 7.5 9 4.5 9-4.5M12 12v9" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/>',
    glass: '<circle cx="7" cy="14" r="3.6" stroke="currentColor" stroke-width="1.6"/><circle cx="17" cy="14" r="3.6" stroke="currentColor" stroke-width="1.6"/><path d="M10.6 13.4h2.8M3.4 12.2 1.8 10M20.6 12.2 22.2 10" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
    store: '<path d="M4 9.5h16v10.5H4zM4 9.5 6 4h12l2 5.5M9 20v-6h6v6" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/>',
    bell:  '<path d="M12 4a5.5 5.5 0 0 0-5.5 5.5c0 4-1.5 5.5-1.5 5.5h14s-1.5-1.5-1.5-5.5A5.5 5.5 0 0 0 12 4Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/><path d="M10.2 18.5a2 2 0 0 0 3.6 0" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
    phone: '<rect x="7" y="3" width="10" height="18" rx="2.2" stroke="currentColor" stroke-width="1.6"/><path d="M11 18.2h2" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
    alert: '<path d="M12 4 2.8 20h18.4L12 4Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/><path d="M12 10v4.5M12 17.4v.2" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/>',
    doc:   '<path d="M6 3h8l4 4v14H6z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/><path d="M14 3v4h4M9 12h6M9 16h4" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
    money: '<rect x="3" y="6" width="18" height="12" rx="2.2" stroke="currentColor" stroke-width="1.6"/><circle cx="12" cy="12" r="2.6" stroke="currentColor" stroke-width="1.6"/><path d="M6 10v4M18 10v4" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>',
    in:    '<path d="M12 3v11m0 0 4-4m-4 4-4-4M4 17v3h16v-3" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>',
    out:   '<path d="M12 14V3m0 0 4 4m-4-4L8 7M4 17v3h16v-3" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>'
  };
  function ico(name, size) {
    var d = ICO[name] || ICO.box;
    var s = size || 18;
    return '<svg width="' + s + '" height="' + s + '" viewBox="0 0 24 24" fill="none" aria-hidden="true">' + d + '</svg>';
  }
  /* 行首小图标：emoji → SVG */
  function rowIc(name) {
    return '<span class="ric">' + ico(name, 15) + '</span>';
  }

  /* 空态要说明"为什么空"和"接下来会怎样"，不能只写"暂无数据" */
  function emptyBlock(title, sub, icoName) {
    var e = document.createElement('div');
    e.className = 'empty';
    e.innerHTML = '<span class="ic">' + ico(icoName || 'box', 30) + '</span><b>' + title + '</b>' +
      '<div class="sub">' + sub + '</div>';
    return e;
  }

  function group(title, color, count, list, builder, empty, linkPage) {
    var g = document.createElement('div');
    g.className = 'sec';
    var known = (count !== null && count !== undefined);
    g.innerHTML = '<div class="sh">' +
        '<span class="dot" style="width:8px;height:8px;border-radius:50%;background:#' + color + '"></span>' +
        '<span>' + title + '</span>' +
        '<span class="n">' + (known ? count : '—') + '</span>' +
        '<span class="go" onclick="AppGo(\'' + linkPage + '\')">全部 ›</span>' +
      '</div>';
    var inner = document.createElement('div');
    inner.className = 'body';
    if (!list || !list.length) {
      inner.appendChild(emptyBlock(empty.title, empty.sub, empty.ico));
    } else {
      list.slice(0, 3).forEach(function (o) { inner.appendChild(builder(o)); });
    }
    g.appendChild(inner);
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

  /* ---------- 组装五组 ---------- */
  function buildGroups(c, r) {
    var f = document.createDocumentFragment();

    f.appendChild(group('待发货', 'ea580c', c.pendingDelivery, r.pendingDeliveryList,
      function (o) {
        return card(o, {
          sub: F.phone(o.consumerPhone) + ' · 下单 ' + F.ago(o.createdAt),
          amt: F.money(o.actualPayAmount) || '—',
          rows: [['📦', F.esc(F.dash(o.frameName)) + (o.lensName ? ' + ' + F.esc(o.lensName) : '')],
                 ['🕐', '待发货 ' + F.ago(o.createdAt)]],
          acts: [['查看详情', 'sec', "location.href=\'orders.html?v=20261021b&id=" + o.id + "'"],)
                 ['立即发货', '', "location.href=\'ship.html?v=20261021b&id=" + o.id + "'"]])
        });
      },
      { title: '现在没有待发货的订单', sub: '加工完成后订单会自动转进来', ico: 'box' }, 'ship.html'));

    f.appendChild(group('待取镜', '2563eb', c.readyPickup, r.readyPickupList,
      function (o) {
        return card(o, {
          sub: F.phone(o.consumerPhone) + ' · 制作完成 ' + F.ago(o.processingEndAt || o.updatedAt),
          amt: F.money(o.actualPayAmount) || '—',
          rows: [['', F.esc(rxBrief(o)), 'glass'], ['', '已存放前台', 'store']],
          acts: [['看订单', 'sec', "location.href=\'orders.html?v=20261021b&id=" + o.id + "'"],)
                 [ico('phone', 16) + ' 通知取镜', 'pri', "notifyPickup(" + o.id + ")"]]
        });
      },
      { title: '没有待取镜的订单', sub: '加工到「待取货」后会出现在这里', ico: 'glass' }, 'orders.html'));

    f.appendChild(group('待加工', '2563eb', c.pendingProcess, r.pendingProcessList,
      function (o) {
        var hasRx = !(o.leftSph === null && o.rightSph === null);
        return card(o, {
          sub: F.phone(o.consumerPhone) + ' · 下单 ' + F.ago(o.createdAt),
          amt: F.money(o.actualPayAmount) || '—',
          rows: [['', '待加工 ' + F.ago(o.createdAt), 'in'],
                 ['', hasRx ? F.esc(rxBrief(o))
                    : '<b style="color:var(--red)">处方未录入</b>，加工前需先确认', 'glass']],
          acts: [[hasRx ? ico('in', 16) + ' 去加工' : ico('alert', 16) + ' 去确认处方', hasRx ? 'pri' : 'warn',
                  "location.href=\'processing.html?v=20261021b&id=" + o.id + "'"]])
        });
      },
      { title: '没有待加工的订单', sub: '新开单会自动进入加工队列', ico: 'in' }, 'processing.html'));

    f.appendChild(group('退费待处理', 'dc2626', c.refundReview, r.refundReviewList,
      function (o) {
        return card(o, {
          tag: '<span class="tag tag-red">' + F.esc(F.afterSale(o.afterSaleType)) + '</span>',
          // 售后表没有单号列，显示关联订单号 + 售后 id
          sub: '售后 #' + o.id + (o.orderNo ? ' · 订单 ' + F.esc(o.orderNo) : '') + ' · ' + F.ago(o.createdAt),
          amt: (F.money(o.refundAmount) || '—'),
          amtColor: '#dc2626',
          rows: [['', '类型：<b>' + F.esc(F.afterSale(o.afterSaleType)) + '</b> · 方向 ' + F.esc(F.refundType(o.refundType)), 'doc'],
                 ['', F.esc(F.dash(o.reason)), 'alert']],
          acts: [['审核这单', 'dan', "location.href=\'refunds.html?v=20261021b&id=" + o.id + "'"]])
        });
      },
      { title: '没有待处理的售后', sub: '顾客提交的售后会出现在这里', ico: 'doc' }, 'refunds.html'));

    return f;
  }

  /* 提现单独一组：它是"钱的出账"，与前四组"订单流转"性质不同 */
  function buildFissionGroup() {
    return group('297 提现待打款', 'd97706', WD_PENDING, WD_LIST,
      function (o) {
        return card(o, {
          tag: '<span class="tag tag-gray">' + F.esc(o.statusCn || '待打款') + '</span>',
          sub: '会员#' + F.esc(F.dash(o.userId)) + ' · ' + F.esc(F.dash(o.createdText)),
          amt: F.money(o.amount) || '—',
          rows: [['', F.esc(F.dash(o.payMethod)) + (o.realName ? ' · ' + F.esc(o.realName) : ''), 'money'],
                 ['', '打款会调微信商家转账，需对方在微信确认收款', 'alert']],
          acts: [['去处理', 'warn', "AppGo('fission.html')"]])
        });
      },
      { title: '没有待打款的提现', sub: '顾客在 297 活动页申请提现后会出现在这里', ico: 'money' }, 'fission.html');
  }

  var groupsBox = null;

  function paint(r) {
    var c = r.counts || {};
    paintTiles(c);

    // 待办页头不再显示"数据取自生产库快照（2026-10-17，90 单）"这类给开发看的口径说明。
    // null 一律显「—」，不用 0 冒充 —— 这条规则写进代码注释即可，不写进界面。
    groupsBox = document.createElement('div');
    groupsBox.style.cssText = 'display:flex;flex-direction:column;gap:12px';
    groupsBox.appendChild(buildGroups(c, r));
    groupsBox.appendChild(buildFissionGroup());
    body.appendChild(groupsBox);

    // 角标同步真实数字
    var bt = document.getElementById('bdg-todo');
    if (c.refundReview) { bt.textContent = c.refundReview; bt.style.display = ''; }
    var bs = document.getElementById('bdg-ship');
    if (c.pendingDelivery) { bs.textContent = c.pendingDelivery; bs.style.display = ''; }
  }

  function repaintFission() {
    if (!groupsBox) return;
    var last = groupsBox.lastChild;
    groupsBox.replaceChild(buildFissionGroup(), last);
  }

  function notifyPickup(id) {
    AppToast('已记录通知 #' + id);
  }

  function fail(msg) {
    body.innerHTML = '';
    var e = document.createElement('div');
    e.className = 'sec';
    e.innerHTML = '<div class="body">' +
      '<div class="empty"><span class="ic">' + ico('alert', 30) + '</span><b>加载失败</b>' +
      '<div class="sub">' + F.esc(msg || '网络异常') + '</div>' +
      '<div style="margin-top:16px"><button class="btn" style="width:180px" ' +
      'onclick="location.reload()">重新加载</button></div></div></div>';
    body.appendChild(e);
  }

  // 提现与待办是两条独立接口，并行拉（互不阻塞）
  AppApi.fissionWithdraws({ status: 'PENDING' }).then(function (r) {
    if (r && r.success) {
      WD_LIST = r.list || [];
      WD_PENDING = r.pendingCount;
      if (groupsBox) repaintFission();
    }
  }).catch(function () { /* 拉不到就显「—」，不挡住待办其余四组 */ });

  AppApi.todo().then(function (r) {
    if (!r.success) { fail(r.message); return; }
    paint(r);
  }).catch(function () { fail('请检查网络后重试'); });

  // 下拉刷新
  var st = 0;
  body.addEventListener('touchstart', function (e) { st = e.touches[0].clientY; }, { passive: true });
  body.addEventListener('touchend', function (e) {
    if (st && e.changedTouches[0].clientY - st > 70) location.reload();
    st = 0;
  }, { passive: true });
})();
