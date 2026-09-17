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
    pendingCount: 0,
    paidCount: 0,
    shippedCount: 0
  },

  onShow() {
    var user = app.globalData.userInfo;
    this.setData({ loggedIn: !!user, user: user });
    if (user) {
      this.loadUserData();
    }
  },

  // 加载用户数据
  loadUserData() {
    var that = this;

    // 加载订单数量
    wx.request({
      url: app.globalData.apiBase + '/orders?page=1&limit=1',
      success: function(res) {
        if (res.data && res.data.total !== undefined) {
          that.setData({ orderCount: res.data.total });
        }
      }
    });

    // 模拟其他数据
    this.setData({
      tryonCount: 12,
      couponCount: 3,
      points: 580,
      pendingCount: 1,
      paidCount: 0,
      shippedCount: 2
    });
  },

  // 登录
  login() {
    var that = this;
    console.log('开始微信授权登录...');
    
    // 先获取用户信息（需要用户授权）
    wx.getUserProfile({
      desc: '用于完善会员资料',
      success: function(profileRes) {
        console.log('获取用户信息成功:', JSON.stringify(profileRes.userInfo));
        var userInfo = profileRes.userInfo;
        
        // 然后获取登录code
        wx.login({
          success: function(loginRes) {
            if (loginRes.code) {
              console.log('获取登录code成功:', loginRes.code);
              
              // 调用后端API进行登录（真实 jscode2session）
              wx.request({
                url: app.globalData.apiBase + '/wechat/mini-login',
                method: 'POST',
                data: { 
                  code: loginRes.code,
                  storeId: app.globalData.storeId || 1
                },
                success: function(res) {
                  console.log('后端登录返回:', JSON.stringify(res.data));
                  if (res.data && res.data.success) {
                    // 后端登录成功：拿到真实 userId/openid
                    var user = res.data.user || userInfo;
                    var userId = res.data.userId;
                    app.globalData.userInfo = user;
                    app.globalData.openid = res.data.openid;
                    app.globalData.userId = userId;
                    app.globalData.token = 'site_' + userId + '_' + Date.now();
                    app.globalData.storeId = res.data.storeId || app.globalData.storeId;

                    // 保存到本地存储
                    wx.setStorageSync('userInfo', user);
                    wx.setStorageSync('userId', userId);
                    wx.setStorageSync('openid', res.data.openid);
                    wx.setStorageSync('token', app.globalData.token);

                    that.setData({ loggedIn: true, user: user });
                    that.loadUserData();
                    wx.showToast({ title: '登录成功', icon: 'success' });
                  } else {
                    // 后端登录失败（如小程序未配置），保留本地用户信息兜底
                    console.log('后端登录失败:', res.data && res.data.error);
                    that.saveLocalUser(userInfo);
                  }
                },
                fail: function(err) {
                  console.log('后端登录请求失败:', err);
                  // 后端登录失败，使用本地用户信息作为备用方案
                  that.saveLocalUser(userInfo);
                }
              });
            }
          },
          fail: function(err) {
            console.log('wx.login失败:', err);
            wx.showToast({ title: '登录失败，请重试', icon: 'none' });
          }
        });
      },
      fail: function(err) {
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
    
    this.setData({ loggedIn: true, user: user });
    this.loadUserData();
    wx.showToast({ title: '登录成功', icon: 'success' });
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
  goOrders() {
    wx.navigateTo({ url: '/pages/orders/orders' });
  },

  // 按状态跳转到订单列表
  goOrdersByStatus(e) {
    var status = e.currentTarget.dataset.status;
    wx.navigateTo({ url: '/pages/orders/orders?status=' + status });
  },

  // 退款/售后
  goRefund() {
    console.log('点击退款/售后');
    wx.navigateTo({ url: '/pages/refund/refund' });
  },

  // 试戴记录
  goTryonRecord() {
    console.log('点击试戴记录');
    wx.navigateTo({ url: '/pages/tryon-record/tryon-record' });
  },

  // 我的收藏
  goFavorite() {
    console.log('点击我的收藏');
    wx.navigateTo({ url: '/pages/favorite/favorite' });
  },

  // 地址管理
  goAddress() {
    console.log('点击地址管理');
    wx.navigateTo({ url: '/pages/address/address' });
  },

  // 优惠券
  goCoupon() {
    console.log('点击优惠券');
    wx.navigateTo({ url: '/pages/coupon/coupon' });
  },

  // 积分商城
  goPoints() {
    console.log('点击积分商城');
    wx.navigateTo({ url: '/pages/points/points' });
  },

  // 会员中心
  goMember() {
    console.log('点击会员中心');
    wx.navigateTo({ url: '/pages/member/member' });
  },

  // 帮助中心
  goHelp() {
    console.log('点击帮助中心');
    wx.navigateTo({ url: '/pages/help/help' });
  },

  // 关于我们
  goAbout() {
    wx.showModal({
      title: '关于 LensCabin',
      content: 'LensCabin 试镜舱\n\n精选全球独立眼镜品牌，AI 智能试戴，足不出户选到最适合你的眼镜。\n\n版本：1.0.0',
      showCancel: false
    });
  },

  // 联系客服
  contactService() {
    wx.showModal({
      title: '联系客服',
      content: '客服电话：400-888-8888\n\n工作时间：9:00 - 21:00',
      showCancel: false
    });
  },

  // 设置
  goSettings() {
    console.log('点击设置');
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

  // 分享
  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: '/pages/index/index'
    };
  }
});
