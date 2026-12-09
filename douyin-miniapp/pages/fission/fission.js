// pages/fission/fission.js — 297知遇会员（抖音端 · 对齐微信 2026-12-01 版）
var app = getApp();

// 提现状态 → 中文
var STATUS_TEXT = {
  PENDING: '待审核',
  WAIT_USER_CONFIRM: '待确认收款',
  ACCEPTED: '转账受理中',
  PROCESSING: '处理中',
  SUCCESS: '已到账',
  PAID: '已到账',
  FAIL: '转账失败',
  CANCELLED: '已取消',
  REJECTED: '已驳回'
};

// 297.00 → "297"，297.50 → "297.50"
function fmtPrice(v) {
  var n = Number(v);
  if (!n) return '0';
  return (Math.round(n * 100) % 100 === 0) ? String(Math.round(n)) : n.toFixed(2);
}

Page({
  data: {
    plan: null,
    planPrice: '297',
    member: null,
    teams: [],
    rewards: [],
    withdraws: [],
    directList: [],
    detail: '',
    detailTitle: '',
    loading: true,
    joined: false,
    denyType: '',
    denyMsg: '',
    ownerLoggedIn: false,
    ownerUser: '',
    ownerPwd: '',
    ownerErr: '',
    ownerLoading: false,
    _recheckArmed: false
  },

  onLoad() {
    var that = this;
    try { that.setData({ ownerLoggedIn: !!tt.getStorageSync('lc_admin_token') }); } catch (e) {}
    that.checkAccess();
  },

  // 跳去登录后回来要重新校验，否则停在拦截层
  onHide() {
    if (!this.data.joined) this.setData({ _recheckArmed: true });
  },

  onShow() {
    var that = this;
    if (!that.data._recheckArmed || that.data.joined) return;
    that.setData({ _recheckArmed: false });
    that.checkAccess();
  },

  checkAccess() {
    var that = this;
    app.checkFissionAccess(
      function (member, plan) {
        that.setData({ member: member, joined: true, plan: plan || that.data.plan, _recheckArmed: false, denyType: '' });
        that.startLoad();
      },
      function (deny) {
        that.setData({ loading: false, denyType: deny.type, denyMsg: deny.error || '' });
      }
    );
  },

  // 任一环节挂起都会一直转圈，8 秒兜底放行页面
  startLoad() {
    var that = this;
    that.setData({ loading: true, denyType: '', denyMsg: '' });
    clearTimeout(that._loadTimer);
    that._loadTimer = setTimeout(function () {
      if (that.data.loading) {
        that.setData({ loading: false });
        tt.showToast({ title: '加载超时，请下拉重试', icon: 'none' });
      }
    }, 8000);
    that.loadAll();
  },

  goLogin() {
    tt.navigateTo({ url: '/pages/login/login', fail: function () { tt.reLaunch({ url: '/pages/index/index' }); } });
  },

  goBack() {
    tt.navigateBack({ fail: function () { tt.reLaunch({ url: '/pages/index/index' }); } });
  },

  goOwnerAdmin() {
    var token = '';
    try { token = tt.getStorageSync('lc_admin_token') || ''; } catch (e) { token = ''; }
    tt.navigateTo({
      url: token ? '/pages/store-admin/home/index' : '/pages/store-admin/login/index',
      fail: function () { tt.navigateTo({ url: '/pages/store-admin/login/index' }); }
    });
  },

  onOwnerUser(e) { this.setData({ ownerUser: (e.detail.value || ''), ownerErr: '' }); },
  onOwnerPwd(e) { this.setData({ ownerPwd: (e.detail.value || ''), ownerErr: '' }); },

  doOwnerLogin() {
    var that = this;
    var u = (that.data.ownerUser || '').trim();
    var p = that.data.ownerPwd || '';
    if (!u) { that.setData({ ownerErr: '请输入门店账号' }); return; }
    if (!p) { that.setData({ ownerErr: '请输入密码' }); return; }
    if (that.data.ownerLoading) return;
    that.setData({ ownerLoading: true, ownerErr: '' });
    tt.request({
      url: 'https://lenscabin.com/merchant/api/app/login',
      method: 'POST',
      header: { 'Content-Type': 'application/json' },
      data: { username: u, password: p },
      success: function (res) {
        var d = res.data || {};
        if (!d.success || !d.token) {
          that.setData({ ownerLoading: false, ownerErr: d.error || '账号或密码不对' });
          return;
        }
        try {
          tt.setStorageSync('lc_admin_token', d.token);
          tt.setStorageSync('lc_admin_profile', {
            realName: d.realName || '',
            role: d.role || '',
            storeId: d.storeId || null,
            staffId: d.staffId || null,
            guideProfileId: d.guideProfileId === undefined ? null : d.guideProfileId
          });
        } catch (e) { /* 存不下不影响本次登录 */ }
        that.setData({ ownerLoading: false, ownerLoggedIn: true, ownerPwd: '' });
        tt.navigateTo({
          url: '/pages/store-admin/home/index',
          fail: function () { tt.showToast({ title: '后台页打不开', icon: 'none' }); }
        });
      },
      fail: function () {
        that.setData({ ownerLoading: false, ownerErr: '网络不通，检查一下再试' });
      }
    });
  },

  authHeader() {
    var token = tt.getStorageSync('token') || '';
    return { Authorization: token ? 'Bearer ' + token : token };
  },

  loadAll() {
    var that = this;
    tt.request({
      url: app.globalData.apiBase + '/fission/plans?storeId=' + (app.globalData.storeId || 1),
      success: function (res) {
        var d = res.data || {};
        var plans = d.plans || [];
        if (plans.length > 0) {
          var pp = fmtPrice(plans[0].price);
          if (pp !== '0') {
            that.setData({ plan: plans[0], planPrice: pp });
            try { tt.setNavigationBarTitle({ title: pp + '知遇会员' }); } catch (e) {}
          }
        }
        that.loadMember();
      },
      fail: function () { that.loadMember(); }
    });
  },

  loadMember() {
    var that = this;
    var planId = this.data.plan ? this.data.plan.id : 1;
    tt.request({
      url: app.globalData.apiBase + '/fission/my?planId=' + planId,
      header: this.authHeader(),
      success: function (res) {
        var d = res.data || {};
        if (d.success && d.member) {
          that.setData({ member: d.member, joined: true });
        }
        that.loadTeams();
      },
      fail: function () { that.loadTeams(); }
    });
  },

  loadTeams() {
    var that = this;
    tt.request({
      url: app.globalData.apiBase + '/fission/teams',
      header: this.authHeader(),
      success: function (res) {
        var d = res.data || {};
        that.setData({ teams: (d.teams || []).length ? d.teams : [] });
        that.loadRewards();
      },
      fail: function () { that.loadRewards(); }
    });
  },

  loadRewards() {
    var that = this;
    tt.request({
      url: app.globalData.apiBase + '/fission/rewards',
      header: this.authHeader(),
      success: function (res) {
        var d = res.data || {};
        that.setData({ rewards: d.rewards || [] });
        that.loadWithdraws();
      },
      fail: function () { that.loadWithdraws(); }
    });
  },

  loadWithdraws() {
    var that = this;
    tt.request({
      url: app.globalData.apiBase + '/fission/withdraws',
      header: this.authHeader(),
      success: function (res) {
        var d = res.data || {};
        var list = d.withdraws || [];
        for (var i = 0; i < list.length; i++) {
          list[i].statusName = STATUS_TEXT[list[i].status] || list[i].status || '处理中';
        }
        clearTimeout(that._loadTimer);
        that.setData({ withdraws: list, loading: false });
      },
      fail: function () {
        clearTimeout(that._loadTimer);
        that.setData({ loading: false });
      }
    });
  },

  // 跳独立推广码页（抖音端已是完整版）
  goZhiyuPromo() {
    tt.navigateTo({ url: '/pages/zhiyu-promo/zhiyu-promo', fail: function () { tt.showToast({ title: '页面打不开', icon: 'none' }); } });
  },

  // 迷你卡点击：展开/收起明细
  toggleDetail(e) {
    var key = e.currentTarget.dataset.key || '';
    if (!key || this.data.detail === key) {
      this.setData({ detail: '', detailTitle: '' });
      return;
    }
    var titles = { groups: '成团进度 · 团队明细', bonus: '累计收益 · 奖励明细', dividend: '直推分红 · 直推明细' };
    var patch = { detail: key, detailTitle: titles[key] || '' };
    if (key === 'dividend') {
      var teams = this.data.teams || [];
      patch.directList = teams.filter(function (t) {
        return (t.levelName || '').indexOf('直推') >= 0;
      });
    }
    this.setData(patch);
  },

  // 手续费 1.3%：实际到账 = 申请额 × 98.7%
  calcWithdraw(amount) {
    var amt = Number(amount) || 0;
    var fee = Math.round(amt * 0.013 * 100) / 100;
    var actual = Math.round((amt - fee) * 100) / 100;
    return { amount: amt, fee: fee, actual: actual };
  },

  applyWithdraw() {
    var that = this;
    var member = this.data.member;
    if (!member) return;
    var balance = Number(member.balance) || 0;
    if (balance < 100) {
      tt.showToast({ title: '余额满100元可提现', icon: 'none' });
      return;
    }
    // 后端规则：实付 ≥2000 元必须带收款人真实姓名；抖音端暂无实名输入，先提示走客服
    if (balance >= 2000) {
      tt.showModal({
        title: '大额提现需实名',
        content: '单笔 ≥2000 元需先提交收款人真实姓名，请联系门店客服登记后提现。',
        showCancel: false,
        confirmText: '知道了'
      });
      return;
    }
    var calc = this.calcWithdraw(balance);
    tt.showModal({
      title: '申请提现',
      content: '申请金额：¥' + calc.amount.toFixed(2)
        + '\n手续费 1.3%：-¥' + calc.fee.toFixed(2)
        + '\n实际到账：¥' + calc.actual.toFixed(2)
        + '\n（提交后由商家审核打款）',
      success: function (res) {
        if (res.confirm) that.submitWithdraw(calc.amount);
      }
    });
  },

  submitWithdraw(amount) {
    var that = this;
    tt.showLoading({ title: '提交中...', mask: true });
    tt.request({
      url: app.globalData.apiBase + '/fission/withdraw',
      method: 'POST',
      header: that.authHeader(),
      data: {
        planId: that.data.plan ? that.data.plan.id : 1,
        storeId: app.globalData.storeId || 1,
        amount: amount,
        payMethod: 'WECHAT',
        realName: ''
      },
      success: function (r) {
        tt.hideLoading();
        var d = r.data || {};
        if (d.success) {
          tt.showToast({ title: '已提交，等待商家审核', icon: 'success' });
          that.loadAll();
        } else {
          tt.showToast({ title: (d.error || '提现失败'), icon: 'none' });
        }
      },
      fail: function () {
        tt.hideLoading();
        tt.showToast({ title: '网络异常', icon: 'none' });
      }
    });
  },

  // 入会说明
  goJoin() {
    var p = this.data.planPrice || '297';
    tt.showModal({
      title: '入会说明',
      content: p + '知遇会员：购买' + p + '元活动商品即可入会。\n\n请先在首页/商品页选择「知遇会员」活动商品下单支付，支付成功后自动开通会员资格。',
      showCancel: false,
      confirmText: '知道了'
    });
  },

  onShareAppMessage() {
    return {
      title: 'LensCabin 知遇会员 - 2人回本·7人成团·9人解锁分红',
      path: '/pages/fission/fission'
    };
  }
});