/* split/page-biz.js —— 经营页接线占位（P0 首屏链路本轮只做登录态守卫）
   28 屏全部缺接口（第 2~3 批），本页现阶段是静态设计骨架。 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
  }
})();
