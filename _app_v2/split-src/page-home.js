/* split/page-home.js —— 工作台 s-home 接真数据（P0 首屏链路，2026-11-09）
 *
 * 接口（生产已存在，AppApi 来自 app-core.js）：
 *   GET /merchant/api/app/my    → profile.realName / role（★没有店名字段，不造假店名）
 *   GET /merchant/api/app/todo  → counts{pendingDelivery, readyPickup, pendingProcess, refundReview}
 *                                 + 四组待办列表（字段同生产 todo.html）
 *   GET /merchant/api/app/fission/withdraws?status=PENDING → list + pendingCount
 *
 * 铁律（预览稿 §bizana 备注 + 生产共同口径）：
 *   1. 接口取不到的指标一律显示「—」并写明原因（经营雷达 6 格全属此类，接口未建）；
 *   2. 无接口的演示区块（营销 / 待我审批 / 内容与到店）在真数据模式下整体隐藏，
 *      等第 3 批对应接口落地再恢复 —— 不许拿演示数字冒充真实经营数据；
 *   3. 补一段「今日待办」真实列表（/todo 四组 + 提现），让 P0 判据的
 *      登录→待办→单据 链路当天就能走通。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    AppGo('login.html?ret=' + encodeURIComponent('home.html'));
    return;
  }
  var F = AppFmt;
  var home = document.getElementById('s-home');
  if (!home) return;
  var scroll = home.querySelector('.scroll');
  var gotTodo = false, gotFission = false;

  /* ---------- 客户端日期（非接口数据，但也不是演示值） ---------- */
  (function () {
    var now = new Date();
    var b = home.querySelector('.date-line b');
    var s = home.querySelector('.date-line span');
    if (b) b.textContent = (now.getMonth() + 1) + '月' + now.getDate() + '日';
    if (s) s.textContent = '周' + '日一二三四五六'.charAt(now.getDay());
  })();

  /* ---------- 身份：/my ---------- */
  AppApi.my().then(function (r) {
    if (!r || !r.success) return;                      // 拉不到保持原样，不挡待办
    var p = r.profile || {};
    var name = F.dash(p.realName);
    var live = home.querySelector('.shop-row .live');
    if (live) live.textContent = name + (p.role ? ' · ' + p.role : '');
    var btn = home.querySelector('.me-entry');
    if (btn) {
      var av = (name && name !== '—') ? name.slice(0, 1) : '·';
      btn.innerHTML = '<span class="av">' + F.esc(av) + '</span>' + F.esc(name);
    }
  }).catch(function () { /* 静默：身份拉不到不影响待办 */ });

  /* ---------- 经营雷达：6 格全无接口 → 「—」+ 原因 ---------- */
  (function () {
    var cells = home.querySelectorAll('.radar > div');
    for (var i = 0; i < cells.length; i++) {
      var v = cells[i].querySelector('.v');
      var d = cells[i].querySelector('.d');
      if (v) v.textContent = '—';
      if (d) { d.textContent = '接口未返回'; d.className = 'd'; d.removeAttribute('style'); }
    }
  })();

  /* ---------- 无接口演示段隐藏：从「营销」分组起整体收起 ----------
     结构：.scroll 的直接子元素按 [分组标题(.grp) + 内容块] 排布；
     遇到 .grp > b 文本命中演示段名单，则从该 .grp 起到下一个非演示 .grp 前全部 display:none。 */
  (function () {
    if (!scroll) return;
    var DEMO = { '营销': 1, '待我审批': 1, '内容与到店': 1 };
    var kids = Array.prototype.slice.call(scroll.children);
    var hiding = false;
    kids.forEach(function (el) {
      if (el.classList && el.classList.contains('grp')) {
        var b = el.querySelector('b');
        hiding = !!(b && DEMO[b.textContent]);
      }
      if (hiding) el.style.display = 'none';
    });
  })();

  /* ---------- 今日待办：/todo 四组 + 提现，注入到「常用」之后 ---------- */
  var SEGS = {
    pendingDelivery: { seg: 'ship',   label: '待发货', tag: 'amber' },
    readyPickup:     { seg: 'order',  label: '待取镜', tag: 'jade' },
    pendingProcess:  { seg: 'process',label: '待加工', tag: 'steel' },
    refundReview:    { seg: 'refund', label: '退费待审', tag: 'seal' }
  };

  function entryRow(title, sub, tagCls, tagText, goSeg) {
    var btn = document.createElement('button');
    btn.className = 'entry';
    btn.setAttribute('data-go', 'orders');
    if (goSeg) btn.setAttribute('data-seg', goSeg);
    btn.innerHTML =
      '<span class="ic ' + (tagCls === 'seal' ? 'seal' : '') + '">' + title.charAt(0) + '</span>' +
      '<span class="tx"><b>' + F.esc(title) + '</b><small>' + F.esc(sub) + '</small></span>' +
      '<span class="tag ' + tagCls + '"><i></i>' + F.esc(tagText) + '</span>';
    return btn;
  }

  function todoSection(counts, lists) {
    var frag = document.createDocumentFragment();
    var total = ['pendingDelivery', 'readyPickup', 'pendingProcess', 'refundReview']
      .reduce(function (a, k) { return a + (Number(counts[k]) || 0); }, 0);
    var grp = document.createElement('div');
    grp.className = 'grp';
    grp.innerHTML = '<b>今日待办</b><em>' + (total || '—') + '</em>' +
      '<a href="#" data-go="orders">单据 ›</a>';
    frag.appendChild(grp);

    var added = 0;
    ['pendingDelivery', 'readyPickup', 'pendingProcess', 'refundReview'].forEach(function (k) {
      var cfg = SEGS[k];
      var list = lists[k + 'List'] || [];
      list.slice(0, 2).forEach(function (o) {
        var name = (o.consumerName || '顾客');
        var sub = (o.orderNo || ('#' + o.id)) + ' · ' + (F.money(o.actualPayAmount) || '—');
        frag.appendChild(entryRow(cfg.label + ' · ' + name, sub, cfg.tag, cfg.label, cfg.seg));
        added++;
      });
      if (!list.length && counts[k]) {          // 有计数但列表没带回（截断/权限），只给计数行
        frag.appendChild(entryRow(cfg.label, '共 ' + counts[k] + ' 单，点进单据看全量', cfg.tag, String(counts[k]), cfg.seg));
        added++;
      }
    });

    if (!added) {
      var e = document.createElement('div');
      e.className = 'block';
      e.style.cssText = 'padding:16px 14px;text-align:center;color:var(--sub);font-size:13px';
      e.textContent = '现在没有待处理的单子 —— 新开单与售后会自动出现在这里';
      frag.appendChild(e);
    }
    return frag;
  }

  function fissionSection(pendingCount, list) {
    var frag = document.createDocumentFragment();
    var grp = document.createElement('div');
    grp.className = 'grp';
    grp.innerHTML = '<b>297 提现待打款</b><em>' + (pendingCount === null || pendingCount === undefined ? '—' : pendingCount) + '</em>' +
      '<a href="#" data-go="cash">提现审核 ›</a>';
    frag.appendChild(grp);
    (list || []).slice(0, 2).forEach(function (o) {
      var btn = document.createElement('button');
      btn.className = 'entry';
      btn.setAttribute('data-go', 'cash');
      btn.innerHTML =
        '<span class="ic steel">提</span>' +
        '<span class="tx"><b>提现 ' + (F.money(o.amount) || '—') + ' · 会员#' + F.esc(F.dash(o.userId)) + '</b>' +
        '<small>' + F.esc(F.dash(o.payMethod)) + (o.realName ? ' · ' + F.esc(o.realName) : '') + '</small></span>' +
        '<span class="tag amber"><i></i>待打款</span>';
      frag.appendChild(btn);
    });
    if (!list || !list.length) {
      if (pendingCount) {
        var e = document.createElement('div');
        e.className = 'block';
        e.style.cssText = 'padding:14px;color:var(--sub);font-size:12.5px';
        e.textContent = '有 ' + pendingCount + ' 笔待打款，进「提现审核」处理';
        frag.appendChild(e);
      }
    }
    return frag;
  }

  function insertTodo(node) {
    if (!scroll || !node) return;
    // 插到可见区末尾：第一个被隐藏的演示节点之前；没有隐藏段则追加到末尾。
    // （不能固定插在「常用」之后——多段依次注入时会倒序。）
    var anchor = null;
    for (var i = 0; i < scroll.children.length; i++) {
      var c = scroll.children[i];
      if (c.style && c.style.display === 'none') { anchor = c; break; }
    }
    scroll.insertBefore(node, anchor);
  }

  var fissionNode = null;
  AppApi.fissionWithdraws({ status: 'PENDING' }).then(function (r) {
    if (!r || !r.success) return;
    gotFission = true;
    fissionNode = fissionSection(r.pendingCount, r.list || []);
    if (gotTodo) insertTodo(fissionNode);
  }).catch(function () { /* 拉不到就不显示提现段，不挡待办 */ });

  AppApi.todo().then(function (r) {
    if (!r.success) {
      if (window.AppToast) AppToast(r.message || '待办加载失败，下拉重试');
      return;
    }
    gotTodo = true;
    var counts = r.counts || {};

    // 待办条 4 格：三格真数据 + 待确认入库（无接口 → 「—」）
    var ledger = home.querySelector('.ledger');
    if (ledger) {
      var cells = ledger.children;
      var MAP = [null, 'pendingDelivery', 'refundReview', null]; // [待加工, 待发货, 待退款, 待确认]
      var KEY = ['pendingProcess', 'pendingDelivery', 'refundReview', null];
      for (var i = 0; i < cells.length && i < 4; i++) {
        var n = cells[i].querySelector('.n');
        if (!n) continue;
        var k = KEY[i];
        if (!k) {                                    // 待确认入库：接口未建
          n.textContent = '—';
          n.className = 'n';
          var l = cells[i].querySelector('.l');
          if (l) l.setAttribute('title', '进销存接口未建（第 2 批）');
          continue;
        }
        var v = counts[k];
        if (v === null || v === undefined) {
          n.textContent = '—';
          n.className = 'n';
        } else {
          n.textContent = v;
          n.className = 'n' + (v > 0 ? ' alert' : '');
        }
      }
    }

    var node = todoSection(counts, {
      pendingDeliveryList: r.pendingDeliveryList,
      readyPickupList: r.readyPickupList,
      pendingProcessList: r.pendingProcessList,
      refundReviewList: r.refundReviewList
    });
    insertTodo(node);
    if (gotFission && fissionNode) insertTodo(fissionNode);
  }).catch(function () {
    if (window.AppToast) AppToast('网络异常，待办没拉到，下拉重试');
  });

  /* 下拉刷新（与生产 todo.html 同款手势） */
  var st = 0;
  document.addEventListener('touchstart', function (e) {
    if (window.__screenId === 'home') st = e.touches[0].clientY;
  }, { passive: true });
  document.addEventListener('touchend', function (e) {
    if (window.__screenId === 'home' && st && e.changedTouches[0].clientY - st > 70) location.reload();
    st = 0;
  }, { passive: true });
})();
