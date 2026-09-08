var app = getApp();
Page({
  data: { loggedIn: false, user: null, orderCount: 0 },
  onShow() {
    var user = app.globalData.userInfo;
    this.setData({ loggedIn: !!user, user: user });
    if (user) this.loadOrderCount();
  },
  loadOrderCount() {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/orders?page=0&size=1',
      success(res) {
        if (res.data && res.data.total !== undefined) that.setData({ orderCount: res.data.total });
      }
    });
  },
  login() {
    var that = this;
    wx.login({
      success(r) {
        if (r.code) {
          wx.request({
            url: app.globalData.apiBase + '/auth/wechat-login',
            method: 'POST',
            data: { code: r.code },
            success(res) {
              if (res.data && res.data.success) {
                app.globalData.userInfo = res.data.user;
                app.globalData.openid = res.data.openid;
                app.globalData.storeId = res.data.storeId;
                that.setData({ loggedIn: true, user: res.data.user });
                wx.showToast({ title: '登录成功' });
              }
            }
          });
        }
      }
    });
  },
  goOrders() { wx.navigateTo({ url: '/pages/orders/orders' }); },
  goTryon() { wx.navigateTo({ url: '/pages/tryon/tryon' }); },
  goProfile() { wx.showToast({ title: '功能开发中', icon: 'none' }); }
});
