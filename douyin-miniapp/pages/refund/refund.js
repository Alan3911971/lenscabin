// pages/refund/refund.js — 我的售后/退费（对接后台 /aftersale/list）
var app = getApp();

Page({
  data: {
    activeTab: 'all',
    refunds: [],
    filteredRefunds: [],
    loaded: false,
    phone: ''
  },

  onLoad() {
    this.loadRefunds();
  },

  onShow() {
    this.loadRefunds();
  },

  // 加载退款列表（后台真实数据）
  loadRefunds() {
    var that = this;
    var phone = tt.getStorageSync('phone') || '';
    var userInfo = tt.getStorageSync('userInfo') || {};
    if (!phone && userInfo && userInfo.phone) phone = userInfo.phone;
    if (!phone) {
      this.setData({ refunds: [], filteredRefunds: [], loaded: true });
      return;
    }
    this.setData({ phone: phone });
    tt.request({
      url: app.globalData.apiBase + '/aftersale/list?phone=' + phone + '&storeId=' + (app.globalData.storeId || 1),
      success: function(res) {
        var d = res.data || {};
        var refunds = d.refunds || [];
        // 转换为展示结构
        var rows = refunds.map(function(r) {
          var typeName = (r.refundType === 'EXCHANGE') ? '换货' : '退货退款';
          return {
            id: r.id,
            refundNo: r.orderNo || ('RF' + r.id),
            status: r.status,
            statusText: that.getStatusText(r.status),
            rejectReason: r.rejectReason || '',
            type: r.refundType,
            typeName: typeName,
            reason: r.reason || '',
            amount: r.refundAmount || 0,
            time: (r.createdAt || '').replace('T', ' ').substring(0, 16)
          };
        });
        that.setData({ refunds: rows, loaded: true });
        that.filterRefunds();
      },
      fail: function() {
        that.setData({ refunds: [], filteredRefunds: [], loaded: true });
      }
    });
  },

  // 申请退款入口：跳转订单列表选择订单
  goApply() {
    tt.navigateTo({ url: '/pages/orders/orders' });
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
    var that = this;
    if (tab === 'all') {
      this.setData({ filteredRefunds: refunds });
    } else {
      var filtered = refunds.filter(function(r) {
        if (tab === 'pending') return r.status === 'SUBMITTED' || r.status === 'RETURN_SHIPPED';
        if (tab === 'approved') return r.status === 'APPROVED' || r.status === 'COMPLETED';
        if (tab === 'rejected') return r.status === 'REJECTED';
        return true;
      });
      this.setData({ filteredRefunds: filtered });
    }
  },

  // 获取状态文本
  getStatusText(status) {
    var map = {
      'SUBMITTED': '审核中',
      'APPROVED': '已通过',
      'REJECTED': '已拒绝',
      'RETURN_SHIPPED': '退货在途',
      'COMPLETED': '已完成'
    };
    return map[status] || status || '';
  },

  // 查看详情（状态/原因/拒绝原因）
  viewDetail(e) {
    var id = e.currentTarget.dataset.id;
    var that = this;
    var item = null;
    for (var i = 0; i < this.data.refunds.length; i++) {
      if (this.data.refunds[i].id === id) { item = this.data.refunds[i]; break; }
    }
    if (!item) return;
    var content = '申请单号：' + item.refundNo + '\n类型：' + item.typeName + '\n金额：¥' + item.amount + '\n状态：' + item.statusText + '\n原因：' + (item.reason || '无');
    if (item.rejectReason) content += '\n拒绝原因：' + item.rejectReason;
    tt.showModal({
      title: '售后详情',
      content: content,
      showCancel: false,
      confirmText: '知道了'
    });
  },

  // 联系客服
  contactService() {
    tt.showModal({
      title: '联系客服',
      content: '客服电话：400-888-8888\n\n工作时间：9:00 - 21:00',
      showCancel: false
    });
  }
});
