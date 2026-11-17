// pages/share-reward/index.js
// 2026-11-17 分享有礼：把小程序分享给好友，好友授权登录成功后，
// 分享人自动获得一张 ¥10 无门槛券（后端 ShareInviteRewardService 幂等发放）。
var app = getApp();
var shareCover = require('../../utils/share-cover.js');

Page({
  data: {
    loggedIn: false,
    loading: true,
    rewardAmount: 10,
    inviteCount: 0,
    couponCount: 0,
    rewards: []
  },

  onShow() {
    this.loadSummary();
  },

  loadSummary() {
    var that = this;
    var token = wx.getStorageSync('token') || '';
    if (!token) {
      this.setData({ loggedIn: false, loading: false, rewards: [], inviteCount: 0, couponCount: 0 });
      return;
    }
    wx.request({
      url: app.globalData.apiBase + '/share/invite/summary?storeId=' + (app.globalData.storeId || 1),
      header: { Authorization: 'Bearer ' + token },
      success: function(res) {
        var d = res.data || {};
        if (d.success) {
          var list = (d.rewards || []).map(function(item) {
            var t = item.createdAt || '';
            if (t.length >= 16) t = t.substring(0, 16).replace('T', ' ');
            return {
              name: item.name || '微信好友',
              amount: item.amount || 10,
              time: t,
              status: item.status || 'ISSUED'
            };
          });
          that.setData({
            loggedIn: true,
            loading: false,
            rewardAmount: d.rewardAmount || 10,
            inviteCount: d.inviteCount || 0,
            couponCount: d.couponCount || 0,
            rewards: list
          });
        } else {
          that.setData({ loggedIn: false, loading: false });
        }
      },
      fail: function() {
        that.setData({ loading: false });
      }
    });
  },

  // 分享按钮（open-type=share 触发）；路径带 inviter，好友授权成功即自动发券
  onShareAppMessage() {
    return shareCover.applyShare({
      title: '送你一副合适的眼镜，先来免费 AI 试戴看看',
      path: app.sharePath('/pages/index/index')
    }, shareCover.FALLBACK);
  },

  goLogin() {
    wx.navigateTo({ url: '/pages/login/login' });
  },

  goCoupon() {
    wx.navigateTo({ url: '/pages/coupon/coupon' });
  }
});
