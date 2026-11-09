/* split/page-ai.js —— AI 页接线占位（P0 首屏链路本轮只做登录态守卫）
   该页 11 屏中 aipick/chat 两屏属 P0（AI 开单链路），接口已存在
   （/ai/text /ai/recognize /ai/confirm 等），绑定随下一轮「逐屏接真数据」补。 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
  }
})();
