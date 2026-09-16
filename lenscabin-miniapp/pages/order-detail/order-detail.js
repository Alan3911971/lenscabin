// pages/order-detail/order-detail.js
var app = getApp();

Page({
  data: {
    orderId: null,
    order: {},
    statusInfo: {},
    expressFlow: [],
    pickupFlow: []
  },

  onLoad(options) {
    var orderId = options.id;
    this.setData({ orderId: orderId });
    this.loadOrderDetail(orderId);
  },

  // 加载订单详情
  loadOrderDetail(orderId) {
    var that = this;
    console.log('加载订单详情，订单ID：' + orderId);

    // 先从本地存储的订单列表中查找
    var orders = wx.getStorageSync('orders') || [];
    var order = orders.find(function(o) { return o.id == orderId; });
    
    if (!order) {
      // 如果本地没有，使用默认订单数据
      order = this.getDefaultOrder(orderId);
    }

    // 处理图片URL
    if (order.items && order.items.length > 0) {
      order.items = order.items.map(function(item) {
        if (item.image && item.image.indexOf('http') !== 0) {
          item.image = 'https://lenscabin.com' + item.image;
        }
        return item;
      });
    }

    this.setData({ order: order });
    this.updateStatusInfo(order);
    this.updateFlow(order);
    console.log('订单详情加载完成：', JSON.stringify(order));
  },

  // 获取默认订单数据
  getDefaultOrder(orderId) {
    var orders = [
      {
        id: 1,
        orderNo: 'LC202609160001',
        status: 'completed',
        deliveryType: 'express',
        totalAmount: '1280.00',
        goodsAmount: '1280.00',
        shippingFee: 0,
        discount: 0,
        createdAt: '2026-09-15 14:30:00',
        payTime: '2026-09-15 14:32:00',
        paymentMethod: '微信支付',
        shippingName: '张三',
        shippingPhone: '138****8888',
        shippingAddress: '江苏省苏州市姑苏区观前街1号',
        remark: '',
        logistics: {
          company: '顺丰速运',
          no: 'SF1234567890',
          lastStatus: '快件已签收，签收人：本人',
          lastTime: '2026-09-17 10:30:00'
        },
        items: [
          {
            productId: 15,
            productName: '竹节纹理复古眼镜',
            spec: '黑色 / 平光',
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
        deliveryType: 'express',
        totalAmount: '1650.00',
        goodsAmount: '1650.00',
        shippingFee: 0,
        discount: 0,
        createdAt: '2026-09-16 10:15:00',
        paymentMethod: '',
        shippingName: '李四',
        shippingPhone: '139****9999',
        shippingAddress: '江苏省苏州市工业园区星海街1号',
        remark: '请尽快发货',
        items: [
          {
            productId: 14,
            productName: '半框钢架眼镜',
            spec: '银色 / 近视300度',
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
        deliveryType: 'express',
        totalAmount: '2150.00',
        goodsAmount: '2150.00',
        shippingFee: 0,
        discount: 0,
        createdAt: '2026-09-14 16:45:00',
        payTime: '2026-09-14 16:48:00',
        paymentMethod: '微信支付',
        shippingName: '王五',
        shippingPhone: '137****7777',
        shippingAddress: '江苏省苏州市虎丘区狮山路1号',
        remark: '',
        logistics: {
          company: '顺丰速运',
          no: 'SF9876543210',
          lastStatus: '快件正在派送中，派送员：张师傅 138****1234',
          lastTime: '2026-09-16 09:00:00'
        },
        items: [
          {
            productId: 3,
            productName: '经典圆形金属镜框',
            spec: '金色 / 平光',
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
        deliveryType: 'express',
        totalAmount: '1880.00',
        goodsAmount: '1880.00',
        shippingFee: 0,
        discount: 0,
        createdAt: '2026-09-16 09:30:00',
        payTime: '2026-09-16 09:35:00',
        paymentMethod: '微信支付',
        shippingName: '赵六',
        shippingPhone: '136****6666',
        shippingAddress: '江苏省苏州市吴中区人民路1号',
        remark: '加急加工',
        items: [
          {
            productId: 6,
            productName: '高端钛金属镜框',
            spec: '黑色 / 近视500度',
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
        deliveryType: 'pickup',
        totalAmount: '980.00',
        goodsAmount: '980.00',
        shippingFee: 0,
        discount: 0,
        createdAt: '2026-09-16 11:20:00',
        payTime: '2026-09-16 11:22:00',
        paymentMethod: '微信支付',
        remark: '',
        pickupStore: {
          name: 'LensCabin试镜舱（观前街店）',
          address: '江苏省苏州市姑苏区观前街1号',
          phone: '0512-12345678',
          pickupTime: '2026-09-17 10:00-21:00'
        },
        items: [
          {
            productId: 5,
            productName: '时尚板材镜框',
            spec: '黑色 / 平光',
            price: '980',
            quantity: 1,
            image: 'https://images.unsplash.com/photo-1574258495973-f010dfbb5371?w=400&q=80&auto=format&fit=crop'
          }
        ]
      }
    ];
    
    return orders.find(function(o) { return o.id == orderId; }) || orders[0];
  },

  // 更新状态信息
  updateStatusInfo(order) {
    var statusMap = {
      'pending': { icon: '💰', text: '待付款', desc: '请在30分钟内完成支付' },
      'paid': { icon: '📦', text: '待发货', desc: '商家正在准备发货' },
      'shipped': { icon: '🚚', text: '待收货', desc: '商品正在配送中' },
      'completed': { icon: '✅', text: '已完成', desc: '感谢您的购买，欢迎再次光临' },
      'cancelled': { icon: '❌', text: '已取消', desc: '订单已取消' }
    };
    var statusInfo = statusMap[order.status] || statusMap['pending'];
    this.setData({ statusInfo: statusInfo });
  },

  // 更新流程信息
  updateFlow(order) {
    // 物流配送流程（包含加工进度）
    var expressFlow = [
      { id: 1, name: '提交订单', completed: true, time: order.createdAt },
      { id: 2, name: '支付成功', completed: order.status !== 'pending', time: order.payTime || '' },
      { id: 3, name: '加工中', completed: order.status === 'processing' || order.status === 'shipped' || order.status === 'completed', current: order.status === 'processing', time: order.status === 'processing' || order.status === 'shipped' || order.status === 'completed' ? '2026-09-16 11:00:00' : '', desc: '镜片加工、镜框装配中' },
      { id: 4, name: '加工完成', completed: order.status === 'shipped' || order.status === 'completed', time: order.status === 'shipped' || order.status === 'completed' ? '2026-09-16 13:00:00' : '', desc: '质检合格，准备发货' },
      { id: 5, name: '商家发货', completed: order.status === 'shipped' || order.status === 'completed', time: order.status === 'shipped' || order.status === 'completed' ? '2026-09-16 14:00:00' : '', desc: order.logistics ? order.logistics.company : '' },
      { id: 6, name: '配送中', completed: order.status === 'shipped' || order.status === 'completed', current: order.status === 'shipped', time: order.logistics ? order.logistics.lastTime : '', desc: order.logistics ? order.logistics.lastStatus : '' },
      { id: 7, name: '已签收', completed: order.status === 'completed', current: order.status === 'completed', time: order.status === 'completed' ? '2026-09-17 10:30:00' : '' }
    ];

    // 门店自取流程
    var pickupFlow = [
      { id: 1, name: '提交订单', completed: true, time: order.createdAt },
      { id: 2, name: '支付成功', completed: order.status !== 'pending', time: order.payTime || '' },
      { id: 3, name: '备货完成', completed: order.status === 'paid' || order.status === 'completed', current: order.status === 'paid', time: order.status === 'paid' ? '2026-09-16 12:00:00' : '', desc: '商品已备好，请到店取货' },
      { id: 4, name: '已取货', completed: order.status === 'completed', current: order.status === 'completed', time: order.status === 'completed' ? '2026-09-17 15:30:00' : '' }
    ];

    this.setData({
      expressFlow: expressFlow,
      pickupFlow: pickupFlow
    });
  },

  // 复制订单号
  copyOrderNo() {
    var orderNo = this.data.order.orderNo;
    wx.setClipboardData({
      data: orderNo,
      success: function() {
        wx.showToast({ title: '订单号已复制', icon: 'success' });
      }
    });
  },

  // 取消订单
  cancelOrder() {
    var that = this;
    wx.showModal({
      title: '确认取消',
      content: '确定要取消这个订单吗？',
      confirmColor: '#e74c3c',
      success: function(res) {
        if (res.confirm) {
          wx.showToast({ title: '订单已取消', icon: 'success' });
          setTimeout(function() {
            wx.navigateBack();
          }, 1500);
        }
      }
    });
  },

  // 去支付
  payOrder() {
    var that = this;
    wx.showModal({
      title: '确认支付',
      content: '订单金额：¥' + this.data.order.totalAmount + '\n\n确认支付？',
      success: function(res) {
        if (res.confirm) {
          wx.showToast({ title: '支付成功', icon: 'success' });
          that.loadOrderDetail(that.data.orderId);
        }
      }
    });
  },

  // 确认收货
  confirmReceive() {
    var that = this;
    wx.showModal({
      title: '确认收货',
      content: '确定已经收到商品了吗？',
      success: function(res) {
        if (res.confirm) {
          wx.showToast({ title: '已确认收货', icon: 'success' });
          that.loadOrderDetail(that.data.orderId);
        }
      }
    });
  },

  // 再次购买
  buyAgain() {
    wx.switchTab({ url: '/pages/products/products' });
  },

  // 申请退款
  applyRefund() {
    wx.showToast({ title: '退款申请功能开发中', icon: 'none' });
  },

  // 联系客服
  contactService() {
    wx.showModal({
      title: '联系客服',
      content: '客服电话：400-888-8888\n\n工作时间：9:00 - 21:00',
      showCancel: false
    });
  }
});
