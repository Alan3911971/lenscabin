// pages/fission/fission.js — 297知遇会员（裂变）
var app = getApp();
var shareCover = require('../../utils/share-cover.js');

// 分享卡片封面（2026-10-22 起由「门店后台 → 工厂店装修 → 页面装修」统一下发，
// 与 首页 / 知遇会员邀请 / AI试戴推广 共用同一张，后台改完重新打开小程序即生效）
// ★ 规矩 95：imageUrl 用网络图最稳；base64 / 本地临时文件路径在真机转发都可能发送失败（红色感叹号）
// 'network' = 用网络图（后台配置优先，未配置用下面常量兜底）；'none' = 回退微信默认页面截图
var SHARE_COVER_MODE = 'network';
var SHARE_COVER_URL = 'https://lenscabin.com/uploads/banners/banner4_share.jpg';

// 微信商家转账(transfer-bills) state → 中文展示
var STATUS_TEXT = {
  WAIT_USER_CONFIRM: '待确认收款',
  ACCEPTED: '转账受理中',
  PROCESSING: '转账处理中',
  SUCCESS: '已到账',
  PAID: '已到账',
  FAIL: '转账失败',
  CANCELLED: '已取消',
  PENDING: '待审核',
  REJECTED: '已驳回'
};

// 金额格式化：297.00 → "297"，297.50 → "297.50"（入会金额由后台 FissionPlan.price 配置）
function fmtPrice(v) {
  var n = Number(v);
  if (!n) return '0';
  return (Math.round(n * 100) % 100 === 0) ? String(Math.round(n)) : n.toFixed(2);
}

Page({
  data: {
    plan: null,
    planPrice: '297',   // 入会金额（后台可配，默认 297）
    member: null,        // 我的知遇会员（未入会时为 null）
    teams: [],
    rewards: [],
    withdraws: [],
    directList: [],      // 直推成员（从 teams 中过滤 levelName 含「直推」）
    detail: '',          // 当前展开的迷你卡明细：groups / bonus / dividend
    detailTitle: '',
    loading: true,
    joined: false,
    // 试戴推广码
    showPromo: false,
    promoQr: '',
    // 从登录页返回后是否需要重新校验资格：onLoad 只跑一次，不重校验会停在空白页（2026-10-20）
    _recheckArmed: false,
    // 不放行时由页面自己渲染拦截层（不弹原生 modal），'' = 已放行（2026-10-20）
    denyType: '',
    denyMsg: '',
    // 店主入口（2026-12-01）：本地已有店主 token 时按钮写「进入」，否则写「登录」
    ownerLoggedIn: false,
    ownerUser: '',
    ownerPwd: '',
    ownerErr: '',
    ownerLoading: false
  },

  onLoad() {
    var that = this;
    try {
      that.setData({ ownerLoggedIn: !!wx.getStorageSync('lc_admin_token') });
    } catch (e) { /* ignore */ }
    // 未登录或未购买知遇会员 → 不放行（2026-10-19）
    // ★ 传 onDeny：由页面渲染拦截层。原生 wx.showModal 在开发者工具里点了没反应，页面内按钮才 100% 可点
    app.checkFissionAccess(
      function (member, plan) {
        that.setData({ member: member, joined: true, plan: plan || that.data.plan, _recheckArmed: false, denyType: '' });
        that.startLoad();
      },
      function (deny) {
        // ★ 关键：不放行时必须关掉 loading，否则页面永远停在「加载中...」（2026-10-20 用户实见）
        that.setData({ loading: false, denyType: deny.type, denyMsg: deny.error || '' });
      }
    );
  },

  // 加载全链（loadAll→loadMember→loadTeams→loadRewards→loadWithdraws）任一环节挂起都会让页面永远转圈，
  // 而 loading:false 只写在最后一环 —— 加超时兜底，超时也要把页面放出来
  startLoad() {
    var that = this;
    that.setData({ loading: true, denyType: '', denyMsg: '' });
    clearTimeout(that._loadTimer);
    that._loadTimer = setTimeout(function () {
      if (that.data.loading) {
        that.setData({ loading: false });
        wx.showToast({ title: '加载超时，请下拉重试', icon: 'none' });
      }
    }, 8000);
    that.loadAll();
  },

  // 拦截层按钮：去登录
  goLogin() {
    wx.navigateTo({
      url: '/pages/login/login',
      fail: function(e) { app.navFail('跳转登录页', e); }
    });
  },

  // 拦截层按钮：返回（栈只有 1 层时自动改回首页）
  goBack() {
    app.backOrHome('返回');
  },

  /**
   * 店主入口（2026-12-01）：知遇会员页 → 店主后台。
   * 没登录过就走登录页输账号密码；已登录直接进后台，避免每次重输。
   */
  goOwnerAdmin() {
    var token = '';
    try { token = wx.getStorageSync('lc_admin_token') || ''; } catch (e) { token = ''; }
    var url = token ? '/pages/store-admin/home/index' : '/pages/store-admin/login/index';
    wx.navigateTo({
      url: url,
      fail: function (e) { app.navFail('进店主后台', e); }
    });
  },

  /* ---------- 店主登录（本页内嵌表单，2026-12-01） ---------- */

  onOwnerUser(e) {
    this.setData({ ownerUser: e.detail.value, ownerErr: '' });
  },

  onOwnerPwd(e) {
    this.setData({ ownerPwd: e.detail.value, ownerErr: '' });
  },

  doOwnerLogin() {
    var that = this;
    var u = (that.data.ownerUser || '').trim();
    var p = that.data.ownerPwd || '';
    if (!u) { that.setData({ ownerErr: '请输入门店账号' }); return; }
    if (!p) { that.setData({ ownerErr: '请输入密码' }); return; }
    if (that.data.ownerLoading) return;

    that.setData({ ownerLoading: true, ownerErr: '' });
    wx.request({
      url: 'https://lenscabin.com/merchant/api/app/login',
      method: 'POST',
      header: { 'Content-Type': 'application/json' },
      data: { username: u, password: p },
      success: function (res) {
        var d = res.data || {};
        if (!d.success || !d.token) {
          that.setData({ ownerLoading: false, ownerErr: d.error || '账号或密码不对' });
          return;
        }
        try {
          wx.setStorageSync('lc_admin_token', d.token);
          wx.setStorageSync('lc_admin_profile', {
            realName: d.realName || '',
            role: d.role || '',
            storeId: d.storeId || null,
            staffId: d.staffId || null,
            guideProfileId: d.guideProfileId === undefined ? null : d.guideProfileId
          });
        } catch (e) { /* 存不下不影响本次登录 */ }
        that.setData({ ownerLoading: false, ownerLoggedIn: true, ownerPwd: '' });
        wx.navigateTo({
          url: '/pages/store-admin/home/index',
          fail: function (e) { app.navFail('进店主后台', e); }
        });
      },
      fail: function () {
        that.setData({ ownerLoading: false, ownerErr: '网络不通，检查一下再试' });
      }
    });
  },

  // 页面被跳走（去登录）时武装重校验；首次进入不会触发，避免 onShow 立刻弹第二层弹窗
  onHide() {
    if (!this.data.joined) this.setData({ _recheckArmed: true });
  },

  onShow() {
    var that = this;
    if (!that.data._recheckArmed || that.data.joined) return;
    that.setData({ _recheckArmed: false });
    // 登录完成后回到本页：重新校验，通过才加载内容
    app.checkFissionAccess(
      function (member, plan) {
        that.setData({ member: member, joined: true, plan: plan || that.data.plan, _recheckArmed: false, denyType: '' });
        that.startLoad();
      },
      function (deny) {
        that.setData({ loading: false, denyType: deny.type, denyMsg: deny.error || '' });
      }
    );
  },

  authHeader() {
    var token = wx.getStorageSync('token') || '';
    return { Authorization: token ? 'Bearer ' + token : token };
  },

  loadAll() {
    var that = this;
    // 活动信息（无需登录）
    wx.request({
      url: app.globalData.apiBase + '/fission/plans?storeId=' + (app.globalData.storeId || 1),
      success: function(res) {
        var d = res.data || {};
        var plans = d.plans || [];
        if (plans.length > 0) {
          var pp = fmtPrice(plans[0].price);
          // 后台未配置或价格为 0 时保持默认 297（2026-10-18 修复页面出现「0知遇会员」）
          if (pp !== '0') {
            that.setData({ plan: plans[0], planPrice: pp });
            // 导航栏标题跟随后台配置的入会金额
            wx.setNavigationBarTitle({ title: pp + '知遇会员' });
          }
        }
        that.loadMember();
      },
      fail: function() { that.loadMember(); }
    });
  },

  loadMember() {
    var that = this;
    var planId = this.data.plan ? this.data.plan.id : 1;
    // 我的知遇会员
    wx.request({
      url: app.globalData.apiBase + '/fission/my?planId=' + planId,
      header: this.authHeader(),
      success: function(res) {
        var d = res.data || {};
        if (d.success && d.member) {
          that.setData({ member: d.member, joined: true });
        }
        that.loadTeams();
      },
      fail: function() { that.loadTeams(); }
    });
  },

  loadTeams() {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/fission/teams',
      header: this.authHeader(),
      success: function(res) {
        var d = res.data || {};
        that.setData({ teams: (d.teams || []).length ? d.teams : [] });
        that.loadRewards();
      },
      fail: function() { that.loadRewards(); }
    });
  },

  loadRewards() {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/fission/rewards',
      header: this.authHeader(),
      success: function(res) {
        var d = res.data || {};
        that.setData({ rewards: d.rewards || [] });
        that.loadWithdraws();
      },
      fail: function() { that.loadWithdraws(); }
    });
  },

  loadWithdraws() {
    var that = this;
    wx.request({
      url: app.globalData.apiBase + '/fission/withdraws',
      header: this.authHeader(),
      success: function(res) {
        var d = res.data || {};
        var list = d.withdraws || [];
        for (var i = 0; i < list.length; i++) {
          list[i].statusName = STATUS_TEXT[list[i].status] || list[i].status || '处理中';
        }
        clearTimeout(that._loadTimer);
        that.setData({ withdraws: list, loading: false });
      },
      fail: function() {
        clearTimeout(that._loadTimer);
        that.setData({ loading: false });
      }
    });
  },

  // ===== 试戴推广码 =====
  noop() {},

  // 跳独立推广码页（L4 黑金完整版：转发/保存/复制链接）
  goZhiyuPromo() {
    wx.navigateTo({ url: '/pages/zhiyu-promo/zhiyu-promo' });
  },

  openPromo() {
    this.setData({ showPromo: true });
    if (!this.data.promoQr) {
      this.loadPromoQrcode();
    }
  },

  closePromo() {
    this.setData({ showPromo: false });
  },

  loadPromoQrcode() {
    var that = this;
    wx.showLoading({ title: '生成中...', mask: true });
    wx.request({
      url: app.globalData.apiBase + '/fission/promo-qrcode',
      header: this.authHeader(),
      success: function(res) {
        wx.hideLoading();
        var d = res.data || {};
        if (d.success && d.qrcodeBase64) {
          that.setData({ promoQr: d.qrcodeBase64 });
        } else {
          wx.showToast({ title: d.error || '二维码生成失败', icon: 'none' });
        }
      },
      fail: function() {
        wx.hideLoading();
        wx.showToast({ title: '网络异常', icon: 'none' });
      }
    });
  },

  // 保存二维码到相册（base64 dataURI 写临时文件后保存）
  savePromo() {
    var that = this;
    if (!this.data.promoQr) {
      wx.showToast({ title: '二维码未生成', icon: 'none' });
      return;
    }
    var dataUri = this.data.promoQr;
    var base64 = dataUri.split(',')[1];
    if (!base64) {
      wx.showToast({ title: '二维码无效', icon: 'none' });
      return;
    }
    // 按真实 MIME 决定扩展名（后端返回 JPEG/PNG）
    var ext = dataUri.indexOf('image/jpeg') !== -1 ? '.jpg' : '.png';
    var filePath = wx.env.USER_DATA_PATH + '/promo_qr_' + Date.now() + ext;
    wx.getFileSystemManager().writeFile({
      filePath: filePath,
      data: base64,
      encoding: 'base64',
      success: function() {
        wx.saveImageToPhotosAlbum({
          filePath: filePath,
          success: function() {
            wx.showToast({ title: '已保存到相册', icon: 'success' });
          },
          fail: function(err) {
            if (err && err.errMsg && err.errMsg.indexOf('auth') !== -1) {
              wx.showModal({
                title: '需要相册权限',
                content: '请在设置中允许保存到相册',
                confirmText: '去设置',
                success: function(r) { if (r.confirm) wx.openSetting(); }
              });
            } else {
              wx.showToast({ title: '保存失败', icon: 'none' });
            }
          }
        });
      },
      fail: function() {
        wx.showToast({ title: '保存失败', icon: 'none' });
      }
    });
  },

  // 立即入会（通过活动商品下单后自动入会；此处引导联系客服）
  goJoin() {
    var p = this.data.planPrice || '297';
    wx.showModal({
      title: '入会说明',
      content: p + '知遇会员：购买' + p + '元活动商品即可入会。\n\n请先在首页/商品页选择「知遇会员」活动商品下单支付，支付成功后自动开通会员资格。',
      showCancel: false,
      confirmText: '知道了'
    });
  },

  // 申请提现（新版商家转账 transfer-bills；≥2000元微信强制要求收款人真实姓名）
  // 点击迷你卡：展开/收起对应明细（再点一次或点「收起」关闭）
  toggleDetail(e) {
    var key = e.currentTarget.dataset.key || '';
    if (!key || this.data.detail === key) {
      this.setData({ detail: '', detailTitle: '' });
      return;
    }
    var titles = {
      groups: '成团进度 · 团队明细',
      bonus: '累计收益 · 奖励明细',
      dividend: '直推分红 · 直推明细'
    };
    var patch = { detail: key, detailTitle: titles[key] || '' };
    if (key === 'dividend') {
      var teams = this.data.teams || [];
      patch.directList = teams.filter(function(t) {
        return (t.levelName || '').indexOf('直推') >= 0;
      });
    }
    this.setData(patch);
  },

  // 提现手续费 1.3%：从申请金额中扣除，实际到账 = 申请额 × 98.7%
  calcWithdraw(amount) {
    var amt = Number(amount) || 0;
    var fee = Math.round(amt * 0.013 * 100) / 100;
    var actual = Math.round((amt - fee) * 100) / 100;
    return { amount: amt, fee: fee, actual: actual };
  },

  applyWithdraw() {
    var that = this;
    var member = this.data.member;
    if (!member) return;
    var balance = member.balance || 0;
    if (balance < 100) {
      wx.showToast({ title: '余额满100元可提现', icon: 'none' });
      return;
    }
    var calc = this.calcWithdraw(balance);
    // 微信规则：转账金额 ≥2000 元必填收款人真实姓名，先采集
    if (balance >= 2000) {
      wx.showModal({
        title: '提现 ¥' + calc.actual.toFixed(2) + '（手续费1.3%）',
        editable: true,
        placeholderText: '请输入收款人真实姓名',
        confirmText: '提交',
        success: function(res) {
          if (res.confirm) {
            var name = (res.content || '').trim();
            if (!name) {
              wx.showToast({ title: '≥2000元须填姓名', icon: 'none' });
              return;
            }
            that.submitWithdraw(name, balance);
          }
        }
      });
      return;
    }
    wx.showModal({
      title: '申请提现',
      content: '申请金额：¥' + calc.amount.toFixed(2)
        + '\n手续费 1.3%：-¥' + calc.fee.toFixed(2)
        + '\n实际到账：¥' + calc.actual.toFixed(2)
        + '\n（提交后由商家审核，通过后转至微信零钱）',
      success: function(res) {
        if (res.confirm) that.submitWithdraw('', balance);
      }
    });
  },

  // 提交提现申请
  submitWithdraw(realName, amount) {
    var that = this;
    wx.showLoading({ title: '提交中...', mask: true });
    wx.request({
      url: app.globalData.apiBase + '/fission/withdraw',
      method: 'POST',
      header: that.authHeader(),
      data: {
        planId: that.data.plan ? that.data.plan.id : 1,
        storeId: app.globalData.storeId || 1,
        amount: amount,
        payMethod: 'WECHAT',
        realName: realName
      },
      success: function(r) {
        wx.hideLoading();
        var d = r.data || {};
        if (d.success) {
          if (d.needConfirm) {
            // WAIT_USER_CONFIRM：需用户在微信内确认收款
            wx.showToast({ title: '请在微信中确认收款', icon: 'none' });
            that.loadAll();
            that.confirmReceive(d.withdrawId);
          } else {
            // PENDING：申请只登记并冻结余额，等母店在后台审核打款（2026-12-02 起）
            wx.showToast({ title: '已提交，等待商家审核', icon: 'success' });
            that.loadAll();
          }
        } else {
          wx.showToast({ title: (d.error || '提现失败'), icon: 'none' });
        }
      },
      fail: function() {
        wx.hideLoading();
        wx.showToast({ title: '网络异常', icon: 'none' });
      }
    });
  },

  // 用户确认收款：取 package_info → JSAPI 拉起微信确认页
  confirmReceive(withdrawId) {
    var that = this;
    if (!withdrawId) return;
    wx.showLoading({ title: '准备中...', mask: true });
    wx.request({
      url: app.globalData.apiBase + '/fission/withdraw/' + withdrawId + '/confirm-info',
      header: that.authHeader(),
      success: function(res) {
        wx.hideLoading();
        var d = res.data || {};
        if (!d.success || !d.packageInfo) {
          wx.showToast({ title: d.error || '无需确认收款', icon: 'none' });
          return;
        }
        wx.requestMerchantTransfer({
          mchId: d.mchId,
          appId: d.appId,
          package: d.packageInfo,
          success: function() {
            // success 仅代表确认页已拉起，实际到账以微信回调为准
            wx.showToast({ title: '请在微信中完成确认', icon: 'none' });
            setTimeout(function() { that.loadAll(); }, 2500);
          },
          fail: function() {
            wx.showToast({ title: '拉起确认失败', icon: 'none' });
          }
        });
      },
      fail: function() {
        wx.hideLoading();
        wx.showToast({ title: '网络异常', icon: 'none' });
      }
    });
  },

  // 提现记录里的「确认收款」按钮
  confirmReceiveFromList(e) {
    var id = e.currentTarget.dataset.id;
    this.confirmReceive(id);
  },

  onShareAppMessage() {
    var share = {
      title: 'LensCabin 知遇会员 - 买一副眼镜即入会·开店拿毛利50%分成',
      path: '/pages/fission/fission'
    };
    // 封面：后台「页面装修 → 小程序分享封面」优先；未配置回退 SHARE_COVER_URL；开关置 none 则回退自动截图
    if (SHARE_COVER_MODE === 'network') {
      share = shareCover.applyShare(share, SHARE_COVER_URL);
    }
    return share;
  }
});
