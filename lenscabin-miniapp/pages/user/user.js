// pages/user/user.js
var app = getApp();

Page({
  data: {
    loggedIn: false,
    user: null,
    orderCount: 0,
    tryonCount: 0,
    couponCount: 0,
    points: 0,
    pendingCount: 0,
    paidCount: 0,
    shippedCount: 0
  },

  onShow() {
    var user = app.globalData.userInfo;
    this.setData({ loggedIn: !!user, user: user });
    if (user) {
      this.loadUserData();
    }
  },

  // 加载用户数据
  loadUserData() {
    var that = this;

    // 加载订单数量
    wx.request({
      url: app.globalData.apiBase + '/orders?page=1&limit=1',
      success: function(res) {
        if (res.data && res.data.total !== undefined) {
          that.setData({ orderCount: res.data.total });
        }
      }
    });

    // 模拟其他数据
    this.setData({
      tryonCount: 12,
      couponCount: 3,
      points: 580,
      pendingCount: 1,
      paidCount: 0,
      shippedCount: 2
    });
  },

  // 登录
  login() {
    var that = this;
    wx.login({
      success: function(r) {
        if (r.code) {
          wx.request({
            url: app.globalData.apiBase + '/auth/wechat-login',
            method: 'POST',
            data: { code: r.code },
            success: function(res) {
              if (res.data && res.data.success) {
                app.globalData.userInfo = res.data.user;
                app.globalData.openid = res.data.openid;
                app.globalData.storeId = res.data.storeId;
                that.setData({ loggedIn: true, user: res.data.user });
                that.loadUserData();
                wx.showToast({ title: '登录成功', icon: 'success' });
              } else {
                wx.showToast({ title: '登录失败，请重试', icon: 'none' });
              }
            },
            fail: function() {
              wx.showToast({ title: '网络错误，请重试', icon: 'none' });
            }
          });
        }
      }
    });
  },

  // 退出登录
  logout() {
    var that = this;
    wx.showModal({
      title: '确认退出',
      content: '确定要退出登录吗？',
      success: function(res) {
        if (res.confirm) {
          app.globalData.userInfo = null;
          app.globalData.openid = null;
          that.setData({
            loggedIn: false,
            user: null,
            orderCount: 0,
            tryonCount: 0,
            couponCount: 0,
            points: 0
          });
          wx.showToast({ title: '已退出登录', icon: 'success' });
        }
      }
    });
  },

  // 跳转到订单列表
  goOrders() {
    wx.navigateTo({ url: '/pages/orders/orders' });
  },

  // 按状态跳转到订单列表
  goOrdersByStatus(e) {
    var status = e.currentTarget.dataset.status;
    wx.navigateTo({ url: '/pages/orders/orders?status=' + status });
  },

  // 退款/售后
  goRefund() {
    wx.showToast({ title: '退款售后功能开发中', icon: 'none' });
  },

  // 试戴记录
  goTryonRecord() {
    wx.switchTab({ url: '/pages/tryon/tryon' });
  },

  // 我的收藏
  goFavorite() {
    wx.showToast({ title: '收藏功能开发中', icon: 'none' });
  },

  // 地址管理
  goAddress() {
    wx.showToast({ title: '地址管理功能开发中', icon: 'none' });
  },

  // 优惠券
  goCoupon() {
    wx.showToast({ title: '优惠券功能开发中', icon: 'none' });
  },

  // 积分商城
  goPoints() {
    wx.showToast({ title: '积分商城功能开发中', icon: 'none' });
  },

  // 会员中心
  goMember() {
    wx.showToast({ title: '会员中心功能开发中', icon: 'none' });
  },

  // 试戴充值
  goRecharge() {
    wx.showToast({ title: '充值功能开发中', icon: 'none' });
  },

  // 帮助中心
  goHelp() {
    wx.showToast({ title: '帮助中心功能开发中', icon: 'none' });
  },

  // 关于我们
  goAbout() {
    wx.showModal({
      title: '关于 LensCabin',
      content: 'LensCabin 试镜舱\n\n精选全球独立眼镜品牌，AI 智能试戴，足不出户选到最适合你的眼镜。\n\n版本：1.0.0',
      showCancel: false
    });
  },

  // 联系客服
  contactService() {
    wx.showModal({
      title: '联系客服',
      content: '客服电话：400-888-8888\n\n工作时间：9:00 - 21:00',
      showCancel: false
    });
  },

  // 设置
  goSettings() {
    wx.showToast({ title: '设置功能开发中', icon: 'none' });
  },

  // 分享
  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: '/pages/index/index'
    };
  }
});
