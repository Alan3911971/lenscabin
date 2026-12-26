// pages/store-admin/production/index.js
// 定制眼镜生产过程：只显示本店命中「定制眼镜」商品的订单，节点来自订单真实加工字段。
var API = 'https://lenscabin.com/merchant/api/app';

var STATUS_TEXT = {
  PRESCRIPTION_PENDING: '待确认验光单',
  PENDING: '待加工',
  SENT: '已送厂',
  ACCEPTED: '已接单',
  PROCESSING: '加工中',
  QC: '质检完成',
  READY: '待交付',
  SHIPPED: '已发货'
};

function tk() {
  try { return wx.getStorageSync('lc_admin_token') || ''; } catch (e) { return ''; }
}

function toLogin() {
  try {
    wx.removeStorageSync('lc_admin_token');
    wx.removeStorageSync('lc_admin_profile');
  } catch (e) { /* ignore */ }
  wx.redirectTo({ url: '/pages/store-admin/login/index' });
}

function get(path, query) {
  return new Promise(function (resolve) {
    var q = '';
    if (query) {
      var parts = [];
      for (var k in query) {
        if (query[k] !== undefined && query[k] !== null && query[k] !== '') {
          parts.push(k + '=' + encodeURIComponent(query[k]));
        }
      }
      if (parts.length) q = '?' + parts.join('&');
    }
    wx.request({
      url: API + path + q,
      header: { Authorization: 'Bearer ' + tk() },
      success: function (res) {
        if (res.statusCode === 401) { toLogin(); resolve({}); return; }
        var d = res.data || {};
        resolve(d && d.success ? d : {});
      },
      fail: function () { resolve({}); }
    });
  });
}

function fmtTime(s) {
  if (!s) return '';
  var t = String(s).replace('T', ' ');
  // 库里时间格式为 yyyy-MM-dd HH:mm:ss，展示到分钟
  return t.length >= 16 ? t.substring(5, 16) : t;
}

function nodeText(o) {
  if (o.status === 'SHIPPED' || o.status === 'ARRIVED' || o.status === 'PICKED_UP' || o.status === 'COMPLETED') {
    return '已交付门店';
  }
  return STATUS_TEXT[o.processingStatus] || '待排产';
}

Page({
  data: {
    sbh: 20,
    loading: false,
    filter: 'ALL',
    filters: [
      { k: 'ALL', t: '全部' },
      { k: 'PENDING', t: '待加工' },
      { k: 'PROCESSING', t: '加工中' },
      { k: 'QC', t: '质检完成' },
      { k: 'READY', t: '待交付' }
    ],
    counts: { total: 0, processing: 0, ready: 0 },
    orders: []
  },

  onLoad() {
    try {
      var wi = wx.getWindowInfo ? wx.getWindowInfo() : wx.getSystemInfoSync();
      this.setData({ sbh: wi.statusBarHeight || 20 });
    } catch (e) { /* 取不到就用默认 20 */ }
    this.load();
  },

  onShow() {
    if (this.loaded) this.load();
  },

  onPullDownRefresh() {
    var that = this;
    this.load(function () { wx.stopPullDownRefresh(); });
  },

  back() {
    wx.navigateBack({ delta: 1, fail: function () { wx.redirectTo({ url: '/pages/store-admin/home/index' }); } });
  },

  onFilter(e) {
    var k = e.currentTarget.dataset.k;
    if (k === this.data.filter) return;
    this.setData({ filter: k });
    this.load();
  },

  load(done) {
    var that = this;
    if (!tk()) { toLogin(); return; }
    this.setData({ loading: true });
    var q = { size: 50 };
    if (this.data.filter !== 'ALL') q.processingStatus = this.data.filter;
    get('/custom-production', q).then(function (d) {
      var list = (d.list || []).map(function (o) {
        var steps = (o.steps || []).map(function (s) {
          return {
            key: s.key,
            label: s.label,
            done: !!s.done,
            active: !!s.active,
            timeText: fmtTime(s.time),
            actor: s.actor || ''
          };
        });
        var proc = o.processingProgress;
        if (proc === null || proc === undefined) {
          var maxStep = 0;
          steps.forEach(function (s, i) { if (s.done) maxStep = i; });
          proc = [0, 20, 50, 80, 100][maxStep] || 0;
        }
        var actor = o.outsourced ? (o.outsourcedTo || '外发加工') : (o.processorName || '');
        return {
          id: o.id,
          orderNo: o.orderNo || '',
          consumerName: o.consumerName || '',
          consumerPhone: o.consumerPhone || '',
          frameName: o.frameName || '',
          lensName: o.lensName || '',
          createdText: fmtTime(o.createdAt),
          nodeText: nodeText(o),
          progress: Number(proc) || 0,
          processorText: actor,
          steps: steps
        };
      });
      that.setData({
        counts: d.counts || that.data.counts,
        orders: list,
        loading: false
      });
      that.loaded = true;
      if (typeof done === 'function') done();
    });
  }
});
