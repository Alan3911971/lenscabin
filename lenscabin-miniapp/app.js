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
    token: null,

    // 购物车
    cartCount: 0,

    // 系统信息
    systemInfo: null,
    menuButtonBounding: null
  },

  onLaunch() {
    var that = this;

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
      that.globalData.openid = userInfo.openid || null;
      that.globalData.storeId = userInfo.storeId || null;
    }

    // 微信登录
    wx.login({
      success: function(res) {
        if (res.code) {
          wx.request({
            url: that.globalData.apiBase + '/auth/wechat-login',
            method: 'POST',
            data: { code: res.code },
            success: function(r) {
              if (r.data && r.data.success) {
                that.globalData.openid = r.data.openid;
                that.globalData.userInfo = r.data.user;
                that.globalData.storeId = r.data.storeId;
                that.globalData.token = r.data.token || null;

                // 保存到本地
                if (r.data.user) {
                  wx.setStorageSync('userInfo', r.data.user);
                }
                if (r.data.token) {
                  wx.setStorageSync('token', r.data.token);
                }
              }
            },
            fail: function() {
              console.log('微信登录请求失败');
            }
          });
        }
      },
      fail: function() {
        console.log('微信登录失败');
      }
    });

    // 更新购物车数量
    that.updateCartCount();
  },

  onShow() {
    // 页面显示时更新购物车数量
    this.updateCartCount();
  },

  // 更新购物车数量
  updateCartCount: function() {
    var cart = wx.getStorageSync('cart') || [];
    var count = 0;
    for (var i = 0; i < cart.length; i++) {
      count += cart[i].quantity || 1;
    }
    this.globalData.cartCount = count;

    // 更新tabBar购物车角标
    if (count > 0) {
      wx.setTabBarBadge({
        index: 3,
        text: count > 99 ? '99+' : String(count)
      });
    } else {
      wx.removeTabBarBadge({ index: 3 });
    }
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

  // 要求登录
  requireLogin: function() {
    if (!this.checkLogin()) {
      wx.showModal({
        title: '需要登录',
        content: '该功能需要登录后才能使用，是否立即登录？',
        confirmText: '去登录',
        success: function(res) {
          if (res.confirm) {
            wx.switchTab({ url: '/pages/user/user' });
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
