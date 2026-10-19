// pages/order-detail/order-detail.js
var app = getApp();

// 加工阶段（按生产库 lc_spectacle_order.processing_status 实际取值登记，2026-10-19 实查）
var PROCESS_STAGES = [
  { key: 'PRESCRIPTION_PENDING', name: '待确认处方', progress: 10 }, // 源码常量有、库里 0 条
  { key: 'PENDING', name: '待加工', progress: 20 },            // 库里 54 条
  { key: 'PROCESSING', name: '加工中', progress: 50 },         // 库里 4 条
  { key: 'QC', name: '质检完成', progress: 80 },               // 源码常量有、库里 0 条
  { key: 'READY', name: '待取货', progress: 100 },            // 库里 3 条
  { key: 'SHIPPED', name: '已发货', progress: 100 }             // 库里 1 条 + 中文脏数据 2 条
];

// 归一化加工状态：生产库存在中文脏数据（已实测 '已发货' 2 条），
// 按规矩 74 —— 脏数据在界面层兜底映射，禁止写生产库。
var PROC_DIRTY_ALIAS = {
  '已发货': 'SHIPPED',
  '待加工': 'PENDING',
  '加工中': 'PROCESSING',
  '待取货': 'READY',
  '已完成': 'READY'
};
function normProcStatus(s) {
  if (!s) return '';
  var t = String(s).trim();
  return PROC_DIRTY_ALIAS[t] || t;
}

// 汇总加工进度：优先取后端 processingProgress / processingStatus，缺失时按订单状态兜底推算
function buildProcInfo(order, status, inProc, afterProc) {
  var stageIndex = -1;
  var procStatus = normProcStatus(order.processingStatus || '');
  PROCESS_STAGES.forEach(function (s, i) {
    if (s.key === procStatus) stageIndex = i;
  });
  if (stageIndex < 0) {
    if (status === 'processing') stageIndex = 2;
    else if (status === 'completed') stageIndex = 4;
  }
  var pct;
  if (order.processingProgress != null && order.processingProgress !== '') {
    pct = Number(order.processingProgress);
  } else if (stageIndex >= 0) {
    pct = PROCESS_STAGES[stageIndex].progress;
  } else {
    pct = 0;
  }
  pct = Math.max(0, Math.min(100, Math.round(pct)));
  var stageName = stageIndex >= 0
    ? PROCESS_STAGES[stageIndex].name
    : (status === 'completed' ? '已完成' : '尚未开始加工');
  var stages = PROCESS_STAGES.map(function (s, i) {
    return { name: s.name, done: stageIndex >= i, current: stageIndex === i };
  });
  return {
    pct: pct,
    stageName: stageName,
    stages: stages,
    hasProc: !!procStatus
  };
}

Page({
  data: {
    orderId: null,
    order: {},
    statusInfo: {},
    expressFlow: [],
    pickupFlow: [],
    orderLogs: [],
    procInfo: null
  },

  onLoad(options) {
    var orderId = options.id;
    this.setData({ orderId: orderId });
    this.loadOrderDetail(orderId);
  },

  // 加载订单详情（对接后台 /orders/detail）
  loadOrderDetail(orderId) {
    var that = this;
    console.log('加载订单详情，订单ID：' + orderId);

    wx.request({
      url: app.globalData.apiBase + '/orders/detail?orderId=' + orderId,
      success: function(res) {
        var data = res.data || {};
        if (!data.success || !data.order) {
          // 后端未返回时，回退本地缓存
          that.loadFromCache(orderId);
          return;
        }
        var order = data.order;
        // detail 接口的 items 同时放在顶层，兼容合并
        if ((!order.items || order.items.length === 0) && data.items) {
          order.items = data.items;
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

        that.setData({ order: order });
        that.updateStatusInfo(order);
        that.updateFlow(order);
        console.log('订单详情加载完成：', JSON.stringify(order));
      },
      fail: function(err) {
        console.log('订单详情API请求失败:', err);
        that.loadFromCache(orderId);
      }
    });
  },

  // 本地缓存回退（容错）
  loadFromCache(orderId) {
    var that = this;
    var orders = wx.getStorageSync('orders') || [];
    var order = orders.find(function(o) { return o.id == orderId; });

    if (!order) {
      wx.showToast({ title: '未找到订单', icon: 'none' });
      return;
    }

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
  },


    updateStatusInfo(order) {
    var statusMap = {
      'pending': { icon: '💰', text: '待付款', desc: '请在30分钟内完成支付' },
      'processing': { icon: '⚙️', text: '加工中', desc: '镜片加工、镜框装配与质检中' },
      'paid': { icon: '📦', text: '待发货', desc: '商家正在准备发货' },
      'shipped': { icon: '🚚', text: '待收货', desc: '商品正在配送中' },
      'completed': { icon: '✅', text: '已完成', desc: '感谢您的购买，欢迎再次光临' },
      'cancelled': { icon: '❌', text: '已取消', desc: '订单已取消' }
    };
    var statusInfo = statusMap[order.status] || statusMap['pending'];
    this.setData({ statusInfo: statusInfo });
  },

  // 更新流程信息（时间全部取后台真实字段，无值不编造假时间）
  updateFlow(order) {
    var status = order.status;
    var payTime = order.payTime || '';
    var procStart = order.processingStartAt || '';
    var procEnd = order.processingEndAt || '';
    var arrivedAt = order.arrivedAt || '';
    var pickedUpAt = order.pickedUpAt || '';
    // 从后台操作记录里找关键节点时间（更真实）
    var logs = order.logs || [];
    function logTime(action) {
      var found = '';
      logs.forEach(function(l) { if (l.action === action && l.time && !found) found = l.time; });
      return found;
    }
    var paidLogTime = logTime('支付成功') || payTime;
    var procLogTime = logTime('开始加工') || procStart;
    var shipLogTime = logTime('订单发货') || '';

    var inProc = status === 'processing';
    var afterProc = status === 'shipped' || status === 'completed';

    // 物流配送流程（含加工进度）
    var expressFlow = [
      { id: 1, name: '提交订单', completed: true, time: order.createdAt || '' },
      { id: 2, name: '支付成功', completed: status !== 'pending', time: paidLogTime },
      { id: 3, name: '加工中', completed: inProc || afterProc, current: inProc, time: procLogTime, desc: '镜片加工、镜框装配中' },
      { id: 4, name: '加工完成', completed: afterProc, time: procEnd, desc: '质检合格，准备发货' },
      { id: 5, name: '商家发货', completed: afterProc, time: shipLogTime, desc: order.expressCompany ? (order.expressCompany + (order.expressNo ? ' ' + order.expressNo : '')) : '' },
      { id: 6, name: '配送中', completed: afterProc, current: status === 'shipped' },
      { id: 7, name: '已签收', completed: status === 'completed', current: status === 'completed', time: arrivedAt }
    ];

    // 门店自取流程
    var pickupFlow = [
      { id: 1, name: '提交订单', completed: true, time: order.createdAt || '' },
      { id: 2, name: '支付成功', completed: status !== 'pending', time: paidLogTime },
      { id: 3, name: '加工中', completed: inProc || afterProc || status === 'completed', current: inProc, time: procLogTime, desc: '镜片加工、镜框装配中' },
      { id: 4, name: '备货完成', completed: status === 'paid' || afterProc || status === 'completed', current: status === 'paid', time: procEnd, desc: '商品已备好，请到店取货' },
      { id: 5, name: '已取货', completed: status === 'completed', current: status === 'completed', time: pickedUpAt }
    ];

    this.setData({
      expressFlow: expressFlow,
      pickupFlow: pickupFlow,
      orderLogs: logs,
      procInfo: buildProcInfo(order, status, inProc, afterProc)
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
    var that = this;
    var order = this.data.order;
    
    // 选择退费模式：退货退款 / 换货
    wx.showActionSheet({
      itemList: ['退货退款', '换货'],
      success: function(sel) {
        var refundType = sel.tapIndex === 1 ? 'EXCHANGE' : 'RETURN';
        var title = refundType === 'EXCHANGE' ? '申请换货' : '申请退款';
        wx.showModal({
          title: title,
          editable: true,
          placeholderText: '请输入原因',
          success: function(res) {
            if (res.confirm && res.content) {
              // 调用后端售后接口
              wx.request({
                url: app.globalData.apiBase + '/aftersale/create',
                method: 'POST',
                data: {
                  type: 'refund',
                  customerName: order.shippingName || '',
                  customerPhone: order.shippingPhone || (app.globalData.userInfo && app.globalData.userInfo.phone) || '',
                  storeId: 1,
                  orderId: order.id,
                  reason: res.content,
                  refundType: refundType,
                  refundAmount: order.totalAmount
                },
            success: function(res) {
              if (res.data && res.data.success) {
                wx.showToast({ title: '退款申请已提交', icon: 'success' });
                // 刷新订单状态
                setTimeout(function() {
                  that.loadOrderDetail();
                }, 1500);
              } else {
                wx.showToast({ title: (res.data && res.data.error) || '退款申请失败', icon: 'none' });
              }
            },
            fail: function() {
              wx.showToast({ title: '网络错误，请重试', icon: 'none' });
            }
          });
        }
      }
    });
    }
  });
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
