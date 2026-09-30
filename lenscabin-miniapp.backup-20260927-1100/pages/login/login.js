// pages/login/login.js
var app = getApp();

Page({
  data: {
    logging: false,
    loginType: 'wechat', // wechat=微信一键授权登录, phone=验证码登录, password=密码登录
    phone: '',
    code: '',
    password: '',
    codeSending: false,
    codeCountdown: 0,
    hasAuthorizedProfile: false,
    tempUserInfo: null,
    agreeChecked: false
  },

  // 校验是否已勾选同意用户协议和隐私政策
  checkAgree() {
    if (!this.data.agreeChecked) {
      wx.showToast({ title: '请先阅读并同意《用户协议》和《隐私政策》', icon: 'none', duration: 2500 });
      return false;
    }
    return true;
  },

  // 勾选/取消同意
  toggleAgree() {
    this.setData({ agreeChecked: !this.data.agreeChecked });
  },

  // 查看协议
  openAgreement(e) {
    var type = e.currentTarget.dataset.type;
    if (type === 'privacy') {
      // 打开微信平台配置的《小程序用户隐私保护指引》
      if (wx.openPrivacyContract) {
        wx.openPrivacyContract({
          fail: function() {
            wx.showToast({ title: '请先在后台配置隐私保护指引', icon: 'none' });
          }
        });
      } else {
        wx.showToast({ title: '当前版本不支持查看', icon: 'none' });
      }
    } else {
      wx.showModal({
        title: '用户协议',
        content: '欢迎使用 LensCabin 试镜舱。使用本小程序即表示您理解并同意：您提供的个人信息将仅用于订单履约、会员服务与售后保障，我们将依法保护您的隐私与数据安全。',
        showCancel: false,
        confirmText: '知道了'
      });
    }
  },

  // 第一步：授权头像昵称
  requestProfileAuth() {
    var that = this;
    wx.getUserProfile({
      desc: '用于完善会员资料',
      success: function(res) {
        that.setData({
          hasAuthorizedProfile: true,
          tempUserInfo: res.userInfo
        });
        wx.showToast({ title: '头像授权成功', icon: 'success' });
      }
    });
  },

  // 切换登录方式
  switchLoginType(e) {
    var type = e.currentTarget.dataset.type;
    this.setData({ loginType: type });
  },

  // 手机号输入
  onPhoneInput(e) {
    this.setData({ phone: e.detail.value });
  },

  // 验证码输入
  onCodeInput(e) {
    this.setData({ code: e.detail.value });
  },

  // 密码输入
  onPasswordInput(e) {
    this.setData({ password: e.detail.value });
  },

  // 发送验证码
  sendCode() {
    var that = this;
    var phone = this.data.phone;
    if (!phone || phone.length !== 11) {
      wx.showToast({ title: '请输入正确的手机号', icon: 'none' });
      return;
    }
    if (this.data.codeSending || this.data.codeCountdown > 0) return;

    this.setData({ codeSending: true });
    wx.request({
      url: app.globalData.apiBase + '/auth/sms/send',
      method: 'POST',
      data: { phone: phone, type: 'login' },
      success: function(res) {
        that.setData({ codeSending: false });
        if (res.data && res.data.success) {
          wx.showToast({ title: '验证码已发送', icon: 'success' });
          // 开始倒计时
          that.setData({ codeCountdown: 60 });
          var timer = setInterval(function() {
            var count = that.data.codeCountdown - 1;
            that.setData({ codeCountdown: count });
            if (count <= 0) {
              clearInterval(timer);
            }
          }, 1000);
        } else {
          wx.showToast({ title: res.data.error || '发送失败', icon: 'none' });
        }
      },
      fail: function() {
        that.setData({ codeSending: false });
        wx.showToast({ title: '发送失败，请重试', icon: 'none' });
      }
    });
  },

  // 手机号验证码登录
  phoneLogin() {
    var that = this;
    if (!this.checkAgree()) return;
    var phone = this.data.phone;
    var code = this.data.code;
    if (!phone || phone.length !== 11) {
      wx.showToast({ title: '请输入正确的手机号', icon: 'none' });
      return;
    }
    if (!code || code.length !== 6) {
      wx.showToast({ title: '请输入6位验证码', icon: 'none' });
      return;
    }
    if (this.data.logging) return;

    this.setData({ logging: true });
    wx.request({
      url: app.globalData.apiBase + '/auth/sms/login',
      method: 'POST',
      data: { phone: phone, code: code, storeId: app.globalData.storeId || 1 },
      success: function(res) {
        that.setData({ logging: false });
        if (res.data && res.data.success) {
          var user = res.data.user || { nickname: 'LensCabin会员', phone: phone };
          var userId = res.data.userId;
          app.globalData.userInfo = user;
          app.globalData.userId = userId;
          app.globalData.token = res.data.token || ('site_' + userId + '_' + Date.now());
          app.globalData.openid = res.data.openid || null;

          wx.setStorageSync('userInfo', user);
          wx.setStorageSync('userId', userId);
          wx.setStorageSync('token', app.globalData.token);

          wx.showToast({ title: '登录成功', icon: 'success' });
          setTimeout(function() {
            that.goBack();
          }, 800);
        } else {
          wx.showToast({ title: res.data.error || '登录失败', icon: 'none' });
        }
      },
      fail: function() {
        that.setData({ logging: false });
        wx.showToast({ title: '登录失败，请重试', icon: 'none' });
      }
    });
  },

  // 手机号密码登录
  passwordLogin() {
    var that = this;
    if (!this.checkAgree()) return;
    var phone = this.data.phone;
    var password = this.data.password;
    if (!phone || phone.length !== 11) {
      wx.showToast({ title: '请输入正确的手机号', icon: 'none' });
      return;
    }
    if (!password) {
      wx.showToast({ title: '请输入密码', icon: 'none' });
      return;
    }
    if (this.data.logging) return;

    this.setData({ logging: true });
    wx.request({
      url: app.globalData.apiBase + '/auth/account/login',
      method: 'POST',
      data: { account: phone, password: password, storeId: app.globalData.storeId || 1 },
      success: function(res) {
        that.setData({ logging: false });
        if (res.data && res.data.success) {
          var user = res.data.user || { nickname: 'LensCabin会员', phone: phone };
          var userId = res.data.userId;
          app.globalData.userInfo = user;
          app.globalData.userId = userId;
          app.globalData.token = res.data.token || ('site_' + userId + '_' + Date.now());
          app.globalData.openid = res.data.openid || null;

          wx.setStorageSync('userInfo', user);
          wx.setStorageSync('userId', userId);
          wx.setStorageSync('token', app.globalData.token);

          wx.showToast({ title: '登录成功', icon: 'success' });
          setTimeout(function() {
            that.goBack();
          }, 800);
        } else {
          wx.showToast({ title: res.data.error || '登录失败', icon: 'none' });
        }
      },
      fail: function() {
        that.setData({ logging: false });
        wx.showToast({ title: '登录失败，请重试', icon: 'none' });
      }
    });
  },

  // 手机号快捷登录（getPhoneNumber 授权 + 绑定）
  onGetPhone(e) {
    var that = this;
    if (!this.checkAgree()) return;
    if (this.data.logging) return;
    if (e.detail.errMsg && e.detail.errMsg.indexOf('ok') < 0) {
      wx.showToast({ title: '未获取到手机号', icon: 'none' });
      return;
    }
    var phoneCode = e.detail.code;
    this.setData({ logging: true });

    // 1. 先登录拿 openid
    wx.login({
      success: function(loginRes) {
        if (!loginRes.code) {
          that.setData({ logging: false });
          wx.showToast({ title: '登录失败，请重试', icon: 'none' });
          return;
        }
        wx.request({
          url: app.globalData.apiBase + '/wechat/mini-login',
          method: 'POST',
          data: { code: loginRes.code, storeId: app.globalData.storeId || 1 },
          success: function(loginData) {
            if (loginData.data && loginData.data.success) {
              var openid = loginData.data.openid;
              var userId = loginData.data.userId;
              // 保存登录态
              var user = loginData.data.user || { nickname: 'LensCabin会员' };
              app.globalData.userInfo = user;
              app.globalData.openid = openid;
              app.globalData.userId = userId;
              app.globalData.token = 'site_' + userId + '_' + Date.now();
              wx.setStorageSync('userInfo', user);
              wx.setStorageSync('userId', userId);
              wx.setStorageSync('openid', openid);
              wx.setStorageSync('token', app.globalData.token);
              // 2. 绑定手机号
              that.bindPhoneNumber(phoneCode, openid);
            } else {
              that.setData({ logging: false });
              wx.showToast({ title: '登录失败', icon: 'none' });
            }
          },
          fail: function() {
            that.setData({ logging: false });
            wx.showToast({ title: '登录失败', icon: 'none' });
          }
        });
      },
      fail: function() {
        that.setData({ logging: false });
        wx.showToast({ title: '登录失败，请重试', icon: 'none' });
      }
    });
  },

  // 绑定手机号到账号
  bindPhoneNumber(phoneCode, openid) {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/wechat/mini-phone',
      method: 'POST',
      data: { code: phoneCode, storeId: app.globalData.storeId || 1, openid: openid },
      success: function(res) {
        that.setData({ logging: false });
        if (res.data && res.data.success) {
          // 保存手机号到本地用户信息
          var user = app.globalData.userInfo || {};
          user.phone = res.data.phone;
          app.globalData.userInfo = user;
          wx.setStorageSync('userInfo', user);
          wx.showToast({ title: '登录成功', icon: 'success' });
          that.goBack();
        } else {
          console.log('手机号绑定失败:', res.data && res.data.error);
          wx.showToast({ title: '登录成功（手机号绑定失败）', icon: 'none' });
          that.goBack();
        }
      },
      fail: function() {
        that.setData({ logging: false });
        wx.showToast({ title: '手机号绑定失败', icon: 'none' });
        that.goBack();
      }
    });
  },

  // 登录成功后返回之前的页面
  goBack() {
    var pages = getCurrentPages();
    if (pages.length > 1) {
      wx.navigateBack();
    } else {
      wx.switchTab({ url: '/pages/user/user' });
    }
  },

  // 微信登录（真实 jscode2session）
  login() {
    if (this.data.logging) return;
    this.setData({ logging: true });
    var that = this;

    wx.getUserProfile({
      desc: '用于完善会员资料',
      success: function(profileRes) {
        var userInfo = profileRes.userInfo;
        wx.login({
          success: function(loginRes) {
            if (loginRes.code) {
              var profileInfo = that.data.tempUserInfo || userInfo || {};
              wx.request({
                url: app.globalData.apiBase + '/wechat/mini-login',
                method: 'POST',
                data: {
                  code: loginRes.code,
                  storeId: app.globalData.storeId || 1,
                  avatar: profileInfo.avatarUrl || '',
                  nickName: profileInfo.nickName || ''
                },
                success: function(res) {
                  that.setData({ logging: false });
                  if (res.data && res.data.success) {
                    var user = res.data.user || {};
                    // 合并微信授权获取的头像和昵称
                    user.avatar = (that.data.tempUserInfo && that.data.tempUserInfo.avatarUrl) || userInfo.avatarUrl || user.avatar;
                    user.nickName = (that.data.tempUserInfo && that.data.tempUserInfo.nickName) || userInfo.nickName || user.nickName;
                    var userId = res.data.userId;
                    app.globalData.userInfo = user;
                    app.globalData.openid = res.data.openid;
                    app.globalData.userId = userId;
                    app.globalData.token = 'site_' + userId + '_' + Date.now();
                    app.globalData.storeId = res.data.storeId || app.globalData.storeId;

                    wx.setStorageSync('userInfo', user);
                    wx.setStorageSync('userId', userId);
                    wx.setStorageSync('openid', res.data.openid);
                    wx.setStorageSync('token', app.globalData.token);

                    wx.showToast({ title: '登录成功', icon: 'success' });
                    // 登录成功后返回之前的页面
                    setTimeout(function() {
                      that.goBack();
                    }, 800);
                  } else {
                    console.log('后端登录失败:', res.data && res.data.error);
                    that.saveLocalUser(userInfo);
                  }
                },
                fail: function(err) {
                  that.setData({ logging: false });
                  console.log('后端登录请求失败:', err);
                  that.saveLocalUser(userInfo);
                }
              });
            } else {
              that.setData({ logging: false });
              wx.showToast({ title: '登录失败，请重试', icon: 'none' });
            }
          },
          fail: function(err) {
            that.setData({ logging: false });
            console.log('wx.login失败:', err);
            wx.showToast({ title: '登录失败，请重试', icon: 'none' });
          }
        });
      },
      fail: function(err) {
        that.setData({ logging: false });
        console.log('获取用户信息失败:', err);
        if (err.errMsg && err.errMsg.indexOf('deny') >= 0) {
          wx.showToast({ title: '您已拒绝授权，无法登录', icon: 'none' });
        } else {
          wx.showToast({ title: '获取用户信息失败', icon: 'none' });
        }
      }
    });
  },

  // 保存本地用户信息（备用方案）
  saveLocalUser(userInfo) {
    var user = {
      nickname: userInfo.nickName || 'LensCabin会员',
      avatar: userInfo.avatarUrl || '',
      gender: userInfo.gender || 0,
      country: userInfo.country || '',
      province: userInfo.province || '',
      city: userInfo.city || ''
    };
    app.globalData.userInfo = user;
    wx.setStorageSync('userInfo', user);
    wx.showToast({ title: '登录成功', icon: 'success' });
    var that = this;
    setTimeout(function() {
      var pages = getCurrentPages();
      if (pages.length > 1) {
        wx.navigateBack();
      } else {
        wx.switchTab({ url: '/pages/user/user' });
      }
    }, 800);
  },

  // 暂不登录，返回
  cancel() {
    var pages = getCurrentPages();
    if (pages.length > 1) {
      wx.navigateBack();
    } else {
      wx.switchTab({ url: '/pages/index/index' });
    }
  },

  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: '/pages/index/index'
    };
  }
});
