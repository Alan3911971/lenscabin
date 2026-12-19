// pages/store-admin/records/index.js  记录（照 storeapp/records.html）
// 四个页签：试戴记录 / 我的订单 / 顾客 / 现场建档。
// 口径照 App：试戴来自 /tryon-records，订单来自 /orders，顾客与现场建档都来自 /members
//（现场建档 = channel=MANUAL，不另开表）。缺数据就写清楚，不拿示例数据凑。
var API = 'https://lenscabin.com/merchant/api/app';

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

function q(obj) {
  var p = [];
  for (var k in obj) {
    if (obj[k] !== undefined && obj[k] !== null && obj[k] !== '') p.push(k + '=' + encodeURIComponent(obj[k]));
  }
  return p.length ? ('?' + p.join('&')) : '';
}

function money(v) {
  if (v === null || v === undefined || v === '') return '¥0.00';
  var n = Number(v);
  return isNaN(n) ? '—' : ('¥' + n.toFixed(2));
}

function phone(v) {
  var s = String(v || '');
  if (s.length === 11) return s.slice(0, 3) + '****' + s.slice(7);
  return s || '—';
}

function ago(v) {
  if (!v) return '—';
  var s = String(v).replace('T', ' ').replace(/-/g, '/');
  var t = new Date(s).getTime();
  if (isNaN(t)) return String(v);
  var d = Date.now() - t;
  if (d < 0) d = 0;
  var m = d / 60000;
  if (m < 1) return '刚刚';
  if (m < 60) return Math.floor(m) + ' 分钟前';
  var h = m / 60;
  if (h < 24) return Math.floor(h) + ' 小时前';
  var dd = h / 24;
  if (dd < 30) return Math.floor(dd) + ' 天前';
  return String(v).slice(0, 10);
}

var SRC_CN = { DEVICE: '设备', PC: '电脑', ONLINE: '线上', MOBILE: '手机', KIOSK: '试镜舱' };
var CH_CN = { ONLINE: '线上', MANUAL: '门店建档' };

Page({
  data: {
    tab: 'tryon',
    chips: [
      { k: 'tryon', t: '试戴记录', n: '—' },
      { k: 'orders', t: '我的订单', n: '—' },
      { k: 'members', t: '顾客', n: '—' },
      { k: 'created', t: '现场建档', n: '—' }
    ],
    stat: { week7: '—', today: '—', unassigned: '—' },
    statShow: true,
    kw: '',
    rows: [],
    more: '',
    loading: true,
    empty: null      // {t, s}
  },

  onLoad(opt) {
    if (!tk()) { toLogin(); return; }
    var t = (opt && opt.tab) ? String(opt.tab).toLowerCase() : 'tryon';
    if (['tryon', 'orders', 'members', 'created'].indexOf(t) < 0) t = 'tryon';
    this.setData({ tab: t });
    this.load();
    this.prefetch();
  },

  onPullDownRefresh() {
    var that = this;
    this.load(function () { wx.stopPullDownRefresh(); });
  },

  /* 四个页签计数一次并行取，进页面就有真数字 */
  prefetch() {
    var that = this;
    Promise.all([
      req('GET', '/orders' + q({ size: 1 })),
      req('GET', '/tryon-records' + q({ size: 1 })),
      req('GET', '/members' + q({ keyword: '' }))
    ]).then(function (r) {
      var chips = that.data.chips.slice();
      if (r[0] && r[0].success && typeof r[0].total === 'number') chips[1].n = r[0].total;
      if (r[1] && r[1].success && typeof r[1].total === 'number') chips[0].n = r[1].total;
      if (r[2] && r[2].success) {
        var list = r[2].list || [];
        var man = list.filter(function (m) { return String(m.channel || '').toUpperCase() === 'MANUAL'; });
        chips[2].n = list.length >= 20 ? ('≥' + list.length) : list.length;
        chips[3].n = list.length >= 20 ? ('≥' + man.length) : man.length;
      }
      that.setData({ chips: chips });
    });
  },

  onTab(e) {
    var k = e.currentTarget.dataset.k;
    if (k === this.data.tab) return;
    this.setData({ tab: k, kw: '' });
    this.load();
  },

  onSearch(e) {
    var that = this;
    var v = (e.detail.value || '').trim();
    this.setData({ kw: v });
    clearTimeout(this._tm);
    this._tm = setTimeout(function () { that.load(); }, 320);
  },

  load(done) {
    var that = this;
    var tab = this.data.tab;
    var kw = this.data.kw;
    this.setData({ loading: true, empty: null });

    // 有搜索词就统一按订单搜（App 同口径：只有一个订单搜索接口）
    if (kw) {
      req('GET', '/orders' + q({ keyword: kw, size: 30 })).then(function (r) {
        if (!r.success || !r.list || !r.list.length) {
          that.setData({ loading: false, rows: [], more: '', empty: { t: '没搜到「' + kw + '」', s: '换个关键词，或清空搜索框' } });
          if (typeof done === 'function') done();
          return;
        }
        that.setData({
          loading: false,
          rows: r.list.map(function (o) { return that.orderRow(o); }),
          more: (typeof r.total === 'number' && r.total > r.list.length) ? ('共 ' + r.total + ' 条 · 当前显示最近 ' + r.list.length + ' 条') : ''
        });
        if (typeof done === 'function') done();
      });
      return;
    }

    if (tab === 'orders') {
      req('GET', '/orders' + q({ size: 30 })).then(function (r) {
        var rows = (r.list || []).map(function (o) { return that.orderRow(o); });
        that.setData({
          loading: false,
          statShow: false,
          rows: rows,
          empty: rows.length ? null : { t: '本店还没有订单', s: '开单后会出现在这里' },
          more: (typeof r.total === 'number' && r.total > rows.length) ? ('共 ' + r.total + ' 条 · 当前显示最近 ' + rows.length + ' 条') : ''
        });
        if (typeof done === 'function') done();
      });
      return;
    }

    if (tab === 'members' || tab === 'created') {
      req('GET', '/members' + q({ keyword: '' })).then(function (r) {
        if (!r || r.success === false) {
          that.setData({ loading: false, rows: [], more: '', statShow: false, empty: { t: '顾客加载失败', s: (r && r.message) || '网络异常，下拉重试' } });
          if (typeof done === 'function') done();
          return;
        }
        var all = r.list || [];
        var list = tab === 'created'
          ? all.filter(function (m) { return String(m.channel || '').toUpperCase() === 'MANUAL'; })
          : all;
        var rows = list.map(function (m) { return that.memberRow(m); });
        var empty = null;
        if (!rows.length) {
          empty = tab === 'created'
            ? { t: '本店还没有现场建档的顾客', s: '店员在门店给顾客建档后会出现在这里' }
            : { t: '本店还没有顾客档案', s: '顾客线上下单或到店建档后会出现在这里' };
        }
        that.setData({
          loading: false,
          statShow: false,
          rows: rows,
          empty: empty,
          more: all.length >= 20 ? ('会员接口单次最多 20 条，这里不是全部') : ''
        });
        if (typeof done === 'function') done();
      });
      return;
    }

    // 默认：试戴记录
    req('GET', '/tryon-records' + q({ size: 30 })).then(function (r) {
      if (!r || r.success === false) {
        that.setData({ loading: false, rows: [], more: '', empty: { t: '加载失败', s: (r && r.message) || '网络异常，下拉重试' } });
        wx.showToast({ title: (r && r.message) || '加载失败', icon: 'none' });
        if (typeof done === 'function') done();
        return;
      }
      var st = r.stats || {};
      var rows = (r.list || []).map(function (o) { return that.tryonRow(o); });
      that.setData({
        loading: false,
        statShow: true,
        stat: {
          week7: (st.week7 === null || st.week7 === undefined) ? '—' : st.week7,
          today: (st.today === null || st.today === undefined) ? '—' : st.today,
          unassigned: (st.unassigned === null || st.unassigned === undefined) ? '—' : st.unassigned
        },
        rows: rows,
        empty: rows.length ? null : { t: '本店还没有试戴记录', s: '顾客在试镜舱试戴后会记录在这里' },
        more: (typeof r.total === 'number' && r.total > rows.length) ? ('共 ' + r.total + ' 条 · 当前显示最近 ' + rows.length + ' 条') : ''
      });
      if (typeof done === 'function') done();
    });
  },

  /* ---------- 行映射 ---------- */
  tryonRow(o) {
    var nm = o.customerName;
    var ph = phone(o.customerPhone);
    // 名字缺失或 wx_ 开头时兜底显示脱敏手机号，口径与 App 一致
    var name = nm && !/^wx_/.test(nm) ? nm : (ph !== '—' ? ph : '未命名顾客');
    var dur = '';
    if (o.durationSec) {
      dur = ' · 时长 ' + Math.floor(o.durationSec / 60) + '分' + (o.durationSec % 60) + '秒';
    }
    return {
      type: 'tryon',
      id: o.id,
      src: SRC_CN[o.source] || '—',
      name: name,
      own: !o.guideId,
      sub: (ph !== '—' ? (ph + ' · ') : '') + ago(o.createdAt) + dur,
      frame: o.frameName || '',
      hasImages: !!o.hasImages,
      bound: o.boundOrderNo || '',
      guideId: o.guideId,
      rawPhone: o.customerPhone || ''
    };
  },

  orderRow(o) {
    var p = [];
    if (o.rightSph !== null && o.rightSph !== undefined) {
      p.push('右 ' + this.rxEye(o.rightSph, o.rightCyl, o.rightAxis));
    }
    if (o.leftSph !== null && o.leftSph !== undefined) {
      p.push('左 ' + this.rxEye(o.leftSph, o.leftCyl, o.leftAxis));
    }
    return {
      type: 'order',
      id: o.id,
      src: o.orderSource || '—',
      name: o.consumerName || '—',
      sub: (o.orderNo || '—') + ' · ' + ago(o.createdAt),
      amount: money(o.actualPayAmount),
      goods: (o.frameName || '—') + (o.lensName ? (' + ' + o.lensName) : ''),
      rx: p.join(' · ') || '验光数据未录入'
    };
  },

  rxEye(sph, cyl, axis) {
    var s = String(sph);
    var out = (Number(sph) > 0 ? '+' : '') + s;
    if (cyl !== null && cyl !== undefined && Number(cyl) !== 0) out += ' 散' + cyl;
    if (axis !== null && axis !== undefined && axis !== '') out += ' 轴' + axis;
    return out;
  },

  memberRow(m) {
    var nm = m.name && String(m.name).trim() && !/^wx_/.test(m.name) ? m.name : phone(m.phone);
    return {
      type: 'member',
      id: m.id,
      src: CH_CN[m.channel] || (m.channel || '—'),
      name: nm === '—' ? '未命名顾客' : nm,
      sub: (m.phone ? phone(m.phone) : '未留手机号') + ' · 最后到店 ' + (m.lastVisitAt ? ago(m.lastVisitAt) : '—'),
      lastOrder: m.lastOrderAt ? ago(m.lastOrderAt) : '从未下单',
      points: (m.points === null || m.points === undefined) ? '—' : m.points,
      balance: money(m.totalBalance || 0),
      rawPhone: m.phone || ''
    };
  },

  /* ---------- 操作 ---------- */
  claim(e) {
    var that = this;
    var id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '认领试戴记录',
      content: '直接「确定」= 认领给自己；填数字 = 归属给第 N 号导购档案',
      editable: true,
      placeholderText: '导购编号（可留空）',
      success: function (r) {
        if (!r.confirm) return;
        var v = (r.content || '').trim();
        var body = { tryonRecordId: id };
        if (v) {
          var gid = parseInt(v, 10);
          if (!isNaN(gid)) body.guideId = gid;
        }
        wx.showLoading({ title: '提交中', mask: true });
        req('POST', '/tryon/claim', body).then(function (res) {
          wx.hideLoading();
          wx.showToast({ title: (res && res.message) || ((res && res.success) ? '已处理' : '认领失败'), icon: 'none' });
          if (res && res.success) that.load();
        });
      }
    });
  },

  // 用这次记录开单：试戴表没有验光数据，只能带顾客和镜架过去
  useTryon(e) {
    var that = this;
    var id = e.currentTarget.dataset.id;
    var row = this.data.rows.filter(function (x) { return String(x.id) === String(id); })[0];
    if (!row) return;
    wx.showModal({
      title: '用这次记录开单',
      content: '会带入顾客和试戴镜架。试戴记录没有验光数据，度数要另外验光或手填。',
      confirmText: '去开单',
      success: function (r) {
        if (!r.confirm) return;
        wx.navigateTo({
          url: '/pages/store-admin/order/index?from=tryon'
            + '&name=' + encodeURIComponent(row.name || '')
            + '&phone=' + encodeURIComponent(row.rawPhone || '')
        });
      }
    });
  },

  // 订单详情页还没搬；先如实说，不跳到不存在的页
  openOrder() {
    wx.showToast({ title: '订单详情页还在搬，先用「开单」查单', icon: 'none' });
  },

  // 顾客卡片的「查订单 / 开单」都落到开单页，并带上手机号（App 也是这么接的）
  orderFor(e) {
    var phone = e.currentTarget.dataset.phone || '';
    wx.navigateTo({ url: '/pages/store-admin/order/index?phone=' + encodeURIComponent(phone) });
  }
});
