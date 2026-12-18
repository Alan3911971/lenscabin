// pages/store-apply/store-apply.js（抖音端，逻辑与微信端 pages/store-apply 一致）
// 顾客端「申请开工厂直营眼镜店」：
//   1) 只填姓名 + 手机号，提交即建档，免审批；
//   2) 必须有知遇会员资格（后端按登录态校验）；
//   3) 开通由后台完成（分配编号、建店、发店主账号），这里只做提交、查状态、展示结果。
var app = getApp();
var SITE = 'https://lenscabin.com';
var PHONE_RE = /^1\d{10}$/;

Page({
  data: {
    mode: 'checking',    // checking 校验资格 / form 填表 / pending 待开通 / opened 已开通 / denied 非会员
    denyReason: '',      // login 未登录 / member 非知遇会员 / net 网络异常
    realName: '',
    phone: '',
    isMember: false,
    submitting: false,
    errMsg: '',
    storeCode: '',
    username: '',
    password: '',
    qrcodeUrl: '',
    butlerQr: 'https://lenscabin.com/uploads/cs/butler-qr.png'
  },

  onLoad() {
    var u = tt.getStorageSync('userInfo') || {};
    var phone = u && u.phone ? String(u.phone) : '';
    var name = u && (u.name || u.nickname) ? String(u.name || u.nickname) : '';
    this.setData({ phone: phone, realName: name });
    this.gateCheck();
  },

  // 开店仅对知遇会员开放；非会员只看空态，不给表单
  gateCheck() {
    var that = this;
    var token = tt.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    if (!token) { this.setData({ mode: 'denied', denyReason: 'login' }); return; }
    tt.request({
      url: app.globalData.apiBase + '/member/stats',
      header: { Authorization: 'Bearer ' + token },
      success(res) {
        var d = res.data || {};
        if (!d.success) { that.setData({ mode: 'denied', denyReason: 'login' }); return; }
        if (!d.fissionMember) { that.setData({ mode: 'denied', denyReason: 'member' }); return; }
        that.setData({ mode: 'form', isMember: true });
        that.loadStatus();
      },
      fail() { that.setData({ mode: 'denied', denyReason: 'net' }); }
    });
  },

  onNameInput(e) {
    this.setData({ realName: e.detail.value, errMsg: '' });
  },

  onPhoneInput(e) {
    this.setData({ phone: e.detail.value, errMsg: '' });
  },

  onPhoneBlur() {
    this.checkQualify();
  },

  checkQualify() {
    var that = this;
    var token = tt.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    if (!token) return;
    tt.request({
      url: SITE + '/api/store/apply/qualify',
      method: 'GET',
      header: { Authorization: 'Bearer ' + token },
      success(res) {
        var d = res.data || {};
        if (d.success && d.data) that.setData({ isMember: d.data.isMember === true });
      },
      fail() { /* 资格失败不拦填表，提交时后端还会再校验 */ }
    });
  },

  loadStatus() {
    var that = this;
    var token = tt.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    if (!token) return;
    tt.request({
      url: SITE + '/api/store/apply/status',
      method: 'GET',
      header: { Authorization: 'Bearer ' + token },
      success(res) {
        var d = res.data || {};
        if (!d.success || !d.data) return;
        that.fill(d.data);
      },
      fail() { /* 查不到不影响填表 */ }
    });
  },

  fill(d) {
    var opened = d.status === 'OPENED';
    this.setData({
      mode: opened ? 'opened' : 'pending',
      realName: d.realName || this.data.realName,
      phone: this.data.phone,
      storeCode: d.storeCode || '',
      username: d.username || '',
      password: d.password || '',
      qrcodeUrl: d.qrcodeUrl || ''
    });
  },

  submit() {
    var that = this;
    var name = (this.data.realName || '').trim();
    var phone = (this.data.phone || '').trim();

    if (name.length < 2) {
      this.setData({ errMsg: '请填写真实姓名' });
      return;
    }
    if (!PHONE_RE.test(phone)) {
      this.setData({ errMsg: '请填写正确的 11 位手机号' });
      return;
    }
    if (this.data.submitting) return;

    this.setData({ submitting: true, errMsg: '' });
    var token = tt.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    tt.request({
      url: SITE + '/api/store/apply',
      method: 'POST',
      header: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + token },
      data: { realName: name },
      success(res) {
        var d = res.data || {};
        if (d.success && d.data) {
          that.fill(d.data);
          tt.showToast({ title: d.message || '提交成功', icon: 'none' });
          return;
        }
        var msg = d.message || '提交失败，请稍后重试';
        that.setData({ errMsg: msg });
        if (msg.indexOf('知遇会员') >= 0) that.askZhiyu();
        else tt.showToast({ title: msg, icon: 'none', duration: 2500 });
      },
      fail() {
        that.setData({ errMsg: '网络异常，请稍后重试' });
        tt.showToast({ title: '网络异常，请稍后重试', icon: 'none' });
      },
      complete() {
        that.setData({ submitting: false });
      }
    });
  },

  askZhiyu() {
    tt.showModal({
      title: '还不是知遇会员',
      content: '开工厂直营店仅对知遇会员开放，开通会员后再来提交即可。',
      confirmText: '去了解',
      cancelText: '稍后再说',
      success(res) {
        if (res.confirm) tt.navigateTo({ url: '/pages/zhiyu-promo/zhiyu-promo' });
      }
    });
  },

  goZhiyu() {
    tt.navigateTo({ url: '/pages/zhiyu-promo/zhiyu-promo' });
  },

  goLogin() {
    tt.navigateTo({ url: '/pages/login/login' });
  },

  refresh() {
    var that = this;
    var token = tt.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    if (!token) return;
    tt.showLoading({ title: '刷新中', mask: true });
    tt.request({
      url: SITE + '/api/store/apply/status',
      method: 'GET',
      header: { Authorization: 'Bearer ' + token },
      success(res) {
        var d = res.data || {};
        if (d.success && d.data) {
          that.fill(d.data);
          if (d.data.status === 'OPENED') tt.showToast({ title: '工厂店已开通', icon: 'success' });
          else tt.showToast({ title: '还在开通中', icon: 'none' });
        } else {
          tt.showToast({ title: '暂时没有查到记录', icon: 'none' });
        }
      },
      fail() {
        tt.showToast({ title: '网络异常', icon: 'none' });
      },
      complete() {
        tt.hideLoading();
      }
    });
  },

  copyAccount() {
    var txt = '工厂店账号：' + this.data.username;
    tt.setClipboardData({
      data: txt,
      success() { tt.showToast({ title: '已复制', icon: 'success' }); }
    });
  },

  previewQr() {
    if (!this.data.qrcodeUrl) return;
    tt.previewImage({ urls: [this.data.qrcodeUrl], current: this.data.qrcodeUrl });
  },

  previewButler() {
    var u = this.data.butlerQr;
    if (!u) return;
    tt.previewImage({ urls: [u], current: u });
  },

  onShareAppMessage() {
    return {
      title: '在 LensCabin 开一家自己的眼镜店',
      path: (app.sharePath ? app.sharePath('/pages/store-apply/store-apply') : '/pages/store-apply/store-apply')
    };
  }
});
