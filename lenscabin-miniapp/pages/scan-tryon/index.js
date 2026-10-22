var app = getApp();
var shareCover = require('../../utils/share-cover.js');

Page({
  data: {
    // 推广会员ID（扫码锁定，用于绑定直推）
    promoterId: null,
    // 试戴参数（性别不默认，年龄段默认成人，眼镜类型默认近视）
    tryonParams: {
      gender: '',
      age: 'adult',
      glassesType: 'myopia'
    },
    genderOptions: [{ value: 'male', label: '男' }, { value: 'female', label: '女' }],
    ageOptions: [{ value: 'children', label: '儿童' }, { value: 'adult', label: '成人' }, { value: 'elder', label: '老人' }],
    typeOptions: [{ value: 'myopia', label: '近视镜' }, { value: 'sunglasses', label: '太阳镜' }, { value: 'swimming', label: '泳镜' }, { value: 'children', label: '儿童镜' }],
    // 登录授权弹窗
    showAuth: false,
    authStep: 1,
    authAvatar: '',
    authNickname: '',
    authBusy: false,
    avatarReady: false, // 客户端是否已识别头像隐私 scope；false 时降级提示，避免点击无反应
    loggedIn: false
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

  onLoad: function(options) {
    var promoterId = null;
    // 扫码进入：scene 形如 pt:123
    if (options.scene) {
      var scene = decodeURIComponent(options.scene);
      console.log('扫码试戴 scene:', scene);
      if (scene.indexOf('pt:') === 0) {
        var pid = scene.substring(3).trim();
        if (pid) promoterId = parseInt(pid, 10);
      }
    }
    // 也支持直接通过 query 传 promoterId
    if (!promoterId && options.promoterId) {
      promoterId = parseInt(options.promoterId, 10);
    }
    this.setData({ promoterId: promoterId || null });
    this.loadTryonOptions();
    this.probeAvatarScope();
    // 检查本地登录状态
    var user = wx.getStorageSync('userInfo');
    var token = wx.getStorageSync('token');
    if (user && token) {
      this.setData({ loggedIn: true, authNickname: user.nickname || '' });
    }
  },

  // 拉取后台试戴参数配置（性别/年龄段/眼镜类型）
  loadTryonOptions: function() {
    var that = this;
    var app = getApp();
    wx.request({
      url: app.globalData.apiBase + '/store/tryon-options?storeId=1',
      method: 'GET',
      success: function(res) {
        var data = res.data;
        if (!data || !data.success || !data.data) return;
        var d = data.data;
        var patch = {};
        if (d.gender && d.gender.length) patch.genderOptions = d.gender;
        if (d.age && d.age.length) patch.ageOptions = d.age;
        if (d.type && d.type.length) patch.typeOptions = d.type;
        if (Object.keys(patch).length) that.setData(patch);
      }
    });
  },

  // 设置参数
  setParam: function(e) {
    var param = e.currentTarget.dataset.param;
    var value = e.currentTarget.dataset.value;
    var p = this.data.tryonParams;
    p[param] = value;
    this.setData({ tryonParams: p });
  },

  // 点击「开始 AI 试戴」：已授权直接进入，未授权先弹窗授权
  startTryon: function() {
    if (!this.data.tryonParams.gender) {
      wx.showToast({ title: '请选择性别', icon: 'none' });
      return;
    }
    if (this.data.loggedIn) {
      this.goToTryon();
    } else {
      this.setData({ showAuth: true, authStep: 1 });
    }
  },

  closeAuth: function() {
    if (this.data.authBusy) return;
    this.setData({ showAuth: false });
  },

  noop: function() {},

  // 授权弹窗：选择头像
  onAuthChooseAvatar: function(e) {
    var url = e.detail.avatarUrl;
    if (url) this.setData({ authAvatar: url });
  },

  // 授权弹窗：填写昵称
  onAuthNickname: function(e) {
    this.setData({ authNickname: e.detail.value || '' });
  },

  // 第一步 -> 第二步
  // 昵称失焦兜底：微信昵称自动填充可能不触发 input，blur 时同步最终值
  onAuthNicknameBlur: function(e) {
    var v = (e.detail.value || '').trim();
    if (v) this.setData({ authNickname: v });
  },

  goAuthStep2: function() {
    if (!this.data.authAvatar) { wx.showToast({ title: '请先选择头像', icon: 'none' }); return; }
    // 失焦兜底可能尚未同步，直接再读一次输入框值
    var nick = (this.data.authNickname || '').trim();
    if (!nick) { wx.showToast({ title: '请先填写昵称', icon: 'none' }); return; }
    this.setData({ authStep: 2, authNickname: nick });
  },

  backAuthStep1: function() {
    this.setData({ authStep: 1 });
  },

  // 第二步：授权手机号 -> 完成登录（mini-login 携带 promoterId 绑定直推）
  onGetPhoneNumber: function(e) {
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
      success: function(loginRes1) {
        if (!loginRes1.code) { that.failAuth('获取登录凭证失败'); return; }
        // mini-login 建账号，带昵称；扫码时带 promoterId
        var loginData = { code: loginRes1.code, storeId: storeId, nickName: nickName };
        if (promoterId) loginData.promoterId = promoterId;
        wx.request({
          url: app.globalData.apiBase + '/wechat/mini-login',
          method: 'POST',
          data: loginData,
          success: function(r1) {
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
                success: function(upRes) {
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
                fail: function() { that.failAuth('头像上传失败，请重试'); }
              });
            } else {
              that.bindPhone(phoneCode, openid, storeId, '');
            }
          },
          fail: function() { that.failAuth('网络异常，请重试'); }
        });
      },
      fail: function() { that.failAuth('获取登录凭证失败'); }
    });
  },

  // 绑定手机号并拉取最终档案
  bindPhone: function(phoneCode, openid, storeId, avatarUrl) {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/wechat/mini-phone',
      method: 'POST',
      data: { code: phoneCode, openid: openid, storeId: storeId },
      success: function(rp) {
        var dp = rp.data || {};
        if (!dp.success) { that.failAuth(dp.error || '手机号绑定失败'); return; }
        wx.login({
          success: function(loginRes2) {
            wx.request({
              url: app.globalData.apiBase + '/wechat/mini-login',
              method: 'POST',
              data: { code: loginRes2.code, storeId: storeId },
              success: function(r2) {
                var d2 = r2.data || {};
                if (!d2.success) { that.failAuth(d2.error || '登录失败'); return; }
                var finalUser = d2.user || {};
                if (!finalUser.avatar) finalUser.avatar = avatarUrl;
                that.finishAuth(d2, finalUser);
              },
              fail: function() { that.failAuth('网络异常，请重试'); }
            });
          },
          fail: function() { that.failAuth('获取登录凭证失败'); }
        });
      },
      fail: function() { that.failAuth('网络异常，请重试'); }
    });
  },

  finishAuth: function(d, user) {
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
    this.setData({ showAuth: false, authBusy: false, loggedIn: true });
    wx.showToast({ title: '登录成功', icon: 'success' });
    // 登录成功后继续进入试戴
    var that = this;
    setTimeout(function() { that.goToTryon(); }, 700);
  },

  failAuth: function(msg) {
    wx.hideLoading();
    this.setData({ authBusy: false });
    wx.showModal({
      title: '登录未完成',
      content: msg || '请稍后重试',
      showCancel: false
    });
  },

  // 跳转试戴页，携带选中参数并自动开始拍照
  goToTryon: function() {
    var p = this.data.tryonParams;
    var url = '/pages/tryon/tryon?gender=' + p.gender
      + '&age=' + p.age
      + '&glassesType=' + p.glassesType
      + '&autoStart=1';
    wx.reLaunch({ url: url });
  },

  // 分享封面 2026-10-22：读后台「页面装修 → 小程序分享封面」，与首页/知遇会员/裂变活动共用一张
  onShareAppMessage: function() {
    return shareCover.applyShare({
      title: 'LensCabin AI 试戴，快来试试吧',
      path: '/pages/index/index'
    }, shareCover.FALLBACK);
  }
});
