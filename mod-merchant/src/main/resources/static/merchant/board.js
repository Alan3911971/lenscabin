// board.js: 门店数据大屏动态加载 KPI (T-2)
(function() {
    'use strict';

    var pathMatch = window.location.pathname.match(/\/merchant\/stores\/(\d+)\/board/);
    if (!pathMatch) return;
    var storeId = pathMatch[1];

    // KPI 卡片渲染 (与 store-board.html 的 4 个 .card 结构对应)
    function renderKpi(c) {
        var cards = document.querySelectorAll('.merchant-content .row.g-3.mb-3:first-of-type .fs-3');
        if (!cards || cards.length < 4) return;
        // 第 1 张卡: 订单数
        cards[0].textContent = (c.orderTotal != null) ? c.orderTotal : 0;
        // 第 2 张: 销售额
        cards[1].textContent = (c.salesTotal != null) ? ('¥' + c.salesTotal) : '¥0';
        // 第 3 张: 试戴数
        cards[2].textContent = (c.tryonTotal != null) ? c.tryonTotal : 0;
        // 第 4 张: 员工数
        cards[3].textContent = (c.staffCount != null) ? c.staffCount : 0;
    }

    // 加载 + 错误处理
    function loadBoard() {
        fetch('/merchant/stores/' + storeId + '/board/data', { credentials: 'same-origin' })
            .then(function(r) { return r.ok ? r.json() : Promise.reject(new Error('HTTP ' + r.status)); })
            .then(function(j) {
                if (j && j.success) renderKpi(j);
            })
            .catch(function(e) {
                console.warn('[board.js] KPI 加载失败，使用 SSR 兜底:', e.message);
            });
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', loadBoard);
    } else {
        loadBoard();
    }
})();
