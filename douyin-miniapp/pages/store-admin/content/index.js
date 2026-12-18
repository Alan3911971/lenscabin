// pages/store-admin/content/index.js  本周内容（照 storeapp/content.html）
// 数据来自 /ai/content/week；重新生成会扣 AI 积分，扣多少以后端 credits 为准，
// 所以弹窗只说「会扣积分」，不写死数字（App 上按钮写 3、弹窗写 5，自相矛盾）。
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
    weekLabel: '',
    srcLine: '',
    items: [],
    qrUrl: '',
    loading: true,
    err: ''
  },

  onLoad() {
    if (!tk()) { toLogin(); return; }
    this.load(false);
  },

  onPullDownRefresh() {
    var that = this;
    this.load(false, function () { tt.stopPullDownRefresh(); });
  },

  load(force, done) {
    var that = this;
    this.setData({ loading: !this.data.items.length, err: '' });
    get('/ai/content/week' + (force ? '?refresh=1' : '')).then(function (d) {
      if (d.success === false) {
        that.setData({ loading: false, err: d.message || '加载失败' });
        if (typeof done === 'function') done();
        return;
      }
      var items = (d.items || []).map(function (it, i) {
        return {
          i: i,
          day: it.dayCn || '',
          ch: it.channel || '',
          title: it.title || '',
          body: it.body || '',
          tips: it.tips || ''
        };
      });
      that.setData({
        loading: false,
        weekLabel: d.weekLabel || '',
        srcLine: (d.aiUsed ? 'AI 生成' : '模板版')
          + (d.credits ? (' · -' + d.credits + ' 分') : '')
          + ' · 剩 ' + (d.balance || 0) + ' 分',
        items: items,
        qrUrl: d.storeQrUrl ? (d.storeQrUrl + '?v=' + Date.now()) : ''
      });
      if (typeof done === 'function') done();
    });
  },

  copy(e) {
    var i = Number(e.currentTarget.dataset.i);
    var it = this.data.items[i];
    if (!it) return;
    tt.setClipboardData({
      data: it.title + '\n' + it.body,
      success: function () { tt.showToast({ title: '已复制', icon: 'none' }); }
    });
  },

  regenerate() {
    var that = this;
    tt.showModal({
      title: '重新生成这一周',
      content: '会消耗 AI 积分重新出一版素材，确定吗？',
      confirmText: '生成',
      success: function (r) {
        if (!r.confirm) return;
        that.setData({ loading: true });
        that.load(true, function () {
          tt.showToast({ title: '已按最新数据生成', icon: 'none' });
        });
      }
    });
  },

  previewQr() {
    if (!this.data.qrUrl) return;
    tt.previewImage({ urls: [this.data.qrUrl], current: this.data.qrUrl });
  }
});
