// pages/coupon/coupon.js
Page({
  data: {
    activeTab: 'available',
    coupons: [],
    filteredCoupons: []
  },

  onLoad() {
    this.loadCoupons();
  },

  onShow() {
    this.loadCoupons();
  },

  // 加载优惠券
  loadCoupons() {
    var coupons = tt.getStorageSync('coupons');
    if (!coupons || coupons.length === 0) {
      // 默认优惠券
      coupons = [
        { id: 1, name: '新人专享券', amount: 50, minAmount: 500, validTime: '2026.12.31到期', status: 'available' },
        { id: 2, name: '会员专享券', amount: 100, minAmount: 1000, validTime: '2026.12.31到期', status: 'available' },
        { id: 3, name: '限时优惠卷', amount: 300, minAmount: 2000, validTime: '2026.10.31到期', status: 'available' },
        { id: 4, name: '中秋特惠券', amount: 80, minAmount: 800, validTime: '2026.09.30到期', status: 'used' },
        { id: 5, name: '国庆特惠券', amount: 120, minAmount: 1200, validTime: '2026.08.31到期', status: 'expired' }
      ];
      tt.setStorageSync('coupons', coupons);
    }
    this.setData({ coupons: coupons });
    this.filterCoupons();
    console.log('加载优惠券，共' + coupons.length + '张');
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

  // 使用优惠券
  useCoupon(e) {
    var id = e.currentTarget.dataset.id;
    var coupon = this.data.coupons.find(function(c) { return c.id == id; });
    if (coupon && coupon.status === 'available') {
      tt.showModal({
        title: '使用优惠券',
        content: '确定要使用"' + coupon.name + '"吗？\n\n优惠金额：¥' + coupon.amount + '\n使用条件：满' + coupon.minAmount + '可用',
        success: function(res) {
          if (res.confirm) {
            tt.switchTab({ url: '/pages/products/products' });
          }
        }
      });
    }
  }
});
