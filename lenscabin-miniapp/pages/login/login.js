// pages/login/login.js
var app = getApp();

Page({
  data: {
    logging: false
  },

  // 微信登录（真实 jscode2session）
  login() {
    if (this.data.logging) return;
    this.setData({ logging: true });
    var that = this;

    wx.getUserProfile({
      desc: '用于完善会员资料',
      success: function(profileRes) {
        var userInfo = profileRes.userInfo;
        wx.login({
          success: function(loginRes) {
            if (loginRes.code) {
              wx.request({
                url: app.globalData.apiBase + '/wechat/mini-login',
                method: 'POST',
                data: {
                  code: loginRes.code,
                  storeId: app.globalData.storeId || 1
                },
                success: function(res) {
                  that.setData({ logging: false });
                  if (res.data && res.data.success) {
                    var user = res.data.user || userInfo;
                    var userId = res.data.userId;
                    app.globalData.userInfo = user;
                    app.globalData.openid = res.data.openid;
                    app.globalData.userId = userId;
                    app.globalData.token = 'site_' + userId + '_' + Date.now();
                    app.globalData.storeId = res.data.storeId || app.globalData.storeId;

                    wx.setStorageSync('userInfo', user);
                    wx.setStorageSync('userId', userId);
                    wx.setStorageSync('openid', res.data.openid);
                    wx.setStorageSync('token', app.globalData.token);

                    wx.showToast({ title: '登录成功', icon: 'success' });
                    // 登录成功后返回之前的页面
                    setTimeout(function() {
                      var pages = getCurrentPages();
                      if (pages.length > 1) {
                        wx.navigateBack();
                      } else {
                        wx.switchTab({ url: '/pages/user/user' });
                      }
                    }, 800);
                  } else {
                    console.log('后端登录失败:', res.data && res.data.error);
                    that.saveLocalUser(userInfo);
                  }
                },
                fail: function(err) {
                  that.setData({ logging: false });
                  console.log('后端登录请求失败:', err);
                  that.saveLocalUser(userInfo);
                }
              });
            } else {
              that.setData({ logging: false });
              wx.showToast({ title: '登录失败，请重试', icon: 'none' });
            }
          },
          fail: function(err) {
            that.setData({ logging: false });
            console.log('wx.login失败:', err);
            wx.showToast({ title: '登录失败，请重试', icon: 'none' });
          }
        });
      },
      fail: function(err) {
        that.setData({ logging: false });
        console.log('获取用户信息失败:', err);
        if (err.errMsg && err.errMsg.indexOf('deny') >= 0) {
          wx.showToast({ title: '您已拒绝授权，无法登录', icon: 'none' });
        } else {
          wx.showToast({ title: '获取用户信息失败', icon: 'none' });
        }
      }
    });
  },

  // 保存本地用户信息（备用方案）
  saveLocalUser(userInfo) {
    var user = {
      nickname: userInfo.nickName || 'LensCabin会员',
      avatar: userInfo.avatarUrl || '',
      gender: userInfo.gender || 0,
      country: userInfo.country || '',
      province: userInfo.province || '',
      city: userInfo.city || ''
    };
    app.globalData.userInfo = user;
    wx.setStorageSync('userInfo', user);
    wx.showToast({ title: '登录成功', icon: 'success' });
    var that = this;
    setTimeout(function() {
      var pages = getCurrentPages();
      if (pages.length > 1) {
        wx.navigateBack();
      } else {
        wx.switchTab({ url: '/pages/user/user' });
      }
    }, 800);
  },

  // 暂不登录，返回
  cancel() {
    var pages = getCurrentPages();
    if (pages.length > 1) {
      wx.navigateBack();
    } else {
      wx.switchTab({ url: '/pages/index/index' });
    }
  },

  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: '/pages/index/index'
    };
  }
});
