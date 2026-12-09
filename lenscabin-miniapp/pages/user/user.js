// pages/user/user.js
var app = getApp();

Page({
  data: {
    loggedIn: false,
    user: null,
    orderCount: 0,
    tryonCount: 0,
    couponCount: 0,
    points: 0,
    cashBalance: '0.00',
    bonusBalance: '0.00',
    pendingCount: 0,
    paidCount: 0,
    shippedCount: 0,
    processingCount: 0,
    // 登录授权弹窗
    showAuth: false,
    authStep: 1,
    authAvatar: '',   // 头像本地临时路径
    authNickname: '',
    authBusy: false,
    avatarReady: false, // 客户端是否已识别头像隐私 scope；false 时降级，避免点击无声无息
    aiTryon: false,
    // 会员码（到店出示给店员扫码识别）
    memberQrOpen: false,
    memberQrImg: '',
    memberQrName: '',
    memberQrPhone: '',
    memberQrPoints: 0,
    memberQrMsg: '',
    memberQrLoaded: false,
    displayName: '',
    // 开店资格（2026-12-03）：仅知遇会员显示开店入口
    fissionMember: false,
    storeApplyStatus: '',
    storeCode: ''
  },

  applyFeatureFlags(flags) {
    this.setData({ aiTryon: flags && flags.aiTryon === true });
  },

  onShow() {
    var flags = app.globalData.featureFlags || {};
    this.setData({ aiTryon: flags.aiTryon === true });
    this.probeAvatarScope();
    var user = wx.getStorageSync('userInfo') || app.globalData.userInfo;
    if (user && !user.avatar) {
      user.avatar = user.avatarUrl || '';
    }
    this.setData({ loggedIn: !!user, user: user, displayName: this.resolveDisplayName(user) });
    if (user) {
      this.loadUserData();
    }
  },

  // 昵称三级优先：后台顾客姓名 > 微信昵称 > 系统生成
  resolveDisplayName(u) {
    if (!u) return '';
    var name = u.name;            // 后台顾客姓名（StoreMember.name）
    var nick = u.nickname;        // 微信昵称
    var phone = u.phone || '';
    if (name && name.trim()) return name.trim();
    if (nick && nick.trim()) return nick.trim();
    var tail = phone && String(phone).length >= 4 ? String(phone).slice(-4) : '';
    return tail ? ('LensCabin会员' + tail) : 'LensCabin会员';
  },

  // 加载用户数据
  loadUserData() {
    var that = this;
    var token = wx.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    wx.request({
      url: app.globalData.apiBase + '/orders/list?page=1&limit=100',
      header: token ? { Authorization: 'Bearer ' + token } : {},
      success: function(res) {
        var d = res.data || {};
        var orders = d.orders || [];
        // 按状态统计（真实数据，不再使用写死数字）
        var pendingCount = 0, paidCount = 0, shippedCount = 0, processingCount = 0;
        orders.forEach(function(o) {
          var s = o.status || '';
          if (s === 'pending') pendingCount++;
          else if (s === 'paid') paidCount++;
          else if (s === 'shipped') shippedCount++;
          else if (s === 'processing') processingCount++;
        });
        that.setData({
          orderCount: d.total !== undefined ? d.total : orders.length,
          pendingCount: pendingCount,
          paidCount: paidCount,
          shippedCount: shippedCount,
          processingCount: processingCount
        });
      }
    });
    // 2026-11-17（LC-MP-COUNTER-1117）：统一统计接口，一次补齐试戴次数/优惠券数/积分/钱包
    // （此前 tryonCount、couponCount 从未赋值、积分与积分商城不同源）
    var token = wx.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    if (token) {
      wx.request({
        url: app.globalData.apiBase + '/member/stats',
        header: { Authorization: 'Bearer ' + token },
        success: function(res) {
          var d = res.data || {};
          if (d.success) {
            that.setData({
              tryonCount: d.tryonCount || 0,
              couponCount: d.couponCount || 0,
              points: d.points || 0,
              fissionMember: d.fissionMember === true,
              storeApplyStatus: d.storeApplyStatus || '',
              storeCode: d.storeCode || '',
              cashBalance: d.cashBalance !== undefined ? d.cashBalance : that.data.cashBalance,
              bonusBalance: d.bonusBalance !== undefined ? d.bonusBalance : that.data.bonusBalance
            });
          }
        }
      });
    }
    // 拉取会员钱包与积分（无 token 时的 openid 兜底通道）
    var openid = wx.getStorageSync('openid') || '';
    if (openid) {
      wx.request({
        url: app.globalData.apiBase + '/wechat/wallet?openid=' + openid + '&storeId=' + (app.globalData.storeId || 1),
        success: function(res) {
          var d = res.data || {};
          if (d.success) {
            that.setData({
              cashBalance: d.cashBalance !== undefined ? d.cashBalance : '0.00',
              bonusBalance: d.bonusBalance !== undefined ? d.bonusBalance : '0.00',
              points: d.points !== undefined ? d.points : that.data.points
            });
          }
        }
      });
    }
  },

  /**
   * 会员码：展开时按需加载，不占首屏请求
   * 码里是明文手机号，店员扫到后走 search-member?phone= 查询（手输与扫码同一条路）
   */
  toggleMemberQr() {
    var open = !this.data.memberQrOpen;
    this.setData({ memberQrOpen: open });
    if (open && !this.data.memberQrLoaded) {
      this.loadMemberQr();
    }
  },

  loadMemberQr() {
    var that = this;
    var openid = wx.getStorageSync('openid') || '';
    if (!openid) {
      this.setData({ memberQrMsg: '未取到微信身份，请退出后重新登录' });
      return;
    }
    this.setData({ memberQrMsg: '' });
    wx.request({
      url: app.globalData.apiBase + '/member/qrcode?openid=' + encodeURIComponent(openid)
            + '&storeId=' + (app.globalData.storeId || 1),
      header: this.authHeader(),
      success: function(res) {
        var d = res.data || {};
        if (d.success && d.qrcodeBase64) {
          that.setData({
            memberQrImg: d.qrcodeBase64,
            memberQrName: d.memberName || '',
            memberQrPhone: d.maskPhone || d.phone || '',
            memberQrPoints: d.points || 0,
            memberQrMsg: '',
            memberQrLoaded: true
          });
        } else {
          that.setData({ memberQrImg: '', memberQrMsg: d.error || '生成失败，请重试', memberQrLoaded: false });
        }
      },
      fail: function() {
        that.setData({ memberQrImg: '', memberQrMsg: '网络异常，请重试', memberQrLoaded: false });
      }
    });
  },

  authHeader() {
    var token = wx.getStorageSync('token') || '';
    return { Authorization: token ? 'Bearer ' + token : token };
  },

  /**
   * 探测客户端是否已加载《用户隐私保护指引》并识别头像 scope。
   * needAuthorization=true 时 open-type=chooseAvatar 点击会被微信静默拦截（既不弹选择器也不报错），
   * 因此未就绪时按钮降级为提示入口。与 login 页处理口径一致（2026-10-18）。
   */
  probeAvatarScope() {
    var that = this;
    if (wx.getPrivacySetting) {
      wx.getPrivacySetting({
        success: function(res) {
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

  // 头像能力不可用时给明确反馈，避免「点了没反应」
  hintAvatarUnavailable() {
    wx.showModal({
      title: '暂无法选择头像',
      content: '当前微信客户端未加载到本小程序的《用户隐私保护指引》，请先到登录页完成授权，或更新微信后重试。',
      showCancel: false,
      confirmText: '知道了'
    });
  },

  // ===== 登录授权弹窗 =====

  // 未登录点击：跳转登录页（微信一键登录）
  openAuth() {
    wx.navigateTo({ url: '/pages/login/login' });
  },

  closeAuth() {
    if (this.data.authBusy) return; // 提交中不允许关闭
    this.setData({ showAuth: false });
  },

  noop() {},

  // 弹窗：选择头像
  onAuthChooseAvatar(e) {
    var url = e.detail.avatarUrl;
    if (url) {
      this.setData({ authAvatar: url });
    }
  },

  // 弹窗：填写昵称
  onAuthNickname(e) {
    this.setData({ authNickname: e.detail.value || '' });
  },

  // 第一步 -> 第二步
  goAuthStep2() {
    if (!this.data.authAvatar) {
      wx.showToast({ title: '请先选择头像', icon: 'none' });
      return;
    }
    if (!this.data.authNickname) {
      wx.showToast({ title: '请先填写昵称', icon: 'none' });
      return;
    }
    this.setData({ authStep: 2 });
  },

  backAuthStep1() {
    this.setData({ authStep: 1 });
  },

  // 第二步：授权手机号 -> 完成登录（无头像时跳过上传，直接绑定手机号）
  onGetPhoneNumber(e) {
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

    // 步骤1：wx.login 拿 code
    wx.login({
      success: function(loginRes1) {
        if (!loginRes1.code) {
          that.failAuth('获取登录凭证失败');
          return;
        }
        // 步骤2：mini-login 建立账号（带昵称）
        wx.request({
          url: app.globalData.apiBase + '/wechat/mini-login',
          method: 'POST',
          data: { code: loginRes1.code, storeId: storeId, nickName: nickName },
          success: function(r1) {
            var d1 = r1.data || {};
            if (!d1.success) {
              that.failAuth(d1.error || '登录失败');
              return;
            }
            var openid = d1.openid;
            // 步骤3：有头像则先上传，无头像直接绑定手机号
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

  // 绑定手机号并拉取最终用户档案
  bindPhone(phoneCode, openid, storeId, avatarUrl) {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/wechat/mini-phone',
      method: 'POST',
      data: { code: phoneCode, openid: openid, storeId: storeId },
      success: function(rp) {
        var dp = rp.data || {};
        if (!dp.success) {
          that.failAuth(dp.error || '手机号绑定失败');
          return;
        }
        // 再次 login 拉取后台最新档案（头像+昵称+手机号）
        wx.login({
          success: function(loginRes2) {
            wx.request({
              url: app.globalData.apiBase + '/wechat/mini-login',
              method: 'POST',
              data: { code: loginRes2.code, storeId: storeId },
              success: function(r2) {
                var d2 = r2.data || {};
                if (!d2.success) {
                  that.failAuth(d2.error || '登录失败');
                  return;
                }
                var finalUser = d2.user || {};
                if (!finalUser.avatar) { finalUser.avatar = avatarUrl; }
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

  finishAuth(d, user) {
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
    this.setData({ showAuth: false, authBusy: false, loggedIn: true, user: user });
    this.loadUserData();
    wx.showToast({ title: '登录成功', icon: 'success' });
  },

  failAuth(msg) {
    wx.hideLoading();
    this.setData({ authBusy: false });
    wx.showModal({
      title: '登录未完成',
      content: msg || '请稍后重试',
      showCancel: false
    });
  },

  // ===== 已登录：更换头像（顶部头像按钮），上传后端 =====
  onChooseAvatar(e) {
    var that = this;
    var path = e.detail && e.detail.avatarUrl;
    if (!path) {
      /* 2026-11-18：失败要有明确反馈。之前直接 return，用户点了毫无反应。
         最常见原因：MP 后台《用户隐私保护指引》未声明头像收集类型
         （'chooseAvatar:fail api scope is not declared in the privacy agreement'）。 */
      var errMsg = (e.detail && e.detail.errMsg) || '';
      var scopeMissing = errMsg.indexOf('scope is not declared') >= 0
        || errMsg.indexOf('privacy') >= 0;
      wx.showToast({
        title: scopeMissing ? '头像授权暂不可用，请联系门店' : '未能获取头像，请重试',
        icon: 'none'
      });
      return;
    }
    var openid = wx.getStorageSync('openid');
    if (!openid) {
      var u0 = this.data.user || {};
      u0.avatar = path;
      this.setData({ user: u0 });
      return;
    }
    wx.showLoading({ title: '更新头像...', mask: true });
    wx.uploadFile({
      url: app.globalData.apiBase + '/wechat/avatar-upload',
      filePath: path,
      name: 'file',
      formData: { openid: openid },
      success: function(res) {
        wx.hideLoading();
        try {
          var r = JSON.parse(res.data);
          if (r.success && r.user) {
            var user = r.user;
            that.setData({ user: user });
            wx.setStorageSync('userInfo', user);
            app.globalData.userInfo = user;
            wx.showToast({ title: '头像已更新', icon: 'success' });
          } else {
            wx.showToast({ title: r.error || '更新失败', icon: 'none' });
          }
        } catch (err) {
          wx.showToast({ title: '更新失败', icon: 'none' });
        }
      },
      fail: function() {
        wx.hideLoading();
        wx.showToast({ title: '网络异常', icon: 'none' });
      }
    });
  },

  // 已登录：修改昵称（顶部昵称输入框失焦），同步后端
  onNicknameChange(e) {
    var that = this;
    var nickname = (e.detail.value || '').trim();
    if (!nickname) return;
    var openid = wx.getStorageSync('openid');
    var user = this.data.user || {};
    if (!openid) {
      user.nickname = nickname;
      this.setData({ user: user });
      return;
    }
    wx.request({
      url: app.globalData.apiBase + '/wechat/update-nickname',
      method: 'POST',
      data: { openid: openid, nickName: nickname },
      success: function(res) {
        var d = res.data || {};
        if (d.success && d.user) {
          that.setData({ user: d.user, displayName: that.resolveDisplayName(d.user) });
          wx.setStorageSync('userInfo', d.user);
          app.globalData.userInfo = d.user;
        }
      }
    });
  },

  // 退出登录
  logout() {
    var that = this;
    wx.showModal({
      title: '确认退出',
      content: '确定要退出登录吗？',
      success: function(res) {
        if (res.confirm) {
          app.globalData.userInfo = null;
          app.globalData.openid = null;
          app.globalData.userId = null;
          app.globalData.token = null;
          wx.removeStorageSync('userId');
          wx.removeStorageSync('openid');
          wx.removeStorageSync('token');
          wx.removeStorageSync('userInfo');
          that.setData({
            loggedIn: false,
            user: null,
            orderCount: 0,
            tryonCount: 0,
            couponCount: 0,
            points: 0
          });
          wx.showToast({ title: '已退出登录', icon: 'success' });
        }
      }
    });
  },

  // 跳转到订单列表
  // 钱包明细/充值
  goWalletDetail(e) {
    var type = (e.currentTarget.dataset && e.currentTarget.dataset.type) || 'cash';
    wx.navigateTo({ url: '/pages/wallet-detail/wallet-detail?type=' + type });
  },

  goOrders() {
    wx.navigateTo({ url: '/pages/orders/orders' });
  },
  goOrdersByStatus(e) {
    var status = e.currentTarget.dataset.status;
    wx.navigateTo({ url: '/pages/orders/orders?status=' + status });
  },
  goRefund() {
    wx.navigateTo({ url: '/pages/refund/refund' });
  },
  goTryonRecord() {
    wx.navigateTo({ url: '/pages/tryon-record/tryon-record' });
  },
  goFavorite() {
    wx.navigateTo({ url: '/pages/favorite/favorite' });
  },
  goAddress() {
    wx.navigateTo({ url: '/pages/address/address' });
  },
  goCoupon() {
    wx.navigateTo({ url: '/pages/coupon/coupon' });
  },
  // 2026-11-17 分享有礼：邀请好友授权成功得 ¥10 券
  goShareReward() {
    wx.navigateTo({ url: '/pages/share-reward/index' });
  },
  goPoints() {
    wx.navigateTo({ url: '/pages/points/points' });
  },
  goMember() {
    wx.navigateTo({ url: '/pages/member/member' });
  },
  // 申请开工厂直营店（2026-11-30）：未登录先去登录，登录后由页面自己带出手机号
  goStoreApply() {
    if (!this.data.loggedIn) {
      wx.navigateTo({ url: '/pages/login/login' });
      return;
    }
    // 2026-12-03：开店仅对知遇会员开放（入口已隐藏，这里做二次兜底）
    if (!this.data.fissionMember) {
      wx.showModal({
        title: '开店需知遇会员',
        content: '开通知遇会员即获得开店资格，不限区域。',
        confirmText: '去开通',
        cancelText: '再看看',
        success: function (r) {
          if (r.confirm) {
            wx.navigateTo({
              url: '/pages/zhiyu-promo/zhiyu-promo',
              fail: function (e) { app.navFail('知遇会员', e); }
            });
          }
        }
      });
      return;
    }
    wx.navigateTo({
      url: '/pages/store-apply/store-apply',
      fail: function (e) {
        app.navFail('申请开店', e);
      }
    });
  },
  goFission() {
    if (!this.data.loggedIn) {
      wx.navigateTo({ url: '/pages/login/login' });
      return;
    }
    wx.navigateTo({ url: '/pages/fission/fission' });
  },
  goHelp() {
    wx.navigateTo({ url: '/pages/help/help' });
  },
  goCustomerService() {
    // 2026-11-23（D10）：补 fail 回调，真机打不开时能直接看到 errMsg（便于定位路由/分包问题）
    wx.navigateTo({
      url: '/pages/customer-service/customer-service',
      fail: function(err) {
        console.log('打开客服页失败', err);
        wx.showToast({ title: '客服页打开失败：' + ((err && err.errMsg) || '未知错误'), icon: 'none' });
      }
    });
  },
  goAbout() {
    wx.showModal({
      title: '关于 LensCabin',
      content: 'LensCabin 试镜舱\n\n精选全球独立眼镜品牌，AI 智能试戴，足不出户选到最适合你的眼镜。\n\n版本：1.0.63',
      showCancel: false
    });
  },
  contactService() {
    wx.showModal({
      title: '联系客服',
      content: '客服电话：400-888-8888\n\n工作时间：9:00 - 21:00',
      showCancel: false
    });
  },
  goSettings() {
    wx.showActionSheet({
      itemList: ['清除缓存', '检查更新', '隐私政策', '用户协议'],
      success: function(res) {
        var items = ['清除缓存', '检查更新', '隐私政策', '用户协议'];
        var item = items[res.tapIndex];
        if (item === '清除缓存') {
          wx.clearStorageSync();
          wx.showToast({ title: '缓存已清除', icon: 'success' });
        } else if (item === '检查更新') {
          wx.showToast({ title: '已是最新版本', icon: 'success' });
        } else {
          wx.showModal({
            title: item,
            content: item + '内容加载中...\n\n如需查看完整内容，请联系客服。\n\n客服电话：400-888-8888',
            showCancel: false
          });
        }
      }
    });
  },

  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: app.sharePath('/pages/index/index')
    };
  }
});
