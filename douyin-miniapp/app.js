// LensCabin 试镜舱 - 小程序入口
App({
  globalData: {
    // API基础地址
    apiBase: 'https://lenscabin.com/api/v1',
    siteBase: 'https://lenscabin.com',

    // 用户信息
    userInfo: null,
    openid: null,
    storeId: null,
    // 扫码进店：本次进店门店（店主专属码带来），与登录态 storeId 互不覆盖
    entryStoreId: null,
    entryStoreCode: null,
    token: null,

    // 购物车
    cartCount: 0,

    // 系统信息
    systemInfo: null,
    menuButtonBounding: null,

    // 功能开关（AI 试戴等；默认关闭，onLaunch 从后台拉取最新）
    featureFlags: { aiTryon: false }
  },

  onLaunch(options) {
    var that = this;

    // 分享有礼：分享卡片带 inviter=<userId>，进小程序先记下待绑定邀请人
    this.captureInviter(options);
    // 扫码进店：店主专属码 scene=c{门店编号}
    this.resolveEntryStore(options);

    // 获取系统信息
    try {
      that.globalData.systemInfo = tt.getSystemInfoSync();
      that.globalData.menuButtonBounding = tt.getMenuButtonBoundingClientRect();
    } catch (e) {
      console.error('获取系统信息失败', e);
    }

    // 检查本地登录状态
    var userInfo = tt.getStorageSync('userInfo');
    var token = tt.getStorageSync('token');
    if (userInfo && token) {
      that.globalData.userInfo = userInfo;
      that.globalData.token = token;
      that.globalData.openid = userInfo.openid || tt.getStorageSync('openid') || null;
      that.globalData.userId = tt.getStorageSync('userId') || null;
      that.globalData.storeId = userInfo.storeId || null;
    }

    // 检查本地登录状态（不自动发起授权，需要用户主动点击登录）
    var localUserInfo = tt.getStorageSync('userInfo');
    var localToken = tt.getStorageSync('token');
    if (localUserInfo) {
      that.globalData.userInfo = localUserInfo;
      that.globalData.token = localToken || null;
      that.globalData.openid = localUserInfo.openid || tt.getStorageSync('openid') || null;
      that.globalData.userId = tt.getStorageSync('userId') || null;
      console.log('恢复本地登录状态:', localUserInfo.nickname || '未知用户');
    }

    // 拉取功能开关（AI 试戴等）
    that.loadFeatureFlags();

    // 更新购物车数量
    that.updateCartCount();
  },

  onShow(options) {
    // 小程序已在后台时从分享卡片再次进入，onLaunch 不会再触发
    this.captureInviter(options);
    // 页面显示时更新购物车数量
    this.updateCartCount();
  },

  /**
   * 分享有礼：给分享路径附加 inviter=<userId>（登录态才带）。
   * 页面 onShareAppMessage 里包一层：path: app.sharePath('/pages/index/index')。
   */
  sharePath: function (path) {
    try {
      var uid = tt.getStorageSync('userId');
      if (uid && path && path.indexOf('inviter=') === -1) {
        return path + (path.indexOf('?') === -1 ? '?' : '&') + 'inviter=' + uid;
      }
    } catch (e) { /* 分享绝不能被参数搞挂 */ }
    return path;
  },

  /** 从启动/显示参数里捕获分享人；自己点自己的卡片不记录 */
  captureInviter: function (options) {
    try {
      var q = (options && options.query) || {};
      var inviter = q.inviter || '';
      if (!inviter && q.scene) {
        var scene = decodeURIComponent(q.scene);
        if (scene.indexOf('pt:') === 0) inviter = scene.substring(3);
      }
      inviter = String(inviter || '').trim();
      if (!/^\d+$/.test(inviter)) return;
      var myId = tt.getStorageSync('userId');
      if (myId && String(myId) === inviter) return;
      tt.setStorageSync('pendingInviter', inviter);
    } catch (e) { /* 不影响启动 */ }
  },

  /**
   * 扫码进店（店主专属小程序码 scene=c{门店编号}）。
   * 只认 ^c\d+$ 的 scene，解析成功后换 storeId，并通知当前页 onStoreResolved 重刷。
   */
  resolveEntryStore: function (options) {
    var that = this;
    try {
      var q = (options && options.query) || {};
      var raw = options && options.scene ? options.scene : q.scene;
      if (!raw) return;
      var scene = decodeURIComponent(String(raw)).trim();
      var m = /^c(\d{1,10})$/.exec(scene);
      if (!m) return;
      var code = m[1];

      tt.request({
        url: (that.globalData.siteBase || 'https://lenscabin.com') + '/api/store/by-code?code=' + code,
        method: 'GET',
        success: function (res) {
          var d = res.data || {};
          if (!d.success || !d.data) {
            console.warn('[entry] 工厂店码无效:', code, d.message);
            return;
          }
          var info = d.data;
          try {
            tt.setStorageSync('lc_entry_store_id', info.storeId);
            tt.setStorageSync('lc_entry_store_code', info.storeCode || code);
            tt.setStorageSync('lc_entry_store_name', info.storeName || '');
          } catch (e) { /* 存不进去也不影响本页 */ }
          that.globalData.entryStoreId = info.storeId;
          that.globalData.entryStoreCode = info.storeCode || code;

          var pages = (typeof getCurrentPages === 'function' && getCurrentPages()) || [];
          var cur = pages.length ? pages[pages.length - 1] : null;
          if (cur && typeof cur.onStoreResolved === 'function') cur.onStoreResolved(info);
        },
        fail: function (err) {
          console.warn('[entry] 工厂店码解析失败:', err);
        }
      });
    } catch (e) { /* 不影响启动 */ }
  },

  /** 本次进店门店 ID；没有扫码记录时回落平台旗舰店 1 */
  getEntryStoreId: function () {
    if (this.globalData.entryStoreId) return this.globalData.entryStoreId;
    var id = 0;
    try { id = Number(tt.getStorageSync('lc_entry_store_id')) || 0; } catch (e) {}
    return id > 0 ? id : 1;
  },

  /** 本次进店门店编号（如 866），未扫码进店返回空串 */
  getEntryStoreCode: function () {
    try { return tt.getStorageSync('lc_entry_store_code') || ''; } catch (e) { return ''; }
  },

  /**
   * 知遇会员访问资格校验（与微信端同口径）
   * 未登录或已登录但未入会，一律不放行；网络异常降级放行（页面自己渲染未入会引导）。
   */
  checkFissionAccess: function (onPass, onDeny) {
    var token = tt.getStorageSync('token') || (this.globalData && this.globalData.token) || '';
    var openid = tt.getStorageSync('openid') || (this.globalData && this.globalData.openid) || '';
    if (!token || !openid) {
      if (onDeny) { onDeny({ type: 'login' }); return; }
      tt.showModal({
        title: '请先登录',
        content: '查看知遇会员需要先登录账号',
        confirmText: '去登录',
        cancelText: '返回',
        success: function (res) {
          if (res.confirm) tt.navigateTo({ url: '/pages/login/login' });
          else tt.navigateBack();
        }
      });
      return;
    }
    var that = this;
    tt.request({
      url: that.globalData.apiBase + '/fission/plans?storeId=' + (that.globalData.storeId || 1),
      success: function (pr) {
        var plans = (pr.data && pr.data.plans) || [];
        var plan = plans.length ? plans[0] : null;
        var planId = plan ? plan.id : 1;
        tt.request({
          url: that.globalData.apiBase + '/fission/my?planId=' + planId,
          header: { Authorization: 'Bearer ' + token },
          success: function (res) {
            var d = res.data || {};
            if (d.success && d.member) {
              if (onPass) onPass(d.member, plan);
            } else if (onDeny) {
              onDeny({ type: 'notmember', error: d.error || '' });
            } else {
              tt.showModal({
                title: '暂不可进入',
                content: d.error || '需先购买知遇会员活动商品才能进入',
                showCancel: false,
                confirmText: '知道了',
                success: function () { tt.navigateBack(); }
              });
            }
          },
          fail: function () {
            tt.showToast({ title: '网络异常，请重试', icon: 'none' });
            if (onPass) onPass(null, null);
          }
        });
      },
      fail: function () {
        tt.showToast({ title: '网络异常，请重试', icon: 'none' });
        if (onPass) onPass(null, null);
      }
    });
  },

  // 拉取功能开关：先用缓存保证首帧，再异步更新；失败保持缓存/默认
  loadFeatureFlags: function() {
    var that = this;
    var cached = tt.getStorageSync('featureFlags');
    if (cached) {
      that.globalData.featureFlags = cached;
    }
    tt.request({
      url: that.globalData.apiBase + '/store/feature-flags?storeId=' + (that.globalData.storeId || 1),
      method: 'GET',
      success: function(res) {
        if (res.data && res.data.success && res.data.flags) {
          that.globalData.featureFlags = res.data.flags;
          tt.setStorageSync('featureFlags', res.data.flags);
          that.refreshTabBar();
          // 通知当前页面刷新功能入口
          try {
            var pages = getCurrentPages();
            var cur = pages[pages.length - 1];
            if (cur && cur.applyFeatureFlags) cur.applyFeatureFlags(that.globalData.featureFlags);
          } catch (e) {}
        }
      }
    });
  },

  // 刷新当前页自定义 tabBar
  refreshTabBar: function() {
    try {
      var pages = getCurrentPages();
      var cur = pages[pages.length - 1];
      if (cur && cur.getTabBar) {
        var tb = cur.getTabBar();
        if (tb && tb.updateFromApp) tb.updateFromApp();
      }
    } catch (e) {}
  },

  // 更新购物车数量
  updateCartCount: function() {
    var cart = tt.getStorageSync('cart') || [];
    var count = 0;
    for (var i = 0; i < cart.length; i++) {
      count += cart[i].quantity || 1;
    }
    this.globalData.cartCount = count;

    // 自定义 tabBar：刷新组件上的购物车角标
    this.refreshTabBar();
  },

  // 添加到购物车
  addToCart: function(product) {
    var cart = tt.getStorageSync('cart') || [];
    var idx = cart.findIndex(function(item) {
      return item.id == product.id;
    });

    if (idx >= 0) {
      cart[idx].quantity += 1;
    } else {
      cart.push({
        id: product.id,
        name: product.name,
        price: Number(product.price),
        image: product.mainImage || product.image,
        quantity: 1,
        brand: product.brand || '',
        color: product.color || null
      });
    }

    tt.setStorageSync('cart', cart);
    this.updateCartCount();
    return cart;
  },

  // 从购物车移除
  removeFromCart: function(productId) {
    var cart = tt.getStorageSync('cart') || [];
    cart = cart.filter(function(item) {
      return item.id != productId;
    });
    tt.setStorageSync('cart', cart);
    this.updateCartCount();
    return cart;
  },

  // 清空购物车
  clearCart: function() {
    tt.setStorageSync('cart', []);
    this.updateCartCount();
  },

  // 检查登录状态
  checkLogin: function() {
    return !!this.globalData.userInfo;
  },

  // 是否已授权登录（有 openid 即视为已登录）
  isWechatAuthorized: function() {
    return !!(this.globalData.openid || (this.globalData.userInfo && this.globalData.userInfo.openid) || tt.getStorageSync('openid'));
  },

  // 要求登录：跳转到登录页，登录成功后返回当前页面
  requireLogin: function() {
    if (!this.checkLogin()) {
      tt.showModal({
        title: '需要登录',
        content: '该功能需要登录后才能使用，是否立即登录？',
        confirmText: '去登录',
        success: function(res) {
          if (res.confirm) {
            tt.navigateTo({ url: '/pages/login/login' });
          }
        }
      });
      return false;
    }
    return true;
  },

  // 要求授权登录：检查是否已通过抖音授权获取 openid（提交订单等需要 openid 的操作）
  // 仅有本地登录态但没有 openid 时，会提示先完成授权登录
  requireWechatLogin: function() {
    var openid = this.globalData.openid || (this.globalData.userInfo && this.globalData.userInfo.openid) || tt.getStorageSync('openid');
    if (!openid) {
      tt.showModal({
        title: '需要登录',
        content: '提交订单前需要先完成抖音授权登录，是否立即登录？',
        confirmText: '去登录',
        success: function(res) {
          if (res.confirm) {
            tt.navigateTo({ url: '/pages/login/login' });
          }
        }
      });
      return false;
    }
    return true;
  },

  // 全局错误处理
  onError: function(msg) {
    console.error('小程序错误:', msg);
  },

  // 全局未处理的Promise拒绝
  onUnhandledRejection: function(res) {
    console.error('未处理的Promise拒绝:', res);
  }
});
