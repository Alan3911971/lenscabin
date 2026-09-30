// pages/fission/fission.js — 297知遇会员（裂变）
var app = getApp();

Page({
  data: {
    plan: null,
    member: null,        // 我的知遇会员（未入会时为 null）
    teams: [],
    rewards: [],
    withdraws: [],
    loading: true,
    joined: false
  },

  onLoad() {
    this.loadAll();
  },

  authHeader() {
    var token = tt.getStorageSync('token') || '';
    return { Authorization: token ? 'Bearer ' + token : token };
  },

  loadAll() {
    var that = this;
    // 活动信息（无需登录）
    tt.request({
      url: app.globalData.apiBase + '/fission/plans?storeId=' + (app.globalData.storeId || 1),
      success: function(res) {
        var d = res.data || {};
        var plans = d.plans || [];
        if (plans.length > 0) {
          that.setData({ plan: plans[0] });
        }
        that.loadMember();
      },
      fail: function() { that.loadMember(); }
    });
  },

  loadMember() {
    var that = this;
    var planId = this.data.plan ? this.data.plan.id : 1;
    // 我的知遇会员
    tt.request({
      url: app.globalData.apiBase + '/fission/my?planId=' + planId,
      header: this.authHeader(),
      success: function(res) {
        var d = res.data || {};
        if (d.success && d.member) {
          that.setData({ member: d.member, joined: true });
        }
        that.loadTeams();
      },
      fail: function() { that.loadTeams(); }
    });
  },

  loadTeams() {
    var that = this;
    tt.request({
      url: app.globalData.apiBase + '/fission/teams',
      header: this.authHeader(),
      success: function(res) {
        var d = res.data || {};
        that.setData({ teams: (d.teams || []).length ? d.teams : [] });
        that.loadRewards();
      },
      fail: function() { that.loadRewards(); }
    });
  },

  loadRewards() {
    var that = this;
    tt.request({
      url: app.globalData.apiBase + '/fission/rewards',
      header: this.authHeader(),
      success: function(res) {
        var d = res.data || {};
        that.setData({ rewards: d.rewards || [] });
        that.loadWithdraws();
      },
      fail: function() { that.loadWithdraws(); }
    });
  },

  loadWithdraws() {
    var that = this;
    tt.request({
      url: app.globalData.apiBase + '/fission/withdraws',
      header: this.authHeader(),
      success: function(res) {
        var d = res.data || {};
        that.setData({ withdraws: d.withdraws || [], loading: false });
      },
      fail: function() { that.setData({ loading: false }); }
    });
  },

  // 立即入会（通过活动商品下单后自动入会；此处引导联系客服）
  goJoin() {
    tt.showModal({
      title: '入会说明',
      content: '297知遇会员：购买297元活动商品即可入会。\n\n请先在首页/商品页选择「知遇会员」活动商品下单支付，支付成功后自动开通会员资格。',
      showCancel: false,
      confirmText: '知道了'
    });
  },

  // 申请提现
  applyWithdraw() {
    var that = this;
    var member = this.data.member;
    if (!member) return;
    var balance = member.balance || 0;
    if (balance < 100) {
      tt.showToast({ title: '余额满100元可提现', icon: 'none' });
      return;
    }
    tt.showModal({
      title: '申请提现',
      content: '可提现余额：¥' + balance + '\n确认申请提现？（将转至微信零钱）',
      success: function(res) {
        if (res.confirm) {
          tt.request({
            url: app.globalData.apiBase + '/fission/withdraw',
            method: 'POST',
            header: that.authHeader(),
            data: { planId: that.data.plan ? that.data.plan.id : 1, storeId: app.globalData.storeId || 1, amount: balance, payMethod: 'WECHAT' },
            success: function(r) {
              var d = r.data || {};
              if (d.success) {
                tt.showToast({ title: '提现申请已提交', icon: 'success' });
                that.loadAll();
              } else {
                tt.showToast({ title: (d.error || '提现失败'), icon: 'none' });
              }
            },
            fail: function() { tt.showToast({ title: '网络异常', icon: 'none' }); }
          });
        }
      }
    });
  },

  onShareAppMessage() {
    return {
      title: 'LensCabin 297知遇会员 - 2人回本·7人成团·9人解锁分红',
      path: '/pages/fission/fission'
    };
  }
});
