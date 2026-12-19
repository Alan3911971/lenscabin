// pages/store-admin/touch/index.js  会员触达（照 storeapp/member-touch.html）
// 按流失分层列名单，手机号脱敏；话术 AI 现写按 creditPrice 扣分；平台不代发消息、不发券。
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

Page({
  data: {
    totalText: '',
    totalEmpty: false,
    creditPrice: 3,
    segs: [],
    loading: true,
    err: ''
  },

  onLoad() {
    if (!tk()) { toLogin(); return; }
    this.load();
  },

  onPullDownRefresh() {
    var that = this;
    this.load(function () { wx.stopPullDownRefresh(); });
  },

  load(done) {
    var that = this;
    this.setData({ loading: true, err: '' });
    req('GET', '/ai/member-touch').then(function (d) {
      if (!d || d.success === false) {
        that.setData({ loading: false, err: (d && d.message) || '读取失败' });
        if (typeof done === 'function') done();
        return;
      }
      var t = d.total || {};
      if (!t.members) {
        that.setData({
          loading: false,
          totalEmpty: true,
          totalText: '',
          segs: []
        });
        if (typeof done === 'function') done();
        return;
      }
      var segs = (d.segments || [])
        .slice()
        .sort(function (a, b) { return (b.count || 0) - (a.count || 0); })
        .map(function (s) {
          return {
            key: s.key,
            title: s.title,
            desc: s.desc,
            count: s.count || 0,
            avgText: (s.avgAmount && String(s.avgAmount) !== '0' ? ('人均消费 ¥' + s.avgAmount + ' · ') : '')
              + '平均 ' + s.avgDays + ' 天没来',
            rows: (s.sample || []).map(function (m) {
              return {
                id: m.id,
                name: m.name,
                phone: m.phone || '未留电话',
                amt: m.orderCount > 0 ? ('¥' + m.amount + ' / ' + m.orderCount + ' 单') : '还没成交',
                days: (m.daysSinceContact >= 0 ? (m.daysSinceContact + ' 天') : '—')
              };
            }),
            sampleTotal: (s.sample || []).length,
            listOpen: false,
            script: '',
            scriptOpen: false,
            genning: false,
            touched: 0
          };
        });

      that.setData({
        loading: false,
        totalEmpty: false,
        totalText: '本店会员 ' + (t.members || 0) + ' 位，留了手机号 ' + (t.withPhone || 0)
          + ' 位，有过成交 ' + (t.withOrder || 0) + ' 位',
        creditPrice: d.creditPrice || 3,
        segs: segs
      });
      if (typeof done === 'function') done();
    });
  },

  /* 看名单 / 收起 */
  toggleList(e) {
    var i = Number(e.currentTarget.dataset.i);
    this.setData({ ['segs[' + i + '].listOpen']: !this.data.segs[i].listOpen });
  },

  /* 生成话术（同层复用缓存，避免重复扣分） */
  genScript(e) {
    var that = this;
    var i = Number(e.currentTarget.dataset.i);
    var s = this.data.segs[i];
    if (!s || s.genning) return;
    if (s.script) {
      this.setData({ ['segs[' + i + '].scriptOpen']: true });
      return;
    }
    this.setData({ ['segs[' + i + '].genning']: true });
    req('POST', '/ai/member-touch/script', { segmentKey: s.key }).then(function (d) {
      if (!d || d.success === false) {
        that.setData({ ['segs[' + i + '].genning']: false });
        wx.showToast({ title: (d && d.message) || '生成失败', icon: 'none' });
        return;
      }
      that.setData({
        ['segs[' + i + '].genning']: false,
        ['segs[' + i + '].script']: d.script || '',
        ['segs[' + i + '].scriptOpen']: true
      });
    });
  },

  copyScript(e) {
    var i = Number(e.currentTarget.dataset.i);
    var s = this.data.segs[i];
    if (!s || !s.script) return;
    wx.setClipboardData({
      data: s.script,
      success: function () { wx.showToast({ title: '已复制', icon: 'none' }); }
    });
  },

  copyList(e) {
    var i = Number(e.currentTarget.dataset.i);
    var s = this.data.segs[i];
    if (!s) return;
    var txt = s.rows.map(function (r) {
      return r.name + ' ' + r.phone + ' ' + r.amt;
    }).join('\n');
    wx.setClipboardData({
      data: txt,
      success: function () { wx.showToast({ title: '已复制', icon: 'none' }); }
    });
  },

  /* 单个「联系了」 */
  markOne(e) {
    var i = Number(e.currentTarget.dataset.i);
    var id = e.currentTarget.dataset.id;
    this.doMark(i, [id]);
  },

  /* 整层都联系过了 */
  markAll(e) {
    var that = this;
    var i = Number(e.currentTarget.dataset.i);
    var s = this.data.segs[i];
    if (!s || !s.rows.length) return;
    wx.showModal({
      title: '这层都联系过了',
      content: '把当前这 ' + s.rows.length + ' 位记成已联系？名单会从这一层移走。',
      success: function (r) {
        if (!r.confirm) return;
        that.doMark(i, s.rows.map(function (x) { return x.id; }));
      }
    });
  },

  doMark(i, ids) {
    var that = this;
    if (!ids.length) return;
    req('POST', '/ai/member-touch/mark', { memberIds: ids }).then(function (d) {
      if (!d || d.success === false) {
        wx.showToast({ title: (d && d.message) || '没记上，再点一次', icon: 'none' });
        return;
      }
      var s = that.data.segs[i];
      var idSet = {};
      ids.forEach(function (x) { idSet[String(x)] = 1; });
      var rows = s.rows.filter(function (r) { return !idSet[String(r.id)]; });
      var n = d.marked || ids.length;
      that.setData({
        ['segs[' + i + '].rows']: rows,
        ['segs[' + i + '].count']: Math.max(0, s.count - n),
        ['segs[' + i + '].listOpen']: rows.length > 0 && s.listOpen
      });
      wx.showToast({ title: '记下了', icon: 'none' });
    });
  }
});
