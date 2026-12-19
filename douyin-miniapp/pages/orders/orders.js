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
    var token = tt.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    tt.request({
      url: app.globalData.apiBase + '/orders/list?page=1&limit=50',
      header: token ? { Authorization: 'Bearer ' + token } : {},
      success: function(res) {
        console.log('订单API返回数据:', JSON.stringify(res.data).substring(0, 500));
        if (res.data && res.data.needLogin) {
          that.setData({ orders: [], loading: false });
          that.filterOrders();
          tt.showToast({ title: '请先登录再查看订单', icon: 'none' });
          setTimeout(function() { tt.navigateTo({ url: '/pages/login/login' }); }, 1200);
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
              return item;
            });
          }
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
        tt.showToast({ title: '订单加载失败', icon: 'none' });
      }
    });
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

    var statusMap = {
      'pending': 'pending',
      'processing': 'processing',
      'paid': 'paid',
      'shipped': 'shipped',
      'completed': 'completed'
    };

    var filtered = orders.filter(function(order) {
      return order.status === statusMap[tab];
    });

    this.setData({ filteredOrders: filtered });
  },

  // 获取状态文本
  getStatusText(status) {
    var map = {
      'pending': '待付款',
      'processing': '加工中',
      'paid': '待发货',
      'shipped': '待收货',
      'completed': '已完成',
      'cancelled': '已取消'
    };
    return map[status] || status;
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
    tt.navigateTo({ url: '/pages/order-detail/order-detail?id=' + id });
  },

  // 取消订单
  cancelOrder(e) {
    var id = e.currentTarget.dataset.id;
    var that = this;
    tt.showModal({
      title: '确认取消',
      content: '确定要取消这个订单吗？',
      confirmColor: '#e74c3c',
      success: function(res) {
        if (res.confirm) {
          tt.showToast({ title: '订单已取消', icon: 'success' });
          that.loadOrders();
        }
      }
    });
  },

  // 去支付：抖音端未接入微信支付，也不能在本地假装已付款（会与后端订单状态脱节）
  payOrder(e) {
    var id = e.currentTarget.dataset.id;
    var order = this.data.orders.find(function (o) { return o.id == id; });
    if (!order) {
      tt.showToast({ title: '订单不存在', icon: 'none' });
      return;
    }
    tt.showModal({
      title: '抖音支付未开通',
      content: '订单已提交（' + (order.orderNo || order.id) + '），抖音端在线支付尚未开通。可到店付款或联系客服处理。',
      confirmText: '联系客服',
      cancelText: '稍后处理',
      success: function (res) {
        if (res.confirm) {
          tt.navigateTo({ url: '/pages/customer-service/customer-service' });
        }
      }
    });
  },

  // 确认收货
  confirmReceive(e) {
    var id = e.currentTarget.dataset.id;
    var that = this;
    tt.showModal({
      title: '确认收货',
      content: '确定已经收到商品了吗？',
      success: function(res) {
        if (res.confirm) {
          tt.showToast({ title: '已确认收货', icon: 'success' });
          that.loadOrders();
        }
      }
    });
  },

  // 再次购买
  buyAgain(e) {
    var id = e.currentTarget.dataset.id;
    tt.switchTab({ url: '/pages/products/products' });
  },

  // 去评价（已完成订单进入评价页，与微信端同口径）
  goReview(e) {
    var ds = e.currentTarget.dataset || {};
    var orderNo = ds.orderno || '';
    if (!orderNo) {
      tt.showToast({ title: '订单号缺失，无法评价', icon: 'none' });
      return;
    }
    var productId = ds.productid || '';
    tt.navigateTo({
      url: '/pages/review/review?orderNo=' + encodeURIComponent(orderNo)
        + '&productId=' + encodeURIComponent(productId),
      fail: function () {
        tt.showToast({ title: '评价页打开失败', icon: 'none' });
      }
    });
  },

  // 去购物
  goShopping() {
    tt.switchTab({ url: '/pages/products/products' });
  },

  // 下拉刷新
  onPullDownRefresh() {
    this.loadOrders();
    tt.stopPullDownRefresh();
  },

  // 分享
  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: '/pages/index/index'
    };
  }
});
