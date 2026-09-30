// pages/wallet-detail/wallet-detail.js
var app = getApp();

Page({
  data: {
    type: 'cash',       // cash=现金余额, bonus=奖励金, points=积分
    title: '现金余额',
    amount: '0.00',
    list: [],
    loading: true
  },

  onLoad(options) {
    var type = options.type || 'cash';
    var titles = { cash: '现金余额', bonus: '奖励金', points: '积分' };
    this.setData({ type: type, title: titles[type] || '现金余额' });
    this.loadData();
  },

  loadData() {
    var that = this;
    var openid = tt.getStorageSync('openid') || '';
    var storeId = app.globalData.storeId || 1;

    // 1. 余额汇总
    tt.request({
      url: app.globalData.apiBase + '/douyin/wallet?openid=' + openid + '&storeId=' + storeId,
      success: function(res) {
        var d = res.data || {};
        if (d.success) {
          var amount;
          if (that.data.type === 'cash') amount = d.cashBalance !== undefined ? d.cashBalance : '0.00';
          else if (that.data.type === 'bonus') amount = d.bonusBalance !== undefined ? d.bonusBalance : '0.00';
          else amount = d.points !== undefined ? d.points : 0;
          that.setData({ amount: amount });
        }
      }
    });

    // 2. 明细
    var token = tt.getStorageSync('token') || '';
    var authHeader = { Authorization: token ? 'Bearer ' + token : token };
    if (that.data.type === 'cash') {
      // 现金余额：提现记录
      tt.request({
        url: app.globalData.apiBase + '/fission/withdraws',
        header: authHeader,
        success: function(res) {
          var rows = [];
          if (res.data && res.data.success && res.data.withdraws) {
            res.data.withdraws.forEach(function(w) {
              rows.push({
                desc: (w.statusName || w.status || '提现') + (w.amount ? ' ¥' + w.amount : ''),
                time: w.createdAt || w.time || '',
                amount: -(w.amount || 0)
              });
            });
          }
          that.setData({ list: rows, loading: false });
        },
        fail: function() { that.setData({ loading: false }); }
      });
    } else if (that.data.type === 'bonus') {
      // 奖励金：奖励明细
      tt.request({
        url: app.globalData.apiBase + '/fission/rewards',
        header: authHeader,
        success: function(res) {
          var rows = [];
          if (res.data && res.data.success && res.data.rewards) {
            res.data.rewards.forEach(function(r) {
              rows.push({
                desc: r.reason || r.desc || '奖励',
                time: r.createdAt || r.time || '',
                amount: r.amount || 0
              });
            });
          }
          that.setData({ list: rows, loading: false });
        },
        fail: function() { that.setData({ loading: false }); }
      });
    } else {
      // 积分：暂无明细接口，展示空
      that.setData({ loading: false });
    }
  },

  // 充值（后端充值接口未上线，先引导联系客服）
  onRecharge() {
    tt.showModal({
      title: '充值',
      content: '余额充值功能即将上线，如需充值请联系客服。',
      showCancel: false,
      confirmText: '知道了'
    });
  },

  // 去积分商城
  goPoints() {
    tt.navigateTo({ url: '/pages/points/points' });
  }
});
