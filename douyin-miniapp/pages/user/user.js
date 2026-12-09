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
    aiTryon: false,
    // 知遇会员 / 开店状态（来自 /member/stats，与微信端同源）
    fissionMember: false,
    storeApplyStatus: '',
    storeCode: '',
    // 会员码：展开时按需加载，不占首屏请求
    memberQrOpen: false,
    memberQrImg: '',
    memberQrName: '',
    memberQrPhone: '',
    memberQrPoints: 0,
    memberQrMsg: '',
    memberQrLoaded: false
  },

  applyFeatureFlags(flags) {
    this.setData({ aiTryon: flags && flags.aiTryon === true });
  },

  onShow() {
    var flags = app.globalData.featureFlags || {};
    this.setData({ aiTryon: flags.aiTryon === true });
    var user = tt.getStorageSync('userInfo') || app.globalData.userInfo;
    if (user && !user.avatar) {
      user.avatar = user.avatarUrl || '';
    }
    this.setData({ loggedIn: !!user, user: user });
    if (user) {
      this.loadUserData();
    }
  },

  // 加载用户数据
  loadUserData() {
    var that = this;
    var token = tt.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    tt.request({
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
    // 统一统计接口（与微信端同源）：一次补齐试戴次数/优惠券数/积分/会员状态/钱包
    var token2 = tt.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    if (token2) {
      tt.request({
        url: app.globalData.apiBase + '/member/stats',
        header: { Authorization: 'Bearer ' + token2 },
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
    var openid = tt.getStorageSync('openid') || '';
    if (openid) {
      tt.request({
        url: app.globalData.apiBase + '/douyin/wallet?openid=' + openid + '&storeId=' + (app.globalData.storeId || 1),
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

  // ===== 登录授权弹窗 =====

  // 未登录点击：跳转登录页（微信一键登录）
  openAuth() {
    tt.navigateTo({ url: '/pages/login/login' });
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
      tt.showToast({ title: '请先选择头像', icon: 'none' });
      return;
    }
    if (!this.data.authNickname) {
      tt.showToast({ title: '请先填写昵称', icon: 'none' });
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
      tt.showToast({ title: '您已取消手机号授权', icon: 'none' });
      return;
    }
    if (this.data.authBusy) return;
    this.setData({ authBusy: true });
    tt.showLoading({ title: '登录中...', mask: true });

    var storeId = app.globalData.storeId || 1;
    var nickName = this.data.authNickname || 'LensCabin会员';
    var avatarPath = this.data.authAvatar;

    // 步骤1：tt.login 拿 code
    tt.login({
      success: function(loginRes1) {
        if (!loginRes1.code) {
          that.failAuth('获取登录凭证失败');
          return;
        }
        // 步骤2：mini-login 建立账号（带昵称）
        tt.request({
          url: app.globalData.apiBase + '/douyin/mini-login',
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
              tt.uploadFile({
                url: app.globalData.apiBase + '/douyin/avatar-upload',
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
    tt.request({
      url: app.globalData.apiBase + '/douyin/mini-phone',
      method: 'POST',
      data: { code: phoneCode, openid: openid, storeId: storeId },
      success: function(rp) {
        var dp = rp.data || {};
        if (!dp.success) {
          that.failAuth(dp.error || '手机号绑定失败');
          return;
        }
        // 再次 login 拉取后台最新档案（头像+昵称+手机号）
        tt.login({
          success: function(loginRes2) {
            tt.request({
              url: app.globalData.apiBase + '/douyin/mini-login',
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

    tt.setStorageSync('userInfo', user);
    tt.setStorageSync('userId', userId);
    tt.setStorageSync('openid', d.openid);
    tt.setStorageSync('token', app.globalData.token);

    tt.hideLoading();
    this.setData({ showAuth: false, authBusy: false, loggedIn: true, user: user });
    this.loadUserData();
    tt.showToast({ title: '登录成功', icon: 'success' });
  },

  failAuth(msg) {
    tt.hideLoading();
    this.setData({ authBusy: false });
    tt.showModal({
      title: '登录未完成',
      content: msg || '请稍后重试',
      showCancel: false
    });
  },

  // ===== 已登录：更换头像/昵称（顶部按钮，抖音 getUserInfo 返回头像+昵称），同步后端 =====
  onGetUserInfo(e) {
    var that = this;
    var d = e.detail || {};
    if (d.errMsg && d.errMsg.indexOf('ok') < 0) {
      tt.showToast({ title: '未获取到头像昵称', icon: 'none' });
      return;
    }
    var path = d.avatarUrl || '';
    var nick = d.nickName || '';
    var openid = tt.getStorageSync('openid');
    var user = this.data.user || {};
    if (!openid) {
      if (path) user.avatar = path;
      if (nick) user.nickname = nick;
      this.setData({ user: user });
      return;
    }
    tt.showLoading({ title: '更新资料...', mask: true });
    // 昵称同步后端
    if (nick) {
      tt.request({
        url: app.globalData.apiBase + '/douyin/update-nickname',
        method: 'POST',
        data: { openid: openid, nickName: nick },
        success: function(res) {
          var d2 = res.data || {};
          if (d2.success && d2.user) {
            that.setData({ user: d2.user });
            tt.setStorageSync('userInfo', d2.user);
            app.globalData.userInfo = d2.user;
          }
        },
        fail: function() {}
      });
    }
    // 头像同步后端
    if (path) {
      tt.uploadFile({
        url: app.globalData.apiBase + '/douyin/avatar-upload',
        filePath: path,
        name: 'file',
        formData: { openid: openid },
        success: function(res) {
          tt.hideLoading();
          try {
            var r = JSON.parse(res.data);
            if (r.success && r.user) {
              that.setData({ user: r.user });
              tt.setStorageSync('userInfo', r.user);
              app.globalData.userInfo = r.user;
              tt.showToast({ title: '头像已更新', icon: 'success' });
            } else {
              tt.showToast({ title: r.error || '更新失败', icon: 'none' });
            }
          } catch (err) {
            tt.showToast({ title: '更新失败', icon: 'none' });
          }
        },
        fail: function() {
          tt.hideLoading();
          tt.showToast({ title: '网络异常', icon: 'none' });
        }
      });
    } else {
      tt.hideLoading();
    }
  },

  // 已登录：修改昵称（顶部昵称输入框失焦），同步后端
  onNicknameChange(e) {
    var that = this;
    var nickname = (e.detail.value || '').trim();
    if (!nickname) return;
    var openid = tt.getStorageSync('openid');
    var user = this.data.user || {};
    if (!openid) {
      user.nickname = nickname;
      this.setData({ user: user });
      return;
    }
    tt.request({
      url: app.globalData.apiBase + '/douyin/update-nickname',
      method: 'POST',
      data: { openid: openid, nickName: nickname },
      success: function(res) {
        var d = res.data || {};
        if (d.success && d.user) {
          that.setData({ user: d.user });
          tt.setStorageSync('userInfo', d.user);
          app.globalData.userInfo = d.user;
        }
      }
    });
  },

  // 退出登录
  logout() {
    var that = this;
    tt.showModal({
      title: '确认退出',
      content: '确定要退出登录吗？',
      success: function(res) {
        if (res.confirm) {
          app.globalData.userInfo = null;
          app.globalData.openid = null;
          app.globalData.userId = null;
          app.globalData.token = null;
          tt.removeStorageSync('userId');
          tt.removeStorageSync('openid');
          tt.removeStorageSync('token');
          tt.removeStorageSync('userInfo');
          that.setData({
            loggedIn: false,
            user: null,
            orderCount: 0,
            tryonCount: 0,
            couponCount: 0,
            points: 0
          });
          tt.showToast({ title: '已退出登录', icon: 'success' });
        }
      }
    });
  },

  // 跳转到订单列表
  // 钱包明细/充值
  goWalletDetail(e) {
    var type = (e.currentTarget.dataset && e.currentTarget.dataset.type) || 'cash';
    tt.navigateTo({ url: '/pages/wallet-detail/wallet-detail?type=' + type });
  },

  goOrders() {
    tt.navigateTo({ url: '/pages/orders/orders' });
  },
  goOrdersByStatus(e) {
    var status = e.currentTarget.dataset.status;
    tt.navigateTo({ url: '/pages/orders/orders?status=' + status });
  },
  goRefund() {
    tt.navigateTo({ url: '/pages/refund/refund' });
  },
  goTryonRecord() {
    tt.navigateTo({ url: '/pages/tryon-record/tryon-record' });
  },
  goFavorite() {
    tt.navigateTo({ url: '/pages/favorite/favorite' });
  },
  goAddress() {
    tt.navigateTo({ url: '/pages/address/address' });
  },
  goCoupon() {
    tt.navigateTo({ url: '/pages/coupon/coupon' });
  },
  goPoints() {
    tt.navigateTo({ url: '/pages/points/points' });
  },
  goMember() {
    tt.navigateTo({ url: '/pages/member/member' });
  },
  goFission() {
    tt.navigateTo({ url: '/pages/fission/fission' });
  },
  /* ---------------- 会员码 ---------------- */

  authHeader() {
    var token = tt.getStorageSync('token') || '';
    return { Authorization: token ? 'Bearer ' + token : token };
  },

  /**
   * 会员码：展开时按需加载，不占首屏请求
   * 码里是明文手机号，店员扫到后走 search-member?phone= 查询（与手输同一条路）
   */
  toggleMemberQr() {
    var open = !this.data.memberQrOpen;
    this.setData({ memberQrOpen: open });
    if (open && !this.data.memberQrLoaded) this.loadMemberQr();
  },

  loadMemberQr() {
    var that = this;
    var openid = tt.getStorageSync('openid') || '';
    if (!openid) {
      this.setData({ memberQrMsg: '未取到抖音身份，请退出后重新登录' });
      return;
    }
    this.setData({ memberQrMsg: '' });
    tt.request({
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

  /* ---------------- 分享有礼 / 开店 / 客服 ---------------- */

  goShareReward() {
    tt.navigateTo({ url: '/pages/share-reward/index' });
  },

  // 申请开工厂直营店：未登录先去登录；仅知遇会员可申请
  goStoreApply() {
    if (!this.data.loggedIn) {
      tt.navigateTo({ url: '/pages/login/login' });
      return;
    }
    if (!this.data.fissionMember) {
      tt.showModal({
        title: '开店需知遇会员',
        content: '开通知遇会员即获得开店资格，不限区域。',
        confirmText: '去开通',
        cancelText: '再看看',
        success: function (r) {
          if (r.confirm) tt.navigateTo({ url: '/pages/zhiyu-promo/zhiyu-promo' });
        }
      });
      return;
    }
    tt.navigateTo({ url: '/pages/store-apply/store-apply' });
  },

  goCustomerService() {
    tt.navigateTo({
      url: '/pages/customer-service/customer-service',
      fail: function (err) {
        tt.showToast({ title: '客服页打开失败：' + ((err && err.errMsg) || '未知错误'), icon: 'none' });
      }
    });
  },

  goHelp() {
    tt.navigateTo({ url: '/pages/help/help' });
  },
  goAbout() {
    tt.showModal({
      title: '关于 LensCabin',
      content: 'LensCabin 试镜舱\n\n精选全球独立眼镜品牌，AI 智能试戴，足不出户选到最适合你的眼镜。\n\n版本：1.0.61',
      showCancel: false
    });
  },
  contactService() {
    tt.showModal({
      title: '联系客服',
      content: '客服电话：400-888-8888\n\n工作时间：9:00 - 21:00',
      showCancel: false
    });
  },
  goSettings() {
    tt.showActionSheet({
      itemList: ['清除缓存', '检查更新', '隐私政策', '用户协议'],
      success: function(res) {
        var items = ['清除缓存', '检查更新', '隐私政策', '用户协议'];
        var item = items[res.tapIndex];
        if (item === '清除缓存') {
          tt.clearStorageSync();
          tt.showToast({ title: '缓存已清除', icon: 'success' });
        } else if (item === '检查更新') {
          tt.showToast({ title: '已是最新版本', icon: 'success' });
        } else {
          tt.showModal({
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
      path: '/pages/index/index'
    };
  }
});
