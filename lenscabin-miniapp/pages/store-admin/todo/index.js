// pages/store-admin/todo/index.js
// 今日待办。分组与空态文案照 storeapp/todo.html，
// 数据只来自 /merchant/api/app/todo 与 /merchant/api/app/fission/withdraws，不造样例。
var API = 'https://lenscabin.com/merchant/api/app';
var MAX_ROWS = 3;   // 每组最多铺 3 张卡，其余只报数，避免一屏拉不完

function tk() {
  try { return wx.getStorageSync('lc_admin_token') || ''; } catch (e) { return ''; }
}

function get(path) {
  return new Promise(function (resolve) {
    wx.request({
      url: API + path,
      header: { Authorization: 'Bearer ' + tk() },
      success: function (res) {
        if (res.statusCode === 401) {
          try {
            wx.removeStorageSync('lc_admin_token');
            wx.removeStorageSync('lc_admin_profile');
          } catch (e) { /* ignore */ }
          wx.redirectTo({ url: '/pages/store-admin/login/index' });
          resolve({});
          return;
        }
        var d = res.data || {};
        resolve(d && d.success ? d : {});
      },
      fail: function () { resolve({}); }
    });
  });
}

function money(v) {
  if (v === null || v === undefined || v === '') return '¥—';
  var n = Number(v);
  return isNaN(n) ? '¥—' : '¥' + n.toFixed(2);
}

/** 顾客名：接口有时只有手机号，别显示成「—」，取尾号兜底 */
function nameOf(o) {
  var n = o.name || o.consumerName || o.customerName || o.customer || '';
  if (!n && o.consumerPhone) {
    var d = String(o.consumerPhone).replace(/\D/g, '');
    if (d.length >= 4) n = '顾客 ' + d.slice(-4);
  }
  return n || '散客';
}

/** 2026-11-23T15:30:34 → 11-23 15:30 */
function shortTime(s) {
  if (!s) return '—';
  var t = String(s).replace('T', ' ');
  return t.substring(5, 16);
}

/** 已等多久：用本机时间减下单时间，给「已等 3 小时」这种能直接判断的写法 */
function waited(s) {
  if (!s) return '—';
  var t = new Date(String(s).replace('T', ' ').replace(/-/g, '/')).getTime();
  if (isNaN(t)) return '—';
  var m = Math.floor((Date.now() - t) / 60000);
  if (m < 60) return '已等 ' + (m < 0 ? 0 : m) + ' 分钟';
  if (m < 1440) return '已等 ' + Math.floor(m / 60) + ' 小时';
  return '已等 ' + Math.floor(m / 1440) + ' 天';
}

Page({
  data: {
    tiles: [
      { k: 'pendingDelivery', l: '待发货', n: 0 },
      { k: 'readyPickup', l: '待取镜', n: 0 },
      { k: 'pendingProcess', l: '待加工', n: 0 },
      { k: 'refundReview', l: '退费待审', n: 0 }
    ],
    groups: [],
    total: 0
  },

  onLoad() { this.load(); },
  onPullDownRefresh() {
    var that = this;
    this.load(function () { wx.stopPullDownRefresh(); });
  },

  load(done) {
    var that = this;
    if (!tk()) {
      wx.redirectTo({ url: '/pages/store-admin/login/index' });
      return;
    }
    Promise.all([get('/todo'), get('/fission/withdraws')]).then(function (r) {
      var d = r[0] || {};
      var wd = r[1] || {};
      var c = d.counts || {};

      var dl = d.pendingDeliveryList || [];
      var pk = d.readyPickupList || [];
      var pr = d.pendingProcessList || [];
      var rf = d.refundReviewList || [];
      var wl = wd.list || [];

      var groups = [];

      // 待发货
      groups.push({
        k: 'pendingDelivery', t: '待发货', count: c.pendingDelivery || 0,
        emptyT: '现在没有待发货的订单', emptyS: '加工完成后订单会自动转进来',
        rows: dl.slice(0, MAX_ROWS).map(function (o) {
          return {
            id: o.id, name: nameOf(o), meta: shortTime(o.createdAt), amt: money(o.totalAmount),
            no: o.orderNo || '', tone: 'amber', tag: '待发',
            lines: [
              { k: '镜架', v: o.frameName || '—' },
              { k: '镜片', v: o.lensName || '—' }
            ]
          };
        }),
        more: Math.max(0, (c.pendingDelivery || 0) - MAX_ROWS)
      });

      // 待取镜
      groups.push({
        k: 'readyPickup', t: '待取镜', count: c.readyPickup || 0,
        emptyT: '没有待取镜的订单', emptyS: '加工到「待取货」后会出现在这里',
        rows: pk.slice(0, MAX_ROWS).map(function (o) {
          return {
            id: o.id, name: nameOf(o), meta: shortTime(o.createdAt), amt: money(o.totalAmount),
            no: o.orderNo || '', tone: 'jade', tag: '可通知',
            lines: [
              { k: '镜架', v: o.frameName || '—' },
              { k: '加工完成', v: shortTime(o.processingEndAt) }
            ]
          };
        }),
        more: Math.max(0, (c.readyPickup || 0) - MAX_ROWS)
      });

      // 待加工
      groups.push({
        k: 'pendingProcess', t: '待加工', count: c.pendingProcess || 0,
        emptyT: '没有待加工的订单', emptyS: '新开单会自动进入加工队列',
        rows: pr.slice(0, MAX_ROWS).map(function (o) {
          return {
            id: o.id, name: nameOf(o), meta: shortTime(o.createdAt), amt: money(o.totalAmount),
            no: o.orderNo || '', tone: 'ghost', tag: '在加工',
            lines: [
              { k: '镜架', v: o.frameName || '—' },
              { k: '等待', v: waited(o.createdAt) }
            ]
          };
        }),
        more: Math.max(0, (c.pendingProcess || 0) - MAX_ROWS)
      });

      // 退费待审
      groups.push({
        k: 'refundReview', t: '退费待审', count: c.refundReview || 0,
        emptyT: '没有待处理的售后', emptyS: '顾客提交的售后会出现在这里',
        rows: rf.slice(0, MAX_ROWS).map(function (o) {
          return {
            id: o.id, name: nameOf(o), meta: shortTime(o.createdAt), amt: money(o.refundAmount),
            no: o.orderNo || '', tone: 'seal', tag: '待审',
            lines: [
              { k: '原因', v: o.reason || '—' },
              { k: '类型', v: o.afterSaleType || o.refundType || '—' }
            ]
          };
        }),
        more: Math.max(0, (c.refundReview || 0) - MAX_ROWS)
      });

      // 待打款提现（知遇会员）
      var wdRows = wl.filter(function (o) { return o.status === 'PENDING'; });
      groups.push({
        k: 'withdraw', t: '待打款提现', count: wd.pendingCount || wdRows.length,
        emptyT: '没有待打款的提现', emptyS: '顾客在知遇会员页申请提现后会出现在这里',
        rows: wdRows.slice(0, MAX_ROWS).map(function (o) {
          return {
            id: o.id, name: o.realName || '会员', meta: o.createdText || shortTime(o.createdAt),
            amt: money(o.amount), no: o.payAccount || '', tone: 'amber', tag: '待打款',
            lines: [
              { k: '到账方式', v: o.payMethod || '—' },
              { k: '手续费', v: money(o.feeAmount) }
            ]
          };
        }),
        more: Math.max(0, (wd.pendingCount || wdRows.length) - MAX_ROWS)
      });

      that.setData({
        tiles: [
          { k: 'pendingDelivery', l: '待发货', n: c.pendingDelivery || 0 },
          { k: 'readyPickup', l: '待取镜', n: c.readyPickup || 0 },
          { k: 'pendingProcess', l: '待加工', n: c.pendingProcess || 0 },
          { k: 'refundReview', l: '退费待审', n: c.refundReview || 0 }
        ],
        groups: groups,
        total: (c.pendingDelivery || 0) + (c.readyPickup || 0) + (c.pendingProcess || 0)
             + (c.refundReview || 0) + (wd.pendingCount || 0)
      });

      if (typeof done === 'function') done();
    });
  },

  /**
   * 点瓦片或「还有 N 单」：对应的处理页还在搬，先给明确去向，不假装能点开。
   */
  onTile(e) {
    var map = {
      pendingDelivery: '发货',
      readyPickup: '订单',
      pendingProcess: '加工进度',
      refundReview: '退款售后',
      withdraw: '知遇会员提现'
    };
    var k = e.currentTarget.dataset.k;
    wx.showToast({ title: '「' + (map[k] || '这一页') + '」页还在搬', icon: 'none' });
  }
});
