// pages/orders/orders.js
var app = getApp();

Page({
  data: {
    orders: [],
    filteredOrders: [],
    activeTab: 'all',
    loading: true
  },

  onLoad() {
    this.loadOrders();
  },

  onShow() {
    this.loadOrders();
  },

  // 加载订单列表
  loadOrders() {
    var that = this;
    this.setData({ loading: true });

    wx.request({
      url: app.globalData.apiBase + '/orders?page=1&limit=50',
      success: function(res) {
        var orders = [];
        if (res.data && res.data.orders) {
          orders = res.data.orders;
        } else if (res.data && res.data.items) {
          orders = res.data.items;
        } else if (Array.isArray(res.data)) {
          orders = res.data;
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
      },
      fail: function() {
        that.setData({ loading: false });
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
    wx.showToast({ title: '订单详情功能开发中', icon: 'none' });
  },

  // 取消订单
  cancelOrder(e) {
    var id = e.currentTarget.dataset.id;
    var that = this;
    wx.showModal({
      title: '确认取消',
      content: '确定要取消这个订单吗？',
      confirmColor: '#e74c3c',
      success: function(res) {
        if (res.confirm) {
          wx.showToast({ title: '订单已取消', icon: 'success' });
          that.loadOrders();
        }
      }
    });
  },

  // 去支付
  payOrder(e) {
    var id = e.currentTarget.dataset.id;
    wx.showToast({ title: '支付功能开发中', icon: 'none' });
  },

  // 确认收货
  confirmReceive(e) {
    var id = e.currentTarget.dataset.id;
    var that = this;
    wx.showModal({
      title: '确认收货',
      content: '确定已经收到商品了吗？',
      success: function(res) {
        if (res.confirm) {
          wx.showToast({ title: '已确认收货', icon: 'success' });
          that.loadOrders();
        }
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
      path: '/pages/index/index'
    };
  }
});
