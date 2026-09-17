// pages/order/order.js
var app = getApp();

Page({
  data: {
    from: '',
    items: [],
    total: '0.00',
    name: '',
    phone: '',
    address: '',
    remark: '',
    payMethod: 'wechat'
  },

  onLoad(options) {
    var from = options.from || 'cart';
    var items, total = 0;

    if (from === 'buynow') {
      items = [wx.getStorageSync('buyNow') || {}];
    } else {
      items = wx.getStorageSync('checkoutCart') || [];
    }

    for (var i = 0; i < items.length; i++) {
      total += (items[i].price || 0) * (items[i].quantity || 1);
      // 将相对路径转换为完整的URL
      if (items[i].image && items[i].image.indexOf('http') !== 0) {
        items[i].image = 'https://lenscabin.com' + items[i].image;
      }
    }

    // 加载保存的地址
    var savedAddress = wx.getStorageSync('address');
    if (savedAddress) {
      this.setData({
        name: savedAddress.name || '',
        phone: savedAddress.phone || '',
        address: savedAddress.address || ''
      });
    }

    this.setData({
      from: from,
      items: items,
      total: total.toFixed(2)
    });
  },

  // 选择地址
  selectAddress() {
    var that = this;
    wx.showModal({
      title: '收货地址',
      content: '请填写收货信息',
      editable: true,
      placeholderText: '姓名 电话 详细地址',
      success: function(res) {
        if (res.confirm && res.content) {
          var parts = res.content.split(/\s+/);
          var name = parts[0] || '';
          var phone = parts[1] || '';
          var address = parts.slice(2).join(' ') || '';

          that.setData({
            name: name,
            phone: phone,
            address: address
          });

          // 保存地址
          wx.setStorageSync('address', {
            name: name,
            phone: phone,
            address: address
          });
        }
      }
    });
  },

  // 选择支付方式
  selectPayMethod(e) {
    var method = e.currentTarget.dataset.method;
    this.setData({ payMethod: method });
  },

  // 设置备注
  setRemark(e) {
    this.setData({ remark: e.detail.value });
  },

  // 提交订单
  submit() {
    var d = this.data;

    // 验证收货信息
    if (!d.name || !d.phone || !d.address) {
      wx.showToast({ title: '请填写完整收货信息', icon: 'none' });
      return;
    }

    // 验证手机号
    if (!/^1[3-9]\d{9}$/.test(d.phone)) {
      wx.showToast({ title: '请输入正确的手机号', icon: 'none' });
      return;
    }

    // 验证商品
    if (d.items.length === 0) {
      wx.showToast({ title: '购物车是空的', icon: 'none' });
      return;
    }

    var that = this;

    // 显示加载
    wx.showLoading({ title: '正在提交订单...', mask: true });

    // 构造订单数据
    var orderData = {
      userId: app.globalData.openid || 'guest',
      items: d.items.map(function(item) {
        return {
          productId: item.id,
          productName: item.name,
          price: item.price,
          quantity: item.quantity,
          image: item.image,
          color: item.color
        };
      }),
      totalAmount: Number(d.total),
      total: Math.round(Number(d.total) * 100),
      shippingName: d.name,
      shippingPhone: d.phone,
      shippingAddress: d.address,
      remark: d.remark,
      payMethod: d.payMethod
    };

    // 提交订单
    wx.request({
      url: app.globalData.apiBase + '/orders/create',
      method: 'POST',
      data: orderData,
      success: function(res) {
        wx.hideLoading();
        console.log('创建订单返回:', JSON.stringify(res.data));

        if (res.data && res.data.success) {
          var orderId = res.data.orderId || res.data.id;
          var payParams = res.data.payParams;

          // 清空购物车
          if (d.from === 'cart') {
            var cart = wx.getStorageSync('cart') || [];
            var checkoutIds = d.items.map(function(item) { return item.id; });
            cart = cart.filter(function(item) { return checkoutIds.indexOf(item.id) === -1; });
            wx.setStorageSync('cart', cart);
          }

          // 清空立即购买数据
          wx.removeStorageSync('buyNow');
          wx.removeStorageSync('checkoutCart');

          // 发起微信支付
          if (payParams) {
            that.requestPayment(payParams, orderId);
          } else {
            // 没有支付参数，使用模拟支付
            that.mockPayment(orderId);
          }
        } else {
          wx.showToast({
            title: res.data.message || '下单失败，请重试',
            icon: 'none'
          });
        }
      },
      fail: function(err) {
        wx.hideLoading();
        console.log('创建订单失败:', err);
        // 创建订单失败，使用模拟订单和支付
        that.mockCreateOrderAndPay(orderData);
      }
    });
  },

  // 发起微信支付
  requestPayment: function(payParams, orderId) {
    var that = this;
    console.log('发起微信支付:', JSON.stringify(payParams));

    wx.requestPayment({
      timeStamp: payParams.timeStamp,
      nonceStr: payParams.nonceStr,
      package: payParams.package,
      signType: payParams.signType || 'MD5',
      paySign: payParams.paySign,
      success: function(res) {
        console.log('支付成功:', res);
        wx.showToast({ title: '支付成功', icon: 'success' });
        setTimeout(function() {
          wx.redirectTo({ url: '/pages/orders/orders' });
        }, 1500);
      },
      fail: function(err) {
        console.log('支付失败:', err);
        if (err.errMsg && err.errMsg.indexOf('cancel') >= 0) {
          wx.showToast({ title: '支付已取消', icon: 'none' });
        } else {
          wx.showToast({ title: '支付失败，请重试', icon: 'none' });
        }
        setTimeout(function() {
          wx.redirectTo({ url: '/pages/orders/orders' });
        }, 1500);
      }
    });
  },

  // 模拟支付（开发测试用）
  mockPayment: function(orderId) {
    var that = this;
    console.log('使用模拟支付，订单ID:', orderId);

    wx.showModal({
      title: '模拟支付',
      content: '当前为开发测试环境，是否模拟支付成功？\n\n订单金额：¥' + that.data.total,
      confirmText: '支付成功',
      cancelText: '支付失败',
      success: function(res) {
        if (res.confirm) {
          wx.showToast({ title: '支付成功', icon: 'success' });
          setTimeout(function() {
            wx.redirectTo({ url: '/pages/orders/orders' });
          }, 1500);
        } else {
          wx.showToast({ title: '支付失败', icon: 'none' });
          setTimeout(function() {
            wx.redirectTo({ url: '/pages/orders/orders' });
          }, 1500);
        }
      }
    });
  },

  // 模拟创建订单并支付（API失败时使用）
  mockCreateOrderAndPay: function(orderData) {
    var that = this;
    console.log('API创建订单失败，使用模拟订单');

    // 生成模拟订单号
    var orderNo = 'LC' + new Date().getFullYear() +
      String(new Date().getMonth() + 1).padStart(2, '0') +
      String(new Date().getDate()).padStart(2, '0') +
      String(Math.floor(Math.random() * 10000)).padStart(4, '0');

    // 清空购物车
    if (that.data.from === 'cart') {
      var cart = wx.getStorageSync('cart') || [];
      var checkoutIds = that.data.items.map(function(item) { return item.id; });
      cart = cart.filter(function(item) { return checkoutIds.indexOf(item.id) === -1; });
      wx.setStorageSync('cart', cart);
    }

    // 清空立即购买数据
    wx.removeStorageSync('buyNow');
    wx.removeStorageSync('checkoutCart');

    // 显示模拟支付对话框
    wx.showModal({
      title: '模拟支付',
      content: '订单号：' + orderNo + '\n订单金额：¥' + that.data.total + '\n\n当前为开发测试环境，是否模拟支付成功？',
      confirmText: '支付成功',
      cancelText: '支付失败',
      success: function(res) {
        if (res.confirm) {
          wx.showToast({ title: '支付成功', icon: 'success' });
        } else {
          wx.showToast({ title: '支付失败', icon: 'none' });
        }
        setTimeout(function() {
          wx.redirectTo({ url: '/pages/orders/orders' });
        }, 1500);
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
