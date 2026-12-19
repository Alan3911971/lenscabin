// pages/store-admin/know/index.js  认货卡（照 storeapp/know.html）
// 列表 → 点一款进详情；前两步免费，第三步「跟朋友怎么说」AI 现写，扣 creditPrice 积分。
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

function req(method, path) {
  return new Promise(function (resolve) {
    tt.request({
      url: API + path,
      method: method,
      header: { Authorization: 'Bearer ' + tk() },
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
    view: 'list',          // list | detail
    total: 0,
    creditPrice: 3,
    chips: [],             // [{key,title,count}]
    curKey: 'ALL',
    kw: '',
    groups: [],            // 过滤后的分组
    allEmpty: false,
    loading: true,
    err: '',

    // 详情
    dLoading: false,
    dErr: '',
    dh: null,
    blocks: [],
    pitch: '',
    pitched: false,
    genning: false
  },

  onLoad() {
    if (!tk()) { toLogin(); return; }
    this.load();
  },

  onPullDownRefresh() {
    var that = this;
    if (this.data.view === 'detail') {
      this.loadDetail(this.data.dh && this.data.dh.id, function () { tt.stopPullDownRefresh(); });
      return;
    }
    this.load(function () { tt.stopPullDownRefresh(); });
  },

  /* ---------------- 清单 ---------------- */
  load(done) {
    var that = this;
    this.setData({ loading: true, err: '' });
    req('GET', '/ai/product-know').then(function (d) {
      if (d.success === false || d.success === undefined) {
        that.setData({ loading: false, err: d.message || '读取失败' });
        if (typeof done === 'function') done();
        return;
      }
      that.all = d;
      var chips = [{ key: 'ALL', title: '全部', count: d.total || 0 }].concat(
        (d.groups || []).map(function (g) {
          return { key: g.key, title: (g.title || '').split(' · ')[0], count: g.count || 0 };
        })
      );
      that.setData({
        loading: false,
        total: d.total || 0,
        creditPrice: d.creditPrice || 3,
        chips: chips,
        allEmpty: !d.total
      });
      that.renderGroups();
      if (typeof done === 'function') done();
    });
  },

  renderGroups() {
    var all = this.all;
    if (!all) return;
    var kw = (this.data.kw || '').trim().toLowerCase();
    var curKey = this.data.curKey;
    var groups = [];
    var shown = 0;

    (all.groups || []).forEach(function (g) {
      if (curKey !== 'ALL' && curKey !== g.key) return;
      var items = (g.items || []).filter(function (it) {
        if (!kw) return true;
        var s = [it.no, it.name, it.material, it.cat].join(' ').toLowerCase();
        return s.indexOf(kw) >= 0;
      });
      if (!items.length) return;
      shown += items.length;
      groups.push({
        title: g.title,
        tip: g.tip,
        n: items.length,
        items: items.map(function (it) {
          return {
            id: it.id,
            no: it.no,
            cat: it.cat,
            image: it.image || '',
            tagline: it.tagline || '',
            price: it.price,
            stock: it.stock,
            pitched: !!it.pitched
          };
        })
      });
    });

    this.setData({ groups: groups, shownCount: shown });
  },

  onChip(e) {
    this.setData({ curKey: e.currentTarget.dataset.k });
    this.renderGroups();
  },

  onSearch(e) {
    this.setData({ kw: e.detail.value || '' });
    this.renderGroups();
  },

  /* ---------------- 详情 ---------------- */
  openDetail(e) {
    var id = e.currentTarget.dataset.id;
    this.setData({ view: 'detail', dLoading: true, dErr: '', dh: null, blocks: [], pitch: '', pitched: false });
    tt.pageScrollTo({ scrollTop: 0, duration: 0 });
    this.loadDetail(id);
  },

  loadDetail(id, done) {
    var that = this;
    if (!id) { if (typeof done === 'function') done(); return; }
    this.setData({ dLoading: true, dErr: '' });
    req('GET', '/ai/product-know/' + id).then(function (d) {
      if (d.success === false) {
        that.setData({ dLoading: false, dErr: d.message || '读取失败' });
        if (typeof done === 'function') done();
        return;
      }
      var p = d.product || {};
      var c = d.card || {};
      var blocks = [
        { i: '1', t: '它到底是什么', tx: c.what || '' },
        { i: '2', t: '货号怎么读', list: c.codes || [] },
        { i: '3', t: '能解决什么问题', list: c['function'] || [] },
        { i: '4', t: '适合谁', list: c.suits || [] },
        { i: '5', t: '卖点 · 可以直接说的话', list: c.selling || [], quote: true },
        { i: '6', t: '怎么一眼验出来', list: c.howToTell || [], hint: '顾客不信你说的，就让他自己动手试一下。' }
      ].filter(function (b) { return b.tx || (b.list && b.list.length); });

      that.setData({
        dLoading: false,
        dh: {
          id: id,
          cat: (p.cat || '') + (p.material ? (' · ' + p.material) : ''),
          no: p.no || '',
          name: (p.name && p.name !== p.no) ? p.name : '',
          price: p.price,
          stock: p.stock,
          oneLine: c.oneLine || ''
        },
        blocks: blocks,
        pitch: c.pitch || '',
        pitched: !!c.pitched
      });
      if (typeof done === 'function') done();
    });
  },

  back() {
    this.setData({ view: 'list' });
    tt.pageScrollTo({ scrollTop: 0, duration: 0 });
  },

  copyPitch() {
    if (!this.data.pitch) return;
    tt.setClipboardData({
      data: this.data.pitch,
      success: function () { tt.showToast({ title: '已复制，去微信里粘贴', icon: 'none' }); }
    });
  },

  genPitch(e) {
    var that = this;
    var id = this.data.dh && this.data.dh.id;
    if (!id || this.data.genning) return;
    var redo = e.currentTarget.dataset.act === 'redo';
    this.setData({ genning: true });
    req('POST', '/ai/product-know/' + id + '/pitch').then(function (d) {
      that.setData({ genning: false });
      if (!d || d.success === false) {
        tt.showToast({ title: (d && d.message) || '没生成出来', icon: 'none' });
        return;
      }
      tt.showToast({ title: redo ? '写好了，旧的已覆盖' : '写好了', icon: 'none' });
      that.loadDetail(id);
    });
  }
});
