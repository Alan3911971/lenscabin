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

        if (res.data && res.data.success) {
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

          wx.showToast({ title: '下单成功', icon: 'success' });

          // 跳转到订单列表
          setTimeout(function() {
            wx.redirectTo({ url: '/pages/orders/orders' });
          }, 1500);
        } else {
          wx.showToast({
            title: res.data.message || '下单失败，请重试',
            icon: 'none'
          });
        }
      },
      fail: function() {
        wx.hideLoading();
        wx.showToast({ title: '网络错误，请重试', icon: 'none' });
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
