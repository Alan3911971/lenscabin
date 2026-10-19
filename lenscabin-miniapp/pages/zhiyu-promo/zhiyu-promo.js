// pages/zhiyu-promo/zhiyu-promo.js · 知遇会员AI试戴邀请码页
var app = getApp();

// 金额按后台配置原样显示：297.00 → "297"，297.50 → "297.50"，0.01 → "0.01"
// 2026-10-18：原先用 Math.round 会把 0.01 抹成 0，导致转发标题出现「0 终身」
function fmtMoney(v) {
  var n = Number(v);
  if (!n) return '0';
  return (Math.round(n * 100) % 100 === 0) ? String(Math.round(n)) : n.toFixed(2);
}

Page({
  data: {
    userId: null,
    qrUrl: '',
    shareImgPath: '',     // 转发卡片用本地图片路径（微信 imageUrl 不支持 base64）
    promoLink: '',
    planPrice: '297',      // 入会金额（后台 FissionPlan.price 可配）
    rewardMin: '59.4',     // 直推奖下限 = 入会金额 × 一级比例
    rewardMax: '237.6',    // 直推奖上限 = 入会金额 × 二级比例
    stats: { scans: 0, joins: 0, rate: '0%' }
  },

  // 读取后台配置的入会金额，并据此推算两级直推奖
  loadPlanPrice() {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/fission/plans?storeId=' + (app.globalData.storeId || 1),
      success: function(res) {
        var d = res.data || {};
        var plans = d.plans || [];
        if (!plans.length) return;
        var p = plans[0];
        var price = Number(p.price);
        // 后台完全没配（空/0）时才保持默认 297；只要配了就原样显示（含小数）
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
    // 未登录或未购买知遇会员 → 不放行（2026-10-19）
    app.checkFissionAccess(function (member, plan) {
      that.loadPlanPrice();
      var user = wx.getStorageSync('userInfo') || app.globalData.userInfo;
      var userId = user && (user.id || user.userId);

      if (!userId) {
        wx.showModal({
          title: '请先登录',
          content: '生成AI试戴邀请码需要先登录账号',
          showCancel: false,
          confirmText: '知道了'
        });
        return;
      }

      that.setData({ userId: userId });
      that.loadPromoQrcode(userId);
    });
  },

  onShow() {
    // 开启原生转发（用户可从右上角菜单转发 + 点击绿色按钮转发）
    wx.showShareMenu({
      withShareTicket: true,
      menus: ['shareAppMessage', 'shareTimeline']
    });
  },

  /**
   * 监听原生转发（点绿色按钮 / 右上角菜单）
   * 自动跳到扫码落地页 + 带 promoterId
   */
  onShareAppMessage() {
    var share = {
      title: '我加入了知遇会员（' + (this.data.planPrice || '297') + ' 终身），一起加入吧',
      path: 'pages/scan-tryon/index?scene=pt:' + this.data.userId
    };
    // imageUrl 只在拿到本地文件路径后才带上；base64 data URI 会导致转发发送失败（红色感叹号，2026-10-18 修复）
    if (this.data.shareImgPath) {
      share.imageUrl = this.data.shareImgPath;
    }
    return share;
  },

  /**
   * 把 base64 二维码写成本地临时文件，供转发卡片 imageUrl 使用。
   * 微信分享 imageUrl 不支持 base64 data URI，传了消息会发送失败。
   * 写文件失败时不带 imageUrl，回退微信默认页面截图。
   */
  prepareShareImage(dataUri) {
    var that = this;
    var base64 = dataUri.split(',')[1];
    if (!base64) return;
    var ext = dataUri.indexOf('image/jpeg') !== -1 ? '.jpg' : '.png';
    var filePath = wx.env.USER_DATA_PATH + '/zhiyu_share_' + Date.now() + ext;
    wx.getFileSystemManager().writeFile({
      filePath: filePath,
      data: base64,
      encoding: 'base64',
      success() {
        that.setData({ shareImgPath: filePath });
      },
      fail() {
        // 静默回退默认截图
      }
    });
  },

  /**
   * 调后端 /api/v1/fission/promo-qrcode 拿小程序码（wxacode.getwxacodeunlimit）
   */
  loadPromoQrcode(userId) {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/fission/promo-qrcode',
      method: 'GET',
      header: this.authHeader(),
      success(res) {
        var d = res.data || {};
        if (d.success && d.qrcodeBase64) {
          that.setData({
            qrUrl: d.qrcodeBase64,
            promoLink: 'pages/scan-tryon/index?scene=pt:' + userId
          });
          that.prepareShareImage(d.qrcodeBase64);
        } else {
          wx.showToast({ title: d.error || '二维码生成失败', icon: 'none' });
        }
      },
      fail() {
        wx.showToast({ title: '网络异常，请重试', icon: 'none' });
      }
    });
  },

  /**
   * 保存二维码到相册
   */
  onSave() {
    var that = this;
    if (!this.data.qrUrl) {
      wx.showToast({ title: '二维码未生成', icon: 'none' });
      return;
    }
    var dataUri = this.data.qrUrl;
    var base64 = dataUri.split(',')[1];
    if (!base64) {
      wx.showToast({ title: '二维码无效', icon: 'none' });
      return;
    }
    // 按真实 MIME 决定扩展名（后端按字节头判定 JPEG/PNG，2026-10-13 修复）
    var ext = dataUri.indexOf('image/jpeg') !== -1 ? '.jpg' : '.png';
    var filePath = wx.env.USER_DATA_PATH + '/zhiyu_promo_' + Date.now() + ext;
    wx.getFileSystemManager().writeFile({
      filePath: filePath,
      data: base64,
      encoding: 'base64',
      success() {
        wx.saveImageToPhotosAlbum({
          filePath: filePath,
          success() {
            wx.showToast({ title: '已保存到相册', icon: 'success' });
          },
          fail(err) {
            if (err && err.errMsg && err.errMsg.indexOf('auth') >= 0) {
              wx.showModal({
                title: '需要相册权限',
                content: '请在设置中允许保存到相册',
                confirmText: '去设置',
                success(r) { if (r.confirm) wx.openSetting(); }
              });
            } else {
              wx.showToast({ title: '保存失败', icon: 'none' });
            }
          }
        });
      },
      fail() {
        wx.showToast({ title: '保存失败', icon: 'none' });
      }
    });
  },

  /**
   * 复制推广链接
   */
  onCopy() {
    if (!this.data.promoLink) {
      wx.showToast({ title: '链接未生成', icon: 'none' });
      return;
    }
    wx.setClipboardData({
      data: this.data.promoLink,
      success() {
        wx.showToast({ title: '已复制链接', icon: 'success' });
      }
    });
  },

  authHeader() {
    var token = wx.getStorageSync('token') || '';
    return { Authorization: token ? 'Bearer ' + token : token };
  }
});
