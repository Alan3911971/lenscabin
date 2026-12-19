// pages/login/login.js
var app = getApp();

Page({
  data: {
    logging: false,
    loginType: 'wechat', // wechat=一键授权登录（手机号授权 / 头像昵称授权）, password=手机号密码登录
    phone: '',
    password: '',
    hasAuthorizedProfile: false,
    authAvatar: '',
    nickName: '',
    tempUserInfo: null,
    agreeChecked: false,
    phoneAuthReady: false,
    ownerLoggedIn: false   // 本地有店主 token 时，把入口文案切成「进店主后台」
  },

  onLoad() {
    var token = '';
    try { token = tt.getStorageSync('lc_admin_token') || ''; } catch (e) { token = ''; }
    this.setData({ ownerLoggedIn: !!token });
    // 抖音模拟器未开通手机号获取能力时 button-getPhoneNumber 会创建失败并拖垮整页渲染，延迟一帧再挂授权按钮
    var self = this;
    setTimeout(function () { self.setData({ phoneAuthReady: true }); }, 260);
  },

  // 店主入口：店主不走抖音授权，直接用门店账号密码登录（与微信端同一套 /merchant/api/app/login）
  goOwnerAdmin() {
    var token = '';
    try { token = tt.getStorageSync('lc_admin_token') || ''; } catch (e) { token = ''; }
    tt.navigateTo({
      url: token ? '/pages/store-admin/home/index' : '/pages/store-admin/login/index',
      fail: function (e) { app.navFail('进店主后台', e); }
    });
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

  // 一键授权头像昵称（抖音用 tt.getUserProfile；tt.getUserInfo 已被平台回收，button open-type 取不到数据）
  onGetUserProfile() {
    var that = this;
    tt.getUserProfile({
      force: true,
      success: function (res) {
        var u = (res && res.userInfo) || {};
        var avatarUrl = u.avatarUrl || '';
        var nickName = u.nickName || '';
        if (!avatarUrl && !nickName) {
          tt.showToast({ title: '未获取到头像昵称', icon: 'none' });
          return;
        }
        that.setData({ authAvatar: avatarUrl, nickName: nickName, hasAuthorizedProfile: true });
        tt.showToast({ title: '头像昵称已获取', icon: 'success' });
        // 抖音返回的头像是网络地址，mini-login 会直接写入档案，无需再上传文件
        if (!(app.globalData.openid || tt.getStorageSync('openid'))) {
          that.loginAfterAvatar(avatarUrl, nickName);
        }
      },
      fail: function (err) {
        var msg = (err && err.errMsg) || '';
        if (msg.indexOf('privacy') > -1) {
          tt.showModal({
            title: '需要隐私授权',
            content: '抖音要求先在开放平台后台配置隐私协议、声明「用户头像、昵称」能力，配置后才能获取头像昵称。也可以跳过这一步，直接用手机号登录。',
            showCancel: false,
            confirmText: '知道了'
          });
        } else if (msg.indexOf('auth deny') > -1) {
          tt.showModal({
            title: '未授权头像昵称',
            content: '可以再点一次重新授权，或跳过这一步，直接用手机号登录。',
            showCancel: false,
            confirmText: '知道了'
          });
        } else {
          tt.showToast({ title: '获取失败：' + (msg || '未知错误'), icon: 'none' });
        }
      }
    });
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
              if (nickName) { user.nickName = nickName; user.nickname = nickName; }
              var userId = res.data.userId;
              app.globalData.userInfo = user;
              app.globalData.openid = res.data.openid;
              app.globalData.userId = userId;
              app.globalData.token = (res.data && res.data.token) || '';  // 2026-10-21 G3：只取本次回调入参，loginData 在此作用域不存在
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

  // 密码输入
  onPasswordInput(e) {
    this.setData({ password: e.detail.value });
  },

  /*
   * 2026-11-09：短信验证码登录入口整体摘除。
   * 抖音小程序里没有微信公众号，验证码通道物理不可用（原来调 /auth/sms/* 只会拿到「已停用」）。
   * 正确的路是 tt.getPhoneNumber 一键授权（见 onGetPhone），所以这里不再保留任何发码/校验逻辑，
   * 也不改成打 /auth/mp/*——那是公众号通道，抖音侧不可达。
   */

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
              app.globalData.token = (loginData.data && loginData.data.token) || '';  // 2026-10-21 G3：只取本次回调入参，res 在此作用域不存在
              tt.setStorageSync('userInfo', user);
              tt.setStorageSync('userId', userId);
              tt.setStorageSync('openid', openid);
              tt.setStorageSync('token', app.globalData.token);
              // 2. 若已选头像，立即上传（登录态已建立）
              if (that.data.authAvatar && that.data.authAvatar.indexOf('http') !== 0) {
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
          if (that.data.authAvatar && that.data.authAvatar.indexOf('http') !== 0) {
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
            // 2026-11-09：短信验证码入口已从抖音侧摘除，兜回 'wechat' 面板，不要把人丢到空白页
            that.setData({ logging: false, loginType: 'wechat' });
            tt.showModal({
              title: '手机号需短信验证',
              content: '该手机号在抖音侧需要额外验证，请稍后重试或联系门店。',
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
                if (nickName) { user.nickName = nickName; user.nickname = nickName; }
                var userId = res.data.userId;
                app.globalData.userInfo = user;
                app.globalData.openid = res.data.openid;
                app.globalData.userId = userId;
                app.globalData.token = (res.data && res.data.token) || '';  // 2026-10-21 G3：只取本次回调入参，loginData 在此作用域不存在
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
