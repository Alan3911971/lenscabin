/* split/page-goods.js —— 商品页接线占位（P0 首屏链路本轮只做登录态守卫）
   该页 5 屏（goods/scan/erp/aierp/erpnew）的数据绑定随「逐屏接真数据」批次补：
   商品列表接 GET /merchant/api/app/products；进销存四屏接口未建（第 2 批）。 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
  }
})();
