/**
 * AI 工作台前端逻辑
 */

document.addEventListener('DOMContentLoaded', function() {
    loadTokenBalance();
});

// 加载 Token 余额
function loadTokenBalance() {
    const tokenEl = document.getElementById('tokenBalance');
    if (tokenEl) {
        tokenEl.textContent = '加载中...';
        // TODO: 调用接口获取 Token 余额
        setTimeout(() => {
            tokenEl.textContent = '10,000';
        }, 500);
    }
}
