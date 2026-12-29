/* page-home-viz.js  hierarchy v6  2026-12-01
   首页「订单从哪来」结构条：数据来自 AppApi.boardStats() 的 charts.chartChannel（真实渠道分布）。
   取不到就整块隐藏，绝不补假数据。 */
(function () {
  var TK = 'lc_app_token';
  var COLORS = ['#0e7a6b', '#34b39b', '#2f7de1', '#c77700', '#98a2b3'];

  function pick(r) {
    var c = (r && (r.charts || (r.data && r.data.charts))) || {};
    var ch = c.chartChannel || c.chartOrderChannel;
    if (!ch || !ch.items || !ch.items.length) return null;
    var items = ch.items.filter(function (it) { return Number(it.value) > 0; });
    var total = items.reduce(function (a, it) { return a + Number(it.value); }, 0);
    if (!total) return null;
    // 前 4 项单列，其余合并成「其他」
    if (items.length > 5) {
      var rest = items.slice(4).reduce(function (a, it) { return a + Number(it.value); }, 0);
      items = items.slice(0, 4).concat([{ name: '其他', value: rest }]);
    }
    return { items: items, total: total };
  }

  function render(d) {
    var stack = document.getElementById('vizStack');
    var legend = document.getElementById('vizLegend');
    var sum = document.getElementById('vizSum');
    if (!stack || !legend) return;
    if (sum) sum.textContent = '累计 ' + d.total + ' 笔';

    stack.innerHTML = d.items.map(function (it, i) {
      var pct = Number(it.value) / d.total * 100;
      return '<i style="flex:0 0 ' + pct.toFixed(2) + '%;background:' + COLORS[i % COLORS.length] + '"></i>';
    }).join('');

    legend.innerHTML = d.items.map(function (it, i) {
      var pct = (Number(it.value) / d.total * 100).toFixed(1).replace(/\.0$/, '');
      return '<b><em style="background:' + COLORS[i % COLORS.length] + '"></em>' +
        String(it.name) + ' <s>' + pct + '%</s></b>';
    }).join('');
  }

  function load() {
    var box = document.getElementById('homeViz');
    if (!box) return;
    if (!window.AppApi || !window.AppApi.boardStats) { box.style.display = 'none'; return; }
    AppApi.boardStats().then(function (r) {
      var d = pick(r);
      if (!d) { box.style.display = 'none'; var s = document.getElementById('vizSum'); if (s) s.textContent = ''; return; }
      render(d);
    }).catch(function () {
      box.style.display = 'none';
    });
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', load);
  else load();
})();


/* ---------- hierarchy v7：待办段上移到经营雷达之前（先做事、再看数） ---------- */
(function () {
  var tries = 0;
  function seg(node) {           // 从 grp 起、到下一个 grp 之前，整段节点
    var out = [], n = node;
    while (n && !(n !== node && n.classList && n.classList.contains('grp'))) {
      out.push(n); n = n.nextElementSibling;
    }
    return out;
  }
  function move() {
    var root = document.getElementById('s-home');
    if (!root) return false;
    var radar = null, todo = null;
    [].forEach.call(root.querySelectorAll('.grp'), function (g) {
      var t = (g.textContent || '');
      if (!radar && t.indexOf('经营雷达') > -1) radar = g;
      if (!todo && t.indexOf('今日待办') > -1) todo = g;
    });
    if (!radar || !todo) return false;
    if (!(radar.compareDocumentPosition(todo) & Node.DOCUMENT_POSITION_FOLLOWING)) return true; // 已在前
    var nodes = seg(todo);
    nodes.forEach(function (el) { radar.parentNode.insertBefore(el, radar); });
    return true;
  }
  function poll() {
    if (move() || tries++ > 12) return;
    setTimeout(poll, 260);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', poll);
  else poll();
})();


/* ---------- hierarchy v7b：首屏定序 常用 → 今日待办 → 经营雷达 ---------- */
(function () {
  if (window.__homeOrderV7b) return;
  window.__homeOrderV7b = true;
  var tries = 0;
  function seg(node) {
    var out = [], n = node;
    while (n && !(n !== node && n.classList && n.classList.contains('grp'))) {
      out.push(n); n = n.nextElementSibling;
    }
    return out;
  }
  function place(node, radar) {
    if (!node || node === radar) return;
    seg(node).forEach(function (el) { radar.parentNode.insertBefore(el, radar); });
  }
  function move() {
    var root = document.getElementById('s-home');
    if (!root) return false;
    var radar = null, todo = null, quick = null;
    [].forEach.call(root.querySelectorAll('.grp'), function (g) {
      var t = g.textContent || '';
      if (!radar && t.indexOf('经营雷达') > -1) radar = g;
      if (!todo && t.indexOf('今日待办') > -1) todo = g;
      if (!quick && t.replace(/\s/g, '').indexOf('常用') === 0) quick = g;
    });
    if (!radar || !todo) return false;
    place(quick, radar);   // 先进「常用」，再进「今日待办」，于是常用在上
    place(todo, radar);
    return true;
  }
  function poll() {
    if (move() || tries++ > 14) return;
    setTimeout(poll, 240);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', poll);
  else poll();
})();


/* ---------- hierarchy v7c：四格 0/— 降权 ---------- */
(function () {
  function zeroize() {
    var ns = document.querySelectorAll('#s-home .ledger .n');
    if (!ns.length) return false;
    [].forEach.call(ns, function (n) {
      var t = (n.textContent || '').trim();
      if (t === '0' || t === '—' || t === '-' || t === '') n.classList.add('zero');
      else n.classList.remove('zero');
    });
    return true;
  }
  var i = 0;
  (function loop() {
    zeroize();
    if (i++ < 14) setTimeout(loop, 300);
  })();
  var led = document.querySelector('#s-home .ledger');
  if (led && window.MutationObserver) {
    new MutationObserver(zeroize).observe(led, { subtree: true, childList: true, characterData: true });
  }
})();


/* ---------- v11：今日待办 → 卡片抽屉（默认露 3 条） ---------- */
(function () {
  var SHOW = 3;
  function build() {
    var root = document.getElementById('s-home');
    if (!root) return false;
    var grp = null;
    [].forEach.call(root.querySelectorAll('.grp'), function (g) {
      if (!grp && (g.textContent || '').indexOf('今日待办') > -1) grp = g;
    });
    if (!grp || document.getElementById('tdrawer')) return !!document.getElementById('tdrawer');

    var rows = [], n = grp.nextElementSibling;
    while (n && !(n.classList && n.classList.contains('grp'))) {
      if (n.classList && n.classList.contains('entry')) rows.push(n);
      n = n.nextElementSibling;
    }
    if (!rows.length) return false;

    var box = document.createElement('div');
    box.className = 'tcard';
    box.id = 'tdrawer';
    grp.parentNode.insertBefore(box, grp.nextSibling);
    rows.forEach(function (r, i) {
      if (i >= SHOW) r.setAttribute('data-hide', '1');
      box.appendChild(r);
    });

    if (rows.length > SHOW) {
      box.classList.add('collapsed');
      var more = document.createElement('button');
      more.className = 'tcard-more';
      more.innerHTML = '<span>展开全部 ' + rows.length + ' 条</span><span>▾</span>';
      box.appendChild(more);
      more.addEventListener('click', function (e) {
        e.stopPropagation();
        var open = box.classList.toggle('collapsed');
        more.innerHTML = open
          ? '<span>展开全部 ' + rows.length + ' 条</span><span>▾</span>'
          : '<span>收起</span><span>▴</span>';
      });
    }
    return true;
  }
  var t = 0;
  (function poll() {
    if (build() || t++ > 16) return;
    setTimeout(poll, 240);
  })();
})();


/* ---------- v12：四格并入经营雷达（一张卡两段） ---------- */
(function () {
  var t = 0;
  function merge() {
    var root = document.getElementById('s-home');
    if (!root || document.getElementById('mergeCard')) return !!document.getElementById('mergeCard');
    var ledger = root.querySelector('.ledger');
    var radar = root.querySelector('.radar');
    if (!ledger || !radar) return false;
    var wrap = document.createElement('div');
    wrap.className = 'mergecard';
    wrap.id = 'mergeCard';
    radar.parentNode.insertBefore(wrap, radar);
    wrap.appendChild(ledger);
    wrap.appendChild(radar);
    // 四格原来的上间距、以及被搬走后留下的空档都清掉
    ledger.removeAttribute('style');
    return true;
  }
  (function poll() {
    if (merge() || t++ > 16) return;
    setTimeout(poll, 240);
  })();
})();


/* ---------- v13：常用 + 今日待办 移到「知遇会员提现待打款」上面 ---------- */
(function () {
  var ticks = 0, MAX = 18, done = 0;

  function segOf(node) {
    var out = [], n = node;
    while (n && !(n !== node && n.classList && n.classList.contains('grp'))) {
      out.push(n); n = n.nextElementSibling;
    }
    return out;
  }
  function findGrp(root, kw) {
    var hit = null;
    [].forEach.call(root.querySelectorAll('.grp'), function (g) {
      if (!hit && (g.textContent || '').replace(/\s/g, '').indexOf(kw) > -1) hit = g;
    });
    return hit;
  }
  function place(node, anchor) {          // 整段插到 anchor 之前
    if (!node || !anchor || node === anchor) return;
    var nodes = segOf(node);
    if (nodes.indexOf(anchor) > -1) return;
    nodes.forEach(function (el) { anchor.parentNode.insertBefore(el, anchor); });
  }
  function arrange() {
    var root = document.getElementById('s-home');
    if (!root) return false;
    var fission = findGrp(root, '知遇会员提现待打款') || findGrp(root, '提现待打款');
    var quick = findGrp(root, '常用');
    var todo = findGrp(root, '今日待办');
    if (!fission || !quick) return false;
    place(quick, fission);
    if (todo) place(todo, fission);
    done++;
    return true;
  }
  (function loop() {
    arrange();
    var ok = document.getElementById('tdrawer') || document.getElementById('mergeCard');
    if (ticks++ < MAX && !(done > 6 && ok)) setTimeout(loop, 380);
    else arrange();
  })();
})();
