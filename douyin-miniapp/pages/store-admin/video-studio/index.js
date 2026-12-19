// pages/store-admin/video-studio/index.js  店主端 · 一屏文案直接出片
// 计费：按分辨率扣 60 分（720p）/ 30 分（480p），提交前预扣，失败原额退回。
var API = 'https://lenscabin.com/merchant/api/app';
var BASE = 'https://lenscabin.com';
var POLL_MS = 5000;
var POLL_MAX = 80; // 5 秒 × 80 = 6 分 40 秒，够方舟出 5 秒片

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

function req(method, path, body) {
  return new Promise(function (resolve) {
    tt.request({
      url: API + path,
      method: method,
      data: body || {},
      header: { Authorization: 'Bearer ' + tk(), 'Content-Type': 'application/json' },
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
    quote: null,
    title: '',
    content: '',
    script: '',
    submitting: false,
    job: null,
    waiting: 0,
    publishing: false,
    publishResult: null,
    history: []
  },

  onLoad: function (options) {
    // 从「帮朋友配镜」带过来的产品名与分镜，能带就带，带不过来让店主自己填
    var title = options && options.title ? decodeURIComponent(options.title) : '';
    var script = options && options.script ? decodeURIComponent(options.script) : '';
    var content = options && options.content ? decodeURIComponent(options.content) : '';
    this.setData({ title: title, script: script, content: content });
  },

  onShow: function () {
    this.loadQuote();
    this.loadHistory();
  },

  onUnload: function () {
    if (this._timer) clearTimeout(this._timer);
  },

  loadQuote: function () {
    var that = this;
    req('GET', '/ai/video/quote').then(function (r) {
      if (r && r.success) that.setData({ quote: r });
    });
  },

  loadHistory: function () {
    var that = this;
    req('GET', '/ai/video/jobs?limit=5').then(function (r) {
      if (r && r.success && r.list) {
        var list = r.list.map(function (it) {
          it.playUrl = it.videoUrl ? BASE + it.videoUrl : '';
          return it;
        });
        that.setData({ history: list });
      }
    });
  },

  onTitle: function (e) { this.setData({ title: e.detail.value }); },
  onContent: function (e) { this.setData({ content: e.detail.value }); },
  onScript: function (e) { this.setData({ script: e.detail.value }); },

  onGenerate: function () {
    var that = this;
    var q = this.data.quote;
    if (!q) return;
    if (!this.data.title.trim()) {
      tt.showToast({ title: '先填产品名', icon: 'none' });
      return;
    }
    if (!q.enough) {
      tt.showModal({
        title: '积分不够',
        content: '这次出片要 ' + q.credits + ' 分，你现在有 ' + q.balance + ' 分。去「我的 → AI积分」充值后再来。',
        showCancel: false
      });
      return;
    }

    tt.showModal({
      title: '确认出片',
      content: '将扣除 ' + q.credits + ' 积分（约 ¥' + q.priceYuan + '），生成一条 ' + q.duration + ' 秒 ' + q.resolution + ' 竖版视频。出片失败会自动退回积分。',
      success: function (m) {
        if (m.confirm) that.doCreate();
      }
    });
  },

  doCreate: function () {
    var that = this;
    this.setData({ submitting: true, job: null, waiting: 0 });
    tt.showLoading({ title: '提交中…', mask: true });

    req('POST', '/ai/video/create', {
      title: this.data.title.trim(),
      content: this.data.content,
      script: this.data.script
    }).then(function (r) {
      tt.hideLoading();
      that.setData({ submitting: false });
      that.loadQuote();

      if (!r || !r.success) {
        tt.showModal({
          title: '没出成',
          content: (r && r.message) || '提交失败，请稍后再试',
          showCancel: false
        });
        return;
      }
      that.setData({ job: { taskId: r.taskId, videoStatus: 'GENERATING', credits: r.credits } });
      that.poll(r.taskId, 0);
    });
  },

  poll: function (taskId, n) {
    var that = this;
    if (n > POLL_MAX) {
      this.setData({ job: { taskId: taskId, videoStatus: 'TIMEOUT' } });
      return;
    }
    this._timer = setTimeout(function () {
      req('GET', '/ai/video/job/' + taskId).then(function (r) {
        if (!r || !r.success) {
          that.poll(taskId, n + 1);
          return;
        }
        var st = r.videoStatus;
        if (st === 'SUCCESS') {
          r.playUrl = r.videoUrl ? BASE + r.videoUrl : '';
          that.setData({ job: r, waiting: 0 });
          that.loadQuote();
          that.loadHistory();
          tt.showToast({ title: '出片完成', icon: 'success' });
        } else if (st === 'FAILED') {
          that.setData({ job: r, waiting: 0 });
          that.loadQuote();
          tt.showToast({ title: '出片失败，积分已退回', icon: 'none' });
        } else {
          that.setData({ job: r, waiting: (n + 1) * (POLL_MS / 1000) });
          that.poll(taskId, n + 1);
        }
      });
    }, POLL_MS);
  },

  // 把这条成片排进发布队列：按已绑定的「平台 × 账号」各建一条台账，由发布器串行发
  onPublish: function () {
    var that = this;
    var job = this.data.job;
    if (!job || !job.taskId || this.data.publishing) return;
    if (this.data.publishResult) {
      tt.navigateTo({ url: '/pages/store-admin/publish-queue/index' });
      return;
    }

    tt.showModal({
      title: '排入发布队列',
      content: '按你已绑定的平台账号排队发送，文案会自动带上「LensCabin高端全钛眼镜，高端的体验，工厂直销批发的价格」。一个店每天最多发 2 次、每次最多 6 条，超出的自动顺延到第二天，队列里可以撤销、可以重发。',
      confirmText: '排入队列',
      success: function (m) {
        if (m.confirm) that.doPublish();
      }
    });
  },

  doPublish: function () {
    var that = this;
    var taskId = this.data.job && this.data.job.taskId;
    if (!taskId) return;

    this.setData({ publishing: true });
    tt.showLoading({ title: '入队中…', mask: true });

    req('POST', '/ai/video/' + taskId + '/publish').then(function (r) {
      tt.hideLoading();
      that.setData({ publishing: false });

      if (!r || !r.success) {
        if (r && r.needBind) {
          tt.showModal({
            title: '先绑发布账号',
            content: r.message || '还没有可用的发布账号',
            confirmText: '去绑定',
            success: function (m) {
              if (m.confirm) tt.navigateTo({ url: '/pages/store-admin/platform-bind/index' });
            }
          });
          return;
        }
        tt.showModal({
          title: '没排进去',
          content: (r && r.message) || '入队失败，请稍后再试',
          showCancel: false
        });
        return;
      }

      that.setData({ publishResult: r });
      tt.showToast({ title: r.already ? '已在队列里' : (r.queued > 0 ? '已排入队列' : '没有可用账号'), icon: 'none' });
      tt.navigateTo({ url: '/pages/store-admin/publish-queue/index' });
    });
  },

  // 出片完成后把这条带进发布队列页
  goQueue: function () {
    tt.navigateTo({ url: '/pages/store-admin/publish-queue/index' });
  },

  goBind: function () {
    tt.navigateTo({ url: '/pages/store-admin/platform-bind/index' });
  },

  goCredit: function () {
    tt.navigateTo({ url: '/pages/store-admin/credit/index' });
  },

  onReplay: function (e) {
    var url = e.currentTarget.dataset.url;
    if (!url) return;
    // 抖音部分版本没有 tt.previewMedia，降级为复制链接，不崩
    if (typeof tt.previewMedia === 'function') {
      tt.previewMedia({ sources: [{ url: url, type: 'video' }], current: 0 });
    } else {
      tt.setClipboardData({
        data: url,
        success: function () { tt.showToast({ title: '链接已复制，可到浏览器预览', icon: 'none' }); }
      });
    }
  },

  onRetry: function () {
    this.setData({ job: null, publishResult: null });
    this.onGenerate();
  }
});
