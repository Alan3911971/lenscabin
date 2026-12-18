// pages/zhiyu-promo/zhiyu-promo.js（抖音端）
// 知遇会员推广页：金额/奖励与微信端同源（/fission/plans），分享走抖音转发。
// ★ 平台差异：微信端那张小程序码是 wxacode 生成的，抖音扫不了，所以这里不摆假码，
//   统一用「右上角转发 / 复制链接」，等后端接入抖音小程序码接口后再补码位。
var app = getApp();

// 金额原样显示：297.00 → "297"，297.50 → "297.50"，0.01 → "0.01"
function fmtMoney(v) {
  var n = Number(v);
  if (!n) return '0';
  return (Math.round(n * 100) % 100 === 0) ? String(Math.round(n)) : n.toFixed(2);
}

Page({
  data: {
    userId: null,
    qrUrl: '',             // 抖音小程序码（后端 /api/v1/douyin/promo-qrcode 实时生成）
    promoLink: '',
    planPrice: '297',      // 入会金额（后台 FissionPlan.price 可配）
    rewardMin: '59.4',     // 直推奖下限
    rewardMax: '237.6',    // 直推奖上限
    stats: { scans: 0, joins: 0, rate: '0%' },
    _recheckArmed: false
  },

  loadPlanPrice() {
    var that = this;
    tt.request({
      url: app.globalData.apiBase + '/fission/plans?storeId=' + (app.globalData.storeId || 1),
      success: function (res) {
        var d = res.data || {};
        var plans = d.plans || [];
        if (!plans.length) return;
        var p = plans[0];
        var price = Number(p.price);
        if (!price || price <= 0) return;
        var r1 = p.level1Rate != null ? Number(p.level1Rate) : 20;
        var r2 = p.level2Rate != null ? Number(p.level2Rate) : 80;
        that.setData({
          planPrice: fmtMoney(price),
          rewardMin: (price * r1 / 100).toFixed(2),
          rewardMax: (price * r2 / 100).toFixed(2)
        });
      }
    });
  },

  onLoad() {
    var that = this;
    app.checkFissionAccess(function () { that.afterPass(); });
  },

  onHide() {
    if (!this.data.userId) this.setData({ _recheckArmed: true });
  },

  afterPass() {
    var that = this;
    that.setData({ _recheckArmed: false });
    that.loadPlanPrice();
    var user = tt.getStorageSync('userInfo') || app.globalData.userInfo;
    var userId = user && (user.id || user.userId);
    if (!userId) {
      tt.showModal({
        title: '请先登录',
        content: '生成知遇推广链接需要先登录账号',
        showCancel: false,
        confirmText: '知道了'
      });
      return;
    }
    that.setData({
      userId: userId,
      qrUrl: app.globalData.apiBase + '/douyin/promo-qrcode?userId=' + userId + '&width=430',
      promoLink: 'pages/scan-tryon/index?scene=pt:' + userId
    });
  },

  onShow() {
    var that = this;
    if (that.data._recheckArmed && !that.data.userId) {
      that.setData({ _recheckArmed: false });
      app.checkFissionAccess(function () { that.afterPass(); });
    }
  },

  onShareAppMessage() {
    var sharePath = '/pages/scan-tryon/index';
    if (this.data.userId) sharePath += '?scene=' + encodeURIComponent('pt:' + this.data.userId);
    return {
      title: '我加入了知遇会员（' + (this.data.planPrice || '297') + ' 终身），一起加入吧',
      path: sharePath
    };
  },

  onCopy() {
    if (!this.data.promoLink) {
      tt.showToast({ title: '链接未生成', icon: 'none' });
      return;
    }
    tt.setClipboardData({
      data: this.data.promoLink,
      success() { tt.showToast({ title: '已复制链接', icon: 'success' }); }
    });
  },

  // 保存小程序码到相册（抖音不能长按识码，只能存图后转发或打印）
  onSave() {
    if (!this.data.qrUrl) {
      tt.showToast({ title: '二维码未生成', icon: 'none' });
      return;
    }
    tt.showLoading({ title: '准备保存…' });
    tt.downloadFile({
      url: this.data.qrUrl,
      success: function (res) {
        if (res.statusCode !== 200) {
          tt.hideLoading();
          tt.showToast({ title: '二维码下载失败', icon: 'none' });
          return;
        }
        tt.saveImageToPhotosAlbum({
          filePath: res.tempFilePath,
          success: function () {
            tt.hideLoading();
            tt.showToast({ title: '已存入相册', icon: 'success' });
          },
          fail: function () {
            tt.hideLoading();
            tt.showModal({
              title: '需要相册权限',
              content: '保存二维码需要允许写入相册，可在设置里开启后重试。',
              confirmText: '去设置',
              success: function (r) {
                if (r.confirm && tt.openSetting) tt.openSetting({});
              }
            });
          }
        });
      },
      fail: function () {
        tt.hideLoading();
        tt.showToast({ title: '二维码下载失败', icon: 'none' });
      }
    });
  },

  goScanTryon() {
    tt.navigateTo({ url: '/pages/scan-tryon/index?scene=' + encodeURIComponent('pt:' + (this.data.userId || '')) });
  }
});
