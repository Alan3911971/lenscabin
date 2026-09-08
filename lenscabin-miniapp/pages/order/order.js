var app = getApp();
Page({
  data: { from: '', items: [], total: 0, name: '', phone: '', address: '' },
  onLoad(options) {
    var from = options.from || 'cart';
    var items, total = 0;
    if (from === 'buynow') {
      items = [wx.getStorageSync('buyNow') || {}];
    } else {
      items = wx.getStorageSync('checkoutCart') || [];
    }
    for (var i = 0; i < items.length; i++) total += (items[i].price || 0) * (items[i].quantity || 1);
    this.setData({ from: from, items: items, total: total.toFixed(2) });
  },
  setName(e) { this.setData({ name: e.detail.value }); },
  setPhone(e) { this.setData({ phone: e.detail.value }); },
  setAddress(e) { this.setData({ address: e.detail.value }); },
  submit() {
    var d = this.data;
    if (!d.name || !d.phone || !d.address) {
      wx.showToast({ title: '请填写完整收货信息', icon: 'none' }); return;
    }
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/orders/create',
      method: 'POST',
      data: { userId: 1, shippingAddress: d.name + ' ' + d.phone + ' ' + d.address },
      success(res) {
        if (res.data && res.data.success) {
          wx.setStorageSync('cart', []);
          wx.showToast({ title: '下单成功' });
          wx.navigateTo({ url: '/pages/orders/orders' });
        } else {
          wx.showToast({ title: res.data.message || '下单失败', icon: 'none' });
        }
      },
      fail() { wx.showToast({ title: '网络错误', icon: 'none' }); }
    });
  }
});
