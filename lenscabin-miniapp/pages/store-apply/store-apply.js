// pages/store-apply/store-apply.js
// 顾客端「申请开工厂直营眼镜店」
// 规格（2026-11-30 老板确认）：
//   1) 只填姓名 + 手机号，提交即建档，免审批；
//   2) 必须有知遇会员资格（后端按手机号 → lc_user → lc_fission_member 校验）；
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
    // 专属管家微信二维码：开通后店主扫码加管家领登录密码（图片传到服务器 uploads/cs/butler-qr.png）
    butlerQr: 'https://lenscabin.com/uploads/cs/butler-qr.png'
  },

  onLoad() {
    var u = wx.getStorageSync('userInfo') || {};
    var phone = u && u.phone ? String(u.phone) : '';
    var name = u && (u.name || u.nickname) ? String(u.name || u.nickname) : '';
    this.setData({ phone: phone, realName: name });
    this.gateCheck();
  },

  // 2026-12-03：开店仅对知遇会员开放。非会员（含分享卡片直接落地）只看空态，不给表单
  gateCheck() {
    var that = this;
    var token = wx.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    if (!token) { this.setData({ mode: 'denied', denyReason: 'login' }); return; }
    wx.request({
      url: app.globalData.apiBase + '/member/stats',
      header: { Authorization: 'Bearer ' + token },
      success(res) {
        var d = res.data || {};
        if (!d.success) { that.setData({ mode: 'denied', denyReason: 'login' }); return; }
        if (!d.fissionMember) { that.setData({ mode: 'denied', denyReason: 'member' }); return; }
        that.setData({ mode: 'form', isMember: true });
        // 已有申请记录的直接进待开通 / 已开通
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

  // 手机号填完即查一次会员资格，让「已具备 / 需先开通」显示准确
  onPhoneBlur(e) {
    this.checkQualify();
  },

  // 2026-12-03：资格与进度都按登录态查，不再用手机号当身份
  checkQualify() {
    var that = this;
    var token = wx.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    if (!token) return;
    wx.request({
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

  // 查询申请状态；没有记录时静默留在表单
  loadStatus() {
    var that = this;
    var token = wx.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    if (!token) return;
    wx.request({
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

  // 把后端返回的申请数据映射到页面状态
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
    var token = wx.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    wx.request({
      url: SITE + '/api/store/apply',
      method: 'POST',
      header: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + token },
      data: { realName: name },
      success(res) {
        var d = res.data || {};
        if (d.success && d.data) {
          that.fill(d.data);
          wx.showToast({ title: d.message || '提交成功', icon: 'none' });
          return;
        }
        var msg = d.message || '提交失败，请稍后重试';
        that.setData({ errMsg: msg });
        if (msg.indexOf('知遇会员') >= 0) {
          that.askZhiyu();
        } else {
          wx.showToast({ title: msg, icon: 'none', duration: 2500 });
        }
      },
      fail() {
        that.setData({ errMsg: '网络异常，请稍后重试' });
        wx.showToast({ title: '网络异常，请稍后重试', icon: 'none' });
      },
      complete() {
        that.setData({ submitting: false });
      }
    });
  },

  // 没有会员资格：引导去知遇会员页
  askZhiyu() {
    wx.showModal({
      title: '还不是知遇会员',
      content: '开工厂直营店仅对知遇会员开放，开通会员后再来提交即可。',
      confirmText: '去了解',
      cancelText: '稍后再说',
      success(res) {
        if (res.confirm) wx.navigateTo({ url: '/pages/zhiyu-promo/zhiyu-promo' });
      }
    });
  },

  goZhiyu() {
    wx.navigateTo({ url: '/pages/zhiyu-promo/zhiyu-promo' });
  },

  goLogin() {
    wx.navigateTo({ url: '/pages/login/login' });
  },

  refresh() {
    var that = this;
    var token = wx.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    if (!token) return;
    wx.showLoading({ title: '刷新中', mask: true });
    wx.request({
      url: SITE + '/api/store/apply/status',
      method: 'GET',
      header: { Authorization: 'Bearer ' + token },
      success(res) {
        var d = res.data || {};
        if (d.success && d.data) {
          that.fill(d.data);
          if (d.data.status === 'OPENED') wx.showToast({ title: '工厂店已开通', icon: 'success' });
          else wx.showToast({ title: '还在开通中', icon: 'none' });
        } else {
          wx.showToast({ title: '暂时没有查到记录', icon: 'none' });
        }
      },
      fail() {
        wx.showToast({ title: '网络异常', icon: 'none' });
      },
      complete() {
        wx.hideLoading();
      }
    });
  },

  copyAccount() {
    // 2026-12-03：只复制账号，登录密码由专属管家人工发给店主，小程序里不再出现密码
    var txt = '工厂店账号：' + this.data.username;
    wx.setClipboardData({
      data: txt,
      success() { wx.showToast({ title: '已复制', icon: 'success' }); }
    });
  },

  previewQr() {
    if (!this.data.qrcodeUrl) return;
    wx.previewImage({ urls: [this.data.qrcodeUrl], current: this.data.qrcodeUrl });
  },

  previewButler() {
    var u = this.data.butlerQr;
    if (!u) return;
    wx.previewImage({ urls: [u], current: u });
  },

  onShareAppMessage() {
    return {
      title: '在 LensCabin 开一家自己的眼镜店',
      path: '/pages/store-apply/store-apply'
    };
  }
});
