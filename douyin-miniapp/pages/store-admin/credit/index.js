// pages/store-admin/credit/index.js  AI 积分（照 storeapp/credit.html）
// 只读三块：余额、怎么扣分、流水。套餐照列，但小程序内不能扫 Native 码付款，
// 所以「购买」如实告诉去电脑端后台，不假装能付、不生成假二维码。
var API = 'https://lenscabin.com/merchant/api/app';

function tk() {
  try { return tt.getStorageSync('lc_admin_token') || ''; } catch (e) { return ''; }
}

function toLogin() {
  try {
    tt.removeStorageSync('lc_admin_token');
    tt.removeStorageSync('lc_admin_profile');
  } catch (e) { /* ignore */ }
  tt.redirectTo({ url: '/pages/store-admin/login/index' });
}

function get(path) {
  return new Promise(function (resolve) {
    tt.request({
      url: API + path,
      header: { Authorization: 'Bearer ' + tk() },
      success: function (res) {
        if (res.statusCode === 401) { toLogin(); resolve({}); return; }
        resolve(res.data || {});
      },
      fail: function () { resolve({}); }
    });
  });
}

Page({
  data: {
    bal: '—',
    stateText: '加载中…',
    tone: '',           // '' / warn / danger
    pricing: [],
    logs: [],
    pkgs: [],
    expireRule: '长期有效 · 不月底清零',
    loading: true,
    err: ''
  },

  onLoad() {
    if (!tk()) { toLogin(); return; }
    this.load();
  },

  onPullDownRefresh() {
    var that = this;
    this.load(function () { tt.stopPullDownRefresh(); });
  },

  load(done) {
    var that = this;
    this.setData({ loading: true, err: '' });
    Promise.all([get('/ai/credit'), get('/ai/credit/packages')]).then(function (r) {
      var d = r[0] || {};
      var pk = r[1] || {};

      if (d.success === false) {
        that.setData({ loading: false, err: d.message || '加载失败' });
        if (typeof done === 'function') done();
        return;
      }

      var bal = d.balance || 0;
      var stateText = '';
      var tone = '';
      if (bal <= 0) {
        stateText = '积分已用完，AI 功能已暂停';
        tone = 'danger';
      } else if (d.lowBalance) {
        stateText = '积分不多了，建议尽快充值';
        tone = 'warn';
      } else {
        stateText = '累计充值 ' + (d.totalRecharged || 0) + ' 分 · 累计消耗 ' + (d.totalConsumed || 0) + ' 分';
      }

      var pricing = (d.pricing || []).map(function (p) {
        return { n: p.actionName, c: p.credits };
      });

      var logs = (d.list || []).map(function (l) {
        var ch = Number(l.change) || 0;
        return {
          id: l.id || (l.time + l.change + (l.actionName || '')),
          title: (l.typeCn || l.type || '') + (l.actionName ? ' · ' + l.actionName : ''),
          sub: (l.time || '') + (l.remark ? ' · ' + l.remark : ''),
          change: (ch > 0 ? '+' : '') + ch,
          plus: ch > 0
        };
      });

      var pkgs = (pk.list || []).map(function (p) {
        return {
          key: p.key,
          name: p.name,
          note: p.note || ('到账 ' + p.credits + ' 积分'),
          price: p.priceYuan
        };
      });

      that.setData({
        loading: false,
        bal: bal,
        stateText: stateText,
        tone: tone,
        pricing: pricing,
        logs: logs,
        pkgs: pkgs,
        expireRule: pk.expireRule || '长期有效 · 不月底清零'
      });
      if (typeof done === 'function') done();
    });
  },

  // 小程序内没有 Native 扫码支付通道，如实说明，不去点一个必然失败的按钮
  onBuy() {
    tt.showModal({
      title: '充值请到电脑端',
      content: '积分购买走微信扫码，需在电脑浏览器打开工厂店后台「AI 积分」页完成。小程序暂时只能查余额和流水。',
      showCancel: false,
      confirmText: '知道了'
    });
  }
});
