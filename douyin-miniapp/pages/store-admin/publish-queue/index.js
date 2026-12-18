// pages/store-admin/publish-queue/index.js  发布队列 · 全平台串行，每店每天 2 次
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

function req(method, path) {
  return new Promise(function (resolve) {
    tt.request({
      url: API + path,
      method: method,
      header: { Authorization: 'Bearer ' + tk() },
      success: function (res) {
        if (res.statusCode === 401) { toLogin(); resolve({ success: false }); return; }
        resolve(res.data || {});
      },
      fail: function () { resolve({ success: false, message: '网络异常' }); }
    });
  });
}

Page({
  data: {
    quota: null,
    batches: [],
    loading: true
  },

  onShow: function () { this.load(); },

  load: function () {
    var that = this;
    Promise.all([req('GET', '/ai/publish/quota'), req('GET', '/ai/publish/batches')])
      .then(function (res) {
        var q = res[0] || {};
        var b = res[1] || {};
        that.setData({
          quota: q.success ? q : null,
          batches: b.success ? (b.batches || []) : [],
          loading: false
        });
      });
  },

  onCancel: function (e) {
    var tid = e.currentTarget.dataset.t;
    var that = this;
    tt.showModal({
      title: '撤销这一批',
      content: '这一批还没开始发的会直接被撤掉，已经发出去的不动。确定吗？',
      success: function (r) {
        if (!r.confirm) return;
        req('POST', '/ai/publish/batch/' + tid + '/cancel').then(function (d) {
          tt.showToast({ title: d.message || (d.success ? '已撤销' : '失败'), icon: 'none' });
          if (d.success) that.load();
        });
      }
    });
  },

  onRetry: function (e) {
    var tid = e.currentTarget.dataset.t;
    var that = this;
    tt.showModal({
      title: '重新排队',
      content: '这一批会重新进队列，占用今天的一次额度；前面有任务时会等着。',
      success: function (r) {
        if (!r.confirm) return;
        req('POST', '/ai/publish/batch/' + tid + '/retry').then(function (d) {
          tt.showToast({ title: d.message || (d.success ? '已重新排队' : '失败'), icon: 'none' });
          if (d.success) that.load();
        });
      }
    });
  }
});
