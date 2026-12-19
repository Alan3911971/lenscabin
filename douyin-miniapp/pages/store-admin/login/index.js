// pages/store-admin/login/index.js
// 店主后台登录：走与店员 App 同一套接口 /merchant/api/app/login（账号 + 密码），
// 不占用顾客的微信授权登录态，token 单独存 lc_admin_token，互不覆盖。
var app = getApp();

var API = 'https://lenscabin.com/merchant/api/app';

Page({
  data: {
    username: '',
    password: '',
    loading: false,
    err: ''
  },

  onLoad() {
    // 已登录且 token 未过期就直接进后台，避免每次都要重输
    var token = '';
    try { token = tt.getStorageSync('lc_admin_token') || ''; } catch (e) { token = ''; }
    if (token && !this.isExpired(token)) {
      tt.redirectTo({ url: '/pages/store-admin/home/index' });
    }
  },

  // JWT 载荷是 base64url，取 exp 判断是否过期（本地判断，失败只当未过期）
  isExpired(token) {
    try {
      var b64 = String(token).split('.')[0].replace(/-/g, '+').replace(/_/g, '/');
      while (b64.length % 4) b64 += '=';
      var obj = JSON.parse(this.b64decode(b64));
      if (!obj || !obj.exp) return false;
      return Date.now() > Number(obj.exp);
    } catch (e) {
      return false;
    }
  },

  b64decode(s) {
    // 小程序没有 atob，这里用 wx 能力解码；失败直接抛给上层按未过期处理
    var chars = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/=';
    var str = String(s).replace(/=+$/, '');
    var out = '';
    var bc = 0, bs = 0;
    for (var i = 0; i < str.length; i++) {
      var c = chars.indexOf(str.charAt(i));
      if (c === -1) continue;
      bs = bc % 4 ? bs * 64 + c : c;
      if (bc++ % 4) out += String.fromCharCode(255 & (bs >> ((-2 * bc) & 6)));
    }
    return decodeURIComponent(escape(out));
  },

  onUser(e) { this.setData({ username: e.detail.value, err: '' }); },
  onPwd(e) { this.setData({ password: e.detail.value, err: '' }); },

  submit() {
    var u = (this.data.username || '').trim();
    var p = this.data.password || '';
    if (!u) { this.setData({ err: '请输入账号' }); return; }
    if (!p) { this.setData({ err: '请输入密码' }); return; }
    if (this.data.loading) return;

    var that = this;
    this.setData({ loading: true, err: '' });
    tt.request({
      url: API + '/login',
      method: 'POST',
      header: { 'Content-Type': 'application/json' },
      data: { username: u, password: p },
      success(res) {
        var d = res.data || {};
        if (!d.success || !d.token) {
          that.setData({ loading: false, err: d.error || '账号或密码不对' });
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
        } catch (e) { /* 本地存不下不影响本次登录 */ }
        that.setData({ loading: false, password: '' });
        if (d.mustChangePassword) {
          tt.showModal({
            title: '需要改密码',
            content: '这个账号还在用初始密码，建议到店员 App 里改掉。',
            showCancel: false,
            success() { tt.redirectTo({ url: '/pages/store-admin/home/index' }); }
          });
          return;
        }
        tt.redirectTo({ url: '/pages/store-admin/home/index' });
      },
      fail() {
        that.setData({ loading: false, err: '网络不通，检查一下再试' });
      }
    });
  },

  goCustomer() {
    tt.switchTab({ url: '/pages/user/user' });
  }
});
