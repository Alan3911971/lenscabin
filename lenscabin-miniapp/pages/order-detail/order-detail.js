// pages/order-detail/order-detail.js
var app = getApp();

// 加工阶段（按生产库 lc_spectacle_order.processing_status 实际取值登记，2026-10-19 实查）
// expressOnly=true 表示该节点只有「快递配送」订单才会走到（自提单链路到「待取货」结束）
var PROCESS_STAGES = [
  { key: 'PRESCRIPTION_PENDING', name: '待确认验光单', progress: 10 }, // 源码常量有、库里 0 条
  { key: 'PENDING', name: '待加工', progress: 20 },            // 库里 54 条
  { key: 'PROCESSING', name: '加工中', progress: 50 },         // 库里 4 条
  { key: 'QC', name: '质检完成', progress: 80 },               // 源码常量有、库里 0 条
  { key: 'READY', name: '待取货', progress: 100 },            // 库里 3 条
  { key: 'SHIPPED', name: '已发货', progress: 100, expressOnly: true } // 库里 1 条 + 中文脏数据 2 条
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
// ★ 链路长度由配送方式决定：只有 express 订单才走到「已发货」，自提单到「待取货」结束
function buildProcInfo(order, status, inProc, afterProc) {
  var procStatus = normProcStatus(order.processingStatus || '');
  var express = order.deliveryType === 'express';
  var stageDefs = PROCESS_STAGES.filter(function (s) {
    return express || !s.expressOnly;
  });

  var stageIndex = -1;
  stageDefs.forEach(function (s, i) {
    if (s.key === procStatus) stageIndex = i;
  });
  if (stageIndex < 0) {
    // 脏数据兜底：自提单却标记了 SHIPPED/已发货 → 归到链路最后一节「待取货」
    if (procStatus === 'SHIPPED') stageIndex = stageDefs.length - 1;
    else if (status === 'processing' || status === 'producing') stageIndex = 2;
    // 2026-11-23（D6）：PENDING_DELIVERY = 质检已完成、等商家发货 → 定位到「质检完成」节点。
    // 之前没有这个分支，待发货订单一律落到「尚未开始加工」，进度条回退到 0。
    else if (status === 'pending_delivery') {
      var qcIdx = -1;
      stageDefs.forEach(function (s, i) { if (s.key === 'QC') qcIdx = i; });
      stageIndex = qcIdx >= 0 ? qcIdx : 2;
    }
    else if (status === 'completed') stageIndex = stageDefs.length - 1;
  }
  var pct;
  if (order.processingProgress != null && order.processingProgress !== '') {
    pct = Number(order.processingProgress);
  } else if (stageIndex >= 0) {
    pct = stageDefs[stageIndex].progress;
  } else {
    pct = 0;
  }
  pct = Math.max(0, Math.min(100, Math.round(pct)));
  var stageName = stageIndex >= 0
    ? stageDefs[stageIndex].name
    : (status === 'completed' ? '已完成' : '尚未开始加工');
  var stages = stageDefs.map(function (s, i) {
    return { name: s.name, done: stageIndex >= i, current: stageIndex === i };
  });
  // 签子上「已走过」的比例：当前第 n 节 → n/(总节数-1)
  var fillPct = (stageDefs.length > 1 && stageIndex > 0)
    ? Math.round(stageIndex * 100 / (stageDefs.length - 1))
    : 0;
  // 签子两端内缩 = 半节宽，保证线头正好停在首/末圆心上（段数变了必须跟着变）
  var trackInset = (100 / (2 * stageDefs.length)).toFixed(3) + '%';
  return {
    pct: pct,
    stageName: stageName,
    stages: stages,
    fillPct: fillPct,
    trackInset: trackInset,
    express: express,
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
    // 2026-11-11：详情接口改为按登录态校验归属，请求必须带 token
    var token = wx.getStorageSync('token') || (app.globalData && app.globalData.token) || '';

    wx.request({
      url: app.globalData.apiBase + '/orders/detail?orderId=' + orderId,
      header: token ? { Authorization: 'Bearer ' + token } : {},
      success: function(res) {
        var data = res.data || {};
        if (data.needLogin) wx.showToast({ title: '请先登录再查看订单', icon: 'none' });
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
    /* 2026-11-23（D5）状态口径 —— 已核实接口真实输出：
       后端 ApiOrderController.toOrderMap() 对 SpectacleOrder.status 做了 toLowerCase()，
       所以小程序收到的永远是【全小写】。库里可能出现的大写原值 → 小程序侧形态：
         PENDING          → pending          待付款
         PAID             → paid             待发货（已付款待处理）
         PENDING_PROCESS  → pending_process  待处理
         PROCESSING       → processing       加工中
         PRODUCING        → producing        加工中（旧值）
         PENDING_DELIVERY → pending_delivery 待发货（质检完成，之前漏映射，是最主要的显示 bug）
         READY            → ready            待取货
         SHIPPED          → shipped          待收货
         ARRIVED          → arrived          已到店
         DELIVERED        → delivered        已送达
         PICKED_UP        → picked_up        已取货
         COMPLETED        → completed        已完成
         CANCELLED        → cancelled        已取消
         REFUNDED         → refunded         已退款
       兜底：一律「处理中」——绝不能再落到「待付款」（历史 bug：未知状态显示待付款，诱导用户重复支付）。 */
    var statusMap = {
      'pending': { icon: '💰', text: '待付款', desc: '请在30分钟内完成支付' },
      'paid': { icon: '📦', text: '待发货', desc: '商家正在准备发货' },
      'pending_process': { icon: '📋', text: '待处理', desc: '订单已受理，正在安排加工' },
      'processing': { icon: '⚙️', text: '加工中', desc: '镜片加工、镜框装配与质检中' },
      'producing': { icon: '⚙️', text: '加工中', desc: '镜片加工、镜框装配与质检中' },
      'pending_delivery': { icon: '📦', text: '待发货', desc: '质检已完成，商家正在安排发货' },
      'ready': { icon: '🏪', text: '待取货', desc: '商品已备好，请到店取货' },
      'shipped': { icon: '🚚', text: '待收货', desc: '商品正在配送中' },
      'arrived': { icon: '🏪', text: '待取货', desc: '商品已到店，请携带取镜单到店取货' },
      'delivered': { icon: '🚚', text: '待收货', desc: '商品已送达，请确认收货' },
      'picked_up': { icon: '✅', text: '已完成', desc: '商品已取走，感谢您的购买' },
      'completed': { icon: '✅', text: '已完成', desc: '感谢您的购买，欢迎再次光临' },
      'cancelled': { icon: '❌', text: '已取消', desc: '订单已取消' },
      'refunded': { icon: '💸', text: '已退款', desc: '退款已完成，请注意查收' },
      'aftersale': { icon: '🛠️', text: '售后处理中', desc: '售后申请已提交，客服将尽快处理' },
      'after_sale': { icon: '🛠️', text: '售后处理中', desc: '售后申请已提交，客服将尽快处理' }
    };
    var fallback = { icon: '⏳', text: '处理中', desc: '订单正在处理中，请稍候' };
    var statusInfo = statusMap[order.status] || fallback;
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

    /* ---- 状态分组（全小写；后端 toOrderMap() 已做 status.toLowerCase()）----
       2026-11-23（QA 回归 M4/m11/m12）：流程条口径按下面 6 组状态统一收口，
       不再逐节点写零散判断，避免少认一个状态就整条流程条空掉。
         PAID_WAIT  已付款但未开工 → 当前节点「加工中」（等开工）
         IN_PROC    加工中         → 当前节点「加工中」
         PROC_DONE  加工完成待发货/待取货 → 当前节点「加工完成 / 备货完成」
         EXPRESS    已在配送链路   → 当前节点「配送中」
         DELIVERED  已送达待确认   → 当前节点「已签收」
         FINISHED   终态           → 当前节点「已签收 / 已取货」
       规则：同一时刻最多一个 current（M4 视觉硬约束），terminal/cancelled 允许 0 个。 */
    var PAID_WAIT = ['paid', 'pending_process'];
    var IN_PROC = ['processing', 'producing'];
    var FINISHED = ['completed', 'picked_up'];
    // M4：afterProc 扩到全链路已过加工的状态，indexOf 判断（用 indexOf 而非 ===，
    // 之后再加状态只改这一行）
    var afterProc = ['shipped', 'delivered', 'arrived', 'complete', 'completed', 'picked_up', 'ready']
      .indexOf(status) >= 0;
    var paidWait = PAID_WAIT.indexOf(status) >= 0;
    var finished = FINISHED.indexOf(status) >= 0;
    var closed = status === 'cancelled' || status === 'refunded';
    // 下面两个变量被 expressFlow / pickupFlow / buildProcInfo 共 5 处引用，必须声明：
    // JS 读取未声明变量会抛 ReferenceError（不是 undefined），会让整个 updateFlow 中断、
    // setData 不执行，订单详情页的流程条与加工进度整块空白（QA 第二轮 BLOCKER）。
    // inProc 必须走 IN_PROC 数组（含 producing），不能写回 status === 'processing'。
    var inProc = IN_PROC.indexOf(status) >= 0;
    var waitDeliver = status === 'pending_delivery';

    // 物流配送流程（含加工进度）
    var expressFlow = [
      { id: 1, name: '提交订单', completed: true, current: false, time: order.createdAt || '' },
      // m12：已取消/已退款不能算「支付成功」已完成；待付款时该节点为当前节点
      { id: 2, name: '支付成功', completed: status !== 'pending' && !closed, current: status === 'pending', time: paidLogTime },
      { id: 3, name: '加工中', completed: inProc || afterProc || waitDeliver, current: paidWait || inProc, time: procLogTime, desc: '镜片加工、镜框装配中' },
      { id: 4, name: '加工完成', completed: afterProc || waitDeliver, current: waitDeliver, time: procEnd, desc: '质检合格，准备发货' },
      // 发货：SHIPPED 之后「商家发货」已是完成态；active 交给下一节「配送中」，
      // 否则第 5、6 节会同时高亮成 current（两个圆点都亮 = 视觉 bug）
      { id: 5, name: '商家发货', completed: afterProc, time: shipLogTime, desc: order.expressCompany ? (order.expressCompany + (order.expressNo ? ' ' + order.expressNo : '')) : '' },
      { id: 6, name: '配送中', completed: afterProc, current: status === 'shipped' },
      { id: 7, name: '已签收', completed: finished, current: status === 'delivered' || status === 'arrived' || finished, time: arrivedAt }
    ];

    // 门店自取流程
    var pickupFlow = [
      { id: 1, name: '提交订单', completed: true, current: false, time: order.createdAt || '' },
      { id: 2, name: '支付成功', completed: status !== 'pending' && !closed, current: status === 'pending', time: paidLogTime },
      { id: 3, name: '加工中', completed: inProc || afterProc || waitDeliver, current: paidWait || inProc, time: procLogTime, desc: '镜片加工、镜框装配中' },
      // m11：备货完成的 current 只留给 pending_delivery（真·备好了），
      // 不再把 status==='paid' 当作「备货完成」节点高亮（刚付款显然还没备货）
      { id: 4, name: '备货完成', completed: waitDeliver || afterProc, current: waitDeliver, time: procEnd, desc: '商品已备好，请到店取货' },
      // ready/arrived = 商品已备好待取货 → 当前节点落在「已取货」；picked_up/completed 为终态
      { id: 5, name: '已取货', completed: finished, current: status === 'ready' || status === 'arrived' || finished, time: pickedUpAt }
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

  // 确认收货（2026-11-23 D4：改为真调后端；原先只弹 toast，刷新即回滚）
  confirmReceive() {
    var that = this;
    var orderId = this.data.orderId || (this.data.order && this.data.order.id);
    if (!orderId) {
      wx.showToast({ title: '订单不存在', icon: 'none' });
      return;
    }
    wx.showModal({
      title: '确认收货',
      content: '确定已经收到商品了吗？',
      success: function(res) {
        if (!res.confirm) return;
        // token 取法与 loadOrderDetail / pages/orders 完全一致
        var token = wx.getStorageSync('token') || (app.globalData && app.globalData.token) || '';
        wx.showLoading({ title: '提交中...', mask: true });
        wx.request({
          url: app.globalData.apiBase + '/orders/' + orderId + '/confirm-receive',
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
            // 成功/失败都刷新：失败也可能是订单状态已被商家推进（如已 COMPLETED）
            that.loadOrderDetail(orderId);
          },
          fail: function() {
            wx.hideLoading();
            wx.showToast({ title: '确认收货失败，请重试', icon: 'none' });
            that.loadOrderDetail(orderId);
          }
        });
      }
    });
  },

  // 去评价（2026-11-23 D7：已完成订单的评价闭环入口）
  goReview() {
    var order = this.data.order || {};
    var orderNo = order.orderNo || '';
    if (!orderNo) {
      wx.showToast({ title: '订单号缺失，无法评价', icon: 'none' });
      return;
    }
    var items = order.items || [];
    var productId = order.frameId || (items[0] && (items[0].id || items[0].productId)) || '';
    wx.navigateTo({
      url: '/pages/review/review?orderNo=' + encodeURIComponent(orderNo)
        + '&productId=' + encodeURIComponent(productId || ''),
      fail: function(err) {
        console.log('打开评价页失败', err);
        wx.showToast({ title: '评价页打开失败', icon: 'none' });
      }
    });
  },

  // 联系客服（2026-11-23 D9：统一走站内客服聊天页，替换原生 open-type="contact"）
  goCustomerService() {
    var order = this.data.order || {};
    var items = order.items || [];
    var first = items[0] || {};
    var goods = '';
    if (first.productName) goods = first.productName;
    else if (order.frameName) goods = order.frameName;
    // 订单上下文只用于客服页展示咨询卡片（不自动发消息，避免污染会话）
    wx.setStorageSync('cs_consult_order', {
      id: order.id,
      orderNo: order.orderNo || '',
      goods: goods,
      image: first.image || ''
    });
    wx.navigateTo({
      url: '/pages/customer-service/customer-service',
      fail: function(err) {
        console.log('打开客服页失败', err);
        wx.showToast({ title: '客服页打开失败：' + ((err && err.errMsg) || '未知错误'), icon: 'none' });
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
                  // 2026-12-16：售后单归属订单所属门店，不要写死 1。
                  // 顾客扫二级店码（scene=c866）进店下单，订单落在那家店，
                  // 退款却挂平台旗舰店会导致退款进错店、财务口径错。
                  // 后端 /orders/detail 用 convertValue 转换整个 SpectacleOrder，返回里已带 storeId。
                  storeId: order.storeId || app.getEntryStoreId(),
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
