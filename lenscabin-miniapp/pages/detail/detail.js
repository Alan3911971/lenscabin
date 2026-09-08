var app = getApp();
Page({
  data: { product: null, loading: true },
  onLoad(options) {
    var id = options.id;
    if (!id) { wx.navigateBack(); return; }
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/products/' + id,
      success(res) {
        if (res.data) that.setData({ product: res.data, loading: false });
        else that.setData({ loading: false });
      },
      fail() { that.setData({ loading: false }); }
    });
  },
  addToCart() {
    var p = this.data.product; if (!p) return;
    var cart = wx.getStorageSync('cart') || [];
    var idx = cart.findIndex(function(i) { return i.id === p.id; });
    if (idx >= 0) cart[idx].quantity += 1;
    else cart.push({ id: p.id, name: p.name, price: p.price || p.retailPrice, image: p.mainImage, quantity: 1 });
    wx.setStorageSync('cart', cart);
    wx.showToast({ title: '已加入购物车', icon: 'success' });
  },
  buyNow() {
    var p = this.data.product; if (!p) return;
    wx.setStorageSync('buyNow', { id: p.id, name: p.name, price: p.price || p.retailPrice, image: p.mainImage, quantity: 1 });
    wx.navigateTo({ url: '/pages/order/order?from=buynow' });
  },
  goTryon() {
    if (this.data.product) wx.navigateTo({ url: '/pages/tryon/tryon?productId=' + this.data.product.id });
  }
});
