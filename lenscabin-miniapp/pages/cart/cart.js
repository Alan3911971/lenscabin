var app = getApp();
Page({
  data: { items: [], total: 0 },
  onShow() { this.loadCart(); },
  loadCart() {
    var cart = wx.getStorageSync('cart') || [];
    var total = 0;
    for (var i = 0; i < cart.length; i++) total += (cart[i].price || 0) * (cart[i].quantity || 1);
    this.setData({ items: cart, total: total.toFixed(2) });
  },
  incr(e) {
    var id = e.currentTarget.dataset.id;
    var cart = wx.getStorageSync('cart') || [];
    for (var i = 0; i < cart.length; i++) { if (cart[i].id == id) { cart[i].quantity += 1; break; } }
    wx.setStorageSync('cart', cart);
    this.loadCart();
  },
  decr(e) {
    var id = e.currentTarget.dataset.id;
    var cart = wx.getStorageSync('cart') || [];
    for (var i = 0; i < cart.length; i++) {
      if (cart[i].id == id) {
        cart[i].quantity -= 1;
        if (cart[i].quantity <= 0) cart.splice(i, 1);
        break;
      }
    }
    wx.setStorageSync('cart', cart);
    this.loadCart();
  },
  checkout() {
    var cart = wx.getStorageSync('cart') || [];
    if (cart.length === 0) { wx.showToast({ title: '购物车是空的', icon: 'none' }); return; }
    wx.setStorageSync('checkoutCart', cart);
    wx.navigateTo({ url: '/pages/order/order?from=cart' });
  }
});
