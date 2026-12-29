/* page-home-v4.js —— 工作台首页 v4 数据绑定（LC-APP-HOME-V4-1229）
 *
 * 全新语义 DOM（h4- 类名空间），零写死经营数字、零演示段隐藏机制。
 * 真实接口：
 *   GET /merchant/api/app/my                 → profile.realName/storeCode、performance
 *   GET /merchant/api/app/todo               → counts + 四组待办列表
 *   GET /merchant/api/app/board/stats        → 店长口径 kpi（限 MANAGER）
 *   GET /merchant/api/app/inventory/orders   → 待确认入库 pending（限 OPERATOR）
 *   GET /merchant/api/app/fission/withdraws  → 提现待打款
 *
 * 铁律：接口取不到一律「—」并写明原因，不补 0、不拿演示值冒充真实经营数据。
 * 所有服务端文本一律 textContent 写入，不用 innerHTML 拼接。
 */
(function () {
  'use strict';
  if (!window.AppToken || !AppToken.get()) {
    if (window.AppGo) AppGo('login.html?ret=' + encodeURIComponent('home.html'));
    return;
  }
  var home = document.getElementById('s-home');
  if (!home) return;
  var F = window.AppFmt || {};
  var esc = function (s) { return String(s == null ? '' : s); };
  var q = function (id) { return document.getElementById(id); };
  var set = function (id, text) { var el = q(id); if (el) el.textContent = text; };
  var minePerf = null, boardState = 'pending';

  /* ---------- 日期与时段问候（客户端真实时间，非接口数据也非演示值） ---------- */
  (function () {
    var now = new Date();
    set('h4Date', (now.getMonth() + 1) + '月' + now.getDate() + '日');
    set('h4Week', '周' + '日一二三四五六'.charAt(now.getDay()));
    var h = now.getHours();
    var greet = h < 6 ? '夜深了，注意休息' : h < 11 ? '早上好' : h < 14 ? '中午好' : h < 18 ? '下午好' : '晚上好';
    set('h4Greet', greet + ' · 今天也把每一副眼镜做好');
  })();

  /* ---------- 身份 ---------- */
  function avatarChar(n) {
    if (!n || n === '—') return '·';
    var s = String(n);
    var m = /^(店主|店长|导购|店员|经理|店助|实习|收银)(.+)$/.exec(s);
    if (m) { var rest = m[2]; return rest.charAt(rest.length - 1); }
    return s.charAt(0);
  }
  AppApi.my().then(function (r) {
    if (!r || !r.success) return;
    var p = r.profile || {};
    var name = F.dash ? F.dash(p.realName) : esc(p.realName || '—');
    var code = p.storeCode ? ('（' + p.storeCode + '）') : '';
    set('h4MeName', name === '—' ? '我的' : (name + code));
    var av = home.querySelector('#h4MeName');
    if (av && av.previousElementSibling) av.previousElementSibling.textContent = avatarChar(name);
    if (r.performance) {
      minePerf = r.performance;
      if (boardState === 'fail') fillMine(minePerf);
    }
  }).catch(function () {});

  /* ---------- 工具 ---------- */
  function numOf(s) {
    var n = Number(String(s == null ? '' : s).replace(/[^\d.\-]/g, ''));
    return isFinite(n) ? n : null;
  }
  function grp(s) {
    var ps = String(s).split('.');
    return ps[0].replace(/\B(?=(\d{3})+(?!\d))/g, ',') + (ps[1] ? '.' + ps[1] : '');
  }
  function cmoney(v) {
    var n = Number(v);
    if (!isFinite(n)) return null;
    if (Math.abs(n) >= 10000) return { v: grp((n / 10000).toFixed(2).replace(/\.?0+$/, '')), u: '万元' };
    return { v: grp(n.toFixed(2).replace(/\.00$/, '')), u: '元' };
  }
  function pill(i, val, danger) {
    var el = q('h4P' + i);
    if (!el) return;
    var has = val !== null && val !== undefined && val !== '—' && Number(val) > 0;
    el.textContent = (val === null || val === undefined) ? '—' : String(val);
    el.classList.toggle('has', !!has);
    el.classList.toggle('danger', !!has && !!danger);
    el.classList.toggle('muted', !has);
  }
  function metric(i, k, v, unit, sub, empty) {
    set('h4M' + i + 'K', k);
    var el = q('h4M' + i + 'V');
    if (el) {
      el.textContent = (v == null || v === '' ? '—' : String(v));
      if (unit) {
        var u = document.createElement('small');
        u.textContent = unit;
        el.appendChild(u);
      }
      if (empty) el.setAttribute('data-empty', '1'); else el.removeAttribute('data-empty');
    }
    set('h4M' + i + 'D', sub || '');
  }
  function main(k, v, unit, sub) {
    set('h4MainK', k);
    var el = q('h4MainV');
    if (el) {
      el.textContent = (v == null || v === '' ? '—' : String(v));
      if (unit) {
        var u = document.createElement('small');
        u.textContent = unit;
        el.appendChild(u);
      }
    }
    set('h4MainSub', sub || '');
  }

  /* ---------- 经营主卡：店长口径优先，导购退回个人口径 ---------- */
  function fillStore(kpi) {
    kpi = kpi || {};
    set('h4Scope', '今日 · 本店');
    var a = kpi['今日交易额'];
    if (a && a.length) {
      var m = cmoney(numOf(a[0]));
      main('今日交易额', m ? m.v : '—', m ? m.u : '', a[1] || '实时交易额');
    } else main('今日交易额', '—', null, '本次未返回交易额');

    var b = kpi['今日订单数'];
    metric(0, '今日订单', (b && b.length) ? b[0] : '—', '单', (b && b[1]) || '', !(b && b.length));

    var c = kpi['客单价'];
    if (c && c.length) {
      var m2 = cmoney(numOf(c[0]));
      var sub = (c[1] || '').length > 12 ? '累计口径' : (c[1] || '');
      metric(1, '客单价', m2 ? m2.v : '—', m2 ? m2.u : '', sub, !m2);
    } else metric(1, '客单价', '—', '', '本次未返回', true);

    var t = kpi['今日试戴人次'];
    if (t && t.length) metric(2, '今日试戴', t[0], '人次', t[1] || '', false);
    else {
      var dev = kpi['试戴机在线'];
      if (dev && dev.length) metric(2, '试戴机在线', dev[0], '台', dev[1] || '', false);
      else metric(2, '今日试戴', '—', '', '本次未返回', true);
    }
  }

  function fillMine(p) {
    p = p || {};
    set('h4Scope', '我的');
    var m = cmoney(p.monthSales);
    main('累计实收', m ? m.v : '—', m ? m.u : '', '本人名下订单实收（整店口径仅店长可见）');
    metric(0, '累计订单', p.totalOrders == null ? '—' : p.totalOrders, '单',
      p.monthOrders == null ? '' : ('本月 ' + p.monthOrders + ' 单'), p.totalOrders == null);
    var avg = cmoney(p.avgTicket);
    metric(1, '累计均单', avg ? avg.v : '—', avg ? avg.u : '', '', !avg);
    metric(2, '我的试戴', p.tryonCount == null ? '—' : p.tryonCount, '次',
      p.tryonConversion == null ? '本人名下试戴' : ('成交转化 ' + p.tryonConversion + '%'), p.tryonCount == null);
  }

  AppApi.boardStats().then(function (r) {
    if (r && r.success && r.kpi) {
      boardState = 'ok';
      fillStore(r.kpi);
      return;
    }
    boardState = 'fail';
    if (minePerf) fillMine(minePerf);
  }).catch(function () {
    boardState = 'fail';
    if (minePerf) fillMine(minePerf);
  });

  /* ---------- 待办胶囊：先抹掉初值，真实数据回填 ---------- */
  [0, 1, 2, 3].forEach(function (i) { pill(i, null, i === 2); });

  AppApi.todo().then(function (r) {
    if (!r || !r.success) return;
    var c = r.counts || {};
    pill(0, c.pendingProcess, false);
    pill(1, c.pendingDelivery, false);
    pill(2, c.refundReview, true);
    renderTodoList(c, r);
  }).catch(function () {});

  AppApi.inventoryOrders('IN', 1).then(function (r) {
    if (r && r.success && r.pending != null) pill(3, r.pending, false);
    else pill(3, '—', false);
  }).catch(function () { pill(3, '—', false); });

  /* ---------- 动态段：今日待办清单 / 提现待审 ---------- */
  var dyn = q('h4Dynamic');
  var SEGS = {
    pendingDelivery: { seg: 'ship', label: '待发货', ic: '发', cls: 'amber' },
    readyPickup:     { seg: 'order', label: '待取镜', ic: '取', cls: '' },
    pendingProcess:  { seg: 'process', label: '待加工', ic: '加', cls: 'blue' },
    refundReview:    { seg: 'refund', label: '退费待审', ic: '退', cls: 'danger' }
  };
  function el(tag, cls, text) {
    var n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text != null) n.textContent = text;
    return n;
  }
  function sec(title, count, action, go) {
    var box = el('div', 'h4-sec');
    box.appendChild(el('h2', '', title));
    box.appendChild(el('em', '', count == null ? '—' : String(count)));
    if (action) {
      var a = el('a', '', action);
      a.href = '#';
      if (go) a.setAttribute('data-go', go);
      box.appendChild(a);
    }
    return box;
  }
  function row(ic, cls, title, sub, right, tag, tagGhost, go, seg) {
    var b = el('button', 'h4-row');
    b.type = 'button';
    if (go) b.setAttribute('data-go', go);
    if (seg) b.setAttribute('data-seg', seg);
    b.appendChild(el('span', 'h4-ic' + (cls ? ' ' + cls : ''), ic));
    var tx = el('span', 'h4-tx');
    tx.appendChild(el('b', '', title));
    if (sub) tx.appendChild(el('small', '', sub));
    b.appendChild(tx);
    if (right) b.appendChild(el('span', 'h4-px', right));
    if (tag) b.appendChild(el('span', 'h4-tag' + (tagGhost ? ' ghost' : ''), tag));
    return b;
  }
  function listBox(rows, emptyText) {
    var box = el('div', 'h4-list');
    if (!rows.length) {
      box.appendChild(el('div', 'h4-empty', emptyText));
      return box;
    }
    rows.forEach(function (r) { box.appendChild(r); });
    return box;
  }

  function renderTodoList(counts, r) {
    var total = ['pendingDelivery', 'readyPickup', 'pendingProcess', 'refundReview']
      .reduce(function (a, k) { return a + (Number(counts[k]) || 0); }, 0);
    var rows = [];
    ['pendingDelivery', 'readyPickup', 'pendingProcess', 'refundReview'].forEach(function (k) {
      var cfg = SEGS[k];
      var items = (r && r[k + 'List']) || [];
      items.slice(0, 2).forEach(function (o) {
        var name = o.consumerName || '顾客';
        var sub = (o.orderNo || ('#' + o.id)) + ' · ' + ((F.money && F.money(o.actualPayAmount)) || '—');
        rows.push(row(cfg.ic, cfg.cls, cfg.label + ' · ' + name, sub, '', cfg.label, true, 'orders', cfg.seg));
      });
      if (!items.length && counts[k]) {
        rows.push(row(cfg.ic, cfg.cls, cfg.label, '共 ' + counts[k] + ' 单，点进单据看全量', '',
          String(counts[k]), false, 'orders', cfg.seg));
      }
    });
    var frag = document.createDocumentFragment();
    frag.appendChild(sec('今日待办', total || '—', '单据 ›', 'orders'));
    frag.appendChild(listBox(rows, '现在没有待处理的单子 —— 新开单与售后会自动出现在这里'));
    dyn.appendChild(frag);
  }

  AppApi.fissionWithdraws({ status: 'PENDING' }).then(function (r) {
    if (!r || !r.success) return;
    var rows = [];
    (r.list || []).slice(0, 2).forEach(function (o) {
      rows.push(row('提', 'blue', '提现 ' + ((F.money && F.money(o.amount)) || '—') + ' · 会员#' +
        (F.dash ? F.dash(o.userId) : esc(o.userId)),
        esc(o.payMethod || '') + (o.realName ? ' · ' + esc(o.realName) : ''),
        '', '待打款', false, 'cash', ''));
    });
    if (!rows.length && r.pendingCount) {
      rows.push(row('提', 'blue', '有 ' + r.pendingCount + ' 笔待打款', '进「提现审核」处理', '',
        String(r.pendingCount), false, 'cash', ''));
    }
    if (!rows.length) return;
    var frag = document.createDocumentFragment();
    frag.appendChild(sec('知遇提现待打款', r.pendingCount == null ? '—' : r.pendingCount, '提现审核 ›', 'cash'));
    frag.appendChild(listBox(rows, ''));
    dyn.appendChild(frag);
  }).catch(function () {});

  /* ---------- 拍照建档快捷入口 ---------- */
  document.addEventListener('click', function (e) {
    var b = e.target && e.target.closest ? e.target.closest('#btnIntake') : null;
    if (!b) return;
    if (e.preventDefault) e.preventDefault();
    if (window.AppGo) AppGo('ai.html#s-chat&agent=GOODS&intent=PRODUCT_SHELF');
  });

  /* ---------- 下拉刷新（仅顶部起手且明确下拽） ---------- */
  (function () {
    var sx = 0, sy = 0, tracking = false, topAtStart = false;
    function scroller() { return document.querySelector('.screen.on .scroll'); }
    function atTop() {
      var sc = scroller();
      var doc = document.scrollingElement || document.documentElement;
      return Math.max(window.pageYOffset || 0, doc.scrollTop || 0, sc ? sc.scrollTop : 0) <= 0;
    }
    document.addEventListener('touchstart', function (e) {
      if (e.touches.length !== 1) { tracking = false; return; }
      var t = e.touches[0], target = e.target;
      if (target && target.closest && target.closest('.mask,.sheet,.ord-sheet,.ts-mask,input,textarea,select,.chips')) {
        tracking = false; return;
      }
      sx = t.clientX; sy = t.clientY; tracking = true; topAtStart = atTop();
    }, { passive: true });
    document.addEventListener('touchmove', function (e) {
      if (!tracking) return;
      var t = e.touches[0], dy = t.clientY - sy, dx = t.clientX - sx;
      if (dy < -6 || Math.abs(dx) > Math.abs(dy)) tracking = false;
    }, { passive: true });
    document.addEventListener('touchend', function (e) {
      if (!tracking) return;
      tracking = false;
      if (window.__screenId !== 'home') return;
      var t = e.changedTouches[0], dy = t.clientY - sy, dx = t.clientX - sx;
      if (!topAtStart || !atTop()) return;
      if (dy < 80 || Math.abs(dx) > dy * 0.6) return;
      location.reload();
    }, { passive: true });
    document.addEventListener('touchcancel', function () { tracking = false; }, { passive: true });
  })();
})();
