// LensCabin 试镜舱 - 小程序入口

// 导航兜底：把「点了没反应」变成可见错误（2026-10-20）
// 背景：知遇会员未登录弹窗的「去登录 / 返回」点了没反应——根因是 wx.navigateBack 在页面栈只有 1 层时
// 必然失败，而导航调用没写 fail 回调，失败既无提示也无日志，用户只能看到「没反应」。
function navFail(where, e) {
  var msg = (e && e.errMsg) || '未知错误';
  console.error('[nav] ' + where + ' 失败: ' + msg);
  wx.showToast({ title: where + '失败：' + msg, icon: 'none', duration: 3500 });
}

// 返回上一页；页面栈只有 1 层时（开发者工具自定义编译直接打开本页就属此类）改回首页 tab，
// 否则 navigateBack 必然报错且静默
function backOrHome(where) {
  var pages = (typeof getCurrentPages === 'function' && getCurrentPages()) || [];
  if (pages.length > 1) {
    wx.navigateBack({
      fail: function(e) {
        navFail(where || '返回', e);
        wx.switchTab({ url: '/pages/index/index', fail: function(e2) { navFail('回首页', e2); } });
      }
    });
  } else {
    wx.switchTab({ url: '/pages/index/index', fail: function(e) { navFail('回首页', e); } });
  }
}

App({
  // 供页面复用的导航兜底（2026-10-20）
  navFail: navFail,
  backOrHome: backOrHome,

  /**
   * 2026-11-17 分享有礼：给分享路径附加 inviter=<userId>（登录态才带）。
   * 页面 onShareAppMessage 里包一层：path: app.sharePath('/pages/index/index')。
   * 好友点开卡片 → captureInviter 捕获 → 登录授权成功 → 分享人得 ¥10 券。
   */
  sharePath: function (path) {
    try {
      var uid = wx.getStorageSync('userId');
      if (uid && path && path.indexOf('inviter=') === -1) {
        return path + (path.indexOf('?') === -1 ? '?' : '&') + 'inviter=' + uid;
      }
    } catch (e) { /* 分享绝不能被参数搞挂 */ }
    return path;
  },

  globalData: {
    // API基础地址
    apiBase: 'https://lenscabin.com/api/v1',
    siteBase: 'https://lenscabin.com',

    // 用户信息
    userInfo: null,
    openid: null,
    storeId: null,
    // 2026-11-30 扫码进店：本次进店门店（店主专属码带来），与上面登录态 storeId 互不覆盖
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

    // 2026-11-17 分享有礼：好友点开分享卡片进小程序时，捕获分享人 ID 存为「待绑定邀请人」。
    // 必须在恢复登录态之前跑：已登录用户点开卡片也可能重锁关系（后端 inviteBy 首次锁定幂等）。
    this.captureInviter(options);

    // 2026-11-30 扫码进店：店主专属小程序码 scene=c{门店编号}。
    // 命中就把这家店记为「本次进店门店」，首页装修、首单活动、下单归属都按它走。
    this.resolveEntryStore(options);

    // 隐私授权处理：当调用隐私接口（chooseAvatar / getPhoneNumber 等）时，
    // 微信会拦截并回调此函数。弹窗让用户确认后调用 resolve 继续；拒绝则不调用。
    // 注意：这仅在后台《隐私保护指引》已声明对应 scope 且客户端已加载到协议时才会触发。
    if (wx.onNeedPrivacyAuthorize) {
      wx.onNeedPrivacyAuthorize(function (resolve, eventInfo) {
        wx.showModal({
          title: '隐私授权提示',
          content: '在使用该功能前，需要您同意《小程序用户隐私保护指引》',
          confirmText: '同意并继续',
          cancelText: '暂不使用',
          success: function (res) {
            if (res.confirm) {
              resolve({ event: 'agree' });
            }
            // 拒绝时不调用 resolve，隐私接口会自动 fail，不影响已登录态
          }
        });
      });
    }

    // 获取系统信息
    try {
      that.globalData.systemInfo = wx.getSystemInfoSync();
      that.globalData.menuButtonBounding = wx.getMenuButtonBoundingClientRect();
    } catch (e) {
      console.error('获取系统信息失败', e);
    }

    // 检查本地登录状态
    var userInfo = wx.getStorageSync('userInfo');
    var token = wx.getStorageSync('token');
    if (userInfo && token) {
      that.globalData.userInfo = userInfo;
      that.globalData.token = token;
      that.globalData.openid = userInfo.openid || wx.getStorageSync('openid') || null;
      that.globalData.userId = wx.getStorageSync('userId') || null;
      that.globalData.storeId = userInfo.storeId || null;
    }

    // 检查本地登录状态（不自动发起授权，需要用户主动点击登录）
    var localUserInfo = wx.getStorageSync('userInfo');
    var localToken = wx.getStorageSync('token');
    if (localUserInfo) {
      that.globalData.userInfo = localUserInfo;
      that.globalData.token = localToken || null;
      that.globalData.openid = localUserInfo.openid || wx.getStorageSync('openid') || null;
      that.globalData.userId = wx.getStorageSync('userId') || null;
      console.log('恢复本地登录状态:', localUserInfo.nickname || '未知用户');
    }

    // 拉取功能开关（AI 试戴等）
    that.loadFeatureFlags();

    // 更新购物车数量
    that.updateCartCount();
  },

  onShow(options) {
    // 2026-11-17 分享有礼：小程序已在后台运行时，从分享卡片再次进入也走 onShow（onLaunch 不会再触发）
    this.captureInviter(options);
    // 页面显示时更新购物车数量
    this.updateCartCount();
  },

  /**
   * 2026-11-17 分享有礼：从启动/显示参数里捕获分享人。
   * 兼容三种入口：
   *   1. 分享卡片 path 查询参数 inviter=<userId>（onShareAppMessage 统一附加）
   *   2. 扫小程序码 scene=pt:<userId>（fission 推广码，同一套邀请关系）
   *   3. 分享卡片转发时的 query 原样透传
   * 自己点自己的分享卡片不记录；拿到后写入 pendingInviter，登录时作为 promoterId 上送后端。
   */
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
      var myId = wx.getStorageSync('userId');
      if (myId && String(myId) === inviter) return; // 自己分享→自己点，不算邀请
      wx.setStorageSync('pendingInviter', inviter);
    } catch (e) { /* 不影响启动 */ }
  },

  /**
   * 2026-11-30 扫码进店（店主专属小程序码 scene=c{门店编号}）。
   *
   * 与登录态里的 storeId 分开存：userInfo.storeId 是顾客自己在平台的归属店，
   * 而「本次进店门店」是这张码带来的店，两者不能互相覆盖。
   *
   * 约定：
   *   - 只认 ^c\d+$ 的 scene，其它 scene（pt: 试戴邀请、kiosk: 等）一律不动；
   *   - 解析成功后才请求后端换 storeId，失败保留上一次记住的店，不清空；
   *   - 换到店后通知当前页（首页有 onStoreResolved）立即按新店重刷，避免首屏还是平台店。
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

      wx.request({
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
            wx.setStorageSync('lc_entry_store_id', info.storeId);
            wx.setStorageSync('lc_entry_store_code', info.storeCode || code);
            wx.setStorageSync('lc_entry_store_name', info.storeName || '');
          } catch (e) { /* 存不进去也不影响本页 */ }
          that.globalData.entryStoreId = info.storeId;
          that.globalData.entryStoreCode = info.storeCode || code;

          var pages = (typeof getCurrentPages === 'function' && getCurrentPages()) || [];
          var cur = pages.length ? pages[pages.length - 1] : null;
          if (cur && typeof cur.onStoreResolved === 'function') {
            cur.onStoreResolved(info);
          }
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
    try { id = Number(wx.getStorageSync('lc_entry_store_id')) || 0; } catch (e) {}
    return id > 0 ? id : 1;
  },

  /** 本次进店门店编号（如 866），未扫码进店返回空串 */
  getEntryStoreCode: function () {
    try { return wx.getStorageSync('lc_entry_store_code') || ''; } catch (e) { return ''; }
  },

  /**
   * 知遇会员访问资格校验（2026-10-19）
   * 未登录（无 openid/token）或已登录但未购买知遇会员，一律不放行。
   * @param {Function} onPass 校验通过后回调，入参 (member, plan)
   * @param {Function} onDeny 可选。不放行时回调，入参 {type:'login'|'notmember', error}
   *   ★ 传了 onDeny 就**不弹原生 modal**，由页面自己渲染拦截层 ——
   *     原生 wx.showModal 在开发者工具里 success 回调不可靠（点了没反应），页面内按钮才 100% 可点。
   */
  checkFissionAccess: function(onPass, onDeny) {
    var token = wx.getStorageSync('token') || (this.globalData && this.globalData.token) || '';
    var openid = wx.getStorageSync('openid') || (this.globalData && this.globalData.openid) || '';
    if (!token || !openid) {
      if (onDeny) { onDeny({ type: 'login' }); return; }
      wx.showModal({
        title: '请先登录',
        content: '查看知遇会员需要先登录账号',
        confirmText: '去登录',
        cancelText: '返回',
        success: function(res) {
          if (res.confirm) {
            wx.navigateTo({
              url: '/pages/login/login',
              fail: function(e) { navFail('跳转登录页', e); }
            });
          } else {
            backOrHome('返回');
          }
        },
        fail: function(e) { navFail('弹出登录提示', e); }
      });
      return;
    }
    var that = this;
    wx.request({
      url: that.globalData.apiBase + '/fission/plans?storeId=' + (that.globalData.storeId || 1),
      success: function(pr) {
        var plans = (pr.data && pr.data.plans) || [];
        var plan = plans.length ? plans[0] : null;
        var planId = plan ? plan.id : 1;
        wx.request({
          url: that.globalData.apiBase + '/fission/my?planId=' + planId,
          header: { Authorization: 'Bearer ' + token },
          success: function(res) {
            var d = res.data || {};
            if (d.success && d.member) {
              if (onPass) onPass(d.member, plan);
            } else if (onDeny) {
              onDeny({ type: 'notmember', error: d.error || '' });
            } else {
              wx.showModal({
                title: '暂不可进入',
                content: d.error || '需先购买知遇会员活动商品才能进入',
                showCancel: false,
                confirmText: '知道了',
                success: function() { backOrHome('返回'); },
                fail: function(e) { navFail('弹出提示', e); }
              });
            }
          },
          // 网络异常无法判断资格时降级放行，页面会渲染「未入会」引导，不泄露会员数据
          fail: function() {
            wx.showToast({ title: '网络异常，请重试', icon: 'none' });
            if (onPass) onPass(null, null);
          }
        });
      },
      fail: function() {
        wx.showToast({ title: '网络异常，请重试', icon: 'none' });
        if (onPass) onPass(null, null);
      }
    });
  },

  // 拉取功能开关：先用缓存保证首帧，再异步更新；失败保持缓存/默认
  loadFeatureFlags: function() {
    var that = this;
    var cached = wx.getStorageSync('featureFlags');
    if (cached) {
      /* 2026-11-18：缓存里可能残留 aiTryon=true（后台关掉后缓存没清），
         直接用缓存会让首帧先渲染出「AI试戴」入口、再被接口拉回来变 4 项 ——
         正是「先露出来再消失」的暴露窗口。
         对 aiTryon 一律按关闭渲染首帧：接口返回 true 才变 5 项，方向变成「后出现」。
         其它开关保留缓存值，避免首帧抖动。 */
      that.globalData.featureFlags = Object.assign({}, cached, { aiTryon: false });
    }
    wx.request({
      url: that.globalData.apiBase + '/store/feature-flags?storeId=' + (that.globalData.storeId || 1),
      method: 'GET',
      success: function(res) {
        if (res.data && res.data.success && res.data.flags) {
          that.globalData.featureFlags = res.data.flags;
          wx.setStorageSync('featureFlags', res.data.flags);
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
    var cart = wx.getStorageSync('cart') || [];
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
    var cart = wx.getStorageSync('cart') || [];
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

    wx.setStorageSync('cart', cart);
    this.updateCartCount();
    return cart;
  },

  // 从购物车移除
  removeFromCart: function(productId) {
    var cart = wx.getStorageSync('cart') || [];
    cart = cart.filter(function(item) {
      return item.id != productId;
    });
    wx.setStorageSync('cart', cart);
    this.updateCartCount();
    return cart;
  },

  // 清空购物车
  clearCart: function() {
    wx.setStorageSync('cart', []);
    this.updateCartCount();
  },

  // 检查登录状态
  checkLogin: function() {
    return !!this.globalData.userInfo;
  },

  // 是否已微信授权（有 openid 即视为已微信授权登录）
  isWechatAuthorized: function() {
    return !!(this.globalData.openid || (this.globalData.userInfo && this.globalData.userInfo.openid) || wx.getStorageSync('openid'));
  },

  // 要求登录：跳转到登录页，登录成功后返回当前页面
  requireLogin: function() {
    if (!this.checkLogin()) {
      wx.showModal({
        title: '需要登录',
        content: '该功能需要登录后才能使用，是否立即登录？',
        confirmText: '去登录',
        success: function(res) {
          if (res.confirm) {
            wx.navigateTo({ url: '/pages/login/login' });
          }
        }
      });
      return false;
    }
    return true;
  },

  // 要求微信授权登录：检查是否已通过微信授权获取 openid（提交订单等需要 openid 的操作）
  // 仅有本地登录态（如验证码登录）但没有微信 openid 时，会提示先完成微信授权登录
  requireWechatLogin: function() {
    var openid = this.globalData.openid || (this.globalData.userInfo && this.globalData.userInfo.openid) || wx.getStorageSync('openid');
    if (!openid) {
      wx.showModal({
        title: '需要微信授权登录',
        content: '提交订单前需要先完成微信授权登录，是否立即授权？',
        confirmText: '去授权',
        success: function(res) {
          if (res.confirm) {
            wx.navigateTo({ url: '/pages/login/login' });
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
