/* page-home-v5.js —— 工作台首页 v5「浅色工具台 · 动作优先」数据绑定（LC-APP-HOME-V5-1229）
 *
 * 真实接口：
 *   GET /merchant/api/app/my                 → profile、performance
 *   GET /merchant/api/app/todo               → counts + 四组待办列表
 *   GET /merchant/api/app/board/stats        → 店长口径 kpi（限 MANAGER）
 *   GET /merchant/api/app/inventory/orders   → 待确认入库 pending（限 OPERATOR）
 *   GET /merchant/api/app/fission/withdraws  → 提现待打款
 *
 * 铁律：取不到一律「—」并写明原因，不补 0、不拿演示值冒充真实经营数据。
 * 服务端文本一律 textContent 写入，不用 innerHTML 拼接。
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

  /* ---------- 日期与时段问候（客户端真实时间） ---------- */
  (function () {
    var now = new Date();
    set('h5Date', (now.getMonth() + 1) + '月' + now.getDate() + '日');
    set('h5Week', '周' + '日一二三四五六'.charAt(now.getDay()));
    var h = now.getHours();
    set('h5Greet', h < 6 ? '夜深了' : h < 11 ? '早上好' : h < 14 ? '中午好' : h < 18 ? '下午好' : '晚上好');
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
    set('h5MeName', name === '—' ? '我的' : name);
    var av = home.querySelector('#h5MeName');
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
    var el = q('h5P' + i);
    if (!el) return;
    var has = val !== null && val !== undefined && val !== '—' && Number(val) > 0;
    el.textContent = (val === null || val === undefined) ? '—' : String(val);
    el.classList.toggle('has', !!has);
    el.classList.toggle('danger', !!has && !!danger);
    el.classList.toggle('muted', !has);
  }
  function metric(i, k, v, unit, sub) {
    set('h5M' + i + 'K', k);
    var el = q('h5M' + i + 'V');
    if (el) {
      el.textContent = (v == null || v === '' ? '—' : String(v));
      if (unit) {
        var u = document.createElement('small');
        u.textContent = unit;
        el.appendChild(u);
      }
    }
    set('h5M' + i + 'D', sub || '');
  }
  function main(k, v, unit, sub) {
    set('h5MainK', k);
    var el = q('h5MainV');
    if (el) {
      el.textContent = (v == null || v === '' ? '—' : String(v));
      if (unit) {
        var u = document.createElement('small');
        u.textContent = unit;
        el.appendChild(u);
      }
    }
    set('h5MainSub', sub || '');
  }

  /* ---------- 经营速览：店长口径优先，导购退回个人口径 ---------- */
  function fillStore(kpi) {
    kpi = kpi || {};
    set('h5Scope', '今日 · 本店');
    var a = kpi['今日交易额'];
    var m = (a && a.length) ? cmoney(numOf(a[0])) : null;
    var t = kpi['今日试戴人次'];
    var extra = (t && t.length) ? ('今日试戴 ' + t[0] + ' 人次') : '';
    if (a && a.length && m) {
      main('今日交易额', m.v, m.u, [a[1] || '实时交易额', extra].filter(Boolean).join(' · '));
    } else main('今日交易额', '—', null, '本次未返回交易额');

    var b = kpi['今日订单数'];
    metric(0, '今日订单', (b && b.length) ? b[0] : '—', '单', (b && b[1]) || '');
    var c = kpi['客单价'];
    if (c && c.length) {
      var m2 = cmoney(numOf(c[0]));
      metric(1, '客单价', m2 ? m2.v : '—', m2 ? m2.u : '', (c[1] || '').length > 12 ? '累计口径' : (c[1] || ''));
    } else metric(1, '客单价', '—', '', '本次未返回');
  }

  function fillMine(p) {
    p = p || {};
    set('h5Scope', '我的');
    var m = cmoney(p.monthSales);
    main('累计实收', m ? m.v : '—', m ? m.u : '', '本人名下订单实收（整店口径仅店长可见）');
    metric(0, '累计订单', p.totalOrders == null ? '—' : p.totalOrders, '单',
      p.monthOrders == null ? '' : ('本月 ' + p.monthOrders + ' 单'));
    var avg = cmoney(p.avgTicket);
    metric(1, '累计均单', avg ? avg.v : '—', avg ? avg.u : '',
      p.tryonCount == null ? '' : ('本人试戴 ' + p.tryonCount + ' 次'));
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

  /* ---------- 待办速览 ---------- */
  [0, 1, 2, 3].forEach(function (i) { pill(i, null, i === 2); });

  AppApi.todo().then(function (r) {
    if (!r || !r.success) return;
    var c = r.counts || {};
    pill(0, c.pendingProcess, false);
    pill(1, c.pendingDelivery, false);
    pill(2, c.refundReview, true);
    var total = ['pendingDelivery', 'readyPickup', 'pendingProcess', 'refundReview']
      .reduce(function (a, k) { return a + (Number(c[k]) || 0); }, 0);
    set('h5TodoSum', total || '—');
    renderTodoList(c, r);
  }).catch(function () {});

  AppApi.inventoryOrders('IN', 1).then(function (r) {
    if (r && r.success && r.pending != null) pill(3, r.pending, false);
    else pill(3, '—', false);
  }).catch(function () { pill(3, '—', false); });

  /* ---------- 动态段：真实待办清单 / 提现待审 ---------- */
  var dyn = q('h5Dynamic');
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
    var box = el('div', 'h5-sec');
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
    var b = el('button', 'h5-row');
    b.type = 'button';
    if (go) b.setAttribute('data-go', go);
    if (seg) b.setAttribute('data-seg', seg);
    b.appendChild(el('span', 'h5-ic' + (cls ? ' ' + cls : ''), ic));
    var tx = el('span', 'h5-tx');
    tx.appendChild(el('b', '', title));
    if (sub) tx.appendChild(el('small', '', sub));
    b.appendChild(tx);
    if (right) b.appendChild(el('span', 'h5-px', right));
    if (tag) b.appendChild(el('span', 'h5-tag' + (tagGhost ? ' ghost' : ''), tag));
    return b;
  }
  function listBox(rows, emptyText) {
    var box = el('div', 'h5-list');
    if (!rows.length) {
      box.appendChild(el('div', 'h5-empty', emptyText));
      return box;
    }
    rows.forEach(function (r) { box.appendChild(r); });
    return box;
  }

  function renderTodoList(counts, r) {
    var rows = [];
    ['pendingDelivery', 'readyPickup', 'pendingProcess', 'refundReview'].forEach(function (k) {
      var cfg = SEGS[k];
      var items = (r && r[k + 'List']) || [];
      function toProc(b, o) {
        b.removeAttribute('data-go');
        b.removeAttribute('data-seg');
        b.setAttribute('data-open', 'processing');
        if (o && o.id) b.setAttribute('data-oid', String(o.id));
        return b;
      }
      items.slice(0, 2).forEach(function (o) {
        var name = o.consumerName || '顾客';
        var sub = (o.orderNo || ('#' + o.id)) + ' · ' + ((F.money && F.money(o.actualPayAmount)) || '—');
        var b = row(cfg.ic, cfg.cls, cfg.label + ' · ' + name, sub, '', cfg.label, true, 'orders', cfg.seg);
        rows.push(k === 'pendingProcess' ? toProc(b, o) : b);
      });
      if (!items.length && counts[k]) {
        var b = row(cfg.ic, cfg.cls, cfg.label, '共 ' + counts[k] + ' 单，点进单据看全量', '',
          String(counts[k]), false, 'orders', cfg.seg);
        rows.push(k === 'pendingProcess' ? toProc(b, null) : b);
      }
    });
    var frag = document.createDocumentFragment();
    frag.appendChild(sec('今日待办清单', rows.length || '—', '单据 ›', 'orders'));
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

  /* ---------- 加工台入口（新首页 → 加工台页）：
     首页「待办速览 → 待加工」与今日待办清单的待加工行直达 processing.html，
     补齐两壳并存导致的「拍备料照」真机入口断层。 */
  document.addEventListener('click', function (e) {
    var b = e.target && e.target.closest ? e.target.closest('[data-open="processing"]') : null;
    if (!b) return;
    if (e.preventDefault) e.preventDefault();
    var id = b.getAttribute('data-oid');
    var url = 'processing.html' + (id ? '?id=' + encodeURIComponent(id) : '');
    if (window.AppGo) AppGo(url);
    else location.href = url;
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
