// pages/coupon/coupon.js
// 2026-11-17（LC-MP-COUNTER-1117）：改走后端真实卡券接口 /api/v1/coupons（token 鉴权）。
// 原来是本地写死的 5 张演示券（含已过期券混在「可用」里、使用也只是弹窗假动作）。
var app = getApp();

Page({
  data: {
    activeTab: 'available',
    coupons: [],
    filteredCoupons: [],
    loaded: false,
    loggedIn: false
  },

  onLoad() {
    this.loadCoupons();
  },

  onShow() {
    this.loadCoupons();
  },

  // 加载真实卡券（coupon_record + 券面；状态由后端判定：AVAILABLE / USED / EXPIRED）
  loadCoupons() {
    var that = this;
    var token = wx.getStorageSync('token') || '';
    if (!token) {
      this.setData({
        coupons: [], filteredCoupons: [], loaded: true, loggedIn: false
      });
      return;
    }
    wx.request({
      url: app.globalData.apiBase + '/coupons',
      header: { Authorization: 'Bearer ' + token },
      success: function(res) {
        var d = res.data || {};
        var list = [];
        if (d.success && d.list) {
          list = d.list.map(function(item) {
            var status = (item.status || 'AVAILABLE').toLowerCase();
            var end = item.endTime || '';
            // 2026-11-17T23:59:59 → 2026.11.17
            var endText = '';
            if (end && end.length >= 10) {
              endText = end.substring(0, 10).replace(/-/g, '.') + '到期';
            }
            return {
              recordId: item.recordId,
              title: item.title || '优惠券',
              amount: item.discountAmount || 0,
              minAmount: item.thresholdAmount || 0,
              validTime: endText,
              status: status === 'available' ? 'available' : (status === 'used' ? 'used' : 'expired')
            };
          });
        }
        that.setData({ coupons: list, loaded: true, loggedIn: true });
        that.filterCoupons();
      },
      fail: function() {
        that.setData({ loaded: true, loggedIn: true });
        that.filterCoupons();
      }
    });
  },

  // 切换标签
  switchTab(e) {
    var tab = e.currentTarget.dataset.tab;
    this.setData({ activeTab: tab });
    this.filterCoupons();
  },

  // 筛选优惠券
  filterCoupons() {
    var tab = this.data.activeTab;
    var coupons = this.data.coupons;
    var filtered = coupons.filter(function(c) { return c.status === tab; });
    this.setData({ filteredCoupons: filtered });
  },

  // 使用优惠券（跳转商品页选购）
  useCoupon(e) {
    var id = e.currentTarget.dataset.id;
    var coupon = this.data.coupons.find(function(c) { return c.recordId == id; });
    if (coupon && coupon.status === 'available') {
      wx.showModal({
        title: '使用优惠券',
        content: '确定要使用"' + coupon.title + '"吗？\n\n优惠金额：¥' + coupon.amount + '\n使用条件：满' + coupon.minAmount + '可用',
        success: function(res) {
          if (res.confirm) {
            wx.switchTab({ url: '/pages/products/products' });
          }
        }
      });
    }
  },

  // 未登录去登录
  goLogin() {
    wx.navigateTo({ url: '/pages/login/login' });
  }
});
