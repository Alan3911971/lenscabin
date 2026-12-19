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
    payMethod: 'wechat',
    deliveryType: 'express',   // express=快递配送 / pickup=门店自取
    // 新用户首单优惠：读后台「营销中心 → 首单优惠」配置（真正打折在后端下单接口计算，此处仅展示）
    firstOrderTag: false,
    firstOrderDiscount: '0.00',
    // 优惠券（2026-11-17）：结算页可用券列表 + 当前选中券的抵扣额
    couponList: [],
    couponCount: 0,
    couponRecordId: null,
    couponDiscount: '0.00',
    couponName: '',
    payTotal: '0.00'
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

    // 地址加载统一在 onShow 中：先检查微信授权，授权成功后再加载地址

    this.setData({
      from: from,
      items: items,
      total: total.toFixed(2),
      payTotal: total.toFixed(2)
    });

    // 首单优惠展示（停用/过期/非首单 → 不打折，实付 = 原价）
    this.loadFirstOrderDiscount();
    // 可用优惠券（未登录/无券时静默跳过，不打扰下单）
    this.loadCoupons();
  },

  // 我的可用优惠券（token 取，筛状态+门槛，按面额降序）
  loadCoupons() {
    var that = this;
    var token = wx.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    if (!token) return;
    wx.request({
      url: app.globalData.apiBase + '/coupons',
      header: { Authorization: 'Bearer ' + token },
      success: function(res) {
        var list = (res.data && res.data.list) || [];
        var total = parseFloat(that.data.total) || 0;
        var usable = list.filter(function(c) {
          if (c.status !== 'AVAILABLE') return false;
          var th = c.thresholdAmount == null ? 0 : parseFloat(c.thresholdAmount);
          return total >= th;
        });
        usable.sort(function(a, b) {
          return (parseFloat(b.discountAmount) || 0) - (parseFloat(a.discountAmount) || 0);
        });
        that.setData({ couponList: usable, couponCount: usable.length });
        // 默认帮用户选最优的一张（不想用可点开切换为「不使用」）
        if (usable.length > 0) {
          that.applyCoupon(usable[0]);
        }
      },
      fail: function() {}
    });
  },

  // 应用一张券并重算实付
  applyCoupon(c) {
    if (!c) return;
    var total = parseFloat(this.data.total) || 0;
    var off = parseFloat(c.discountAmount) || 0;
    var fo = parseFloat(this.data.firstOrderDiscount) || 0;
    // 与后端同口径：抵扣后至少留 0.01 元
    var maxOff = total - fo - 0.01;
    if (maxOff < 0) maxOff = 0;
    if (off > maxOff) off = maxOff;
    this.setData({
      couponRecordId: c.recordId,
      couponDiscount: off.toFixed(2),
      couponName: c.title || '优惠券'
    });
    this.recalcPay();
  },

  // 不使用优惠券
  clearCoupon() {
    this.setData({ couponRecordId: null, couponDiscount: '0.00', couponName: '' });
    this.recalcPay();
  },

  // 实付 = 商品金额 − 首单立减 − 券抵扣（最低 0.01 元）
  recalcPay() {
    var total = parseFloat(this.data.total) || 0;
    var fo = parseFloat(this.data.firstOrderDiscount) || 0;
    var cp = parseFloat(this.data.couponDiscount) || 0;
    var pay = total - fo - cp;
    if (pay < 0.01) pay = 0.01;
    this.setData({ payTotal: pay.toFixed(2) });
  },

  // 优惠券行的点击入口（2026-11-17 B2）
  // 无可用券时整行不响应：不弹 actionSheet、不弹 toast；
  // 配合 wxml 去掉误导性的「›」，彻底消除「看着能点、点了只弹 toast、实际零变化」。
  onCouponTap() {
    if (!this.data.couponCount) return;
    this.chooseCoupon();
  },

  // 点击「优惠券」行选择
  // 2026-11-17(B1)：itemList 标注当前选中项（'✓ ' 前缀，未选中补两个空格占位）。
  //   原来面板只列券名，用户点完「不使用优惠券」后再打开面板看不出当前状态（坑 2026-11-17-13）。
  //   itemList 与 list 必须同源同序：第 i 项永远是 list[i]，「不使用优惠券」固定在 list.length，
  //   绝不做条件性 push，否则 tapIndex 会与 list 错位。
  chooseCoupon() {
    var list = this.data.couponList || [];
    if (list.length === 0) {
      wx.showToast({ title: '暂无可用优惠券', icon: 'none' });
      return;
    }
    var that = this;
    var curId = this.data.couponRecordId;
    // recordId 后端是数字、前端缓存可能是字符串，统一按字符串比较避免漏标
    var isCur = function(rid) {
      return curId != null && String(rid) === String(curId);
    };
    var items = list.map(function(c) {
      return (isCur(c.recordId) ? '✓ ' : '  ') +
        (c.title || '优惠券') + '  -¥' + (parseFloat(c.discountAmount) || 0);
    });
    // 「不使用优惠券」固定追加在末尾：索引 = list.length，与 success 里的判断同源
    items.push((curId == null ? '✓ ' : '  ') + '不使用优惠券');
    wx.showActionSheet({
      itemList: items,
      success: function(res) {
        if (res.tapIndex === list.length) {
          that.clearCoupon();
        } else {
          that.applyCoupon(list[res.tapIndex]);
        }
      }
    });
  },

  // 首单优惠：拉后台配置 + 判定当前用户是否首单，算出展示用的立减与实付
  loadFirstOrderDiscount() {
    var that = this;
    var userId = app.globalData.userId || wx.getStorageSync('userId') || '';
    var url = app.globalData.apiBase + '/public/first-order/config?storeId=1';
    if (userId) url += '&userId=' + userId;

    wx.request({
      url: url,
      success: function(res) {
        var d = res.data || {};
        var total = parseFloat(that.data.total) || 0;
        if (d.success && d.active && d.isFirst && d.discountRate) {
          var rate = parseFloat(d.discountRate) || 0.8;
          var pay = Math.round(total * rate * 100) / 100;
          var cut = Math.round((total - pay) * 100) / 100;
          that.setData({ firstOrderTag: true, firstOrderDiscount: cut.toFixed(2) });
        } else {
          that.setData({ firstOrderTag: false, firstOrderDiscount: '0.00' });
        }
        that.recalcPay();
      },
      fail: function() {
        that.setData({ firstOrderTag: false, firstOrderDiscount: '0.00' });
        that.recalcPay();
      }
    });
  },

  // 缓存无地址时从后台拉取默认地址（首次进入优先读后台，之后读缓存）
  loadServerAddress() {
    var that = this;
    var userId = wx.getStorageSync('userId');
    if (!userId) return;
    wx.request({
      url: app.globalData.apiBase + '/addresses?userId=' + userId,
      method: 'GET',
      success: function(res) {
        var list = (res.data && res.data.addresses) ? res.data.addresses : [];
        if (list.length === 0) return;
        var def = null;
        for (var i = 0; i < list.length; i++) {
          if (list[i].isDefault) { def = list[i]; break; }
        }
        if (!def) def = list[0];
        var addr = {
          name: def.consignee || '',
          phone: def.phone || '',
          address: def.address || ''
        };
        wx.setStorageSync('address', addr);
        that.setData({
          name: addr.name,
          phone: addr.phone,
          address: addr.address
        });
      },
      fail: function() {}
    });
  },

  // 选择地址（跳独立地址管理页）
  selectAddress() {
    wx.navigateTo({ url: '/pages/address/address' });
  },

  // 从地址页返回时回填已选地址
  onShow() {
    var that = this;
    // 进入下单页先要求微信授权登录：授权成功后，再处理地址（无地址再提示填写）
    if (!app.isWechatAuthorized()) {
      if (this._authPrompted) return;
      this._authPrompted = true;
      wx.showModal({
        title: '需要微信授权登录',
        content: '提交订单前需要先完成微信授权登录，是否立即授权？',
        confirmText: '去授权',
        cancelText: '暂不',
        success: function(res) {
          that._authPrompted = false;
          if (res.confirm) {
            wx.navigateTo({ url: '/pages/login/login' });
          } else {
            // 暂不授权：返回上一页
            wx.navigateBack();
          }
        }
      });
      return;
    }
    // 已授权：加载保存的地址（缓存有则读缓存；缓存没有（首次）则从后台拉取默认地址）
    var savedAddress = wx.getStorageSync('address');
    if (savedAddress && savedAddress.name) {
      this.setData({
        name: savedAddress.name || '',
        phone: savedAddress.phone || '',
        address: savedAddress.address || ''
      });
    } else {
      this.loadServerAddress();
    }
  },

  // 选择支付方式
  selectPayMethod(e) {
    var method = e.currentTarget.dataset.method;
    this.setData({ payMethod: method });
  },

  // 选择配送方式（快递/自取）
  selectDelivery(e) {
    var type = e.currentTarget.dataset.delivery;
    this.setData({ deliveryType: type });
  },

  // 设置备注
  setRemark(e) {
    this.setData({ remark: e.detail.value });
  },

  // 提交订单
  submit() {
    // 先检查是否已微信授权登录（提交订单需要 openid）
    if (!app.requireWechatLogin()) return;
    var d = this.data;

    // 再检查收货信息是否填写完整（快递需地址，自取只需姓名+电话）
    if (!d.name || !d.phone) {
      wx.showToast({ title: '请填写完整收货人信息', icon: 'none' });
      return;
    }
    if (d.deliveryType === 'express' && !d.address) {
      wx.showToast({ title: '请填写收货地址', icon: 'none' });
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
    var userId = app.globalData.userId || wx.getStorageSync('userId') || app.globalData.openid || 'guest';
    var orderData = {
      userId: userId,
      openid: app.globalData.openid || wx.getStorageSync('openid') || '',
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
      payMethod: d.payMethod,
      deliveryType: d.deliveryType,
      // 2026-11-30 扫码进店：订单归本次进店门店（后端校验门店存在且 ACTIVE，非法回落平台店）
      storeId: app.getEntryStoreId(),
      // 选中的券（后端按 recordId 重新校验归属/状态/门槛，并原子核销）
      couponRecordId: that.data.couponRecordId || null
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
            wx.showToast({ title: '支付参数获取失败', icon: 'none' });
          }
        } else {
          wx.showToast({
            title: res.data.error || res.data.message || '下单失败，请重试',
            icon: 'none'
          });
        }
      },
      fail: function(err) {
        wx.hideLoading();
        console.log('创建订单失败:', err);
        wx.showToast({ title: '创建订单失败，请重试', icon: 'none' });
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
      path: app.sharePath('/pages/index/index')
    };
  }
});
