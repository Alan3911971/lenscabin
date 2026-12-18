// pages/store-admin/home/index.js
// 店主后台首页 = 店员 App「我的」页（storeapp/me.html）。
// 口径照 App：
//   · 本月成交/平均客单/本月试戴转化 属「我的业绩」，按导购档案算，不含门店整体；
//   · 三格是累计口径，与本月分开，避免看着像数据打架；
//   · 没绑导购档案的人业绩空 → 给说明，不显示 0 当没事。
var API = 'https://lenscabin.com/merchant/api/app';

var ROLE_CN = {
  MANAGER: '店长',
  OWNER: '店主',
  STORE_ADMIN: '门店管理员',
  GUIDE: '导购',
  CASHIER: '收银',
  ADMIN: '管理员'
};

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

function get(path, query) {
  return new Promise(function (resolve) {
    var q = '';
    if (query) {
      var parts = [];
      for (var k in query) {
        if (query[k] !== undefined && query[k] !== null && query[k] !== '') {
          parts.push(k + '=' + encodeURIComponent(query[k]));
        }
      }
      if (parts.length) q = '?' + parts.join('&');
    }
    tt.request({
      url: API + path + q,
      header: { Authorization: 'Bearer ' + tk() },
      success: function (res) {
        if (res.statusCode === 401) { toLogin(); resolve({}); return; }
        var d = res.data || {};
        resolve(d && d.success ? d : {});
      },
      fail: function () { resolve({}); }
    });
  });
}

function money(v, dash) {
  if (v === null || v === undefined || v === '') return dash || '—';
  var n = Number(v);
  return isNaN(n) ? (dash || '—') : '¥' + n.toFixed(2);
}

Page({
  data: {
    name: '',
    avatar: '·',
    roleText: '',
    storeName: '',
    storeCode: '',
    isGuide: false,
    perf: { monthOrders: 0, avgText: '—', convText: '暂不可算', totalOrders: 0, salesText: '¥0.00', tryonCount: 0 },
    bindTotal: 0,
    bindText: '',
    wdText: '查看明细',
    permYes: '—',
    permNo: '—',
    qrUrl: '',
    qrErr: '',
    tabs: [
      { k: 'order', ic: 't1', ico: 't1on', t: '工作台', on: false },
      { k: 'todo', ic: 't2', ico: 't2on', t: '待办', on: false },
      { k: 'ship', ic: 't3', ico: 't3on', t: '发货', on: false },
      { k: 'records', ic: 't4', ico: 't4on', t: '记录', on: false },
      { k: 'me', ic: 't5', ico: 't5on', t: '我的', on: true }
    ],
    sbh: 20
  },

  onLoad() {
    // 自绘顶栏：让开状态栏高度，iPhone 刘海 / 安卓挖孔都能对齐
    try {
      var wi = tt.getWindowInfo ? tt.getWindowInfo() : tt.getSystemInfoSync();
      // 抖音开发者工具已自行绘制系统状态栏，页面若再让位就会多出一条空白；真机必须让开状态栏
      var sbh = wi.statusBarHeight || 20;
      if (wi.platform === 'devtools') sbh = 0;
      this.setData({ sbh: sbh });
    } catch (e) { /* 取不到就用默认 20 */ }
    this.load();
  },

  onShow() {
    if (this.loaded) this.load();
  },

  onPullDownRefresh() {
    var that = this;
    this.load(function () { tt.stopPullDownRefresh(); });
  },

  load(done) {
    var that = this;
    if (!tk()) { toLogin(); return; }

    Promise.all([
      get('/my'),
      get('/fission/withdraws', { size: 1 }),
      get('/platform-accounts')
    ]).then(function (r) {
      var my = r[0] || {};
      var wd = r[1] || {};
      var pa = r[2] || {};

      var p = my.profile || {};
      var perf = my.performance || {};
      var perm = my.permissions || {};

      // 转化率：接口给 null 就是「算不出来」，别硬凑 0%
      var conv = (perf.tryonConversion === null || perf.tryonConversion === undefined)
        ? '暂不可算'
        : (perf.tryonConversion + '%');

      that.setData({
        name: p.realName || '',
        avatar: p.realName ? p.realName.substring(0, 1) : '·',
        roleText: ROLE_CN[p.role] || p.role || '角色未设置',
        storeName: p.storeName || '',
        storeCode: p.storeCode || '',
        isGuide: !!p.guideProfileId,
        perf: {
          monthOrders: perf.monthOrders || 0,
          avgText: money(perf.avgTicket, '—'),
          convText: conv,
          totalOrders: perf.totalOrders || 0,
          salesText: money(perf.monthSales, '¥0.00'),
          tryonCount: perf.tryonCount || 0
        }
      });

      // 知遇会员提现：这里只放「有没有待打款」这一个真数字，明细进提现页
      var wdN = wd.pendingCount || 0;
      that.setData({ wdText: wdN > 0 ? (wdN + ' 笔待打款') : '暂无待打款' });

      // 快捷操作九宫格已整体搬到「工作台」tab（order 页），本页只留提现入口


      // 发布账号：只统计店主自己扫码绑的号（default 历史号后端已过滤），登录态按 7 天算
      var bindTotal = 0;
      var bindValid = 0;
      (pa.platforms || []).forEach(function (x) {
        if (x.bound) bindTotal += (x.accounts || []).length;
        if (x.hasValid) bindValid += 1;
      });
      that.setData({
        bindTotal: bindTotal,
        bindText: bindValid > 0
          ? (bindValid + ' 个平台登录有效')
          : (bindTotal > 0 ? '登录已过期，需要重扫' : '还没绑，发不出去')
      });

      // 权限：可做 / 不可做 两行说清楚，不做假开关
      var yes = [];
      var no = [];
      (perm.canChangePrice ? yes : no).push('改价');
      (perm.canOperateDevice ? yes : no).push('操作设备');
      (perm.canViewInventory ? yes : no).push('查看库存');
      that.setData({
        permYes: yes.length ? ('可做：' + yes.join('、')) : '当前没有额外权限',
        permNo: no.length ? no.join('、') : '无'
      });

      var code = p.storeCode || '';
      that.setData({
        qrUrl: code ? ('https://lenscabin.com/uploads/storecode/store-' + code + '.png') : '',
        qrErr: ''
      });

      that.loaded = true;
      if (typeof done === 'function') done();
    });
  },

  /* ---------------- 发布账号 ---------------- */

  goBind() {
    tt.navigateTo({ url: '/pages/store-admin/platform-bind/index' });
  },

  goWithdraw() {
    tt.navigateTo({ url: '/pages/store-admin/withdraw/index' });
  },

  /* 快捷操作九宫格已整体搬到「工作台」tab，本页不再承载入口 */

  /** 未搬的页面给明确提示，不假装能点 */
  notYet(what) {
    tt.showToast({ title: '「' + what + '」页还在搬', icon: 'none' });
  },

  /* ---------------- 底部 tab ---------------- */

  onTab(e) {
    var k = e.currentTarget.dataset.k;
    if (k === 'me') return;                       // 当前页
    if (k === 'todo') {
      tt.navigateTo({
        url: '/pages/store-admin/todo/index',
        fail: function () { tt.showToast({ title: '待办页打不开', icon: 'none' }); }
      });
      return;
    }
    if (k === 'records') {
      tt.navigateTo({
        url: '/pages/store-admin/records/index',
        fail: function () { tt.showToast({ title: '记录页打不开', icon: 'none' }); }
      });
      return;
    }
    if (k === 'ship') {
      tt.navigateTo({
        url: '/pages/store-admin/ship/index',
        fail: function () { tt.showToast({ title: '发货页打不开', icon: 'none' }); }
      });
      return;
    }
    if (k === 'order') {
      tt.navigateTo({
        url: '/pages/store-admin/order/index',
        fail: function () { tt.showToast({ title: '工作台打不开', icon: 'none' }); }
      });
      return;
    }
    this.notYet('这一页');
  },

  /* ---------------- 其他 ---------------- */

  previewQr() {
    var u = this.data.qrUrl;
    if (!u) return;
    tt.previewImage({ urls: [u], current: u });
  },

  onQrErr() { this.setData({ qrUrl: '', qrErr: '这家店还没出码' }); },

  logout() {
    tt.showModal({
      title: '退出',
      content: '退出后要重新输门店账号密码',
      success(r) {
        if (!r.confirm) return;
        try {
          tt.removeStorageSync('lc_admin_token');
          tt.removeStorageSync('lc_admin_profile');
        } catch (e) { /* ignore */ }
        tt.redirectTo({ url: '/pages/store-admin/login/index' });
      }
    });
  }
});
