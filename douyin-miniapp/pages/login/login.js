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
    authAvatar: '',
    nickName: '',
    tempUserInfo: null,
    agreeChecked: false
  },

  // 昵称输入（input type=nickname，可自动使用微信昵称）
  onNicknameInput(e) {
    this.setData({ nickName: e.detail.value || '' });
  },

  // 校验是否已勾选同意用户协议和隐私政策
  checkAgree() {
    if (!this.data.agreeChecked) {
      tt.showToast({ title: '请先阅读并同意《用户协议》和《隐私政策》', icon: 'none', duration: 2500 });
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
      // 抖音版：无 openPrivacyContract API，直接弹窗展示隐私政策摘要
      tt.showModal({
        title: '隐私政策',
        content: '我们高度重视您的个人信息保护。您使用本小程序时，我们仅在为您提供商品选购、订单履约、会员服务与售后保障所必需的范围内收集、使用您的个人信息（包括头像、昵称、手机号、收货地址等），并依法采取安全措施保护您的数据。',
        showCancel: false,
        confirmText: '知道了'
      });
    } else {
      tt.showModal({
        title: '用户协议',
        content: '欢迎使用 LensCabin 试镜舱。使用本小程序即表示您理解并同意：您提供的个人信息将仅用于订单履约、会员服务与售后保障，我们将依法保护您的隐私与数据安全。',
        showCancel: false,
        confirmText: '知道了'
      });
    }
  },

  // 一键授权头像昵称（抖音 getUserInfo 一次返回头像+昵称）
  onGetUserInfo(e) {
    var d = e.detail || {};
    if (d.errMsg && d.errMsg.indexOf('ok') < 0) {
      tt.showToast({ title: '未获取到头像昵称', icon: 'none' });
      return;
    }
    var avatarUrl = d.avatarUrl || '';
    var nickName = d.nickName || '';
    this.setData({ authAvatar: avatarUrl, nickName: nickName, hasAuthorizedProfile: true });
    tt.showToast({ title: '头像昵称已获取', icon: 'success' });
    // 若尚未完成基础登录，立即 tt.login + 后端登录（保证 openid）
    if (!(app.globalData.openid || tt.getStorageSync('openid'))) {
      this.loginAfterAvatar(avatarUrl, nickName);
    }
  },

  // 头像昵称已授权后完成基础登录（tt.login -> 后端 /douyin/mini-login）
  loginAfterAvatar(avatarUrl, nickName) {
    var that = this;
    tt.login({
      force: false,
      success: function(loginRes) {
        if (!loginRes.code) {
          tt.showToast({ title: '登录失败，请重试', icon: 'none' });
          return;
        }
        tt.request({
          url: app.globalData.apiBase + '/douyin/mini-login',
          method: 'POST',
          data: { code: loginRes.code, storeId: app.globalData.storeId || 1, avatar: avatarUrl, nickName: nickName },
          success: function(res) {
            if (res.data && res.data.success) {
              var user = res.data.user || {};
              if (avatarUrl) { user.avatar = avatarUrl; }
              if (nickName) { user.nickName = nickName; }
              var userId = res.data.userId;
              app.globalData.userInfo = user;
              app.globalData.openid = res.data.openid;
              app.globalData.userId = userId;
              app.globalData.token = (res.data && res.data.token) || (loginData.data && loginData.data.token) || '';  // 2026-10-21 G3
              tt.setStorageSync('userInfo', user);
              tt.setStorageSync('userId', userId);
              tt.setStorageSync('openid', res.data.openid);
              tt.setStorageSync('token', app.globalData.token);
            }
          },
          fail: function() {}
        });
      },
      fail: function() {
        tt.showToast({ title: '登录失败，请重试', icon: 'none' });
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
      tt.showToast({ title: '请输入正确的手机号', icon: 'none' });
      return;
    }
    if (this.data.codeSending || this.data.codeCountdown > 0) return;

    this.setData({ codeSending: true });
    tt.request({
      url: app.globalData.apiBase + '/auth/sms/send',
      method: 'POST',
      data: { phone: phone, type: 'login' },
      success: function(res) {
        that.setData({ codeSending: false });
        if (res.data && res.data.success) {
          tt.showToast({ title: '验证码已发送', icon: 'success' });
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
          tt.showToast({ title: res.data.error || '发送失败', icon: 'none' });
        }
      },
      fail: function() {
        that.setData({ codeSending: false });
        tt.showToast({ title: '发送失败，请重试', icon: 'none' });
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
      tt.showToast({ title: '请输入正确的手机号', icon: 'none' });
      return;
    }
    if (!code || code.length !== 6) {
      tt.showToast({ title: '请输入6位验证码', icon: 'none' });
      return;
    }
    if (this.data.logging) return;

    this.setData({ logging: true });
    tt.request({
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
          app.globalData.token = res.data.token || '';  // 2026-10-21 G3：只认后端签发 token
          app.globalData.openid = res.data.openid || null;

          tt.setStorageSync('userInfo', user);
          tt.setStorageSync('userId', userId);
          tt.setStorageSync('token', app.globalData.token);

          tt.showToast({ title: '登录成功', icon: 'success' });
          setTimeout(function() {
            that.goBack();
          }, 800);
        } else {
          tt.showToast({ title: res.data.error || '登录失败', icon: 'none' });
        }
      },
      fail: function() {
        that.setData({ logging: false });
        tt.showToast({ title: '登录失败，请重试', icon: 'none' });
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
      tt.showToast({ title: '请输入正确的手机号', icon: 'none' });
      return;
    }
    if (!password) {
      tt.showToast({ title: '请输入密码', icon: 'none' });
      return;
    }
    if (this.data.logging) return;

    this.setData({ logging: true });
    tt.request({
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
          app.globalData.token = res.data.token || '';  // 2026-10-21 G3：只认后端签发 token
          app.globalData.openid = res.data.openid || null;

          tt.setStorageSync('userInfo', user);
          tt.setStorageSync('userId', userId);
          tt.setStorageSync('token', app.globalData.token);

          tt.showToast({ title: '登录成功', icon: 'success' });
          setTimeout(function() {
            that.goBack();
          }, 800);
        } else {
          tt.showToast({ title: res.data.error || '登录失败', icon: 'none' });
        }
      },
      fail: function() {
        that.setData({ logging: false });
        tt.showToast({ title: '登录失败，请重试', icon: 'none' });
      }
    });
  },

  // 手机号快捷登录（getPhoneNumber 授权 + 绑定）
  onGetPhone(e) {
    var that = this;
    if (!this.checkAgree()) return;
    if (this.data.logging) return;
    if (e.detail.errMsg && e.detail.errMsg.indexOf('ok') < 0) {
      tt.showToast({ title: '未获取到手机号', icon: 'none' });
      return;
    }
    var phoneCode = e.detail.code;
    this.setData({ logging: true });

    // 1. 先登录拿 openid
    tt.login({
      success: function(loginRes) {
        if (!loginRes.code) {
          that.setData({ logging: false });
          tt.showToast({ title: '登录失败，请重试', icon: 'none' });
          return;
        }
        tt.request({
          url: app.globalData.apiBase + '/douyin/mini-login',
          method: 'POST',
          data: { code: loginRes.code, storeId: app.globalData.storeId || 1, nickName: that.data.nickName || '' },
          success: function(loginData) {
            if (loginData.data && loginData.data.success) {
              var openid = loginData.data.openid;
              var userId = loginData.data.userId;
              // 保存登录态
              var user = loginData.data.user || { nickname: 'LensCabin会员' };
              app.globalData.userInfo = user;
              app.globalData.openid = openid;
              app.globalData.userId = userId;
              app.globalData.token = (res.data && res.data.token) || (loginData.data && loginData.data.token) || '';  // 2026-10-21 G3
              tt.setStorageSync('userInfo', user);
              tt.setStorageSync('userId', userId);
              tt.setStorageSync('openid', openid);
              tt.setStorageSync('token', app.globalData.token);
              // 2. 若已选头像，立即上传（登录态已建立）
              if (that.data.authAvatar) {
                tt.uploadFile({
                  url: app.globalData.apiBase + '/douyin/avatar-upload',
                  filePath: that.data.authAvatar,
                  name: 'file',
                  formData: { openid: openid },
                  success: function(upRes) {
                    try {
                      var up = JSON.parse(upRes.data);
                      if (up.success && up.user) {
                        var u2 = up.user;
                        app.globalData.userInfo = u2;
                        tt.setStorageSync('userInfo', u2);
                      }
                    } catch (err) {}
                  },
                  fail: function() {}
                });
              }
              // 3. 绑定手机号
              that.bindPhoneNumber(phoneCode, openid);
            } else {
              that.setData({ logging: false });
              tt.showToast({ title: '登录失败', icon: 'none' });
            }
          },
          fail: function() {
            that.setData({ logging: false });
            tt.showToast({ title: '登录失败', icon: 'none' });
          }
        });
      },
      fail: function() {
        that.setData({ logging: false });
        tt.showToast({ title: '登录失败，请重试', icon: 'none' });
      }
    });
  },

  // 绑定手机号到账号
  bindPhoneNumber(phoneCode, openid) {
    var that = this;
    tt.request({
      url: app.globalData.apiBase + '/douyin/mini-phone',
      method: 'POST',
      data: { code: phoneCode, storeId: app.globalData.storeId || 1, openid: openid },
      success: function(res) {
        that.setData({ logging: false });
        if (res.data && res.data.success) {
          // 保存手机号到本地用户信息
          var user = app.globalData.userInfo || {};
          user.phone = res.data.phone;
          app.globalData.userInfo = user;
          tt.setStorageSync('userInfo', user);
          // 上传微信头像（若已选择）
          if (that.data.authAvatar) {
            tt.uploadFile({
              url: app.globalData.apiBase + '/douyin/avatar-upload',
              filePath: that.data.authAvatar,
              name: 'file',
              formData: { openid: openid },
              success: function(upRes2) {
                try {
                  var up2 = JSON.parse(upRes2.data);
                  if (up2.success && up2.user) {
                    var u2 = up2.user;
                    app.globalData.userInfo = u2;
                    tt.setStorageSync('userInfo', u2);
                  }
                } catch (err) {}
              },
              fail: function() {}
            });
          }
          tt.showToast({ title: '登录成功', icon: 'success' });
          that.goBack();
        } else {
          console.log('手机号绑定失败:', res.data && res.data.error);
          var errMsg = (res.data && res.data.error) || '';
          if (errMsg.indexOf('验证') >= 0) {
            that.setData({ logging: false, loginType: 'phone' });
            tt.showModal({
              title: '手机号需短信验证',
              content: '该手机号在微信侧需要短信验证，请使用「手机号验证码」方式登录。',
              showCancel: false,
              confirmText: '知道了'
            });
          } else {
            tt.showToast({ title: '登录成功（手机号绑定失败）', icon: 'none' });
            that.goBack();
          }
        }
      },
      fail: function() {
        that.setData({ logging: false });
        tt.showToast({ title: '手机号绑定失败', icon: 'none' });
        that.goBack();
      }
    });
  },

  // 登录成功后返回之前的页面
  goBack() {
    var pages = getCurrentPages();
    if (pages.length > 1) {
      tt.navigateBack();
    } else {
      tt.switchTab({ url: '/pages/user/user' });
    }
  },

  // 微信登录（真实 jscode2session + 最新头像昵称授权规范，不再使用已废弃的 tt.getUserProfile）
  login() {
    if (this.data.logging) return;
    this.setData({ logging: true });
    var that = this;
    var avatar = that.data.authAvatar || '';
    var nickName = that.data.nickName || '';
    tt.login({
      success: function(loginRes) {
        if (loginRes.code) {
          tt.request({
            url: app.globalData.apiBase + '/douyin/mini-login',
            method: 'POST',
            data: {
              code: loginRes.code,
              storeId: app.globalData.storeId || 1,
              avatar: avatar,
              nickName: nickName
            },
            success: function(res) {
              that.setData({ logging: false });
              if (res.data && res.data.success) {
                var user = res.data.user || {};
                if (avatar) { user.avatar = avatar; }
                if (nickName) { user.nickName = nickName; }
                var userId = res.data.userId;
                app.globalData.userInfo = user;
                app.globalData.openid = res.data.openid;
                app.globalData.userId = userId;
                app.globalData.token = (res.data && res.data.token) || (loginData.data && loginData.data.token) || '';  // 2026-10-21 G3
                app.globalData.storeId = res.data.storeId || app.globalData.storeId;

                tt.setStorageSync('userInfo', user);
                tt.setStorageSync('userId', userId);
                tt.setStorageSync('openid', res.data.openid);
                tt.setStorageSync('token', app.globalData.token);

                tt.showToast({ title: '登录成功', icon: 'success' });
                setTimeout(function() {
                  that.goBack();
                }, 800);
              } else {
                console.log('后端登录失败:', res.data && res.data.error);
                that.saveLocalUser({ avatarUrl: avatar, nickName: nickName });
              }
            },
            fail: function(err) {
              that.setData({ logging: false });
              console.log('后端登录请求失败:', err);
              that.saveLocalUser({ avatarUrl: avatar, nickName: nickName });
            }
          });
        } else {
          that.setData({ logging: false });
          tt.showToast({ title: '登录失败，请重试', icon: 'none' });
        }
      },
      fail: function(err) {
        that.setData({ logging: false });
        console.log('tt.login失败:', err);
        tt.showToast({ title: '登录失败，请重试', icon: 'none' });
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
    tt.setStorageSync('userInfo', user);
    tt.showToast({ title: '登录成功', icon: 'success' });
    var that = this;
    setTimeout(function() {
      var pages = getCurrentPages();
      if (pages.length > 1) {
        tt.navigateBack();
      } else {
        tt.switchTab({ url: '/pages/user/user' });
      }
    }, 800);
  },

  // 暂不登录，返回
  cancel() {
    var pages = getCurrentPages();
    if (pages.length > 1) {
      tt.navigateBack();
    } else {
      tt.switchTab({ url: '/pages/index/index' });
    }
  },

  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: '/pages/index/index'
    };
  }
});
