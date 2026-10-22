// LensCabin 公共功能
(function() {
  'use strict';

  // === Toast 通知系统 ===
  var toastContainer;

  function createToastContainer() {
    toastContainer = document.createElement('div');
    toastContainer.id = 'lc-toast-container';
    toastContainer.style.cssText = 'position:fixed;top:20px;left:50%;transform:translateX(-50%);z-index:9999;display:flex;flex-direction:column;gap:8px;pointer-events:none;';
    document.body.appendChild(toastContainer);
  }

  window.showToast = function(msg, type) {
    type = type || 'success';
    if (!toastContainer) createToastContainer();

    var t = document.createElement('div');
    t.style.cssText = 'padding:12px 24px;border-radius:50px;font-size:14px;font-weight:500;pointer-events:auto;box-shadow:0 4px 20px rgba(0,0,0,.12);opacity:0;transform:translateY(-12px);transition:all .3s ease;text-align:center;min-width:200px;';
    t.style.background = type === 'success' ? '#1a1a1a' : '#e74c3c';
    t.style.color = '#fff';
    t.textContent = msg;
    toastContainer.appendChild(t);

    requestAnimationFrame(function() {
      t.style.opacity = '1';
      t.style.transform = 'translateY(0)';
    });

    setTimeout(function() {
      t.style.opacity = '0';
      t.style.transform = 'translateY(-12px)';
      setTimeout(function() { if (t.parentNode) t.parentNode.removeChild(t); }, 300);
    }, 2500);
  };

  // === 更新购物车角标 ===
  window.updateCartBadge = function() {
    var c = JSON.parse(localStorage.getItem('lenscabin_cart') || '[]');
    var b = document.getElementById('cartBadge');
    if (b) {
      var total = c.reduce(function(s, i) { return s + (i.qty || 1); }, 0);
      b.textContent = total;
      b.style.display = total > 0 ? 'flex' : 'none';
    }
  };

  // === 获取购物车数量 ===
  window.getCartCount = function() {
    var c = JSON.parse(localStorage.getItem('lenscabin_cart') || '[]');
    return c.reduce(function(s, i) { return s + (i.qty || 1); }, 0);
  };

  // === 添加到购物车 ===
  window.addToCart = function(product) {
    if (!product || !product.id) { showToast('商品信息错误', 'error'); return; }
    // 登录检查
    if (!localStorage.getItem('lenscabin_token')) {
      if (confirm('请先登录后再加入购物车，是否立即登录？')) {
        window.location.href = '/login.html';
      }
      return;
    }
    // 确保价格是元（除以100，只在价格大于等于1时才除以100）
    product.price = Number(product.price);
    if (product.price >= 1) product.price = product.price / 100;
    var cart = JSON.parse(localStorage.getItem('lenscabin_cart') || '[]');
    var existing = cart.find(function(i) { return i.id === product.id; });
    if (existing) { existing.qty = (existing.qty || 1) + 1; }
    else { cart.push({ id: product.id, name: product.name, price: product.price, image: product.image, qty: 1 }); }
    localStorage.setItem('lenscabin_cart', JSON.stringify(cart));
    updateCartBadge();
    showToast(product.name + ' 已加入购物车');
  };

  // 页面加载后更新角标
  if (document.readyState === 'complete') updateCartBadge();
  else window.addEventListener('load', updateCartBadge);
})();
