// pages/customer-service/customer-service.js
// LensCabin 客服聊天页（对接自研客服系统 /api/v1/customer-service，AI客服在线 + 转人工）
// 支持：文字 / 图片 / 视频 / 语音 / 文件发送
var app = getApp();
var recorderManager = wx.getRecorderManager ? wx.getRecorderManager() : null;

Page({
  data: {
    messages: [],
    draft: '',
    sessionId: null,
    humanMode: false,
    sending: false,
    lastMsgId: 0,
    consultProduct: null,
    consultOrder: null,
    showTools: false,
    recording: false,
    voiceMode: false,
    canSend: false,
    multimediaEnabled: false
  },

  onLoad: function () {
    this.apiBase = app.globalData.apiBase + '/customer-service';
    this._lastSince = Date.now();
    this._pollTimer = null;
    this._recordingStart = 0;
    // 客服多媒体（图片/视频/文件/语音）功能开关：提审隐藏、通过后后台远程开启
    /* 2026-11-18：与 tryon.js 同口径 —— 只认 globalData，不兜底读缓存（缓存可能残留脏真值） */
    var flags = (app && app.globalData && app.globalData.featureFlags) || {};
    this.setData({ multimediaEnabled: flags.customerMultimedia === true });
    // 商品详情页「咨询客服」带入的商品上下文（与PC端 cs_consult_product 一致）
    var cp = wx.getStorageSync('cs_consult_product');
    if (cp && cp.name) {
      this.setData({ consultProduct: cp });
    }
    // 2026-11-23（D9）：订单详情「联系客服」带入的订单上下文。
    // 只在页面顶部展示一张咨询卡片，**不自动发消息**（自动发会污染会话记录）。
    // 读完即清，避免下次进来还挂着上一次的旧订单。
    var co = wx.getStorageSync('cs_consult_order');
    if (co && co.orderNo) {
      this.setData({ consultOrder: co });
      wx.removeStorageSync('cs_consult_order');
    }
    this.initRecorder();
    this.createSession();
  },

  onUnload: function () {
    if (this._pollTimer) { clearInterval(this._pollTimer); this._pollTimer = null; }
  },

  initRecorder: function () {
    var that = this;
    if (!recorderManager) return;
    recorderManager.onStop(function (res) {
      that.setData({ recording: false });
      if (res.tempFilePath) {
        that.uploadAndSend('audio', res.tempFilePath, '语音消息');
      }
    });
    recorderManager.onError(function () {
      that.setData({ recording: false });
      wx.showToast({ title: '录音失败，请重试', icon: 'none' });
    });
  },

  // ===== 会话 =====
  createSession: function () {
    var that = this;
    var userInfo = app.globalData.userInfo || wx.getStorageSync('userInfo') || {};
    var userId = app.globalData.userId || wx.getStorageSync('userId') || 0;
    wx.request({
      url: that.apiBase + '/sessions',
      method: 'POST',
      header: { 'Content-Type': 'application/json' },
      data: {
        user_id: userId,
        user_name: userInfo.nickname || '访客',
        phone: userInfo.phone || ''
      },
      success: function (res) {
        if (res.data && res.data.success && res.data.data && res.data.data.id) {
          that.setData({ sessionId: res.data.data.id });
          that.loadHistory();
          that.startPolling();
        } else {
          that.appendMsg({ id: 0, sender: 'ai', type: 'text', content: '客服暂时无法连接，请稍后再试。' });
        }
      },
      fail: function () {
        that.appendMsg({ id: 0, sender: 'ai', type: 'text', content: '网络连接异常，请稍后重试。' });
      }
    });
  },

  loadHistory: function () {
    var that = this;
    var sid = that.data.sessionId;
    if (!sid) return;
    wx.request({
      url: that.apiBase + '/sessions/' + sid + '/messages',
      method: 'GET',
      success: function (res) {
        if (res.data && res.data.success && res.data.data) {
          var msgs = res.data.data.map(function (m) { return that.normalizeMsg(m); });
          that.setData({ messages: msgs, lastMsgId: msgs.length ? msgs[msgs.length - 1].id : 0 });
        }
      }
    });
  },

  // ===== 发送文字 =====
  sendText: function () {
    var that = this;
    var text = (that.data.draft || '').trim();
    if (!text) return;
    if (!that.data.sessionId) { wx.showToast({ title: '会话未建立', icon: 'none' }); return; }
    that.setData({ draft: '', canSend: false, showTools: false });
    that.appendMsg({ id: Date.now(), sender: 'user', type: 'text', content: text });
    that.setData({ sending: true });
    wx.request({
      url: that.apiBase + '/sessions/' + that.data.sessionId + '/messages',
      method: 'POST',
      header: { 'Content-Type': 'application/json' },
      data: { content: text, sender: 'user', type: 'text' },
      success: function (res) {
        that.setData({ sending: false });
        if (res.data && res.data.success && res.data.data) {
          var reply = res.data.data.reply;
          if (reply) {
            that.appendMsg({ id: Date.now() + 1, sender: 'ai', type: 'text', content: reply });
          }
        } else {
          that.appendMsg({ id: Date.now() + 2, sender: 'ai', type: 'text', content: '感谢您的咨询，人工客服将尽快为您处理。' });
        }
      },
      fail: function () {
        that.setData({ sending: false });
        that.appendMsg({ id: Date.now() + 3, sender: 'ai', type: 'text', content: '网络连接异常，请稍后重试。' });
      }
    });
  },

  // ===== 附件面板 =====
  toggleTools: function () {
    this.setData({ showTools: !this.data.showTools });
  },

  // 切换 文字键盘 / 按住说话（与微信一致）
  toggleVoice: function () {
    if (!this.data.multimediaEnabled) { wx.showToast({ title: '语音功能暂未开放', icon: 'none' }); return; }
    var vm = !this.data.voiceMode;
    this.setData({ voiceMode: vm, showTools: false });
  },

  chooseImage: function () {
    if (!this.data.multimediaEnabled) { wx.showToast({ title: '图片发送暂未开放', icon: 'none' }); return; }
    var that = this;
    wx.chooseMedia({
      count: 1,
      mediaType: ['image'],
      sourceType: ['album', 'camera'],
      success: function (res) {
        var f = res.tempFiles && res.tempFiles[0];
        if (f) that.uploadAndSend('image', f.tempFilePath, '图片');
      }
    });
  },

  chooseVideo: function () {
    if (!this.data.multimediaEnabled) { wx.showToast({ title: '视频发送暂未开放', icon: 'none' }); return; }
    var that = this;
    wx.chooseMedia({
      count: 1,
      mediaType: ['video'],
      sourceType: ['album', 'camera'],
      maxDuration: 10,
      success: function (res) {
        var f = res.tempFiles && res.tempFiles[0];
        if (f) that.uploadAndSend('video', f.tempFilePath, '视频');
      }
    });
  },

  chooseFile: function () {
    if (!this.data.multimediaEnabled) { wx.showToast({ title: '文件发送暂未开放', icon: 'none' }); return; }
    var that = this;
    wx.chooseMessageFile({
      count: 1,
      type: 'file',
      success: function (res) {
        var f = res.tempFiles && res.tempFiles[0];
        if (!f) return;
        var name = f.name || '文件';
        var ext = (name.lastIndexOf('.') > 0) ? name.substring(name.lastIndexOf('.') + 1).toLowerCase() : '';
        var type = 'file';
        if (['jpg', 'jpeg', 'png', 'webp', 'gif'].indexOf(ext) >= 0) type = 'image';
        else if (['mp4', 'mov', 'avi'].indexOf(ext) >= 0) type = 'video';
        else if (['m4a', 'amr', 'mp3', 'wav'].indexOf(ext) >= 0) type = 'audio';
        that.uploadAndSend(type, f.path || f.tempFilePath, name);
      }
    });
  },

  // ===== 语音 =====
  startRecord: function () {
    var that = this;
    if (!that.data.multimediaEnabled) { wx.showToast({ title: '语音功能暂未开放', icon: 'none' }); return; }
    if (!recorderManager) { wx.showToast({ title: '当前环境不支持录音', icon: 'none' }); return; }
    if (that.data.recording) return;
    that.setData({ recording: true, showTools: false });
    that._recordingStart = Date.now();
    recorderManager.start({
      duration: 60000,
      sampleRate: 16000,
      numberOfChannels: 1,
      encodeBitRate: 48000,
      format: 'mp3'
    });
  },

  stopRecord: function () {
    if (!recorderManager || !this.data.recording) return;
    var sec = Math.round((Date.now() - this._recordingStart) / 1000);
    recorderManager.stop();
    if (sec < 1) {
      wx.showToast({ title: '说话时间太短', icon: 'none' });
    }
  },

  // ===== 上传并发送 =====
  uploadAndSend: function (type, filePath, name) {
    var that = this;
    if (!that.data.sessionId) { wx.showToast({ title: '会话未建立', icon: 'none' }); return; }
    that.setData({ showTools: false, sending: true });
    wx.showLoading({ title: '发送中...', mask: true });
    wx.uploadFile({
      url: that.apiBase + '/upload',
      filePath: filePath,
      name: 'file',
      formData: { type: type },
      success: function (res) {
        wx.hideLoading();
        var d;
        try { d = JSON.parse(res.data); } catch (e) { d = null; }
        if (d && d.success && d.data && d.data.url) {
          var url = d.data.url;
          that.appendMsg({ id: Date.now(), sender: 'user', type: type, content: name || '', media_url: url });
          that.requestReply(type, name || '', url);
        } else {
          that.setData({ sending: false });
          wx.showToast({ title: (d && d.error) || '上传失败', icon: 'none' });
        }
      },
      fail: function () {
        wx.hideLoading();
        that.setData({ sending: false });
        wx.showToast({ title: '网络异常，发送失败', icon: 'none' });
      }
    });
  },

  // 附件消息发出后获取 AI 回复
  // 2026-11-23（D8）：补 mediaUrl 参数并真传给后端 —— 之前 media_url 硬编码空串，
  // 后端落库拿不到附件地址，纯图片/语音消息还会被关键词引擎判成空提问（已由后端修复回执）。
  requestReply: function (type, name, mediaUrl) {
    var that = this;
    var label = type === 'image' ? '图片' : (type === 'video' ? '视频' : (type === 'audio' ? '语音' : '文件'));
    var content = type === 'file' ? name : '';
    wx.request({
      url: that.apiBase + '/sessions/' + that.data.sessionId + '/messages',
      method: 'POST',
      header: { 'Content-Type': 'application/json' },
      data: { content: content, sender: 'user', type: type, media_url: mediaUrl || '' },
      success: function (res) {
        that.setData({ sending: false });
        // 后端已会针对纯媒体消息返回回执文案，优先用后端 reply
        if (res.data && res.data.success && res.data.data && res.data.data.reply) {
          that.appendMsg({ id: Date.now() + 1, sender: 'ai', type: 'text', content: res.data.data.reply });
        } else {
          that.appendMsg({ id: Date.now() + 2, sender: 'ai', type: 'text', content: '已收到您的' + label + '，我们会尽快为您处理。' });
        }
      },
      fail: function () {
        that.setData({ sending: false });
      }
    });
  },

  // ===== 文件预览 =====
  previewFile: function (e) {
    var url = e.currentTarget.dataset.url;
    var name = e.currentTarget.dataset.name || '文件';
    if (!url) return;
    wx.showLoading({ title: '打开中...' });
    wx.downloadFile({
      url: url,
      success: function (res) {
        wx.hideLoading();
        if (res.statusCode === 200 && res.tempFilePath) {
          wx.openDocument({
            filePath: res.tempFilePath,
            fileType: name.split('.').pop() || 'pdf',
            showMenu: true,
            fail: function () {
              wx.setClipboardData({ data: url });
              wx.showToast({ title: '无法预览，链接已复制', icon: 'none' });
            }
          });
        } else {
          wx.showToast({ title: '下载失败', icon: 'none' });
        }
      },
      fail: function () {
        wx.hideLoading();
        wx.showToast({ title: '下载失败', icon: 'none' });
      }
    });
  },

  // ===== 转人工 =====
  transferHuman: function () {
    var that = this;
    if (that.data.humanMode) return;
    if (!that.data.sessionId) { wx.showToast({ title: '会话未建立', icon: 'none' }); return; }
    wx.request({
      url: that.apiBase + '/sessions/' + that.data.sessionId + '/transfer',
      method: 'POST',
      success: function (res) {
        that.setData({ humanMode: true });
        that.appendMsg({ id: Date.now(), sender: 'ai', type: 'text', content: '已为您转接人工客服，客服人员将尽快回复您，请稍候...' });
      },
      fail: function () {
        wx.showToast({ title: '转人工失败，请稍后重试', icon: 'none' });
      }
    });
  },

  // ===== 轮询人工回复 =====
  startPolling: function () {
    var that = this;
    if (that._pollTimer) clearInterval(that._pollTimer);
    that._pollTimer = setInterval(function () {
      var sid = that.data.sessionId;
      if (!sid) return;
      wx.request({
        url: that.apiBase + '/sessions/' + sid + '/messages?since=' + that._lastSince,
        method: 'GET',
        success: function (res) {
          if (res.data && res.data.success && res.data.data && res.data.data.length) {
            that._lastSince = Date.now();
            var msgs = res.data.data.map(function (m) { return that.normalizeMsg(m); });
            // ★ 2026-11-23 真机闭环修复：只有真正的人工客服消息才能进入人工模式。
            // 原来「msgs.length 就置 humanMode」会把本轮新增的 AI 媒体回执也当成人工，
            // 且 humanMode 为真后本轮询第一行直接 return ⇒ 后续人工回复永远收不到（闭环断）。
            var hasHuman = msgs.some(function (m) {
              return m.sender === 'human' || m.sender === 'agent';
            });
            msgs.forEach(function (m) {
              if (m.sender === 'human' || m.sender === 'agent') {
                m.content = '[人工客服] ' + m.content;
                m.sender = 'ai';
              }
              that.appendMsg(m);
            });
            if (hasHuman) that.setData({ humanMode: true });
          }
        }
      });
    }, 5000);
  },

  normalizeMsg: function (m) {
    var id = m.id || m.created_at || Date.now();
    return {
      id: id,
      sender: m.sender || 'ai',
      type: m.type || 'text',
      content: m.content || '',
      media_url: m.media_url || ''
    };
  },

  appendMsg: function (m) {
    var msgs = this.data.messages.concat([m]);
    this.setData({ messages: msgs, lastMsgId: m.id });
  },

  onInput: function (e) {
    var v = e.detail.value;
    this.setData({ draft: v, canSend: !!(v && v.trim()) });
  }
});
