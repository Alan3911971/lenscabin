// pages/refund/refund.js
Page({
  data: {
    activeTab: 'all',
    refunds: [],
    filteredRefunds: []
  },

  onLoad() {
    this.loadRefunds();
  },

  onShow() {
    this.loadRefunds();
  },

  // 加载退款列表
  loadRefunds() {
    var refunds = wx.getStorageSync('refunds');
    if (!refunds || refunds.length === 0) {
      // 默认退款记录
      refunds = [
        {
          id: 1,
          refundNo: 'RF202609150001',
          status: 'approved',
          productName: '竹节纹理复古眼镜',
          price: '1280',
          amount: '1280',
          reason: '不想要了',
          image: 'https://lenscabin.com/uploads/square_225.jpg'
        },
        {
          id: 2,
          refundNo: 'RF202609160001',
          status: 'pending',
          productName: '半框钢架眼镜',
          price: '1650',
          amount: '1650',
          reason: '尺寸不合适',
          image: 'https://lenscabin.com/uploads/half_mykita.jpg'
        }
      ];
      wx.setStorageSync('refunds', refunds);
    }
    this.setData({ refunds: refunds });
    this.filterRefunds();
    console.log('加载退款列表，共' + refunds.length + '条记录');
  },

  // 切换标签
  switchTab(e) {
    var tab = e.currentTarget.dataset.tab;
    this.setData({ activeTab: tab });
    this.filterRefunds();
  },

  // 筛选退款
  filterRefunds() {
    var tab = this.data.activeTab;
    var refunds = this.data.refunds;
    if (tab === 'all') {
      this.setData({ filteredRefunds: refunds });
    } else {
      var filtered = refunds.filter(function(r) { return r.status === tab; });
      this.setData({ filteredRefunds: filtered });
    }
  },

  // 获取状态文本
  getStatusText(status) {
    var map = {
      'pending': '处理中',
      'approved': '已通过',
      'rejected': '已拒绝'
    };
    return map[status] || status;
  },

  // 撤销申请
  cancelRefund(e) {
    var id = e.currentTarget.dataset.id;
    var that = this;
    wx.showModal({
      title: '确认撤销',
      content: '确定要撤销这个退款申请吗？',
      success: function(res) {
        if (res.confirm) {
          var refunds = that.data.refunds.filter(function(r) { return r.id != id; });
          wx.setStorageSync('refunds', refunds);
          that.setData({ refunds: refunds });
          that.filterRefunds();
          wx.showToast({ title: '已撤销', icon: 'success' });
        }
      }
    });
  },

  // 查看详情
  viewDetail(e) {
    var id = e.currentTarget.dataset.id;
    wx.showToast({ title: '查看详情功能开发中', icon: 'none' });
  },

  // 重新申请
  reapply(e) {
    var id = e.currentTarget.dataset.id;
    wx.showToast({ title: '重新申请功能开发中', icon: 'none' });
  },

  // 联系客服
  contactService() {
    wx.showModal({
      title: '联系客服',
      content: '客服电话：400-888-8888\n\n工作时间：9:00 - 21:00',
      showCancel: false
    });
  }
});
