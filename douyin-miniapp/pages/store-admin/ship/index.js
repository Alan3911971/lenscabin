// pages/store-admin/ship/index.js  发货（照 storeapp/ship.html）
// 口径照 App：待发货/已发货两个筛选；发货必须选快递公司 + 填单号；
// 线上单没有收件信息的，现场补录，缺一项就不让发（发出去就是退回来）。
// 手机上没有扫码枪，用 tt.scanCode 直接扫面单，比手打稳。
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

function req(method, path, data) {
  return new Promise(function (resolve) {
    tt.request({
      url: API + path,
      method: method,
      data: data || {},
      header: {
        Authorization: 'Bearer ' + tk(),
        'content-type': 'application/json'
      },
      success: function (res) {
        if (res.statusCode === 401) { toLogin(); resolve({}); return; }
        resolve(res.data || {});
      },
      fail: function () { resolve({}); }
    });
  });
}

function money(v) {
  if (v === null || v === undefined || v === '') return '¥0.00';
  var n = Number(v);
  return isNaN(n) ? '—' : ('¥' + n.toFixed(2));
}

function toast(t) {
  tt.showToast({ title: t, icon: 'none', duration: 2600 });
}

Page({
  data: {
    view: 'list',
    filter: 'PENDING_DELIVERY',
    chips: [
      { k: 'PENDING_DELIVERY', t: '待发货', n: '' },
      { k: 'SHIPPED', t: '已发货', n: '' }
    ],
    rows: [],
    loading: true,
    err: '',
    more: '',

    // 发货表单
    f: {
      orderId: '',
      customer: '',
      orderNo: '',
      amount: '',
      goods: '',
      needRcv: false,
      rcvName: '',
      rcvPhone: '',
      rcvAddr: '',
      company: '',
      companyName: '',
      no: '',
      remark: '',
      notify: true,
      submitting: false
    },
    companies: []
  },

  onLoad(opt) {
    if (!tk()) { toLogin(); return; }
    var f = 'PENDING_DELIVERY';
    if (opt && opt.filter === 'SHIPPED') f = 'SHIPPED';
    this.setData({ filter: f });
    this.load();
    this.loadCompanies();
  },

  onPullDownRefresh() {
    var that = this;
    if (this.data.view === 'form') { tt.stopPullDownRefresh(); return; }
    this.load(function () { tt.stopPullDownRefresh(); });
  },

  loadCompanies() {
    var that = this;
    req('GET', '/express-companies').then(function (r) {
      if (r && r.success && r.list) {
        that.setData({
          companies: r.list.map(function (c) {
            return {
              code: c.code || c.companyCode || c.name,
              name: c.name || c.companyName || c.code
            };
          })
        });
      }
    });
  },

  load(done) {
    var that = this;
    this.setData({ loading: true, err: '' });
    req('GET', '/orders?status=' + this.data.filter + '&size=30').then(function (r) {
      if (!r || r.success === false) {
        that.setData({ loading: false, rows: [], err: (r && r.message) || '加载失败' });
        if (typeof done === 'function') done();
        return;
      }
      var rows = (r.list || []).map(function (o) {
        var rcv = [o.receiverName, o.receiverPhone, o.receiverAddress || o.shippingAddress]
          .filter(function (x) { return x; });
        return {
          id: o.id,
          orderNo: o.orderNo || '—',
          customer: o.consumerName || '未命名顾客',
          amount: money(o.actualPayAmount),
          goods: (o.frameName || '—') + (o.lensName ? (' + ' + o.lensName) : ''),
          rcvText: rcv.length ? rcv.join(' · ') : '',
          hasRcv: rcv.length >= 3,
          status: o.status || '',
          express: (o.expressCompany || '') + (o.expressNo ? (' ' + o.expressNo) : ''),
          receiverName: o.receiverName || '',
          receiverPhone: o.receiverPhone || '',
          receiverAddress: o.receiverAddress || o.shippingAddress || ''
        };
      });
      that.setData({
        loading: false,
        rows: rows,
        err: '',
        more: (typeof r.total === 'number' && r.total > rows.length)
          ? ('共 ' + r.total + ' 单 · 当前显示最近 ' + rows.length + ' 单') : ''
      });
      if (typeof done === 'function') done();
    });
  },

  onChip(e) {
    var k = e.currentTarget.dataset.k;
    if (k === this.data.filter) return;
    this.setData({ filter: k, view: 'list' });
    this.load();
  },

  /* ---------- 打开发货表单 ---------- */
  openForm(e) {
    var id = e.currentTarget.dataset.id;
    var o = this.data.rows.filter(function (x) { return String(x.id) === String(id); })[0];
    if (!o) return;
    this.setData({
      view: 'form',
      f: {
        orderId: o.id,
        customer: o.customer,
        orderNo: o.orderNo,
        amount: o.amount,
        goods: o.goods,
        needRcv: !o.hasRcv,
        rcvName: o.receiverName,
        rcvPhone: o.receiverPhone,
        rcvAddr: o.receiverAddress,
        company: '',
        companyName: '',
        no: '',
        remark: '',
        notify: true,
        submitting: false
      }
    });
    tt.pageScrollTo({ scrollTop: 0, duration: 0 });
  },

  backList() {
    this.setData({ view: 'list' });
    this.load();
  },

  pickCompany(e) {
    var code = e.currentTarget.dataset.code;
    var name = e.currentTarget.dataset.name;
    this.setData({ 'f.company': code, 'f.companyName': name });
  },

  onInput(e) {
    var k = e.currentTarget.dataset.k;
    var v = e.detail.value;
    this.setData({ ['f.' + k]: v });
  },

  onNotify(e) {
    this.setData({ 'f.notify': e.detail.value });
  },

  // 手机直接扫面单，省手打
  scanNo() {
    var that = this;
    tt.scanCode({
      onlyFromCamera: false,
      scanType: ['barCode', 'qrCode'],
      success: function (r) {
        if (r && r.result) that.setData({ 'f.no': r.result });
      }
    });
  },

  doShip() {
    var that = this;
    var f = this.data.f;
    if (f.submitting) return;
    if (!f.company) { toast('⛔ 请先选快递公司'); return; }
    if (!f.no.trim()) { toast('⛔ 还差快递单号，可以点「扫单号」扫面单'); return; }

    var rn = (f.rcvName || '').trim();
    var rp = (f.rcvPhone || '').trim();
    var ra = (f.rcvAddr || '').trim();
    // 原来这单就没有收件信息的，现场必须补齐，否则快递发不出去
    if (f.needRcv) {
      var miss = [];
      if (!rn) miss.push('收件人');
      if (!rp) miss.push('收件电话');
      if (!ra) miss.push('收件地址');
      if (miss.length) { toast('⛔ 还差：' + miss.join(' · ')); return; }
    }
    if (rp && !/^1\d{10}$/.test(rp)) { toast('⛔ 收件电话要 11 位手机号'); return; }

    this.setData({ 'f.submitting': true });
    req('POST', '/ship', {
      orderId: f.orderId,
      expressCompany: f.companyName || f.company,
      expressNo: f.no.trim(),
      receiverName: rn || null,
      receiverPhone: rp || null,
      receiverAddress: ra || null,
      remark: (f.remark || '').trim() || null,
      notify: !!f.notify
    }).then(function (r) {
      that.setData({ 'f.submitting': false });
      if (r && r.success) {
        tt.showToast({ title: '已发货，' + (r.notified ? '通知已发出' : '未通知顾客'), icon: 'none', duration: 2200 });
        setTimeout(function () { that.backList(); }, 800);
      } else {
        toast((r && r.message) || '发货失败');
      }
    });
  }
});
