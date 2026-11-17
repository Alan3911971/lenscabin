// pages/share-reward/index.js
// 2026-11-17 分享有礼：把小程序分享给好友，好友授权登录成功后，
// 分享人自动获得一张 ¥10 无门槛券（后端 ShareInviteRewardService 幂等发放）。
// 2026-11-17 扩展（LC-SHARE-FIRSTBUY-1117）：好友首次购买成功 → 再得 ¥30 无门槛券。
var app = getApp();
var shareCover = require('../../utils/share-cover.js');

Page({
  data: {
    loggedIn: false,
    loading: true,
    rewardAmount: 10,
    // 首购奖励（好友首次购买得 ¥30）
    purchaseRewardAmount: 30,
    purchaseCouponCount: 0,
    inviteCount: 0,
    couponCount: 0,
    rewards: [],
    purchaseRewards: []
  },

  onShow() {
    this.loadSummary();
  },

  loadSummary() {
    var that = this;
    var token = wx.getStorageSync('token') || '';
    if (!token) {
      this.setData({ loggedIn: false, loading: false, rewards: [], inviteCount: 0, couponCount: 0, purchaseRewards: [], purchaseCouponCount: 0 });
      return;
    }
    wx.request({
      url: app.globalData.apiBase + '/share/invite/summary?storeId=' + (app.globalData.storeId || 1),
      header: { Authorization: 'Bearer ' + token },
      success: function(res) {
        var d = res.data || {};
        if (d.success) {
          var fmt = function(item) {
            var t = item.createdAt || '';
            if (t.length >= 16) t = t.substring(0, 16).replace('T', ' ');
            return {
              name: item.name || '微信好友',
              amount: item.amount || 10,
              time: t,
              status: item.status || 'ISSUED'
            };
          };
          var list = (d.rewards || []).map(fmt);
          var purchaseList = (d.purchaseRewards || []).map(fmt);
          // 成功邀请人数 = 两类奖励涉及的去重好友数
          // （授权奖励与首购奖励是同一个好友的两次事件，不能简单相加）
          var ids = {};
          (d.rewards || []).forEach(function(x) { if (x.inviteeId) ids[x.inviteeId] = 1; });
          (d.purchaseRewards || []).forEach(function(x) { if (x.inviteeId) ids[x.inviteeId] = 1; });
          that.setData({
            loggedIn: true,
            loading: false,
            rewardAmount: d.rewardAmount || 10,
            purchaseRewardAmount: d.purchaseRewardAmount || 30,
            inviteCount: d.inviteCount || Object.keys(ids).length,
            couponCount: d.couponCount || 0,
            purchaseCouponCount: d.purchaseCouponCount || 0,
            rewards: list,
            purchaseRewards: purchaseList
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
  //
  // 2026-11-17 修正：分享卡片原来落在 AI 试戴页（标题「送你一副合适的眼镜，先来免费 AI 试戴看看」），
  // 好友点开第一眼看到的是试戴器，容易误以为是试戴工具分享而不是商城邀请。
  // 现在落地页统一为商城首页，标题改商城口径；inviter 参数仍由 sharePath/applyShare 追加。
  onShareAppMessage() {
    return shareCover.applyShare({
      title: 'LensCabin 试镜舱 - 精选眼镜商城，好友授权登录再送你一副',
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
