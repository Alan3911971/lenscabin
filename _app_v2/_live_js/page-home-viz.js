/* page-home-viz.js —— 首页「订单从哪来」渠道分布条（LC-APP-HOME-V4-1229 精简版）
 * 数据来自 AppApi.boardStats() 的 charts.chartChannel（真实渠道分布）。
 * 取不到就整块隐藏，绝不补假数据。
 * 2026-12-29：退役后 218 行按旧 .grp 标题文字重排 DOM 的历史 hierarchy 补丁 ——
 * 那些补丁依赖旧标题与旧类名，在 v4 新架构下已无对应节点，留着只会静默失效。
 */
(function () {
  var COLORS = ['#0e7a6b', '#34b39b', '#2f7de1', '#c77700', '#98a2b3'];

  function pick(r) {
    var c = (r && (r.charts || (r.data && r.data.charts))) || {};
    var ch = c.chartChannel || c.chartOrderChannel;
    if (!ch || !ch.items || !ch.items.length) return null;
    var items = ch.items.filter(function (it) { return Number(it.value) > 0; });
    var total = items.reduce(function (a, it) { return a + Number(it.value); }, 0);
    if (!total) return null;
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
