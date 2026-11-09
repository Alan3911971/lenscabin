/* split/page-orders.js —— 单据页接线占位（P0 首屏链路本轮只做登录态守卫）
   五段过滤（订单/加工/发货/退款/评论）接 GET /merchant/api/app/orders 的
   status/processingStatus 筛选（P1-3 已改真分页），绑定随下一轮补；评论段接口未建。 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
  }
})();
