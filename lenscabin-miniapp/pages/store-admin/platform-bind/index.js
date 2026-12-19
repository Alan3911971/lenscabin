// pages/store-admin/platform-bind/index.js  账号绑定 · 店主自己的发布账号
// 链路：点绑定 → 服务端开浏览器出登录二维码 → 店主用手机扫 → 登录态存到本店独立目录 → 发布器用它发
var API = 'https://lenscabin.com/merchant/api/app';
var IMG = 'https://lenscabin.com';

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

function req(method, path, data) {
  return new Promise(function (resolve) {
    wx.request({
      url: API + path,
      method: method,
      data: data || {},
      header: { Authorization: 'Bearer ' + tk(), 'Content-Type': 'application/json' },
      success: function (res) {
        if (res.statusCode === 401) { toLogin(); resolve({ success: false }); return; }
        resolve(res.data || {});
      },
      fail: function () { resolve({ success: false, message: '网络异常' }); }
    });
  });
}

var STATES = {
  waiting_scan: '等待扫码…',
  starting: '正在打开登录页…',
  no_qr: '没找到二维码，试试换一张',
  done: '登录成功',
  timeout: '二维码已失效',
  error: '该平台暂不支持扫码'
};

/* 还没有账号的店主：按平台给注册路径。
   这里只写各平台公开的注册入口与最少步骤，不写「一键代注册」——
   手机号实名都在店主自己手上，平台也不允许代注册。 */
var GUIDES = {
  CHANNELS: {
    how: [
      '打开微信，点「发现 → 视频号」',
      '右上角人像 → 底部「发表视频」',
      '按提示用本人微信实名开通视频号（1 分钟）',
      '开通后回来这里扫码，用同一个微信扫'
    ],
    url: 'https://channels.weixin.qq.com'
  },
  DOUYIN: {
    how: [
      '手机装抖音 App，用本人手机号注册并登录',
      '进「我 → 创作者中心」，完成实名认证',
      '认证通过后回来这里扫码绑定'
    ],
    url: 'https://creator.douyin.com'
  },
  KUAISHOU: {
    how: [
      '手机装快手 App，用本人手机号注册并登录',
      '进「我 → 更多 → 创作者中心」，完成实名认证',
      '认证通过后回来这里扫码绑定'
    ],
    url: 'https://cp.kuaishou.com'
  },
  XIAOHONGSHU: {
    how: [
      '手机装小红书 App，用本人手机号注册并登录',
      '进「我 → 创作中心」，按提示完成实名',
      '完成后回来这里扫码绑定'
    ],
    url: 'https://creator.xiaohongshu.com'
  },
  BILIBILI: {
    how: [
      '手机或电脑打开 bilibili，用本人手机号注册',
      '完成实名认证（投稿前必须）',
      '回来这里扫码绑定，绑完就能投稿'
    ],
    url: 'https://member.bilibili.com'
  },
  TOUTIAO: {
    how: [
      '手机浏览器打开 mp.toutiao.com（今日头条创作者平台）',
      '用本人手机号注册「头条号」，选个人 / 企业类型',
      '完成实名后回来这里扫码绑定'
    ],
    url: 'https://mp.toutiao.com'
  }
};

Page({
  data: {
    platforms: [],
    loading: true,
    showQr: false,
    curPlatform: '',
    curName: '',
    curKey: '',
    qrReady: false,
    qrUrl: '',
    qrMsg: '正在打开登录页，约 20 秒…',
    tip: '',
    smsRequired: false,
    smsPhone: '',
    smsCode: '',
    guideShow: false,
    guideName: '',
    guide: null,
    guideUrl: ''
  },

  onShow: function () { this.load(); },
  onUnload: function () { this.stopPoll(); },

  load: function () {
    var that = this;
    req('GET', '/platform-accounts').then(function (d) {
      if (d.success) {
        that.setData({ platforms: d.platforms || [], loading: false });
      } else {
        that.setData({ loading: false });
        if (d.message) wx.showToast({ title: d.message, icon: 'none' });
      }
    });
  },

  /* 点「绑定账号」：生成门店唯一账号标识并启动服务端扫码 */
  onBind: function (e) {
    var code = e.currentTarget.dataset.p;
    var name = e.currentTarget.dataset.n;
    var that = this;
    this.setData({
      showQr: true, curPlatform: code, curName: name, curKey: '',
      qrReady: false, qrUrl: '', qrMsg: '正在打开登录页，约 20 秒…',
      tip: '用要发布的那个微信号扫码，扫完在手机上点「确认登录」', smsRequired: false, smsCode: ''
    });
    req('POST', '/platform-accounts/scan-start', { platform: code }).then(function (d) {
      if (!d.success) {
        that.setData({ qrMsg: d.message || '启动失败', tip: '' });
        return;
      }
      that.setData({ curKey: d.accountKey, qrUrl: IMG + d.qrUrl });
      that.poll(0);
    });
  },

  /* 轮询扫码状态：2 秒一次，最多 75 次（约 2.5 分钟，二维码本身也差不多这个寿命） */
  poll: function (n) {
    var that = this;
    if (!this.data.showQr) return;
    if (n > 75) {
      this.setData({ qrMsg: '二维码已失效，点「换一张码」重试' });
      return;
    }
    var q = '/platform-accounts/scan-status?platform=' + this.data.curPlatform
      + '&accountKey=' + encodeURIComponent(this.data.curKey);
    req('GET', q).then(function (d) {
      if (!that.data.showQr) return;
      if (!d.success) {
        that.setData({ qrMsg: d.message || '查询失败' });
        that.timer = setTimeout(function () { that.poll(n + 1); }, 2500);
        return;
      }
      if (d.qrReady && !that.data.qrReady && d.qrUrl) {
        that.setData({ qrReady: true, qrUrl: IMG + d.qrUrl, qrMsg: '' });
      }
      if (d.smsRequired) {
        that.setData({
          smsRequired: true,
          smsPhone: d.smsPhone === 'RETRY' ? '验证码不对，请重新输入' : (d.smsPhone || ''),
          tip: '这个号要短信验证，把手机上收到的验证码填进来'
        });
      } else if (d.bound) {
        that.onBound();
        return;
      } else if (d.state === 'done') {
        // 脚本说登录成功，但绑定回写可能还差一拍，再轮一次
        that.timer = setTimeout(function () { that.poll(n + 1); }, 1200);
        return;
      } else if (d.state && STATES[d.state] && !that.data.qrReady) {
        that.setData({ qrMsg: STATES[d.state] });
      } else if (d.message) {
        that.setData({ qrMsg: d.message });
      }
      that.timer = setTimeout(function () { that.poll(n + 1); }, 2000);
    });
  },

  onBound: function () {
    this.stopPoll();
    wx.showToast({ title: this.data.curName + ' 绑定成功', icon: 'success' });
    this.setData({ showQr: false, qrReady: false });
    this.load();
  },

  onSms: function (e) { this.setData({ smsCode: e.detail.value }); },

  onSmsSubmit: function () {
    var that = this;
    var v = (this.data.smsCode || '').replace(/\D/g, '');
    if (v.length < 4) { wx.showToast({ title: '验证码不对', icon: 'none' }); return; }
    req('POST', '/platform-accounts/sms-code', {
      platform: this.data.curPlatform, accountKey: this.data.curKey, code: v
    }).then(function (d) {
      wx.showToast({ title: d.message || '已提交', icon: 'none' });
      if (d.success) that.setData({ smsRequired: false, smsCode: '', tip: '验证中…' });
    });
  },

  onRebind: function () {
    this.stopPoll();
    var code = this.data.curPlatform;
    var name = this.data.curName;
    this.setData({
      qrReady: false, qrUrl: '', qrMsg: '正在重新打开登录页…', smsRequired: false, smsCode: '',
      tip: '用要发布的那个微信号扫码，扫完在手机上点「确认登录」'
    });
    var that = this;
    req('POST', '/platform-accounts/scan-start', { platform: code }).then(function (d) {
      if (!d.success) { that.setData({ qrMsg: d.message || '启动失败' }); return; }
      that.setData({ curKey: d.accountKey, qrUrl: IMG + d.qrUrl });
      that.poll(0);
    });
  },

  closeQr: function () {
    this.stopPoll();
    this.setData({ showQr: false, qrReady: false, smsRequired: false });
  },

  stopPoll: function () {
    if (this.timer) { clearTimeout(this.timer); this.timer = null; }
  },

  onUnbind: function (e) {
    var code = e.currentTarget.dataset.p;
    var key = e.currentTarget.dataset.k;
    var that = this;
    wx.showModal({
      title: '解绑账号',
      content: '解绑后这个号不能再用来发布，需要重新扫码。确定吗？',
      success: function (r) {
        if (!r.confirm) return;
        req('POST', '/platform-accounts/unbind', { platform: code, accountKey: key }).then(function (d) {
          wx.showToast({ title: d.message || (d.success ? '已解绑' : '失败'), icon: 'none' });
          if (d.success) that.load();
        });
      }
    });
  },

  noop: function () { },

  /* 没有账号：给出该平台的注册路径 */
  onGuide: function (e) {
    var code = e.currentTarget.dataset.p;
    var name = e.currentTarget.dataset.n;
    var g = GUIDES[code];
    if (!g) {
      wx.showToast({ title: name + ' 暂未收录注册指引', icon: 'none' });
      return;
    }
    this.setData({
      guideShow: true,
      guideName: name,
      guide: g.how,
      guideUrl: g.url
    });
  },

  closeGuide: function () {
    this.setData({ guideShow: false });
  },

  copyGuideUrl: function () {
    var that = this;
    wx.setClipboardData({
      data: this.data.guideUrl,
      success: function () {
        wx.showToast({ title: '链接已复制，去浏览器打开', icon: 'none' });
      }
    });
  }
});
