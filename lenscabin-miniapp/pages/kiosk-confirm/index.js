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
              that.setData({ status: 'success', msg: '授权成功' });
              // 授权成功后返回小程序首页（试戴机端已同步进入试戴）
              setTimeout(function () {
                wx.reLaunch({ url: '/pages/index/index' });
              }, 1500);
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

  retry: function() {
    if (this.data.sessionId) {
      this.doConfirm(this.data.sessionId);
    }
  }
});
