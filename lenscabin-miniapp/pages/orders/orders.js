var app = getApp();
Page({
  data: { orders: [], loading: true },
  onShow() { this.loadOrders(); },
  loadOrders() {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/orders/list?userId=1&page=0',
      success(res) {
        if (res.data && res.data.orders) that.setData({ orders: res.data.orders, loading: false });
        else that.setData({ loading: false });
      },
      fail() { that.setData({ loading: false }); }
    });
  }
});
