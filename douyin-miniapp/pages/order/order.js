// pages/order/order.js（抖音端，口径对齐微信小程序 pages/order/order.js）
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
    // 抖音端不再提供微信支付：抖音支付未开通时按「先下单、到店/客服付款」处理
    payMethod: 'douyin',
    payChannelReady: false,
    deliveryType: 'express',   // express=快递配送 / pickup=门店自取
    // 新用户首单优惠：读后台「营销中心 → 首单优惠」配置（真正打折在后端下单接口计算，此处仅展示）
    firstOrderTag: false,
    firstOrderDiscount: '0.00',
    // 优惠券：结算页可用券列表 + 当前选中券的抵扣额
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
      items = [tt.getStorageSync('buyNow') || {}];
    } else {
      items = tt.getStorageSync('checkoutCart') || [];
    }

    for (var i = 0; i < items.length; i++) {
      total += (items[i].price || 0) * (items[i].quantity || 1);
      if (items[i].image && items[i].image.indexOf('http') !== 0) {
        items[i].image = 'https://lenscabin.com' + items[i].image;
      }
    }

    this.setData({
      from: from,
      items: items,
      total: total.toFixed(2),
      payTotal: total.toFixed(2)
    });

    this.loadFirstOrderDiscount();
    this.loadCoupons();
  },

  /* ---------------- 优惠券 ---------------- */

  // 我的可用优惠券（token 取，筛状态+门槛，按面额降序）
  loadCoupons() {
    var that = this;
    var token = tt.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
    if (!token) return;
    tt.request({
      url: app.globalData.apiBase + '/coupons',
      header: { Authorization: 'Bearer ' + token },
      success: function (res) {
        var list = (res.data && res.data.list) || [];
        var total = parseFloat(that.data.total) || 0;
        var usable = list.filter(function (c) {
          if (c.status !== 'AVAILABLE') return false;
          var th = c.thresholdAmount == null ? 0 : parseFloat(c.thresholdAmount);
          return total >= th;
        });
        usable.sort(function (a, b) {
          return (parseFloat(b.discountAmount) || 0) - (parseFloat(a.discountAmount) || 0);
        });
        that.setData({ couponList: usable, couponCount: usable.length });
        if (usable.length > 0) that.applyCoupon(usable[0]);
      },
      fail: function () {}
    });
  },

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

  onCouponTap() {
    if (!this.data.couponCount) return;
    this.chooseCoupon();
  },

  chooseCoupon() {
    var list = this.data.couponList || [];
    if (list.length === 0) {
      tt.showToast({ title: '暂无可用优惠券', icon: 'none' });
      return;
    }
    var that = this;
    var curId = this.data.couponRecordId;
    var isCur = function (rid) {
      return curId != null && String(rid) === String(curId);
    };
    var items = list.map(function (c) {
      return (isCur(c.recordId) ? '✓ ' : '  ') + (c.title || '优惠券') + '  -¥' + (parseFloat(c.discountAmount) || 0);
    });
    // 「不使用优惠券」固定追加在末尾，索引 = list.length
    items.push((curId == null ? '✓ ' : '  ') + '不使用优惠券');
    tt.showActionSheet({
      itemList: items,
      success: function (res) {
        if (res.tapIndex === list.length) that.clearCoupon();
        else that.applyCoupon(list[res.tapIndex]);
      }
    });
  },

  // 首单优惠：拉后台配置，判当前用户是否首单
  loadFirstOrderDiscount() {
    var that = this;
    var userId = app.globalData.userId || tt.getStorageSync('userId') || '';
    var url = app.globalData.apiBase + '/public/first-order/config?storeId=1';
    if (userId) url += '&userId=' + userId;

    tt.request({
      url: url,
      success: function (res) {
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
      fail: function () {
        that.setData({ firstOrderTag: false, firstOrderDiscount: '0.00' });
        that.recalcPay();
      }
    });
  },

  /* ---------------- 地址 ---------------- */

  loadServerAddress() {
    var that = this;
    var userId = tt.getStorageSync('userId');
    if (!userId) return;
    tt.request({
      url: app.globalData.apiBase + '/addresses?userId=' + userId,
      method: 'GET',
      success: function (res) {
        var list = (res.data && res.data.addresses) ? res.data.addresses : [];
        if (list.length === 0) return;
        var def = null;
        for (var i = 0; i < list.length; i++) {
          if (list[i].isDefault) { def = list[i]; break; }
        }
        if (!def) def = list[0];
        var addr = { name: def.consignee || '', phone: def.phone || '', address: def.address || '' };
        tt.setStorageSync('address', addr);
        that.setData({ name: addr.name, phone: addr.phone, address: addr.address });
      },
      fail: function () {}
    });
  },

  selectAddress() {
    tt.navigateTo({ url: '/pages/address/address' });
  },

  onShow() {
    var that = this;
    // 抖音端登录态：有 userId/openid 即视为已登录（走 tt.login → /api/v1/douyin/mini-login）
    if (!app.checkLogin() && !tt.getStorageSync('userId')) {
      if (this._authPrompted) return;
      this._authPrompted = true;
      tt.showModal({
        title: '需要登录',
        content: '提交订单前需要先完成抖音授权登录，是否立即登录？',
        confirmText: '去登录',
        cancelText: '暂不',
        success: function (res) {
          that._authPrompted = false;
          if (res.confirm) tt.navigateTo({ url: '/pages/login/login' });
          else tt.navigateBack();
        }
      });
      return;
    }
    var savedAddress = tt.getStorageSync('address');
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

  /* ---------------- 选项 ---------------- */

  selectPayMethod(e) {
    this.setData({ payMethod: e.currentTarget.dataset.method });
  },

  selectDelivery(e) {
    this.setData({ deliveryType: e.currentTarget.dataset.delivery });
  },

  setRemark(e) {
    this.setData({ remark: e.detail.value });
  },

  /* ---------------- 提交 ---------------- */

  submit() {
    var d = this.data;

    if (!d.name || !d.phone) {
      tt.showToast({ title: '请填写完整收货人信息', icon: 'none' });
      return;
    }
    if (d.deliveryType === 'express' && !d.address) {
      tt.showToast({ title: '请填写收货地址', icon: 'none' });
      return;
    }
    if (!/^1[3-9]\d{9}$/.test(d.phone)) {
      tt.showToast({ title: '请输入正确的手机号', icon: 'none' });
      return;
    }
    if (d.items.length === 0) {
      tt.showToast({ title: '购物车是空的', icon: 'none' });
      return;
    }

    var that = this;
    tt.showLoading({ title: '正在提交订单...', mask: true });

    var userId = app.globalData.userId || tt.getStorageSync('userId') || app.globalData.openid || 'guest';
    var storeId = (app.getEntryStoreId ? app.getEntryStoreId() : null) || app.globalData.storeId || 1;

    var orderData = {
      userId: userId,
      openid: app.globalData.openid || tt.getStorageSync('openid') || '',
      items: d.items.map(function (item) {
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
      // 订单归本次进店门店（后端校验门店存在且 ACTIVE，非法回落平台店）
      storeId: storeId,
      // 选中的券（后端按 recordId 重新校验归属/状态/门槛，并原子核销）
      couponRecordId: that.data.couponRecordId || null,
      // 渠道标识：后端据此不生成微信支付参数
      channel: 'douyin'
    };

    tt.request({
      url: app.globalData.apiBase + '/orders/create',
      method: 'POST',
      data: orderData,
      success: function (res) {
        tt.hideLoading();
        if (res.data && res.data.success) {
          var orderId = res.data.orderId || res.data.id;
          var payParams = res.data.payParams;

          if (d.from === 'cart') {
            var cart = tt.getStorageSync('cart') || [];
            var checkoutIds = d.items.map(function (item) { return item.id; });
            cart = cart.filter(function (item) { return checkoutIds.indexOf(item.id) === -1; });
            tt.setStorageSync('cart', cart);
          }
          tt.removeStorageSync('buyNow');
          tt.removeStorageSync('checkoutCart');

          // 后端抖音担保交易下单成功会返回 order_id + order_token；否则说明商户号/密钥未配，走降级
          if (payParams && payParams.order_id && payParams.order_token) {
            that.requestDouyinPay(payParams, orderId);
          } else {
            tt.showModal({
              title: '订单已提交',
              content: '抖音支付暂未开通，订单已生成。可到店或联系客服完成付款，订单在「我的订单」里可以继续查看。',
              showCancel: false,
              success: function () {
                tt.redirectTo({ url: '/pages/orders/orders' });
              }
            });
          }
        } else {
          tt.showToast({
            title: (res.data && (res.data.error || res.data.message)) || '下单失败，请重试',
            icon: 'none'
          });
        }
      },
      fail: function () {
        tt.hideLoading();
        tt.showToast({ title: '创建订单失败，请重试', icon: 'none' });
      }
    });
  },

  // 抖音收银台：服务端 create_order 拿到 order_id/order_token，tt.pay 拉起担保交易收银台
  requestDouyinPay: function (payParams, orderId) {
    var orderInfo = { order_id: payParams.order_id, order_token: payParams.order_token };
    var ok = function () {
      tt.showToast({ title: '支付成功', icon: 'success' });
      setTimeout(function () {
        tt.redirectTo({ url: '/pages/orders/orders' });
      }, 1500);
    };
    var fail = function (err) {
      var msg = (err && (err.errMsg || err.errNo)) ? String(err.errMsg || err.errNo) : '';
      if (msg.indexOf('cancel') >= 0) {
        tt.showToast({ title: '支付已取消', icon: 'none' });
      } else {
        tt.showToast({ title: '支付未完成，可在订单里继续付款', icon: 'none' });
      }
      setTimeout(function () {
        tt.redirectTo({ url: '/pages/orders/orders' });
      }, 1500);
    };
    if (typeof tt.pay === 'function') {
      tt.pay({ orderInfo: orderInfo, service: 5, success: ok, fail: fail });
    } else {
      // 极少数旧版本宿主只有 requestPayment
      tt.requestPayment({ orderInfo: orderInfo, service: 5, success: ok, fail: fail });
    }
  },

  onShareAppMessage() {
    return {
      title: 'LensCabin 试镜舱 - 精选眼镜商城',
      path: (app.sharePath ? app.sharePath('/pages/index/index') : '/pages/index/index')
    };
  }
});
