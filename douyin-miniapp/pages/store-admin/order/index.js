// pages/store-admin/order/index.js  开单（照 storeapp/chat.html 的 AI 开单）
// 口径照 App：文本 / 拍照都走 AI 识别出草稿，草稿先给店员核对，缺项不许开单。
// 确认是两段式：先预检（后端不建单）→ 核对商品/券/余额/取货方式 → 再 finalConfirm 真建单。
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
      fail: function () { resolve({ success: false, message: '网络异常' }); }
    });
  });
}

function money(v) {
  if (v === null || v === undefined || v === '') return '—';
  var n = Number(v);
  return isNaN(n) ? '—' : ('¥' + n.toFixed(2));
}

function toast(t) {
  tt.showToast({ title: t, icon: 'none', duration: 2600 });
}

// 验光单：缺就是缺，绝不推算（App 同样口径）
function rxText(sph, cyl, axis) {
  if (sph === null || sph === undefined || sph === '') return '';
  var parts = [sph];
  if (cyl !== null && cyl !== undefined) parts.push(cyl);
  if (axis !== null && axis !== undefined && Number(axis) > 0) parts.push(axis);
  return parts.join(' / ');
}

var PICKUP = [
  { k: 'STORE_PICKUP', t: '到店自取' },
  { k: 'AGENT_DELIVERY', t: '代发货' },
  { k: 'EXPRESS', t: '快递' }
];

/* 工作台九宫格：原来挂在「我的」页的快捷操作，搬到这里立项。
   顺序、图标、跳转目标全部沿用原口径，只是换了个位置。 */
var QUICK = [
  { k: 'learn', icon: 'q8', n: '眼镜入门课' },
  { k: 'friend', icon: 'q9', n: '帮朋友配镜' },
  { k: 'tryon', icon: 'q7', n: '试戴待归属' },
  { k: 'content', icon: 'q2', n: 'AI 一周内容' },
  { k: 'touch', icon: 'q3', n: '会员该联系谁' },
  { k: 'know', icon: 'q4', n: '认货卡' },
  { k: 'credit', icon: 'q5', n: 'AI 积分' },
  { k: 'inv', icon: 'q6', n: '库存速查' },
  { k: 'video', icon: 'q10', n: 'AI 出片' }
];

Page({
  data: {
    msgs: [],
    input: '',
    draft: null,
    sending: false,

    // 整单确认层
    sheet: null,
    pickupList: PICKUP,
    pickup: 'STORE_PICKUP',
    addr: '',
    pkgId: '',
    couponId: '',
    useBal: false,
    balAmt: '',
    payText: '',
    confirming: false,

    // 九宫格
    quick: QUICK,
    // 库存速查弹层（类名带 q 前缀，避开本页已有的 .mask/.sheet）
    invOpen: false,
    invKw: '',
    invList: [],
    invLoading: false
  },

  onShow() {
    if (!tk()) return;
    this.loadQuickBadges();
  },

  /* 九宫格的角标：只放真数字，取不到就不显示，不占位不编 0 */
  loadQuickBadges() {
    var that = this;
    Promise.all([
      req('GET', '/ai/credit'),
      req('GET', '/tryon-unassigned-count')
    ]).then(function (r) {
      var cr = r[0] || {};
      var ty = r[1] || {};
      var badges = {};
      if (cr.balance !== undefined && cr.balance !== null) badges.credit = cr.balance;
      if (ty.count > 0) badges.tryon = ty.count;

      var list = QUICK.map(function (q) {
        var o = { k: q.k, icon: q.icon, n: q.n };
        if (badges[q.k] !== undefined) o.badge = badges[q.k];
        return o;
      });
      that.setData({ quick: list });
    });
  },

  /* 九宫格点击 */
  onQuick(e) {
    var k = e.currentTarget.dataset.k;
    if (k === 'inv') { this.openInv(); return; }
    if (k === 'tryon') {
      var n = 0;
      var q = this.data.quick.filter(function (x) { return x.k === 'tryon'; })[0];
      if (q && q.badge) n = parseInt(q.badge, 10) || 0;
      tt.showModal({
        title: n > 0 ? ('有 ' + n + ' 条试戴记录待归属') : '试戴记录',
        content: n > 0 ? '去「记录」页认领，业绩才会算到具体导购名下。' : '试戴记录已全部归属。',
        showCancel: n > 0,
        confirmText: n > 0 ? '去认领' : '知道了',
        success: function (r) {
          if (r.confirm && n > 0) tt.navigateTo({ url: '/pages/store-admin/records/index' });
        }
      });
      return;
    }
    var jump = {
      learn: '/pages/store-admin/learn/index',
      friend: '/pages/store-admin/friend/index',
      content: '/pages/store-admin/content/index',
      touch: '/pages/store-admin/touch/index',
      know: '/pages/store-admin/know/index',
      credit: '/pages/store-admin/credit/index',
      video: '/pages/store-admin/video-studio/index'
    };
    if (jump[k]) {
      tt.navigateTo({
        url: jump[k],
        fail: function () { toast('这一页还在搬'); }
      });
      return;
    }
    toast('这一页还在搬');
  },

  /* ---------------- 库存速查 ---------------- */
  openInv() {
    this.setData({ invOpen: true, invKw: '', invList: [], invLoading: false });
    this.doInvSearch();
  },
  closeInv() { this.setData({ invOpen: false }); },
  onInvInput(e) { this.setData({ invKw: e.detail.value }); },

  doInvSearch() {
    var that = this;
    this.setData({ invLoading: true });
    req('GET', '/products', { keyword: this.data.invKw || '', size: 50 }).then(function (d) {
      // 接口分 frames / lenses 两段，合成一条列表；库存为 0 标红
      var all = [].concat(d.frames || [], d.lenses || []);
      var list = all.map(function (o) {
        return {
          id: o.id,
          name: o.name || '—',
          no: o.productNo || '',
          price: money(o.retailPrice, ''),
          stock: (o.stock === null || o.stock === undefined) ? '—' : o.stock,
          stockWarn: (o.stock !== null && o.stock !== undefined && o.stock <= 0)
        };
      });
      that.setData({ invList: list, invLoading: false });
    });
  },

  onLoad(opt) {
    if (!tk()) { toLogin(); return; }
    var msgs = [{
      id: 'w1',
      role: 'ai',
      text: '发验光单照片，或者直接说要配什么。我识别后会给你一张完整信息卡。'
    }];
    // 从「记录」带过来的顾客/手机号，先亮出来，让店员知道这单是接着哪条记录开的
    var nm = '';
    var ph = '';
    try {
      nm = decodeURIComponent((opt && opt.name) || '');
      ph = decodeURIComponent((opt && opt.phone) || '');
    } catch (e) { nm = ''; ph = ''; }
    if (nm || ph) {
      msgs = msgs.concat([{
        id: 'w2',
        role: 'ai',
        text: '已带入顾客：' + (nm || '未记姓名') + (ph ? (' · ' + ph) : '')
          + '。说要配什么（镜架/镜片/度数/实收），直接出信息卡。'
      }]);
    }
    this.setData({ msgs: msgs });
    this.loadLast();
  },

  // 有历史草稿先摆出来，免得店员以为一切从零开始
  loadLast() {
    var that = this;
    req('GET', '/ai/drafts?limit=5').then(function (r) {
      if (r && r.success && r.list && r.list.length) {
        that.paintDraft(r.list[0]);
      }
    });
  },

  say(role, text) {
    var m = this.data.msgs.concat([{ id: 'm' + Date.now() + Math.random(), role: role, text: text }]);
    this.setData({ msgs: m });
    this.toBottom();
  },

  toBottom() {
    setTimeout(function () {
      tt.pageScrollTo({ scrollTop: 99999, duration: 200 });
    }, 60);
  },

  /* ---------- 草稿 ---------- */
  paintDraft(d) {
    if (!d) return;
    var rx = d.prescription || {};
    var od = rxText(rx.rightSph, rx.rightCyl, rx.rightAxis);
    var os = rxText(rx.leftSph, rx.leftCyl, rx.leftAxis);
    var pd = rx.leftPd || rx.rightPd;
    var pa = d.actualPayAmount;
    var miss = [];
    if (!d.consumerName) miss.push('姓名');
    if (!d.consumerPhone) miss.push('手机号');
    if (!od || !os) miss.push('验光单');
    if (!d.frameName) miss.push('镜架');
    if (!d.lensName) miss.push('镜片');
    if (pa === null || pa === undefined) miss.push('实收金额');

    this.setData({
      draft: {
        id: d.id,
        no: '草稿 #' + d.id,
        name: d.consumerName || '未提供',
        phone: d.consumerPhone || '未提供',
        od: od || '未提供',
        os: os || '未提供',
        pd: pd ? (pd + ' mm') : '未提供',
        add: '未提供',
        frame: d.frameName || '未指定',
        lens: d.lensName || '未指定',
        procFee: money(d.processingFee),
        payAmt: (pa === null || pa === undefined) ? '未确认' : money(pa),
        miss: miss,
        warn: miss.length
          ? ('还缺 ' + miss.length + ' 项才能开单：' + miss.join(' · '))
          : '信息齐了，核对无误就可以开单'
      }
    });
  },

  /* ---------- 文本发送 ---------- */
  onInput(e) {
    this.setData({ input: e.detail.value });
  },

  send() {
    var that = this;
    var text = (this.data.input || '').trim();
    if (!text || this.data.sending) return;
    this.setData({ input: '', sending: true });
    this.say('me', text);
    req('POST', '/ai/text', { text: text }).then(function (r) {
      that.setData({ sending: false });
      if (r && r.success) {
        if (r.draft) that.paintDraft(r.draft);
        var msg = r.reply || r.summary || r.message;
        that.say('ai', msg || (r.draft ? '已回填开单信息，核对一下这张卡。' : '已收到。'));
      } else {
        that.say('ai', (r && r.message) || 'AI 没返回结果，再说一次或换文字描述。');
      }
    });
  },

  /* ---------- 拍照 / 相册 ---------- */
  pickImage() {
    var that = this;
    tt.chooseMedia({
      count: 1,
      mediaType: ['image'],
      sourceType: ['camera', 'album'],
      camera: 'back',
      success: function (res) {
        var f = res.tempFiles && res.tempFiles[0];
        if (!f) return;
        that.say('me', '📷 已选一张照片，正在识别…');
        tt.uploadFile({
          url: API + '/ai/upload',
          filePath: f.tempFilePath,
          name: 'file',
          header: { Authorization: 'Bearer ' + tk() },
          success: function (up) {
            var d = {};
            try { d = JSON.parse(up.data); } catch (e) { d = {}; }
            if (!d.success || !d.data || !d.data.url) {
              that.say('ai', '照片上传失败：' + ((d && d.message) || '请重试'));
              return;
            }
            var url = d.data.url;
            if (url.indexOf('http') !== 0) url = 'https://lenscabin.com' + url;
            req('POST', '/ai/recognize', { imageUrl: url, imageName: 'photo.jpg' }).then(function (r) {
              if (r && r.success) {
                if (r.draft) that.paintDraft(r.draft);
                that.say('ai', r.summary || r.message || '已按这张照片读出开单信息，核对一下。');
              } else {
                that.say('ai', (r && r.message) || '没认出来，拍清楚一点再试。');
              }
            });
          },
          fail: function () { that.say('ai', '照片上传失败，请重试'); }
        });
      }
    });
  },

  /* ---------- 第一段：预检，出整单确认层 ---------- */
  confirmDraft() {
    var that = this;
    var d = this.data.draft;
    if (!d) { toast('还没有可确认的草稿'); return; }
    if (d.miss.length) { toast('还缺 ' + d.miss.join(' · ') + '，补上再确认'); return; }
    if (this.data.confirming) return;
    this.setData({ confirming: true });
    req('POST', '/ai/confirm', { draftId: d.id }).then(function (r) {
      that.setData({ confirming: false });
      if (r && r.needConfirm) { that.openSheet(r); return; }
      if (r && r.success) { that.onCreated(r); return; }
      toast((r && r.message) || '确认失败');
    });
  },

  openSheet(r) {
    var bal = (r.balance && r.balance.hasWallet && Number(r.balance.available) > 0)
      ? { available: Number(r.balance.available), cash: money(r.balance.cash), bonus: money(r.balance.bonus) }
      : null;
    var pkgs = [];
    if (r.package) {
      pkgs = [{ id: r.package.id, name: r.package.name, price: money(r.package.price), saving: money(r.package.saving), on: true }];
    } else if (r.packageCandidates && r.packageCandidates.length > 1) {
      pkgs = r.packageCandidates.map(function (c) {
        return { id: c.id, name: c.name, price: money(c.price), saving: money(c.saving), on: false };
      });
    }
    var coupons = (r.coupons || []).map(function (c) {
      var ded = (c.deduct === null || c.deduct === undefined || c.deduct === '') ? null : Number(c.deduct);
      return {
        id: c.recordId,
        title: c.title || '优惠券',
        threshold: c.thresholdAmount ? ('满 ' + money(c.thresholdAmount)) : '',
        deduct: ded,
        deductText: ded === null ? '线下抵扣' : ('-¥' + ded.toFixed(2)),
        usable: ded !== null
      };
    });
    var declaredNum = Number(r.declaredAmount || 0);

    this.setData({
      sheet: {
        goodsTotal: money(r.goodsTotal),
        declared: money(r.declaredAmount),
        declaredNum: declaredNum,
        pkgHit: pkgs.length === 1 && pkgs[0].on,
        pkgs: pkgs,
        coupons: coupons,
        bal: bal,
        missing: (r.missing || []).map(function (m) {
          return (typeof m === 'string') ? m : (m.label || m.name || m.field || '有缺项');
        })
      },
      pickup: r.pickupMethod || 'STORE_PICKUP',
      addr: r.shippingAddress || '',
      pkgId: (pkgs.length === 1 && pkgs[0].on) ? pkgs[0].id : '',
      couponId: '',
      useBal: false,
      balAmt: '',
      payText: money(r.declaredAmount)
    });
  },

  closeSheet() {
    this.setData({ sheet: null });
  },

  // 实收 − 券 − 余额 = 待收；只做展示与上限夹取，真实金额后端再判
  recalc() {
    var s = this.data.sheet;
    if (!s) return 0;
    var declared = s.declaredNum;
    var cpn = 0;
    if (this.data.couponId) {
      for (var i = 0; i < s.coupons.length; i++) {
        if (String(s.coupons[i].id) === String(this.data.couponId)) {
          cpn = s.coupons[i].deduct || 0;
          break;
        }
      }
    }
    if (cpn > declared) cpn = declared;
    var avail = s.bal ? s.bal.available : 0;
    var maxBal = Math.max(0, Math.min(avail, declared - cpn));
    var bal = 0;
    if (this.data.useBal) {
      bal = Number(this.data.balAmt);
      if (isNaN(bal) || bal <= 0) bal = maxBal;   // 勾上先按可用额填满，店员可改小
      if (bal > maxBal) bal = maxBal;
    }
    var pay = declared - cpn - bal;
    if (pay < 0) pay = 0;
    this.setData({
      payText: money(pay),
      couponDeduct: cpn,
      balUse: bal
    });
    return pay;
  },

  pickCoupon(e) {
    var ds = e.currentTarget.dataset;
    var usable = ds.usable === true || ds.usable === 'true';
    if (ds.id && !usable) { toast('这张券要在收银台线下抵扣，系统算不准面额'); return; }
    this.setData({ couponId: String(ds.id || '') }, this.recalc);
  },

  noop() { /* 阻止穿透用 */ },

  pickPkg(e) {
    this.setData({ pkgId: e.currentTarget.dataset.id }, this.recalc);
  },

  toggleBal() {
    var u = !this.data.useBal;
    this.setData({ useBal: u, balAmt: u ? '' : '' }, this.recalc);
  },

  onBalAmt(e) {
    this.setData({ balAmt: e.detail.value }, this.recalc);
  },

  pickPickup(e) {
    this.setData({ pickup: e.currentTarget.dataset.k });
  },

  onAddr(e) {
    this.setData({ addr: e.detail.value });
  },

  /* ---------- 第二段：真建单 ---------- */
  finalConfirm() {
    var that = this;
    var s = this.data.sheet;
    if (!s || this.data.confirming) return;
    if (s.missing.length) { toast('还缺：' + s.missing.join(' · ')); return; }
    if ((this.data.pickup === 'AGENT_DELIVERY' || this.data.pickup === 'EXPRESS')
      && !(this.data.addr || '').trim()) {
      toast('代发货 / 快递必须填收货地址');
      return;
    }
    this.recalc();
    var bal = this.data.balUse || 0;
    this.setData({ confirming: true });
    req('POST', '/ai/confirm', {
      draftId: this.data.draft.id,
      finalConfirm: true,
      pickupMethod: this.data.pickup,
      shippingAddress: (this.data.addr || '').trim(),
      paymentMethod: bal > 0 ? 'BALANCE' : 'WECHAT',
      couponRecordId: this.data.couponId ? Number(this.data.couponId) : undefined,
      balanceAmount: bal > 0 ? bal : undefined,
      packageId: this.data.pkgId ? Number(this.data.pkgId) : undefined
    }).then(function (r) {
      that.setData({ confirming: false });
      if (r && r.needConfirm) { that.openSheet(r); return; }
      if (r && r.success) { that.closeSheet(); that.onCreated(r); return; }
      toast((r && r.message) || '开单失败');
    });
  },

  onCreated(r) {
    var no = r.orderNo || r.outTradeNo || '—';
    tt.showModal({
      title: '已开单',
      content: '订单号：' + no + '\n'
        + (r.alreadyPaid ? '该单已收款。' : (this.data.payText && this.data.payText !== '—'
          ? ('待收 ' + this.data.payText + '，请到收银台收款。')
          : '请到收银台收款。')),
      showCancel: false,
      confirmText: '好'
    });
    this.say('ai', '已开单：' + no);
    this.setData({ draft: null });
    this.loadLast();
  }
});
