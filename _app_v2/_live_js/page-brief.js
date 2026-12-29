/* 首页「AI 今日简报」卡片（2026-11-30）
 * 独立文件，不依赖 app-core 内部 request，避免动到现有页面脚本。
 * 只做三件事：拉 /ai/briefing、渲染三条待办、点条目跳到对应屏（data-go 由 screens.js 委托处理）。
 */
(function () {
  var TK = 'lc_app_token';
  var box = document.getElementById('brfTodos');
  if (!box) return;
  var sumEl = document.getElementById('brfSum');
  var tagEl = document.getElementById('brfTag');
  var reBtn = document.getElementById('brfRe');
  var BASE = window.APP_API_BASE || '';

  function tk() { try { return localStorage.getItem(TK) || ''; } catch (e) { return ''; } }
  function esc(s) {
    return String(s == null ? '' : s).replace(/[<>&"]/g, function (c) {
      return ({ '<': '&lt;', '>': '&gt;', '&': '&amp;', '"': '&quot;' })[c];
    });
  }

  var GO = { orders: 'orders', members: 'members', tryon: 'tryon', bizana: 'biz' };

  function render(d) {
    if (!d || d.success === false) {
      sumEl.textContent = (d && d.message) || '简报加载失败';
      box.innerHTML = '';
      if (tagEl) tagEl.textContent = '—';
      return;
    }
    sumEl.textContent = d.summary || '暂无数据';
    if (tagEl) {
      tagEl.textContent = (d.aiUsed ? 'AI 生成' : '规则版') + (d.credits ? ' · -' + d.credits + ' 分' : '');
    }
    var ts = d.todos || [];
    box.innerHTML = ts.length ? ts.map(function (t, i) {
      var go = GO[t.go] || '';
      var touch = (t.go === 'touch');
      return '<div class="brf-todo" ' + (go ? 'data-go="' + go + '"' : (touch ? 'data-touch="1"' : '')) +
        ' style="display:flex;gap:9px;padding:10px 0 0;margin-top:10px;border-top:1px solid #f2f3f5;cursor:' + ((go || touch) ? 'pointer' : 'default') + '">' +
        '<span style="flex:0 0 18px;height:18px;border-radius:50%;background:#eef2ff;color:#2563eb;font-size:11px;font-weight:700;display:flex;align-items:center;justify-content:center">' + (i + 1) + '</span>' +
        '<span style="flex:1;min-width:0"><b style="font-size:13px;font-weight:600;display:block;line-height:1.4">' + esc(t.t) + '</b>' +
        '<span style="font-size:11.5px;color:#8a8f99;line-height:1.5">' + esc(t.why) + '</span></span>' +
        '<span style="color:#c8ccd2;font-size:15px;align-self:center">›</span></div>';
    }).join('') : '<div style="font-size:12px;color:#9aa0a8;padding-top:8px">今天还没有建议</div>';
  }

  function load(force) {
    var t = tk();
    if (!t) {
      sumEl.textContent = '登录后可查看今日简报';
      return;
    }
    sumEl.textContent = force ? '正在重新生成…' : '正在生成今天的简报…';
    fetch(BASE + '/merchant/api/app/ai/briefing' + (force ? '?refresh=1' : ''), {
      headers: { 'Authorization': 'Bearer ' + t, 'Accept': 'application/json' }
    }).then(function (r) { return r.json(); })
      .then(render)
      .catch(function () {
        sumEl.textContent = '简报加载失败，稍后再试';
      });
  }

  if (reBtn) {
    reBtn.addEventListener('click', function (e) {
      e.preventDefault();
      if (window.confirm && !window.confirm('重新生成今天的简报会消耗 1 个 AI 积分，确定吗？')) return;
      load(true);
    });
  }

  // 从别的页返回首页时，简报可能已跨天，重新读一次缓存（不扣分）
  document.addEventListener('visibilitychange', function () {
    if (!document.hidden) load(false);
  });

  box.addEventListener('click', function (e) {
    var el = e.target.closest ? e.target.closest('[data-touch]') : null;
    if (el) location.href = 'member-touch.html';
  });

  load(false);
})();
