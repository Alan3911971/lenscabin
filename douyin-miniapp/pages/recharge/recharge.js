// pages/recharge/recharge.js
Page({
  data: {
    quota: 12,
    selectedPackage: 2,
    customCount: '',
    totalPrice: '39.9',
    packages: [
      { id: 1, count: 10, price: '9.9', unit: '0.99', tag: '' },
      { id: 2, count: 50, price: '39.9', unit: '0.80', tag: '热门' },
      { id: 3, count: 100, price: '69.9', unit: '0.70', tag: '推荐' },
      { id: 4, count: 500, price: '299', unit: '0.60', tag: '超值' }
    ]
  },

  onLoad() {
    this.loadQuota();
  },

  onShow() {
    this.loadQuota();
  },

  // 加载试戴次数
  loadQuota() {
    var quota = tt.getStorageSync('tryonQuota');
    if (!quota && quota !== 0) {
      quota = 12;
      tt.setStorageSync('tryonQuota', quota);
    }
    this.setData({ quota: quota });
    console.log('加载试戴次数：' + quota);
  },

  // 选择套餐
  selectPackage(e) {
    var id = e.currentTarget.dataset.id;
    var pkg = this.data.packages.find(function(p) { return p.id == id; });
    this.setData({
      selectedPackage: id,
      customCount: '',
      totalPrice: pkg.price
    });
  },

  // 自定义次数输入
  onCustomInput(e) {
    var count = parseInt(e.detail.value) || 0;
    var price = (count * 0.99).toFixed(2);
    this.setData({
      customCount: e.detail.value,
      selectedPackage: null,
      totalPrice: price
    });
  },

  // 立即充值
  doRecharge() {
    var that = this;
    var count = 0;
    if (this.data.selectedPackage) {
      var pkg = this.data.packages.find(function(p) { return p.id == this.data.selectedPackage; }, this);
      count = pkg ? pkg.count : 0;
    } else if (this.data.customCount) {
      count = parseInt(this.data.customCount) || 0;
    }

    if (count <= 0) {
      tt.showToast({ title: '请选择充值套餐', icon: 'none' });
      return;
    }

    tt.showModal({
      title: '确认充值',
      content: '充值套餐：' + count + '次\n充值金额：¥' + this.data.totalPrice + '\n\n确认支付？',
      success: function(res) {
        if (res.confirm) {
          // 模拟支付成功
          var newQuota = that.data.quota + count;
          tt.setStorageSync('tryonQuota', newQuota);
          that.setData({ quota: newQuota });
          tt.showToast({ title: '充值成功', icon: 'success' });
          console.log('充值成功，新增' + count + '次，当前余额：' + newQuota);
        }
      }
    });
  }
});
