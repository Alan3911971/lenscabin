// pages/zhiyu-promo/zhiyu-promo.js · 知遇会员AI试戴邀请码页
var app = getApp();
var shareCover = require('../../utils/share-cover.js');

// 分享卡片封面（2026-10-22 起由「门店后台 → 工厂店装修 → 页面装修」统一下发，
// 与 首页 / AI试戴推广 / 裂变活动 共用同一张，后台改完重新打开小程序即生效）
// ★ 规矩 95：imageUrl 用网络图最稳；base64 / 本地临时文件路径在真机转发都可能发送失败（红色感叹号）
// 'network' = 用网络图（后台配置优先，未配置用下面常量兜底）；'none' = 不带封面，回退微信默认页面截图
var SHARE_COVER_MODE = 'network';
var SHARE_COVER_URL = 'https://lenscabin.com/uploads/banners/banner4_share.jpg';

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
    promoLink: '',
    planPrice: '297',      // 入会金额（后台 FissionPlan.price 可配）
    rewardMin: '59.4',     // 直推奖下限 = 入会金额 × 一级比例
    rewardMax: '237.6',    // 直推奖上限 = 入会金额 × 二级比例
    stats: { scans: 0, joins: 0, rate: '0%' },
    // 从登录页返回后是否需要重新校验资格（onLoad 只跑一次，不重校验会停在空白页，2026-10-20）
    _recheckArmed: false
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
      that.afterPass();
    });
  },

  // 页面被跳走（去登录）时武装重校验；首次进入不会触发，避免 onShow 立刻弹第二层弹窗
  onHide() {
    if (!this.data.userId) this.setData({ _recheckArmed: true });
  },

  // 资格校验通过后的加载逻辑（onLoad 与「登录回来重校验」共用，2026-10-20）
  afterPass() {
    var that = this;
    that.setData({ _recheckArmed: false });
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
  },

  onShow() {
    // 开启原生转发（用户可从右上角菜单转发 + 点击绿色按钮转发）
    wx.showShareMenu({
      withShareTicket: true,
      menus: ['shareAppMessage', 'shareTimeline']
    });

    // 从登录页返回后重新校验资格：onLoad 只跑一次，不重校验会停在空白页（2026-10-20）
    var that = this;
    if (that.data._recheckArmed && !that.data.userId) {
      that.setData({ _recheckArmed: false });
      app.checkFissionAccess(function () { that.afterPass(); });
    }
  },

  /**
   * 监听原生转发（点绿色按钮 / 右上角菜单）
   * 自动跳到扫码落地页 + 带 promoterId
   */
  onShareAppMessage() {
    // path 必须是「/」开头的完整路径，否则卡片可能无法生成/发送失败（2026-10-19）
    var sharePath = '/pages/scan-tryon/index';
    if (this.data.userId) {
      sharePath += '?scene=' + encodeURIComponent('pt:' + this.data.userId);
    }
    var share = {
      title: '我加入了知遇会员（' + (this.data.planPrice || '297') + ' 终身），一起加入吧',
      path: sharePath
    };
    // 封面：后台「页面装修 → 小程序分享封面」优先；未配置回退 SHARE_COVER_URL；开关置 none 则不带走自动截图
    if (SHARE_COVER_MODE === 'network') {
      share = shareCover.applyShare(share, SHARE_COVER_URL);
    }
    return share;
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
