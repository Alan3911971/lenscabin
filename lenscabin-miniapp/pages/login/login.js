// pages/login/login.js
var app = getApp();

Page({
  data: {
    logging: false,
    step: 1, // 1=手机号授权, 2=头像授权
    avatarReady: false, // 客户端是否已识别头像隐私 scope；false 时按钮降级为普通进入，避免硬报错
    authAvatar: '',
    nickName: '',
    agreeChecked: false,
    // 店主入口（2026-12-01）：本地已有店主 token 时，底部链接文案改成「已登录」
    ownerLoggedIn: false
  },

  onLoad() {
    // 探测客户端隐私协议状态：只有协议已加载且无需再授权时才启用 chooseAvatar，
    // 否则降级为普通进入按钮，规避「scope not declared」渲染层硬报错（多因客户端缓存旧空协议）。
    var that = this;
    try {
      that.setData({ ownerLoggedIn: !!wx.getStorageSync('lc_admin_token') });
    } catch (e) { /* ignore */ }
    if (wx.getPrivacySetting) {
      wx.getPrivacySetting({
        success: function(res) {
          // needAuthorization=false 表示协议已生效且被客户端识别，可安全使用 chooseAvatar
          that.setData({ avatarReady: !res.needAuthorization });
        },
        fail: function() {
          that.setData({ avatarReady: false });
        }
      });
    } else {
      that.setData({ avatarReady: false });
    }
  },

  // 昵称输入（input type=nickname，可自动使用微信昵称）
  onNicknameInput(e) {
    this.setData({ nickName: e.detail.value || '' });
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

  // 一键授权头像（微信原生头像选择器），选完即自动进入
  onChooseAvatar(e) {
    var url = e.detail && e.detail.avatarUrl;
    if (url) {
      this.setData({ authAvatar: url });
      wx.showToast({ title: '头像已选', icon: 'success' });
      // 头像选好后直接完成登录流程进入小程序
      this.finishProfile();
      return;
    }
    /* 2026-11-18：chooseAvatar 失败必须有明确出路。
       之前只有 if(url) 一个分支 —— 微信报错（最常见是
       'chooseAvatar:fail api scope is not declared in the privacy agreement'
       即 MP 后台《用户隐私保护指引》没声明头像收集类型）时 avatarUrl 为空，
       函数走完什么都不做，用户点了毫无反应，以为卡死。
       现在：明确告知原因 + 直接走「跳过头像」的降级路径，不让登录卡住。 */
    var errMsg = (e.detail && e.detail.errMsg) || '';
    var scopeMissing = errMsg.indexOf('scope is not declared') >= 0
      || errMsg.indexOf('privacy') >= 0;
    wx.showToast({
      title: scopeMissing ? '头像授权暂不可用，可跳过头像' : '未能获取头像，可跳过头像',
      icon: 'none'
    });
    this.finishProfile();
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
          data: { code: loginRes.code, storeId: app.globalData.storeId || 1, nickName: that.data.nickName || '',
                  // 2026-11-17 分享有礼：从分享卡片进来的人，登录时上送分享人 ID（后端首次锁定 invite_by）
                  promoterId: wx.getStorageSync('pendingInviter') || undefined },
          success: function(loginData) {
            if (loginData.data && loginData.data.success) {
              var openid = loginData.data.openid;
              var userId = loginData.data.userId;
              // 保存登录态
              var user = loginData.data.user || { nickname: 'LensCabin会员' };
              app.globalData.userInfo = user;
              app.globalData.openid = openid;
              app.globalData.userId = userId;
              // 2026-10-21 G3：token 只认后端签发（带签名），前端禁止自拼（规矩 108）
              if (!loginData.data.token) { wx.showToast({ title: '登录异常，请重试', icon: 'none' }); return; }
              app.globalData.token = loginData.data.token;
              wx.setStorageSync('userInfo', user);
              wx.setStorageSync('userId', userId);
              wx.setStorageSync('openid', openid);
              wx.setStorageSync('token', app.globalData.token);
              // 2. 若已选头像，立即上传（登录态已建立）
              if (that.data.authAvatar) {
                wx.uploadFile({
                  url: app.globalData.apiBase + '/wechat/avatar-upload',
                  filePath: that.data.authAvatar,
                  name: 'file',
                  formData: { openid: openid },
                  success: function(upRes) {
                    try {
                      var up = JSON.parse(upRes.data);
                      if (up.success && up.user) {
                        var u2 = up.user;
                        app.globalData.userInfo = u2;
                        wx.setStorageSync('userInfo', u2);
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
          // 2026-11-17 分享有礼：手机号授权成功若触发了奖励发放（说明本人是被邀请来的），
          // 提示一下确认链路跑通，奖励券直接进分享人账户
          if (res.data.shareReward && res.data.shareReward.issued) {
            wx.showToast({ title: '邀请奖励已发放给你的好友', icon: 'none', duration: 2500 });
            wx.removeStorageSync('pendingInviter');
          }
          // 保存手机号到本地用户信息
          var user = app.globalData.userInfo || {};
          user.phone = res.data.phone;
          app.globalData.userInfo = user;
          // 2026-10-21 G3：绑定手机号后端也会回签名 token，顺手刷新本地登录态
          if (res.data.token) {
            app.globalData.token = res.data.token;
            wx.setStorageSync('token', res.data.token);
          }
          wx.setStorageSync('userInfo', user);
          // 上传微信头像（若已选择）
          if (that.data.authAvatar) {
            wx.uploadFile({
              url: app.globalData.apiBase + '/wechat/avatar-upload',
              filePath: that.data.authAvatar,
              name: 'file',
              formData: { openid: openid },
              success: function(upRes2) {
                try {
                  var up2 = JSON.parse(upRes2.data);
                  if (up2.success && up2.user) {
                    var u2 = up2.user;
                    app.globalData.userInfo = u2;
                    wx.setStorageSync('userInfo', u2);
                  }
                } catch (err) {}
              },
              fail: function() {}
            });
          }
          wx.showToast({ title: '登录成功', icon: 'success' });
          that.setData({ step: 2 });
        } else {
          console.log('手机号绑定失败:', res.data && res.data.error);
          wx.showToast({ title: '手机号绑定失败，已直接登录', icon: 'none' });
          that.setData({ step: 2 });
        }
      },
      fail: function() {
        that.setData({ logging: false });
        wx.showToast({ title: '手机号绑定失败', icon: 'none' });
        that.setData({ step: 2 });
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

  // 微信登录（真实 jscode2session + 最新头像昵称授权规范，不再使用已废弃的 wx.getUserProfile）
  login() {
    if (this.data.logging) return;
    if (!this.checkAgree()) return;
    this.setData({ logging: true });
    var that = this;
    var avatar = that.data.authAvatar || '';
    var nickName = that.data.nickName || '';
    wx.login({
      success: function(loginRes) {
        if (loginRes.code) {
          wx.request({
            url: app.globalData.apiBase + '/wechat/mini-login',
            method: 'POST',
            data: {
              code: loginRes.code,
              storeId: app.globalData.storeId || 1,
              avatar: avatar,
              nickName: nickName,
              // 2026-11-17 分享有礼：分享卡片进入者登录时上送分享人 ID
              promoterId: wx.getStorageSync('pendingInviter') || undefined
            },
            success: function(res) {
              that.setData({ logging: false });
              if (res.data && res.data.success) {
                var user = res.data.user || {};
                if (nickName) { user.nickName = nickName; }
                var userId = res.data.userId;
                app.globalData.userInfo = user;
                app.globalData.openid = res.data.openid;
                app.globalData.userId = userId;
                // 2026-10-21 G3：token 只认后端签发（带签名），前端禁止自拼（规矩 108）
                if (!res.data.token) { wx.showToast({ title: '登录异常，请重试', icon: 'none' }); return; }
                app.globalData.token = res.data.token;
                app.globalData.storeId = res.data.storeId || app.globalData.storeId;

                wx.setStorageSync('userInfo', user);
                wx.setStorageSync('userId', userId);
                wx.setStorageSync('openid', res.data.openid);
                wx.setStorageSync('token', app.globalData.token);

                // 若已选头像，登录态建立后立即上传（本地临时路径后端无法访问）
                if (avatar) {
                  wx.uploadFile({
                    url: app.globalData.apiBase + '/wechat/avatar-upload',
                    filePath: avatar,
                    name: 'file',
                    formData: { openid: res.data.openid },
                    success: function(upRes) {
                      try {
                        var up = JSON.parse(upRes.data);
                        if (up.success && up.user) {
                          var u2 = up.user;
                          app.globalData.userInfo = u2;
                          wx.setStorageSync('userInfo', u2);
                        }
                      } catch (err) {}
                    },
                    fail: function() {}
                  });
                }

                wx.showToast({ title: '登录成功', icon: 'success' });
                setTimeout(function() {
                  that.setData({ step: 2 });
                }, 600);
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

  /**
   * 店主入口（2026-12-01）：店主不走微信授权，直接用门店账号密码登录。
   * 这条路径不写 globalData 里的顾客身份，两套登录互不覆盖。
   */
  goOwnerAdmin() {
    var token = '';
    try { token = wx.getStorageSync('lc_admin_token') || ''; } catch (e) { token = ''; }
    wx.navigateTo({
      url: token ? '/pages/store-admin/home/index' : '/pages/store-admin/login/index',
      fail: function (e) { app.navFail('进店主后台', e); }
    });
  },

  // 步骤2完成：上传头像 + 同步昵称到后端，然后进入小程序
  finishProfile() {
    var that = this;
    var openid = app.globalData.openid || wx.getStorageSync('openid') || (app.globalData.userInfo && app.globalData.userInfo.openid);
    if (!openid) {
      that.goBack();
      return;
    }
    if (that.data.authAvatar) {
      wx.uploadFile({
        url: app.globalData.apiBase + '/wechat/avatar-upload',
        filePath: that.data.authAvatar,
        name: 'file',
        formData: { openid: openid },
        success: function(upRes) {
          try {
            var up = JSON.parse(upRes.data);
            if (up.success && up.user) {
              app.globalData.userInfo = up.user;
              wx.setStorageSync('userInfo', up.user);
            }
          } catch (err) {}
        },
        fail: function() {}
      });
    }
    if (that.data.nickName) {
      wx.request({
        url: app.globalData.apiBase + '/wechat/update-nickname',
        method: 'POST',
        data: { openid: openid, nickName: that.data.nickName },
        success: function(nr) {
          if (nr.data && nr.data.success) {
            var u = app.globalData.userInfo || {};
            u.nickName = that.data.nickName;
            app.globalData.userInfo = u;
            wx.setStorageSync('userInfo', u);
          }
        },
        fail: function() {}
      });
    }
    that.goBack();
  },

  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: app.sharePath('/pages/index/index')
    };
  }
});
