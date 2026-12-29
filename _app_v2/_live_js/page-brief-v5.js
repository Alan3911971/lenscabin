/* page-brief-v5.js —— 工作台首页 v5「今日提示条」（LC-APP-HOME-V5-1229）
 * 接 GET /merchant/api/app/ai/briefing；默认只显示一行摘要，点「展开建议」看 3 条。
 * 服务端文本一律 textContent，不用 innerHTML 拼接。
 */
(function () {
  'use strict';
  var TK = 'lc_app_token';
  var box = document.getElementById('brfTodos');
  if (!box) return;
  var sumEl = document.getElementById('brfSum');
  var tagEl = document.getElementById('brfTag');
  var reBtn = document.getElementById('brfRe');
  var toggle = document.getElementById('brfToggle');
  var tip = document.getElementById('h5Tip');
  var BASE = window.APP_API_BASE || '';
  var GO = { orders: 'orders', members: 'members', tryon: 'tryon', bizana: 'biz' };

  function tk() { try { return localStorage.getItem(TK) || ''; } catch (e) { return ''; } }
  function el(tag, cls, text) {
    var n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text != null) n.textContent = String(text);
    return n;
  }

  if (toggle && tip) {
    toggle.addEventListener('click', function () {
      var open = tip.classList.toggle('open');
      toggle.textContent = open ? '收起建议 ▴' : '展开建议 ▾';
    });
  }

  function render(d) {
    if (!d || d.success === false) {
      sumEl.textContent = (d && d.message) || '提示加载失败';
      box.textContent = '';
      if (tagEl) tagEl.textContent = '—';
      return;
    }
    sumEl.textContent = d.summary || '暂无数据';
    if (tagEl) {
      tagEl.textContent = (d.aiUsed ? 'AI 生成' : '规则版') + (d.credits ? ' · -' + d.credits + ' 分' : '');
    }
    box.textContent = '';
    var ts = d.todos || [];
    if (!ts.length) {
      box.appendChild(el('div', 'h5-empty', '今天还没有建议'));
      return;
    }
    ts.forEach(function (t, i) {
      var go = GO[t.go] || '';
      var touch = t.go === 'touch';
      var b = el('button', 'h5-row');
      b.type = 'button';
      if (go) b.setAttribute('data-go', go);
      else if (touch) b.setAttribute('data-touch', '1');
      b.appendChild(el('span', 'h5-ic', i + 1));
      var tx = el('span', 'h5-tx');
      tx.appendChild(el('b', '', t.t));
      if (t.why) tx.appendChild(el('small', '', t.why));
      b.appendChild(tx);
      box.appendChild(b);
    });
  }

  function load(force) {
    if (!tk()) {
      sumEl.textContent = '登录后可查看今日提示';
      return;
    }
    sumEl.textContent = force ? '正在重新生成…' : '正在生成今天的简报…';
    fetch(BASE + '/merchant/api/app/ai/briefing' + (force ? '?refresh=1' : ''), {
      headers: { 'Authorization': 'Bearer ' + tk(), 'Accept': 'application/json' }
    }).then(function (r) { return r.json(); })
      .then(render)
      .catch(function () { sumEl.textContent = '提示加载失败，稍后再试'; });
  }

  if (reBtn) {
    reBtn.addEventListener('click', function (e) {
      e.preventDefault();
      if (window.confirm && !window.confirm('重新生成今天的简报会消耗 1 个 AI 积分，确定吗？')) return;
      load(true);
    });
  }
  document.addEventListener('visibilitychange', function () {
    if (!document.hidden) load(false);
  });
  box.addEventListener('click', function (e) {
    var node = e.target && e.target.closest ? e.target.closest('[data-touch]') : null;
    if (node) location.href = 'member-touch.html';
  });
  load(false);
})();
