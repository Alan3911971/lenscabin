// pages/wx-auth/index.js
// 微信授权（独立二级页，2026-10-23 从 pages/scan-tryon 的弹窗迁出，流程与字段一律照原）
// 进入场景：扫码试戴页点「开始 AI 试戴」且未登录 → 带 gender/age/glassesType/promoterId 过来；
//           授权完成 → 沿用原 goToTryon 拼参数跳 /pages/tryon/tryon?autoStart=1。
// 与原来的差异只有两点（用户确认）：① 弹窗 → 整页；② 头像昵称自动带出，不再强制「请先选择头像/请先填写昵称」。
var app = getApp();

Page({
  data: {
    // 来自扫码试戴页的试戴参数（回跳时要带走）
    gender: '',
    age: '',
    glassesType: '',
    promoterId: null,

    // 两步：1=头像昵称，2=手机号
    authStep: 1,
    authAvatar: '',
    authNickname: '',
    authBusy: false,
    avatarReady: false, // 客户端是否已识别头像隐私 scope；false 时降级提示，避免点击无反应
    hasProfile: false   // 是否已自动带出微信头像/昵称（用于展示「微信头像 · 自动识别」）
  },

  onLoad: function (options) {
    this.setData({
      gender: options.gender || '',
      age: options.age || '',
      glassesType: options.glassesType || '',
      promoterId: options.promoterId || null
    });
    this.probeAvatarScope();
    this.prefillProfile();
  },

  /**
   * 探测客户端是否已加载《用户隐私保护指引》并识别头像 scope。
   * needAuthorization=true 时 open-type=chooseAvatar 会被微信静默拦截（不弹选择器也不报错），
   * 未就绪时按钮降级为提示入口。与 login / user 页口径一致（2026-10-18）。
   */
  probeAvatarScope: function () {
    var that = this;
    if (wx.getPrivacySetting) {
      wx.getPrivacySetting({
        success: function (res) {
          that.setData({ avatarReady: !res.needAuthorization });
        },
        fail: function () {
          that.setData({ avatarReady: false });
        }
      });
    } else {
      that.setData({ avatarReady: false });
    }
  },

  // 头像能力不可用时给明确反馈
  hintAvatarUnavailable: function () {
    wx.showModal({
      title: '暂无法选择头像',
      content: '当前微信客户端未加载到本小程序的《用户隐私保护指引》，请更新微信后重试，或先跳过头像继续。',
      showCancel: false,
      confirmText: '知道了'
    });
  },

  // 自动带出：本地已存的微信头像/昵称直接回填（用户不必重新选/填）
  prefillProfile: function () {
    var patch = {};
    var local = wx.getStorageSync('userInfo') || {};
    var g = (app.globalData && app.globalData.userInfo) || {};
    var avatar = local.avatar || local.avatarUrl || g.avatar || g.avatarUrl || '';
    var nick = local.nickname || local.nickName || g.nickname || g.nickName || '';
    if (avatar) patch.authAvatar = avatar;
    if (nick) patch.authNickname = nick;
    patch.hasProfile = !!(avatar || nick);
    this.setData(patch);
  },

  // 返回：页面栈只有 1 层时回首页（复用 app.js 的 backOrHome，避免「点了没反应」）
  goBack: function () {
    app.backOrHome('返回');
  },

  noop: function () {},

  // 第一步：选择/更换头像
  onAuthChooseAvatar: function (e) {
    var url = e.detail && e.detail.avatarUrl;
    if (url) { this.setData({ authAvatar: url }); return; }
    /* 2026-11-18：失败明确反馈（原先静默忽略，用户点了以为卡死）。
       最常见原因：MP 后台《用户隐私保护指引》未声明头像收集类型。 */
    var errMsg = (e.detail && e.detail.errMsg) || '';
    var scopeMissing = errMsg.indexOf('scope is not declared') >= 0
      || errMsg.indexOf('privacy') >= 0;
    wx.showToast({
      title: scopeMissing ? '头像授权暂不可用，可跳过头像' : '未能获取头像，可跳过头像',
      icon: 'none'
    });
  },

  // 第一步：昵称（input type="nickname" 会由微信自动填充）
  onAuthNickname: function (e) {
    this.setData({ authNickname: (e.detail && e.detail.value) || '' });
  },

  // 昵称失焦兜底：微信昵称自动填充可能不触发 input，blur 时同步最终值
  onAuthNicknameBlur: function (e) {
    var v = ((e.detail && e.detail.value) || '').trim();
    if (v) this.setData({ authNickname: v });
  },

  // 第一步 -> 第二步（不再强制头像/昵称；为空时给默认昵称，头像留空则跳过上传）
  goAuthStep2: function () {
    var nick = (this.data.authNickname || '').trim() || 'LensCabin会员';
    this.setData({ authStep: 2, authNickname: nick });
  },

  backAuthStep1: function () {
    this.setData({ authStep: 1 });
  },

  // 第二步：授权手机号 -> 完成登录（mini-login 携带 promoterId 绑定直推）
  onGetPhoneNumber: function (e) {
    var that = this;
    var phoneCode = e.detail && e.detail.code;
    if (!phoneCode) {
      wx.showToast({ title: '您已取消手机号授权', icon: 'none' });
      return;
    }
    if (this.data.authBusy) return;
    this.setData({ authBusy: true });
    wx.showLoading({ title: '登录中...', mask: true });

    var storeId = app.globalData.storeId || 1;
    var nickName = this.data.authNickname || 'LensCabin会员';
    var avatarPath = this.data.authAvatar;
    var promoterId = this.data.promoterId;

    wx.login({
      success: function (loginRes1) {
        if (!loginRes1.code) { that.failAuth('获取登录凭证失败'); return; }
        // mini-login 建账号，带昵称；扫码时带 promoterId
        var loginData = { code: loginRes1.code, storeId: storeId, nickName: nickName };
        if (promoterId) loginData.promoterId = promoterId;
        wx.request({
          url: app.globalData.apiBase + '/wechat/mini-login',
          method: 'POST',
          data: loginData,
          success: function (r1) {
            var d1 = r1.data || {};
            if (!d1.success) { that.failAuth(d1.error || '登录失败'); return; }
            var openid = d1.openid;
            // 有头像则上传，再绑定手机号
            if (avatarPath) {
              wx.uploadFile({
                url: app.globalData.apiBase + '/wechat/avatar-upload',
                filePath: avatarPath,
                name: 'file',
                formData: { openid: openid },
                success: function (upRes) {
                  var avatarUrl = '';
                  try {
                    var up = JSON.parse(upRes.data);
                    if (up.success) {
                      avatarUrl = up.avatar || (up.user && up.user.avatar) || '';
                    } else {
                      that.failAuth(up.error || '头像上传失败');
                      return;
                    }
                  } catch (err) {
                    that.failAuth('头像上传响应解析失败');
                    return;
                  }
                  that.bindPhone(phoneCode, openid, storeId, avatarUrl);
                },
                fail: function () { that.failAuth('头像上传失败，请重试'); }
              });
            } else {
              that.bindPhone(phoneCode, openid, storeId, '');
            }
          },
          fail: function () { that.failAuth('网络异常，请重试'); }
        });
      },
      fail: function () { that.failAuth('获取登录凭证失败'); }
    });
  },

  // 绑定手机号并拉取最终档案
  bindPhone: function (phoneCode, openid, storeId, avatarUrl) {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/wechat/mini-phone',
      method: 'POST',
      data: { code: phoneCode, openid: openid, storeId: storeId },
      success: function (rp) {
        var dp = rp.data || {};
        if (!dp.success) { that.failAuth(dp.error || '手机号绑定失败'); return; }
        wx.login({
          success: function (loginRes2) {
            wx.request({
              url: app.globalData.apiBase + '/wechat/mini-login',
              method: 'POST',
              data: { code: loginRes2.code, storeId: storeId },
              success: function (r2) {
                var d2 = r2.data || {};
                if (!d2.success) { that.failAuth(d2.error || '登录失败'); return; }
                var finalUser = d2.user || {};
                if (!finalUser.avatar) finalUser.avatar = avatarUrl;
                that.finishAuth(d2, finalUser);
              },
              fail: function () { that.failAuth('网络异常，请重试'); }
            });
          },
          fail: function () { that.failAuth('获取登录凭证失败'); }
        });
      },
      fail: function () { that.failAuth('网络异常，请重试'); }
    });
  },

  finishAuth: function (d, user) {
    var userId = d.userId;
    app.globalData.userInfo = user;
    app.globalData.openid = d.openid;
    app.globalData.userId = userId;
    // 2026-10-21 G3：token 只认后端签发（带签名），前端禁止自拼（规矩 108）
    app.globalData.token = d.token || '';
    app.globalData.storeId = d.storeId || app.globalData.storeId;

    wx.setStorageSync('userInfo', user);
    wx.setStorageSync('userId', userId);
    wx.setStorageSync('openid', d.openid);
    wx.setStorageSync('token', app.globalData.token);

    wx.hideLoading();
    this.setData({ authBusy: false });
    wx.showToast({ title: '登录成功', icon: 'success' });

    var that = this;
    // 有试戴参数（来自扫码试戴页）→ 继续进试戴；否则回上一页/首页
    setTimeout(function () {
      if (that.data.gender) that.goToTryon();
      else app.backOrHome('返回');
    }, 700);
  },

  failAuth: function (msg) {
    wx.hideLoading();
    this.setData({ authBusy: false });
    // 规矩 106：不用原生 wx.showModal 的「知道了」承担必须点到的交互，这里只展示错误信息，
    // 页面仍停留在第二步，用户可再次点击重试
    wx.showToast({ title: msg || '请稍后重试', icon: 'none', duration: 3000 });
  },

  // 跳转试戴页，携带选中参数并自动开始拍照（与 scan-tryon 的原 goToTryon 完全一致）
  goToTryon: function () {
    var url = '/pages/tryon/tryon?gender=' + this.data.gender
      + '&age=' + this.data.age
      + '&glassesType=' + this.data.glassesType
      + '&autoStart=1';
    wx.reLaunch({
      url: url,
      fail: function (e) { app.navFail('进入 AI 试戴', e); }
    });
  }
});
