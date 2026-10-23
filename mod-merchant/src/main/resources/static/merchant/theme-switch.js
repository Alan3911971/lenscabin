/* ==========================================================================
 * LensCabin 后台 · 双主题切换（昼间白 / 夜间深色）
 * 文件：static/merchant/theme-switch.js（与 admin 侧同一份实现）
 *
 * 规则：
 *   1. 默认「自动」——按本地时间，07:00-18:59 走昼间，其余走夜间；
 *   2. 手动选择（白天 / 夜间 / 自动）存 localStorage，优先于时间；
 *   3. 只改 <html data-theme="...">，颜色全由 theme.css 的 CSS 变量决定；
 *   4. 脚本同步执行于 <head> 内、theme.css 之后，body 解析前就定好主题，无闪白。
 *
 * 关闭切换按钮：给 <html> 加 data-theme-btn="off" 即可，不影响自动换主题。
 * ========================================================================== */
(function () {
  'use strict';

  var KEY = 'lc.admin.theme';          // 存 light / dark / auto
  var MODES = ['auto', 'light', 'dark'];
  var DAY_START = 7;                   // 含
  var DAY_END = 19;                    // 不含
  var root = document.documentElement;

  function readMode() {
    var v = null;
    try { v = localStorage.getItem(KEY); } catch (e) { /* 隐私模式忽略 */ }
    return MODES.indexOf(v) >= 0 ? v : 'auto';
  }

  function timeTheme() {
    var h = new Date().getHours();
    return (h >= DAY_START && h < DAY_END) ? 'light' : 'dark';
  }

  function effective() {
    var m = readMode();
    return m === 'auto' ? timeTheme() : m;
  }

  function apply() {
    var t = effective();
    if (t === 'dark') {
      root.setAttribute('data-theme', 'dark');
    } else {
      root.setAttribute('data-theme', 'light');
    }
    paint();
    return t;
  }

  /* ---------- 按钮 ---------- */
  var ICONS = {
    auto: '<svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5"><circle cx="8" cy="8" r="3.4"/><path d="M8 1v1.6M8 13.4V15M1 8h1.6M13.4 8H15M3 3l1.1 1.1M11.9 11.9L13 13M13 3l-1.1 1.1M4.1 11.9L3 13" stroke-linecap="round"/></svg>',
    light: '<svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5"><circle cx="8" cy="8" r="3"/><path d="M8 1.4v1.5M8 13.1v1.5M1.4 8h1.5M13.1 8h1.5M3.3 3.3l1.1 1.1M11.6 11.6l1.1 1.1M12.7 3.3l-1.1 1.1M4.4 11.6l-1.1 1.1" stroke-linecap="round"/></svg>',
    dark: '<svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5"><path d="M13.2 9.6A5.6 5.6 0 0 1 6.4 2.8a5.8 5.8 0 1 0 6.8 6.8Z" stroke-linejoin="round"/></svg>'
  };
  var LABEL = { auto: '自动', light: '白天', dark: '夜间' };
  var TIP = { auto: '自动：跟随时间切换（点按改为白天）', light: '白天模式（点按改为夜间）', dark: '夜间模式（点按恢复自动）' };

  var btn = null;

  function paint() {
    if (!btn) return;
    var m = readMode();
    btn.innerHTML = ICONS[m] + '<span>' + LABEL[m] + '</span>';
    btn.title = TIP[m];
    btn.setAttribute('aria-label', '主题：' + LABEL[m]);
  }

  function nextMode() {
    var i = MODES.indexOf(readMode());
    return MODES[(i + 1) % MODES.length];
  }

  function onClick() {
    var m = nextMode();
    try { localStorage.setItem(KEY, m); } catch (e) { /* 忽略 */ }
    apply();
  }

  function mount() {
    if (root.getAttribute('data-theme-btn') === 'off') return;

    btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'lc-theme-btn';
    btn.addEventListener('click', onClick);

    var header = document.querySelector('.admin-header') ||
                 document.querySelector('.topbar') ||
                 document.querySelector('.header-bar');
    if (header) {
      btn.style.marginLeft = '10px';
      btn.style.flexShrink = '0';
      header.appendChild(btn);
    } else {
      // 登录页等无顶栏场景：固定在右下角
      btn.classList.add('lc-theme-btn-floating');
      document.body.appendChild(btn);
    }
    paint();
  }

  var css = '' +
    '.lc-theme-btn{display:inline-flex;align-items:center;gap:5px;height:30px;' +
    'padding:0 9px;border-radius:8px;border:1px solid currentColor;background:transparent;' +
    'color:inherit;font:inherit;font-size:12px;line-height:1;cursor:pointer;opacity:.55;' +
    'transition:opacity .15s ease,background .15s ease;white-space:nowrap}' +
    '.lc-theme-btn:hover{opacity:1}' +
    '.lc-theme-btn svg{width:14px;height:14px;flex-shrink:0;display:block}' +
    '.lc-theme-btn-floating{position:fixed;right:18px;bottom:20px;z-index:9000;' +
    'background:var(--surface,#fff);border-color:var(--line,#d8dbe2);' +
    'color:var(--text-2,#5b6270);box-shadow:0 4px 14px rgba(16,24,40,.14);opacity:.9}';

  function injectStyle() {
    var s = document.createElement('style');
    s.id = 'lc-theme-switch-style';
    s.textContent = css;
    document.head.appendChild(s);
  }

  /* 立即生效（head 内同步执行，避免闪白） */
  apply();
  injectStyle();

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', mount);
  } else {
    mount();
  }

  /* 跨时段自动切换：每 10 分钟复查一次，只在「自动」模式下动作 */
  setInterval(function () {
    if (readMode() === 'auto') apply();
  }, 600000);

  /* 供其它脚本调用：LCTheme.set('dark') / LCTheme.toggle() */
  window.LCTheme = {
    get: readMode,
    resolved: effective,
    set: function (m) {
      if (MODES.indexOf(m) < 0) m = 'auto';
      try { localStorage.setItem(KEY, m); } catch (e) { /* 忽略 */ }
      return apply();
    },
    toggle: onClick
  };
})();
