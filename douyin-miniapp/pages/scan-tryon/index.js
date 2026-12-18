var app = getApp();
var shareCover = require('../../utils/share-cover.js');

Page({
  data: {
    // 推广会员ID（扫码锁定，用于绑定直推）
    promoterId: null,
    // 试戴参数（性别不默认，年龄段默认成人，眼镜类型默认近视）
    tryonParams: {
      gender: '',
      age: 'adult',
      glassesType: 'myopia'
    },
    genderOptions: [{ value: 'male', label: '男' }, { value: 'female', label: '女' }],
    ageOptions: [{ value: 'children', label: '儿童' }, { value: 'adult', label: '成人' }, { value: 'elder', label: '老人' }],
    typeOptions: [{ value: 'myopia', label: '近视镜' }, { value: 'sunglasses', label: '太阳镜' }, { value: 'swimming', label: '泳镜' }, { value: 'children', label: '儿童镜' }],
    // 登录状态：未登录点「开始 AI 试戴」→ 打开独立授权页 pages/wx-auth（2026-10-23，原内嵌弹窗已废弃）
    loggedIn: false,
    authNickname: ''
  },

  onLoad: function(options) {
    var promoterId = null;
    // 扫码进入：scene 形如 pt:123
    if (options.scene) {
      var scene = decodeURIComponent(options.scene);
      console.log('扫码试戴 scene:', scene);
      if (scene.indexOf('pt:') === 0) {
        var pid = scene.substring(3).trim();
        if (pid) promoterId = parseInt(pid, 10);
      }
    }
    // 也支持直接通过 query 传 promoterId
    if (!promoterId && options.promoterId) {
      promoterId = parseInt(options.promoterId, 10);
    }
    // 抖音小程序码：参数直接落在 query 上（pages/scan-tryon/index?uid=123）
    if (!promoterId && options.uid) {
      var fromQr = parseInt(options.uid, 10);
      if (fromQr) promoterId = fromQr;
    }
    this.setData({ promoterId: promoterId || null });
    this.loadTryonOptions();
    // 检查本地登录状态
    var user = tt.getStorageSync('userInfo');
    var token = tt.getStorageSync('token');
    if (user && token) {
      this.setData({ loggedIn: true, authNickname: user.nickname || '' });
    }
  },

  // 从登录页返回：登录态刷新 + 有暂存的试戴参数就自动继续
  onShow: function() {
    var user = tt.getStorageSync('userInfo');
    var token = tt.getStorageSync('token');
    if (!(user && token)) return;
    this.setData({ loggedIn: true, authNickname: user.nickname || '' });
    var pending = app.globalData.pendingTryonParams;
    if (pending) {
      app.globalData.pendingTryonParams = null;
      this.setData({ tryonParams: pending });
      this.goToTryon();
    }
  },

  // 拉取后台试戴参数配置（性别/年龄段/眼镜类型）
  loadTryonOptions: function() {
    var that = this;
    var app = getApp();
    tt.request({
      url: app.globalData.apiBase + '/store/tryon-options?storeId=1',
      method: 'GET',
      success: function(res) {
        var data = res.data;
        if (!data || !data.success || !data.data) return;
        var d = data.data;
        var patch = {};
        if (d.gender && d.gender.length) patch.genderOptions = d.gender;
        if (d.age && d.age.length) patch.ageOptions = d.age;
        if (d.type && d.type.length) patch.typeOptions = d.type;
        if (Object.keys(patch).length) that.setData(patch);
      }
    });
  },

  // 设置参数
  setParam: function(e) {
    var param = e.currentTarget.dataset.param;
    var value = e.currentTarget.dataset.value;
    var p = this.data.tryonParams;
    p[param] = value;
    this.setData({ tryonParams: p });
  },

  // 点击「开始 AI 试戴」：已登录直接进试戴页；未登录打开独立的微信授权页（两步），
  // 授权成功后由 wx-auth 自己带参数跳回试戴页。流程条件与原来一致，只是弹窗→整页。
  startTryon: function() {
    var p = this.data.tryonParams;
    if (!p.gender) {
      tt.showToast({ title: '请选择性别', icon: 'none' });
      return;
    }
    if (this.data.loggedIn) {
      this.goToTryon();
      return;
    }
    // 抖音端没有独立的 wx-auth 页：未登录先存下选好的参数，去登录页完成抖音授权登录
    app.globalData.pendingTryonParams = p;
    tt.showToast({ title: '请先登录，登录后自动继续', icon: 'none' });
    tt.navigateTo({
      url: '/pages/login/login',
      fail: function(e) {
        app.navFail('打开登录页', e);
      }
    });
  },

  // 跳转试戴页，携带选中参数并自动开始拍照
  goToTryon: function() {
    var p = this.data.tryonParams;
    var url = '/pages/tryon/tryon?gender=' + p.gender
      + '&age=' + p.age
      + '&glassesType=' + p.glassesType
      + '&autoStart=1';
    tt.reLaunch({
      url: url,
      fail: function(e) { app.navFail('进入 AI 试戴', e); }
    });
  },

  // 分享封面 2026-10-22：读后台「页面装修 → 小程序分享封面」，与首页/知遇会员/裂变活动共用一张
  onShareAppMessage: function() {
    return shareCover.applyShare({
      title: 'LensCabin AI 试戴，快来试试吧',
      path: '/pages/index/index'
    }, shareCover.FALLBACK);
  }
});
