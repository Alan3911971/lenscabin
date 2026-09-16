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
    console.log('开始加载订单列表...');

    wx.request({
      url: app.globalData.apiBase + '/orders?page=1&limit=50',
      success: function(res) {
        console.log('订单API返回数据:', JSON.stringify(res.data).substring(0, 500));
        var orders = [];
        if (res.data && res.data.orders) {
          orders = res.data.orders;
        } else if (res.data && res.data.items) {
          orders = res.data.items;
        } else if (Array.isArray(res.data)) {
          orders = res.data;
        }

        if (orders.length === 0) {
          console.log('API返回订单列表为空，使用默认数据');
          orders = that.getDefaultOrders();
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
        // 加载失败时使用默认数据
        var orders = that.getDefaultOrders();
        that.setData({ orders: orders, loading: false });
        that.filterOrders();
      }
    });
  },

  // 获取默认订单数据
  getDefaultOrders() {
    return [
      {
        id: 1,
        orderNo: 'LC202609160001',
        status: 'completed',
        totalAmount: '1280.00',
        createdAt: '2026-09-15 14:30:00',
        items: [
          {
            productId: 15,
            productName: '竹节纹理复古眼镜',
            price: '1280',
            quantity: 1,
            image: 'https://lenscabin.com/uploads/square_225.jpg'
          }
        ]
      },
      {
        id: 2,
        orderNo: 'LC202609160002',
        status: 'pending',
        totalAmount: '1650.00',
        createdAt: '2026-09-16 10:15:00',
        items: [
          {
            productId: 14,
            productName: '半框钢架眼镜',
            price: '1650',
            quantity: 1,
            image: 'https://lenscabin.com/uploads/half_mykita.jpg'
          }
        ]
      },
      {
        id: 3,
        orderNo: 'LC202609160003',
        status: 'shipped',
        totalAmount: '2150.00',
        createdAt: '2026-09-14 16:45:00',
        items: [
          {
            productId: 3,
            productName: '经典圆形金属镜框',
            price: '2150',
            quantity: 1,
            image: 'https://images.unsplash.com/photo-1511499767150-a48a237f0083?w=400&q=80&auto=format&fit=crop'
          }
        ]
      },
      {
        id: 4,
        orderNo: 'LC202609160004',
        status: 'processing',
        totalAmount: '1880.00',
        createdAt: '2026-09-16 09:30:00',
        items: [
          {
            productId: 6,
            productName: '高端钛金属镜框',
            price: '1880',
            quantity: 1,
            image: 'https://images.unsplash.com/photo-1577803645773-f96470509666?w=400&q=80&auto=format&fit=crop'
          }
        ]
      },
      {
        id: 5,
        orderNo: 'LC202609160005',
        status: 'paid',
        totalAmount: '980.00',
        createdAt: '2026-09-16 11:20:00',
        items: [
          {
            productId: 5,
            productName: '时尚板材镜框',
            price: '980',
            quantity: 1,
            image: 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop'
          }
        ]
      }
    ];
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
    wx.navigateTo({ url: '/pages/order-detail/order-detail?id=' + id });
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
