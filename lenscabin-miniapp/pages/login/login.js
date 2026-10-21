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
    agreeHint: false // 未勾选协议时高亮提示
  },

  onLoad() {
    // 探测客户端隐私协议状态：只有协议已加载且无需再授权时才启用 chooseAvatar，
    // 否则降级为普通进入按钮，规避「scope not declared」渲染层硬报错（多因客户端缓存旧空协议）。
    var that = this;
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
      // 2026-10-21：原来只弹一个小字号 toast，用户感知上就是「点了没反应」。
      // 改为同时高亮勾选框 + 明确弹窗，让用户一眼看到该点哪里。
      this.setData({ agreeHint: true });
      wx.showModal({
        title: '请先同意协议',
        content: '请先勾选下方的「我已阅读并同意《用户协议》和《隐私政策》」，再点击一键授权登录。',
        showCancel: false,
        confirmText: '我知道了'
      });
      return false;
    }
    return true;
  },

  // 勾选/取消同意
  toggleAgree() {
    this.setData({ agreeChecked: !this.data.agreeChecked, agreeHint: false });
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
    var url = e.detail.avatarUrl;
    if (url) {
      this.setData({ authAvatar: url });
      wx.showToast({ title: '头像已选', icon: 'success' });
      // 头像选好后直接完成登录流程进入小程序
      this.finishProfile();
    }
  },

  // 手机号快捷登录（getPhoneNumber 授权 + 绑定）
  onGetPhone(e) {
    var that = this;
    if (!this.checkAgree()) return;
    if (this.data.logging) return;

    // ★ 2026-10-21 修正：区分失败原因。原来所有失败都提示「未获取到手机号」，
    //   导致「用户取消」「额度不足」「隐私未授权」完全无法区分，排查只能靠猜。
    var d = e.detail || {};
    console.warn('[onGetPhone] errno=' + d.errno + ' code=' + (d.code ? 'yes' : 'no') + ' errMsg=' + d.errMsg);

    if (!d.code) {
      var errno = d.errno;
      var errMsg = String(d.errMsg || '');
      var tip;
      if (errno === 1400001) {
        tip = '小程序手机号验证额度已用完，需在微信后台「付费管理」充值后再试。';
      } else if (errMsg.indexOf('deny') > -1 || errMsg.indexOf('cancel') > -1) {
        tip = '你取消了手机号授权，可以再点一次重新授权。';
      } else if (errMsg.indexOf('no permission') > -1 || errMsg.indexOf('privacy') > -1) {
        tip = '小程序隐私授权未通过，请重新进入页面后再试。';
      } else {
        tip = '获取手机号失败（' + (errno || errMsg || '未知原因') + '）。';
      }
      wx.showModal({
        title: '未获取到手机号',
        content: tip,
        showCancel: false,
        confirmText: '我知道了'
      });
      return;
    }
    var phoneCode = d.code;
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
              // 2026-10-21 G3：token 只认后端签发（带签名），前端禁止自拼（规矩 108）
              // ★ 2026-10-21 修正死锁：这里原来 return 前没有复位 logging，
              //   导致 logging 永久为 true → 按钮 disabled={{logging}} 恒为 true
              //   → 微信的 open-type="getPhoneNumber" 在 disabled 状态下点击会被组件层
              //   直接吞掉，表现为「点手机号不再弹出选择框」，且重进页面也无法恢复。
              if (!loginData.data.token) {
                that.setData({ logging: false });
                wx.showModal({
                  title: '登录异常',
                  content: '服务器未返回登录凭证，请退出小程序重新进入后再试。',
                  showCancel: false,
                  confirmText: '我知道了'
                });
                return;
              }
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
              nickName: nickName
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
                // ★ 同类死锁：必须先复位 logging 再 return，否则按钮永久 disabled
                if (!res.data.token) {
                  that.setData({ logging: false });
                  wx.showModal({
                    title: '登录异常',
                    content: '服务器未返回登录凭证，请退出小程序重新进入后再试。',
                    showCancel: false,
                    confirmText: '我知道了'
                  });
                  return;
                }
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
      path: '/pages/index/index'
    };
  }
});
