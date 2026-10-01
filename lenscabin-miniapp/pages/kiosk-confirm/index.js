// pages/kiosk-confirm/index.js
// 试戴机扫码授权确认页
// 读取小程序码 scene=kiosk:{sessionId}，wx.login 拿 code 后回调后端完成授权确认。
// 现有页面与功能零改动，仅新增本页。
var app = getApp();

Page({
  data: {
    status: 'loading', // loading / success / error
    msg: '正在获取授权信息…',
    sessionId: ''
  },

  onLoad: function(options) {
    var that = this;
    var sessionId = '';
    // 小程序码携带的 scene 参数（形如 kiosk:xxxxxxxx）
    if (options && options.scene) {
      try {
        var scene = decodeURIComponent(options.scene);
        var m = /^kiosk:(.+)$/.exec(scene);
        if (m) sessionId = m[1];
      } catch (e) {
        sessionId = '';
      }
    }
    // 普通二维码/路径参数兜底（?id=xxx）
    if (!sessionId && options && options.id) sessionId = options.id;
    if (!sessionId) {
      that.setData({ status: 'error', msg: '未识别到授权信息，请重新扫码' });
      return;
    }
    that.setData({ sessionId: sessionId });
    that.doConfirm(sessionId);
  },

  doConfirm: function(sessionId) {
    var that = this;
    that.setData({ status: 'loading', msg: '正在获取授权信息…' });

    var userInfo = wx.getStorageSync('userInfo') || {};
    var nickname = userInfo.nickname || userInfo.nickName || '微信用户';
    var avatar = userInfo.avatar || userInfo.avatarUrl || '';
    var userId = wx.getStorageSync('userId') || (app.globalData && app.globalData.userId) || null;

    wx.login({
      success: function(loginRes) {
        if (!loginRes.code) {
          that.setData({ status: 'error', msg: '微信授权失败，请重试' });
          return;
        }
        wx.request({
          url: app.globalData.apiBase + '/kiosk/session/' + sessionId + '/confirm',
          method: 'POST',
          data: {
            code: loginRes.code,
            userId: userId,
            nickname: nickname,
            avatar: avatar
          },
          success: function(res) {
            var d = res.data || {};
            if (d.success) {
              if (d.userToken) {
                wx.setStorageSync('kiosk_userToken', d.userToken);
              }
              that.setData({ status: 'success', msg: '扫码授权成功' });
              // 授权成功后：自动登录小程序并返回首页（试戴机端已同步进入试戴）
              setTimeout(function () {
                that.autoLoginAndHome(nickname, avatar);
              }, 800);
            } else {
              that.setData({ status: 'error', msg: d.error || '授权失败' });
            }
          },
          fail: function() {
            that.setData({ status: 'error', msg: '网络异常，请重试' });
          }
        });
      },
      fail: function() {
        that.setData({ status: 'error', msg: '微信授权失败，请重试' });
      }
    });
  },

  // 静默登录小程序（wx.login 新 code 调 wechat/mini-login，自动查/建用户）并返回首页
  autoLoginAndHome: function(nickname, avatar) {
    var that = this;
    wx.login({
      success: function(lr) {
        if (!lr.code) {
          wx.reLaunch({ url: '/pages/index/index' });
          return;
        }
        wx.request({
          url: app.globalData.apiBase + '/wechat/mini-login',
          method: 'POST',
          data: {
            code: lr.code,
            storeId: app.globalData.storeId || 1,
            avatar: avatar || '',
            nickName: nickname || ''
          },
          success: function(r2) {
            var d2 = r2.data || {};
            if (d2.success) {
              var user = d2.user || { nickname: '微信用户' };
              app.globalData.userInfo = user;
              app.globalData.userId = d2.userId;
              app.globalData.openid = d2.openid || null;
              app.globalData.token = 'site_' + d2.userId + '_' + Date.now();
              wx.setStorageSync('userInfo', user);
              wx.setStorageSync('userId', d2.userId);
              wx.setStorageSync('token', app.globalData.token);
              if (d2.openid) wx.setStorageSync('openid', d2.openid);
            }
            wx.reLaunch({ url: '/pages/index/index' });
          },
          fail: function() {
            wx.reLaunch({ url: '/pages/index/index' });
          }
        });
      },
      fail: function() {
        wx.reLaunch({ url: '/pages/index/index' });
      }
    });
  },

  retry: function() {
    if (this.data.sessionId) {
      this.doConfirm(this.data.sessionId);
    }
  }
});
