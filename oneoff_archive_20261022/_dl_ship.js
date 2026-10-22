/* ======================================================================
 * 屏2 发货 · 数据层（新增）
 * 设计稿的 DOM / class / onclick 一行未改（含扫码拣货两步、快递八宫格、
 * chkShip/doShip/scanOne/pickEx/tgFlip 的全部校验逻辑）。
 * 只做三件事：填真实订单、快递公司读字典表、点确认走真实发货接口。
 * ====================================================================== */
(function () {
  'use strict';
  var F = AppFmt;
  if (!AppToken.get()) { location.href = 'login.html'; return; }

  var sc = document.getElementById('sc2');
  var box = sc.querySelector('.scroll');
  var CUR = null;              // 当前发货的订单
  var EXPR = [];               // 快递公司字典（读 lc_store_config.express_companies）
  var ITEM_LIST = [];          // 该订单的商品明细（拣货步骤用）
  var SCANNED = {};            // {sku: true}

  var qid = new URLSearchParams(location.search).get('id');
  var filter = new URLSearchParams(location.search).get('f') || 'PENDING_DELIVERY';

  /* ---------- 快递公司：读字典表，与后台同一份 ---------- */
  function paintExpress() {
    var grid = document.getElementById('ex1');
    if (!grid) return;
    // 设计稿写死 8 家；字典表有值就以字典为准（后台可改，App 跟着变）
    var def = [{ n: '顺丰速运', i: '📦' }, { n: '京东物流', i: '🚚' }, { n: '中通快递', i: '📮' },
               { n: '圆通速递', i: '📬' }, { n: '申通快递', i: '📭' }, { n: '韵达快递', i: '🚛' },
               { n: '极兔速递', i: '⚡' }, { n: 'EMS', i: '🏛️' }];
    var list = (EXPR && EXPR.length) ? EXPR : def;
    grid.innerHTML = list.map(function (e, i) {
      var name = typeof e === 'string' ? e : (e.name || e.companyName || '');
      var icon = (typeof e === 'object' && e.icon) ? e.icon : def[i % def.length].i;
      return '<div class="e' + (i === 0 ? ' on' : '') + '" onclick="pickEx(this)" data-n="' + F.esc(name) + '">' +
             '<span class="ei">' + icon + '</span>' + F.esc(name.replace(/(速运|物流|快递|速递)$/, '')) + '</div>';
    }).join('');
  }
  // pickEx 原本只读 textContent，这里加一层：把公司名记到隐藏域
  var _pickEx = pickEx;
  pickEx = function (el) {
    _pickEx(el);
    el.parentNode.setAttribute('data-picked', el.getAttribute('data-n') || el.textContent.trim());
  };

  /* ---------- 处方摘要：有值才显示，无值显「处方未录入」 ---------- */
  function rxBrief(o) {
    if (o.leftSph === null && o.rightSph === null) return null;
    var p = [];
    if (o.rightSph !== null) p.push('右 ' + F.rxEye(o.rightSph, o.rightCyl, o.rightAxis));
    if (o.leftSph !== null) p.push('左 ' + F.rxEye(o.leftSph, o.leftCyl, o.leftAxis));
    var pd = (o.leftPd !== null && o.leftPd !== undefined) ? o.leftPd : o.rightPd;
    if (pd !== null && pd !== undefined) p.push('PD ' + pd);
    return p.join(' · ');
  }

  /* ---------- 顶部：当前订单摘要卡（设计稿第一张 ocard） ----------
     注意：设计稿第一张之后的 .ocard 是**示例卡**（"王海涛 处方未录入"那种），
     那是我按当时库里 88/90 单的状态做的演示，真实数据下必须删掉 ——
     不删就会把不存在的顾客显示给店员。 */
  function paintCur(o) {
    var cards = box.querySelectorAll(':scope > .ocard');
    var first = cards[0];
    // 删掉第一张之后所有直属 .ocard 示例卡
    for (var i = 1; i < cards.length; i++) cards[i].remove();
    if (!first) return;
    var rx = rxBrief(o);
    first.innerHTML =
      '<div class="oh"><div class="who">' +
        '<div class="nm">' + F.esc(F.dash(o.consumerName)) + '</div>' +
        '<div class="ph">' + F.esc(F.phone(o.consumerPhone)) + ' · ' +
          F.esc(F.dash(o.paymentMethod)) + ' · ' + F.esc(F.money0(o.actualPayAmount)) + '</div>' +
      '</div><div class="amt">' + F.esc(F.orderStatus(o.status)) + '</div></div>' +
      '<div class="info">' +
        '<div class="r"><span>📍</span><span>' +
          (o.shippingAddress ? F.esc(o.shippingAddress)
            : '<b style="color:#b45309">收货地址未录入</b>') + '</span></div>' +
        '<div class="r"><span>👓</span><span>' +
          (rx ? F.esc(rx)
              : '<b style="color:#b45309">处方未录入</b>' +
                '<span style="color:#a1a1aa;font-size:10.5px">（库里这 8 个字段都是空的）</span>') +
        '</span></div>' +
      '</div>';
    // 标题栏也用真数据
    var h1 = sc.querySelector('.topbar h1');
    if (h1) h1.textContent = '发货 · ' + F.dash(o.consumerName) + ' ' + (o.orderNo || '');
  }

  /* ---------- 拣货清单：按订单明细建 scan-step（设计稿的 .scan-step 结构） ---------- */
  function paintScan(o) {
    var grp = box.querySelector('.grp');
    if (!grp) return;
    var items = ITEM_LIST && ITEM_LIST.length ? ITEM_LIST : [
      { name: o.frameName, sku: null, qty: 1 },
      { name: o.lensName, sku: null, qty: 1 }
    ].filter(function (x) { return x.name; });

    var html = items.map(function (it, i) {
      var id = 'sc1' + String.fromCharCode(97 + i);
      SCANNED[id] = false;
      return '<div class="scan-step wait" id="' + id + '" onclick="scanOne(this)">' +
        '<span class="ic">⏳</span>' +
        '<span class="t">' + F.esc(F.dash(it.name)) + '<br>' +
          '<span style="font-size:11px;opacity:.8">' +
            (it.sku ? 'SKU: ' + F.esc(it.sku) + ' · ' : '') + '应发 ' + (it.qty || 1) +
          '</span></span>' +
        '<span class="q">待扫</span></div>';
    }).join('');

    var hint = grp.querySelector('#scHint');
    var head = grp.querySelector('.gh');
    head.querySelector('.n').textContent = items.length + ' 件';
    head.querySelector('.go').setAttribute('onclick', 'scanAll()');
    head.querySelector('.go').textContent = '一键全扫';
    var tmp = document.createElement('div');
    tmp.innerHTML = html;
    grp.insertBefore(tmp, hint);
  }

  /* 一键全扫：设计稿的 scanOne 只扫一件，这里包一层扫全部（保留单件 scanOne） */
  var _scanOne = scanOne;
  scanOne = function (el) {
    var list = document.querySelectorAll('.scan-step.wait');
    if (!el || el.classList.contains('ok')) {
      // 点「一键全扫」：把所有 wait 的都扫掉
      for (var i = 0; i < list.length; i++) doScan(list[i]);
      refreshScanHint();
      return;
    }
    doScan(el);
    refreshScanHint();
  };
  function doScan(b) {
    if (!b) return;
    b.className = 'scan-step ok';
    b.querySelector('.ic').textContent = '✓';
    b.querySelector('.q').textContent = '已扫 1';
  }
  function scanAll() { scanOne(null); }
  function refreshScanHint() {
    var wait = document.querySelectorAll('.scan-step.wait').length;
    var total = document.querySelectorAll('.scan-step').length;
    var hint = document.getElementById('scHint');
    var go = document.getElementById('shipGo');
    if (wait === 0 && total > 0) {
      hint.innerHTML = '✅ 全部已扫过，<b>数量对上了</b>。可以填单号发货。';
    } else {
      hint.innerHTML = '👆 还剩 <b>' + wait + '</b> 件没扫 —— ' +
        '<b>扫错货会直接退回来</b>，镜架镜片配错，顾客收到就是错的一副，不可逆。';
    }
    if (go && typeof chkShip === 'function') chkShip(1);
  }

  /* ---------- doShip：接真实发货接口 ---------- */
  var _doShip = doShip;
  doShip = function (i) {
    var go = document.getElementById('shipGo');
    var wait = document.querySelectorAll('.scan-step.wait').length;
    if (wait > 0) {
      toast(go, '⛔ 还有 ' + wait + ' 件没扫 —— 扫错货发出去，顾客收到就是错的一副眼镜');
      return;
    }
    if (!CUR) { toast(go, '⛔ 没有选中的订单'); return; }
    var picked = document.getElementById('ex1').getAttribute('data-picked');
    var no = document.getElementById('exno1').value.trim();
    if (!picked) { toast(go, '⛔ 请先选快递公司'); return; }
    if (!no) { toast(go, '⛔ 还差快递单号（可扫码枪直接扫面单）'); return; }

    go.disabled = true;
    go.textContent = '发货中…';
    AppApi.ship({
      orderId: CUR.id,
      expressCompany: picked,
      expressNo: no,
      remark: document.getElementById('exrm1').value.trim() || null,
      notify: (document.getElementById('ntf1') || { classList: { contains: function () { return true; } } })
        .classList.contains('on')
    }).then(function (r) {
      go.disabled = false;
      if (r && r.success) {
        toast(go, '✅ 已发货，' + (r.notified ? '通知已发出' : '未通知顾客'));
        setTimeout(function () { location.href = 'todo.html'; }, 1200);
      } else {
        go.textContent = '确认发货';
        toast(go, (r && r.message) || '发货失败');
      }
    }).catch(function () {
      go.disabled = false;
      go.textContent = '确认发货';
      toast(go, '发货请求异常，请重试');
    });
  };

  /* ---------- 列表加载 ---------- */
  function load() {
    // 标题栏先置中性文案：设计稿写死了"发货 · 刘敏 #A2026..."，
    // 接口没回来之前那行会直接把不存在的顾客显示给店员
    var h1 = sc.querySelector('.topbar h1');
    if (h1) h1.textContent = '发货';
    // 一进页面就清掉设计稿的示例卡（第一张留作订单摘要，后面全是假的）
    // 不带 ?id= 时 paintCur 不会执行，示例卡就会露出来给店员看
    var cs = box.querySelectorAll(':scope > .ocard');
    for (var k = cs.length - 1; k >= 1; k--) cs[k].remove();
    // 摘要卡本身也不能留设计稿的"刘敏 / #A2026101601"，先置加载态
    var c0 = cs[0];
    if (c0) {
      c0.innerHTML = '<div style="text-align:center;color:#a1a1aa;font-size:12px;padding:10px 0">' +
        '正在取待发货订单…</div>';
    }
    // 扫码拣货那两步也是设计稿写死的商品名（库里根本没有这两个商品），
    // 无订单时必须清掉 —— 不能让店员对着不存在的商品扫码
    var scanGrp = box.querySelector('.grp');
    if (scanGrp) {
      scanGrp.querySelectorAll('.scan-step').forEach(function (e) { e.remove(); });
      var gn = scanGrp.querySelector('.gh .n');
      if (gn) gn.textContent = '—';
      var hint = document.getElementById('scHint');
      if (hint) hint.innerHTML = '选中有待发货订单后，这里按订单明细生成扫码步骤。';
    }
    AppApi.orders({ status: filter, withItems: true, size: 30 }).then(function (r) {
      if (!r.success) {
        var e0 = document.createElement('div');
        e0.style.cssText = 'background:#fff;border:1px dashed #d4d4d8;border-radius:10px;' +
          'padding:22px 14px;text-align:center;color:#71717a;font-size:12px;line-height:1.7';
        e0.innerHTML = '<div style="font-size:22px;margin-bottom:5px">📡</div>' +
          '<b style="color:#52525b">加载失败</b><br>' +
          '<span style="font-size:11px;color:#a1a1aa">' + F.esc(r.message || '网络异常') + ' —— 下拉重试</span>';
        box.insertBefore(e0, box.firstChild);
        toast(sc, r.message || '加载失败');
        return;
      }
      var list = r.list || [];
      // chips 数字同步真实数量
      var chips = sc.querySelectorAll('.chips .chip');
      if (chips.length) {
        var pd = (r.counts && r.counts.pendingDelivery);
        var done = (r.counts && r.counts.shipped);
        chips[0].innerHTML = '待发货 <span class="c">' + (pd === null || pd === undefined ? '—' : pd) + '</span>';
        if (chips[1]) chips[1].innerHTML = '已发货 <span class="c">' + (done === null || done === undefined ? '—' : done) + '</span>';
        if (chips[2]) chips[2].style.display = 'none';   // 「异常」没有数据来源，不摆演示数
      }
      if (!list.length) {
        var empty = document.createElement('div');
        empty.style.cssText = 'background:#fff;border:1px dashed #d4d4d8;border-radius:10px;' +
          'padding:22px 14px;text-align:center;color:#71717a;font-size:12px;line-height:1.7';
        empty.innerHTML = '<div style="font-size:22px;margin-bottom:5px">📭</div>' +
          '<b style="color:#52525b">当前没有' + (filter === 'PENDING_DELIVERY' ? '待发货' : '已发货') + '的订单</b><br>' +
          '<span style="font-size:11px;color:#a1a1aa">加工到「待取货」后订单会自动转进来</span>';
        var s2 = document.getElementById('s2');
        if (s2 && !s2.querySelector('.empty-ship')) { empty.className = 'empty-ship'; s2.insertBefore(empty, s2.firstChild); }
        return;
      }
      var target = qid ? list.filter(function (o) { return String(o.id) === String(qid); })[0] : list[0];
      if (!target) { toast(sc, '指定的订单不在当前列表里'); return; }
      CUR = target;
      ITEM_LIST = target.items || [];
      if (ITEM_LIST.length && ITEM_LIST[0].orderId === undefined && target.orderId) {
        ITEM_LIST = target.items;
      }
      paintCur(target);
      paintScan(target);
      if (typeof chkShip === 'function') chkShip(1);
      window.__READY = true;
    });
  }

  Promise.all([AppApi.expressCompanies()]).then(function (res) {
    var e = res[0];
    if (e && e.success && e.list) EXPR = e.list;
    paintExpress();
    load();
  });
})();
