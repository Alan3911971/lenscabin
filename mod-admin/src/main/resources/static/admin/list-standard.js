/* ============================================================================
   列表页「标准块」公共交互 —— 更多菜单（2026-12-18 像素君）
   ============================================================================
   背景：2026-12-17 把「详情 + ⋯更多」操作列铺到全站列表页后，发现
         ⋯ 按钮点了没反应 —— 因为 openRowMoreMenu / openSoMenu 这两个函数
         只定义在 orders.html 一个页里，其余 150 个页面都调用不到。

   本文件提供与页面无关的通用机制：
     - LCMore.open(btn, itemsHtml)   打开更多菜单（fixed 挂 body，避开表格 overflow 裁剪）
     - LCMore.close()                关闭
     - LCMore.bind(btn, itemsFn)     绑定：itemsFn 返回菜单项 HTML

   菜单项由各页面自己提供（订单页的收款/打印/发货、商城页的审核/下架…），
   通用层只负责：定位、溢出翻转、点击外部关闭、ESC 关闭、resize 关闭。

   引入位置：admin/layout.html 的 head 片段。
   （merchant 与 admin 各存一份，避免跨模块静态资源依赖。）
   ========================================================================== */
(function (global) {
  'use strict';

  var current = null;

  function close() {
    if (current) {
      if (current.parentNode) current.parentNode.removeChild(current);
      current = null;
    }
  }

  /**
   * @param {HTMLElement} btn 触发按钮（需带 data-row-id）
   * @param {string} html     菜单项 HTML（<button> 列表）
   */
  function open(btn, html) {
    close();
    if (!btn) return null;
    var menu = document.createElement('div');
    /* admin 侧菜单类名与 admin/list-standard.css 对齐。
       .so-more-menu 默认 display:none，必须加 .is-open 才显示 —— 与 store/orders 页的静态菜单一致。 */
    menu.className = 'so-more-menu is-open';
    menu.innerHTML = '<div class="menu-hd">更多操作</div>' + (html || '');
    document.body.appendChild(menu);

    var r = btn.getBoundingClientRect();
    var mw = menu.offsetWidth;
    var mh = menu.offsetHeight;
    var left = Math.min(r.right - mw, global.innerWidth - mw - 8);
    var top = r.bottom + 4;
    if (top + mh > global.innerHeight - 8) top = Math.max(8, r.top - mh - 4);
    menu.style.left = Math.max(8, left) + 'px';
    menu.style.top = top + 'px';
    current = menu;
    return menu;
  }

  /**
   * 绑定一个⋯按钮。
   * @param {HTMLElement} btn
   * @param {function} itemsFn 返回菜单项 HTML 的函数，接收 (rowId, btn)
   */
  function bind(btn, itemsFn) {
    if (!btn || typeof itemsFn !== 'function') return;
    btn.addEventListener('click', function (e) {
      e.stopPropagation();
      if (current && current.parentNode && btn.contains(current)) { close(); return; }
      var rowId = btn.getAttribute('data-row-id');
      open(btn, itemsFn(rowId, btn));
    });
  }

  // 点击外部关闭
  document.addEventListener('click', function (e) {
    if (!current) return;
    if (current.contains(e.target)) return;
    if (e.target.closest && e.target.closest('.is-more')) return;
    close();
  });
  // ESC 关闭
  document.addEventListener('keydown', function (e) {
    if (e.key === 'Escape') close();
  });
  // 窗口尺寸变化关闭
  global.addEventListener('resize', close);
  global.addEventListener('scroll', close, true);

  global.LCMore = { open: open, close: close, bind: bind };
})(window);
