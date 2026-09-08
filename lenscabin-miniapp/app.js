// LensCabin 门店小程序
App({
  globalData: {
    apiBase: 'https://lenscabin.com/api/v1',
    siteBase: 'https://lenscabin.com',
    userInfo: null,
    openid: null,
    storeId: null,
    cartCount: 0
  },
  onLaunch() {
    var that = this;
    wx.login({
      success(res) {
        if (res.code) {
          wx.request({
            url: that.globalData.apiBase + '/auth/wechat-login',
            method: 'POST',
            data: { code: res.code },
            success(r) {
              if (r.data && r.data.success) {
                that.globalData.openid = r.data.openid;
                that.globalData.userInfo = r.data.user;
                that.globalData.storeId = r.data.storeId;
              }
            }
          });
        }
      }
    });
  }
});