/*!
 * skstate.js — 店员端「四类数据态」护栏（规范 06）
 *
 * 解决的问题：接口断了或者服务器 5xx，页面就是一片白 / 一堆空壳，用户不知道发生了什么，
 * 也不知道能做什么。这里统一兜三件事：
 *   1) 网络异常（fetch reject / 5xx）→ 页面里给一张「没能连上服务 + 重试」的卡；
 *   2) 如果页面已经有旧数据 → 不覆盖，只在顶上插一条「可能不是最新 + 重试」的窄条；
 *   3) 暴露 window.SKState.empty/error/denied(host, opts)，各页需要时可直接调用。
 *
 * 刻意不做的事：
 *   - 不拦 401/403 的跳转（那是 app-core.js 的职责），也不拦 4xx 业务错误（各页自己有 toast）；
 *   - 不主动猜「空数据」——空态是业务语义（「还没开单」≠「加载失败」），必须由页面自己调 empty()；
 *   - 不重复插卡，成功一次就把横条撤掉。
 */
(function (global) {
  'use strict';

  var shownEl = null;

  var PRESET = {
    error:  { cls: 'st--error',  ic: '!',  t: '没能连上服务', d: '网络好像断了，或者服务器正在忙。检查一下网络，再点重试。', btn: '重试' },
    empty:  { cls: 'st--empty',  ic: '∅',  t: '这里还没有内容', d: '', btn: '' },
    denied: { cls: 'st--denied', ic: '锁', t: '这个位置你没有权限', d: '当前账号看不到这部分内容。要放开，找店长或老板开通。', btn: '' }
  };

  function resolveHost() {
    var sels = ['.screen.on .scroll', '.screen.on .body', '.screen.on', '.scroll', '#body', 'main', '.wrap'];
    for (var i = 0; i < sels.length; i++) {
      var el = document.querySelector(sels[i]);
      if (el) return el;
    }
    return document.body;
  }

  function pickHost(h) {
    if (!h) return resolveHost();
    return typeof h === 'string' ? document.querySelector(h) : h;
  }

  /* 容器里已经是真内容了吗？骨架、我们自己的状态卡都不算内容 */
  function hasRealContent(host) {
    if (!host) return false;
    if (host.querySelector('.sk, [data-sk]')) return false;
    if (host.querySelector('.st, .st-bar')) return false;
    var txt = (host.textContent || '').replace(/\s+/g, '');
    return txt.length > 12;
  }

  function makeCard(kind, opts) {
    var p = PRESET[kind] || PRESET.empty;
    var wrap = document.createElement('div');
    wrap.className = 'st ' + p.cls;
    wrap.setAttribute('role', kind === 'error' ? 'alert' : 'status');

    var ic = document.createElement('div');
    ic.className = 'st-ic';
    ic.textContent = opts.icon || p.ic;

    var t = document.createElement('div');
    t.className = 'st-t';
    t.textContent = opts.title || p.t;

    wrap.appendChild(ic);
    wrap.appendChild(t);

    var desc = opts.desc !== undefined ? opts.desc : p.d;
    if (desc) {
      var d = document.createElement('div');
      d.className = 'st-d';
      d.textContent = desc;
      wrap.appendChild(d);
    }

    var btnText = opts.btn !== undefined ? opts.btn : p.btn;
    if (btnText) {
      var b = document.createElement('button');
      b.type = 'button';
      b.className = 'st-btn';
      b.textContent = btnText;
      b.onclick = function () {
        var fn = opts.onAction;
        if (typeof fn === 'function') fn();
        else location.reload();
      };
      wrap.appendChild(b);
    }
    return wrap;
  }

  function makeBar(opts) {
    var bar = document.createElement('div');
    bar.className = 'st-bar';
    var s = document.createElement('span');
    s.textContent = (opts && opts.text) || '网络异常，下面可能不是最新数据';
    var b = document.createElement('button');
    b.type = 'button';
    b.textContent = (opts && opts.btn) || '重试';
    b.onclick = function () { location.reload(); };
    bar.appendChild(s);
    bar.appendChild(b);
    return bar;
  }

  function clear() {
    if (shownEl && shownEl.parentNode) shownEl.parentNode.removeChild(shownEl);
    shownEl = null;
  }

  /**
   * 显示一类状态。
   * show('error'|'empty'|'denied', { host, title, desc, btn, icon, onAction, replace })
   * replace=true 时即使有旧内容也用整卡覆盖（用于「这一屏本来就不该有数据」的场景）
   */
  function show(kind, opts) {
    opts = opts || {};
    var host = pickHost(opts.host);
    if (!host) return null;
    if (!opts.replace && host.querySelector('.st, .st-bar')) return null;

    if (kind === 'error' && !opts.replace && hasRealContent(host)) {
      if (host.firstChild && host.firstChild.classList && host.firstChild.classList.contains('st-bar')) return null;
      var bar = makeBar(opts);
      host.insertBefore(bar, host.firstChild);
      shownEl = bar;
      return bar;
    }

    var card = makeCard(kind, opts);
    // 整卡模式：清掉骨架/占位，避免卡片下面还露着半截灰条
    while (host.firstChild) host.removeChild(host.firstChild);
    host.appendChild(card);
    shownEl = card;
    return card;
  }

  var SKState = {
    empty: function (host, opts) { opts = opts || {}; opts.host = host || opts.host; return show('empty', opts); },
    error: function (host, opts) { opts = opts || {}; opts.host = host || opts.host; return show('error', opts); },
    denied: function (host, opts) { opts = opts || {}; opts.host = host || opts.host; return show('denied', opts); },
    show: show,
    clear: clear,
    resolveHost: resolveHost
  };

  /* ---------- fetch 护栏：只兜「网络断了」和「服务器 5xx」 ---------- */
  if (typeof global.fetch === 'function' && !global.fetch.__skGuarded) {
    var origFetch = global.fetch;
    var guarded = function () {
      var args = arguments;
      var p;
      try {
        p = origFetch.apply(this, args);
      } catch (e) {
        show('error');
        throw e;
      }
      if (!p || typeof p.then !== 'function') return p;
      return p.then(function (res) {
        if (res && res.status >= 500) {
          show('error', { title: '服务暂时不可用', desc: '服务器回了 ' + res.status + '。稍等一下再重试，不用反复刷新。' });
        } else if (res && res.ok) {
          // 曾经只挂了一条「可能不是最新」的横条，这次通了就撤掉
          if (shownEl && shownEl.classList && shownEl.classList.contains('st-bar')) clear();
        }
        return res;
      }, function (err) {
        // 主动取消不算异常
        if (!err || err.name !== 'AbortError') show('error');
        throw err;
      });
    };
    guarded.__skGuarded = true;
    try { global.fetch = guarded; } catch (e) {}
  }

  global.SKState = SKState;
})(window);
