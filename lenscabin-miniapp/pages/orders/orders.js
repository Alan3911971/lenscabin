// pages/orders/orders.js
var app = getApp();

Page({
  data: {
    orders: [],
    filteredOrders: [],
    activeTab: 'all',
    loading: true
  },

  onLoad(options) {
    // 从「我的」订单入口进入时带上状态参数（待付款/加工中/待发货/待收货/已完成）
    var status = options && options.status ? options.status : 'all';
    this.setData({ activeTab: status });
    this.loadOrders();
  },

  onShow() {
    this.loadOrders();
  },

  // 加载订单列表
  loadOrders() {
    var that = this;
    this.setData({ loading: true });
    console.log('开始加载订单列表...');

    // 2026-11-11：订单归属只由登录态决定，不再把手机号拼进 URL
    //（旧写法可被构造他人手机号越权拉取，且未登录时静默返回空列表）。
    var token = wx.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    wx.request({
      url: app.globalData.apiBase + '/orders/list?page=1&limit=50',
      header: token ? { Authorization: 'Bearer ' + token } : {},
      success: function(res) {
        console.log('订单API返回数据:', JSON.stringify(res.data).substring(0, 500));
        if (res.data && res.data.needLogin) {
          that.setData({ orders: [], loading: false });
          that.filterOrders();
          wx.showToast({ title: '请先登录再查看订单', icon: 'none' });
          setTimeout(function() { wx.navigateTo({ url: '/pages/login/login' }); }, 1200);
          return;
        }
        var orders = [];
        if (res.data && res.data.orders) {
          orders = res.data.orders;
        } else if (res.data && res.data.items) {
          orders = res.data.items;
        } else if (Array.isArray(res.data)) {
          orders = res.data;
        }

        if (orders.length === 0) {
          console.log('API返回订单列表为空');
        }

        // 将商品图片的相对路径转换为完整的URL
        orders = orders.map(function(order) {
          if (order.items && order.items.length > 0) {
            order.items = order.items.map(function(item) {
              if (item.image && item.image.indexOf('http') !== 0) {
                item.image = 'https://lenscabin.com' + item.image;
              }
              // 2026-11-18 LC-ORDER-PRICE-1118：价格缺失时不再塞 '--' 让模板拼成「¥--」。
              // 改为显式标记 hasPrice，由 wxml 条件渲染成可读文案（会员卡类商品本就无单价）。
              item.hasPrice = !(item.price === null || item.price === undefined || item.price === '');
              return item;
            });
          }
          // 下单日期：接口 createdAt 为 ISO 字符串（2026-11-17T12:12:40.164629）
          order.dateText = that.formatOrderDate(
            order.createdAt || order.createTime || order.created_at
          );
          return order;
        });

        that.setData({ orders: orders, loading: false });
        that.filterOrders();
        console.log('订单列表加载完成，共' + orders.length + '个订单');
      },
      fail: function(err) {
        console.log('订单API请求失败:', err);
        that.setData({ orders: [], loading: false });
        that.filterOrders();
        wx.showToast({ title: '订单加载失败', icon: 'none' });
      }
    });
  },

  // 下单日期格式化：ISO 字符串 / 时间戳 / 已是可读格式，统一成 yyyy-MM-dd HH:mm
  formatOrderDate(v) {
    if (!v) return '';
    var s = String(v);
    var m = s.match(/^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})/);
    if (m) return m[1] + '-' + m[2] + '-' + m[3] + ' ' + m[4] + ':' + m[5];
    if (/^\d{4}-\d{2}-\d{2}$/.test(s)) return s;
    var d = new Date(v);
    if (!isNaN(d.getTime())) {
      var p = function(n) { return n < 10 ? '0' + n : '' + n; };
      return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate())
        + ' ' + p(d.getHours()) + ':' + p(d.getMinutes());
    }
    return '';
  },

  // 切换标签
  switchTab(e) {
    var tab = e.currentTarget.dataset.tab;
    this.setData({ activeTab: tab });
    this.filterOrders();
  },

  // 筛选订单
  filterOrders() {
    var tab = this.data.activeTab;
    var orders = this.data.orders;

    if (tab === 'all') {
      this.setData({ filteredOrders: orders });
      return;
    }

    /* tab → 该 tab 应包含的状态集合。
       2026-11-23（D5）：后端 toOrderMap() 把 status 统一 toLowerCase()，小程序收到全小写；
       待发货 tab 必须同时包含 pending_delivery（质检完成待发货）+ paid，
       否则「待发货」标签下永远是空的（这是本次验收 D5 的主症状）。
       2026-11-23（QA m10）：再加上 ready（备货完成待取货），否则自提单在
       「待发货/待收货」两个标签里都查不到，属于隐形丢单。
       tab 名称/取值以现有 tabBar 与入口传参为准，不改 tab 名。 */
    var tabStatuses = {
      'pending': ['pending'],
      'processing': ['processing', 'producing', 'pending_process'],
      'paid': ['paid', 'pending_delivery', 'ready'],
      'shipped': ['shipped', 'arrived', 'delivered'],
      'completed': ['completed', 'picked_up']
    };

    var allowed = tabStatuses[tab] || [tab];
    var filtered = orders.filter(function(order) {
      return allowed.indexOf(order.status) >= 0;
    });

    this.setData({ filteredOrders: filtered });
  },

  // 获取状态文本（2026-11-23 D5：与 order-detail 的映射口径保持一致，兜底「处理中」）
  getStatusText(status) {
    var map = {
      'pending': '待付款',
      'paid': '待发货',
      'pending_process': '待处理',
      'processing': '加工中',
      'producing': '加工中',
      'pending_delivery': '待发货',
      'ready': '待取货',
      'shipped': '待收货',
      'arrived': '待取货',
      'delivered': '待收货',
      'picked_up': '已完成',
      'completed': '已完成',
      'cancelled': '已取消',
      'refunded': '已退款',
      'aftersale': '售后处理中',
      'after_sale': '售后处理中'
    };
    // 未知状态兜底「处理中」：绝不再直接把原始英文/或「待付款」当文案展示
    return map[status] || '处理中';
  },

  // 获取商品总数量
  getTotalQty(items) {
    if (!items || items.length === 0) return 0;
    return items.reduce(function(sum, item) {
      return sum + (item.quantity || 1);
    }, 0);
  },

  // 跳转到订单详情
  goOrderDetail(e) {
    var id = e.currentTarget.dataset.id;
    console.log('跳转到订单详情，订单ID：' + id);
    wx.navigateTo({ url: '/pages/order-detail/order-detail?id=' + id });
  },

  // 取消订单（2026-11-17：改为真调后端，取消会退还优惠券并恢复库存）
  cancelOrder(e) {
    var id = e.currentTarget.dataset.id;
    var that = this;
    var token = wx.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    wx.showModal({
      title: '确认取消',
      content: '确定要取消这个订单吗？已使用的优惠券会退回。',
      confirmColor: '#e74c3c',
      success: function(res) {
        if (!res.confirm) return;
        wx.showLoading({ title: '正在取消...', mask: true });
        wx.request({
          url: app.globalData.apiBase + '/orders/' + id + '/cancel',
          method: 'POST',
          header: token ? { Authorization: 'Bearer ' + token } : {},
          success: function(r) {
            wx.hideLoading();
            var d = r.data || {};
            if (d.success) {
              wx.showToast({
                title: d.refundedCoupons > 0 ? '已取消，优惠券已退回' : '订单已取消',
                icon: 'none'
              });
              that.loadOrders();
            } else {
              wx.showToast({ title: d.error || '取消失败', icon: 'none' });
            }
          },
          fail: function() {
            wx.hideLoading();
            wx.showToast({ title: '取消失败，请重试', icon: 'none' });
          }
        });
      }
    });
  },

  // 去支付
  payOrder(e) {
    var id = e.currentTarget.dataset.id;
    var that = this;
    console.log('去支付，订单ID:', id);

    // 查找订单信息
    var order = this.data.orders.find(function(o) { return o.id == id; });
    if (!order) {
      wx.showToast({ title: '订单不存在', icon: 'none' });
      return;
    }

    // 调用后端API获取支付参数
    wx.request({
      url: app.globalData.apiBase + '/orders/' + id + '/pay',
      method: 'POST',
      data: { openid: app.globalData.openid || '' },
      success: function(res) {
        console.log('获取支付参数返回:', JSON.stringify(res.data));
        if (res.data && res.data.success && res.data.payParams) {
          // 发起微信支付
          wx.requestPayment({
            timeStamp: res.data.payParams.timeStamp,
            nonceStr: res.data.payParams.nonceStr,
            package: res.data.payParams.package,
            signType: res.data.payParams.signType || 'MD5',
            paySign: res.data.payParams.paySign,
            success: function(payRes) {
              console.log('支付成功:', payRes);
              wx.showToast({ title: '支付成功', icon: 'success' });
              that.loadOrders();
            },
            fail: function(payErr) {
              console.log('支付失败:', payErr);
              if (payErr.errMsg && payErr.errMsg.indexOf('cancel') >= 0) {
                wx.showToast({ title: '支付已取消', icon: 'none' });
              } else {
                wx.showToast({ title: '支付失败，请重试', icon: 'none' });
              }
            }
          });
        } else {
          // 没有支付参数，使用模拟支付
          that.mockPayment(order);
        }
      },
      fail: function(err) {
        console.log('获取支付参数失败:', err);
        // 使用模拟支付
        that.mockPayment(order);
      }
    });
  },

  // 模拟支付（开发测试用）
  mockPayment: function(order) {
    var that = this;
    console.log('使用模拟支付，订单号:', order.orderNo);

    wx.showModal({
      title: '模拟支付',
      content: '订单号：' + (order.orderNo || order.id) + '\n订单金额：¥' + (order.totalAmount || '0.00') + '\n\n当前为开发测试环境，是否模拟支付成功？',
      confirmText: '支付成功',
      cancelText: '支付失败',
      success: function(res) {
        if (res.confirm) {
          // 更新订单状态为已支付
          var orders = that.data.orders.map(function(o) {
            if (o.id == order.id) {
              o.status = 'paid';
            }
            return o;
          });
          that.setData({ orders: orders });
          that.filterOrders();
          wx.showToast({ title: '支付成功', icon: 'success' });
        } else {
          wx.showToast({ title: '支付失败', icon: 'none' });
        }
      }
    });
  },

  // 确认收货（2026-11-23 D4：改为真调后端；原先只弹 toast，刷新即回滚）
  confirmReceive(e) {
    var id = e.currentTarget.dataset.id;
    var that = this;
    if (!id) {
      wx.showToast({ title: '订单不存在', icon: 'none' });
      return;
    }
    var token = wx.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    wx.showModal({
      title: '确认收货',
      content: '确定已经收到商品了吗？',
      success: function(res) {
        if (!res.confirm) return;
        wx.showLoading({ title: '提交中...', mask: true });
        wx.request({
          url: app.globalData.apiBase + '/orders/' + id + '/confirm-receive',
          method: 'POST',
          header: token
            ? { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' }
            : { 'Content-Type': 'application/json' },
          data: {},
          success: function(r) {
            wx.hideLoading();
            var d = r.data || {};
            if (d.success) {
              wx.showToast({ title: d.message || '已确认收货', icon: 'success' });
            } else {
              wx.showToast({ title: d.message || d.error || '确认收货失败', icon: 'none' });
            }
            that.loadOrders();
          },
          fail: function() {
            wx.hideLoading();
            wx.showToast({ title: '确认收货失败，请重试', icon: 'none' });
            that.loadOrders();
          }
        });
      }
    });
  },

  // 去评价（2026-11-23 D7：已完成订单进入评价页）
  goReview(e) {
    var ds = e.currentTarget.dataset || {};
    var orderNo = ds.orderno || '';
    if (!orderNo) {
      wx.showToast({ title: '订单号缺失，无法评价', icon: 'none' });
      return;
    }
    var productId = ds.productid || '';
    wx.navigateTo({
      url: '/pages/review/review?orderNo=' + encodeURIComponent(orderNo)
        + '&productId=' + encodeURIComponent(productId),
      fail: function(err) {
        console.log('打开评价页失败', err);
        wx.showToast({ title: '评价页打开失败', icon: 'none' });
      }
    });
  },

  // 再次购买
  buyAgain(e) {
    var id = e.currentTarget.dataset.id;
    wx.switchTab({ url: '/pages/products/products' });
  },

  // 去购物
  goShopping() {
    wx.switchTab({ url: '/pages/products/products' });
  },

  // 下拉刷新
  onPullDownRefresh() {
    this.loadOrders();
    wx.stopPullDownRefresh();
  },

  // 分享
  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: app.sharePath('/pages/index/index')
    };
  }
});
