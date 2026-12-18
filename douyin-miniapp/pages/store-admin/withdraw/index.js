// pages/store-admin/withdraw/index.js  知遇会员提现打款（照 storeapp/fission.html）
// 口径照 App：待打款金额取 pendingAmount，列表按 chips 状态筛；
// 打款前先读详情，没有 openid 直接拦住，金额 ≥2000 要真实姓名，全程二次确认。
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
  if (v === null || v === undefined || v === '') return '—';
  var n = Number(v);
  if (isNaN(n)) return '—';
  return '¥' + n.toFixed(2);
}

function toast(t) {
  tt.showToast({ title: t, icon: 'none', duration: 2600 });
}

Page({
  data: {
    chips: [
      { k: 'PENDING', t: '待打款', n: '' },
      { k: 'PAID', t: '已打款', n: '' },
      { k: 'REJECTED', t: '已驳回', n: '' },
      { k: 'ALL', t: '全部', n: '' }
    ],
    cur: 'PENDING',
    sumAmt: '¥0.00',
    sumCnt: 0,
    list: [],
    loading: true,
    err: '',
    detailId: 0,
    detail: null
  },

  onLoad() {
    if (!tk()) { toLogin(); return; }
    this.load();
  },

  onPullDownRefresh() {
    var that = this;
    this.load(function () { tt.stopPullDownRefresh(); });
  },

  load(done) {
    var that = this;
    this.setData({ loading: true, err: '', detailId: 0, detail: null });
    req('GET', '/fission/withdraws?status=' + this.data.cur).then(function (r) {
      if (r.success === false) {
        that.setData({ loading: false, list: [], err: r.message || '加载失败' });
        if (typeof done === 'function') done();
        return;
      }
      var raw = r.list || [];
      var list = raw.map(function (w) {
        var st = w.status || '';
        var tone = st === 'PENDING' ? 'p' : (st === 'PAID' ? 'g' : 'r');
        // 提示块：把「为什么点不动 / 打款到哪一步」写在卡里，不让店长白点
        var blk = null;
        if (st === 'PENDING' && w.transferStatus == null) {
          blk = {
            tone: 'info',
            txt: '点「打款」会调微信商家转账，'
              + (w.needRealName ? '金额≥2000元需填收款人真实姓名；' : '')
              + '转账由对方在微信确认收款'
          };
        } else if (st === 'PAID' && w.transferStatus) {
          blk = { tone: 'ok', txt: '已打款' + (w.outBillNo ? '，商户单号 ' + w.outBillNo : '') };
        } else if (st === 'REJECTED') {
          blk = { tone: 'err', txt: '已驳回' + (w.auditRemark ? '：' + w.auditRemark : '') };
        }
        return {
          id: w.id,
          name: w.realName || ('会员#' + w.userId),
          statusCn: w.statusCn || '—',
          tone: tone,
          amt: money(w.amount),
          fee: (w.feeAmount && Number(w.feeAmount) > 0) ? ('手续费 ' + money(w.feeAmount)) : '无手续费',
          meta: (w.payMethod || '—') + ' · ' + (w.createdText || '—'),
          member: '会员 #' + w.userId + ' · 计划 #' + w.planId,
          payAccount: w.payAccount || '',
          blk: blk,
          transferErr: w.transferErr || '',
          canPay: st === 'PENDING'
        };
      });

      that.setData({
        loading: false,
        list: list,
        sumAmt: money(r.pendingAmount),
        sumCnt: r.pendingCount || 0,
        'chips[0].n': (r.pendingCount === null || r.pendingCount === undefined) ? '' : r.pendingCount
      });
      if (typeof done === 'function') done();
    });
  },

  onChip(e) {
    var k = e.currentTarget.dataset.k;
    if (k === this.data.cur) return;
    this.setData({ cur: k });
    this.load();
  },

  onRefresh() {
    var that = this;
    this.load(function () { toast('已刷新'); });
  },

  /* ---------- 打款 ---------- */
  doPay(e) {
    var that = this;
    var id = e.currentTarget.dataset.id;
    req('GET', '/fission/withdraws/' + id).then(function (d) {
      if (!d.success) { toast(d.message || '读详情失败'); return; }
      if (d.hasOpenid === false) {
        toast('⛔ ' + (d.blockReason || '该用户没有小程序 openid，无法转账'));
        return;
      }
      var needName = !!d.needRealName;
      var askName = function (realName) {
        tt.showModal({
          title: '确认打款',
          content: '给会员#' + d.userId + ' 打款 ' + money(d.amount) + '\n这笔钱会从微信商户账户转出。',
          confirmText: '确认打款',
          confirmColor: '#d92d20',
          success: function (r) {
            if (!r.confirm) return;
            tt.showLoading({ title: '提交中', mask: true });
            req('POST', '/fission/withdraws/' + id + '/pay', needName ? { realName: realName } : {}).then(function (res) {
              tt.hideLoading();
              // 受理不等于到账，原样回显后端文案
              toast(res.message || (res.success ? '已提交' : '打款失败'));
              if (res.success) that.load();
            });
          }
        });
      };

      if (!needName) { askName(''); return; }

      tt.showModal({
        title: '需要收款人真实姓名',
        content: '这笔金额 ≥ 2000 元，微信要求传收款人真实姓名才能转账。当前登记：' + (d.realName || '未填'),
        editable: true,
        placeholderText: '真实姓名',
        success: function (r) {
          if (!r.confirm) return;
          var v = (r.content || '').trim();
          if (!v) { toast('⛔ 金额 ≥ 2000 元必须填收款人真实姓名'); return; }
          askName(v);
        }
      });
    });
  },

  /* ---------- 驳回 ---------- */
  doReject(e) {
    var that = this;
    var id = e.currentTarget.dataset.id;
    tt.showModal({
      title: '驳回提现',
      content: '驳回原因会同步给顾客，不填顾客不知道钱为什么没到',
      editable: true,
      placeholderText: '例如：收款账号与实名不一致',
      success: function (r) {
        if (!r.confirm) return;
        var v = (r.content || '').trim();
        if (!v) { toast('⛔ 请填驳回原因'); return; }
        tt.showLoading({ title: '提交中', mask: true });
        req('POST', '/fission/withdraws/' + id + '/reject', { remark: v }).then(function (res) {
          tt.hideLoading();
          toast(res.message || (res.success ? '已驳回' : '驳回失败'));
          if (res.success) that.load();
        });
      }
    });
  },

  /* ---------- 详情：点一次展开，再点收起 ---------- */
  doDetail(e) {
    var that = this;
    var id = e.currentTarget.dataset.id;
    if (this.data.detailId === id) { this.setData({ detailId: 0, detail: null }); return; }
    req('GET', '/fission/withdraws/' + id).then(function (d) {
      if (!d.success) { toast(d.message || '读详情失败'); return; }
      var rows = [
        ['提现单', '#' + d.id],
        ['会员', '#' + d.userId],
        ['套餐', (d.planTitle || '—') + (d.planPrice ? ('（' + money(d.planPrice) + '）') : '')],
        ['提现金额', money(d.amount)],
        ['手续费', d.feeAmount ? money(d.feeAmount) : '—'],
        ['状态', d.statusCn || '—'],
        ['收款方式', d.payMethod || '—'],
        ['收款账号', d.payAccount || '—'],
        ['真实姓名', d.realName || '—'],
        ['会员余额', d.memberBalance === null || d.memberBalance === undefined ? '—' : money(d.memberBalance)],
        ['累计收益', d.memberTotalEarned === null || d.memberTotalEarned === undefined ? '—' : money(d.memberTotalEarned)],
        ['直推/团队', (d.directCount === null || d.directCount === undefined ? '—' : d.directCount) + ' / ' + (d.teamCount === null || d.teamCount === undefined ? '—' : d.teamCount)],
        ['申请时间', d.createdText || '—'],
        ['打款时间', d.paidAt || '—'],
        ['商户单号', d.outBillNo || '—'],
        ['微信单号', d.transferBillNo || '—'],
        ['转账状态', d.transferStatus || '—'],
        ['驳回原因', d.auditRemark || '—']
      ].map(function (x) { return { k: x[0], v: String(x[1]) }; });
      that.setData({ detailId: id, detail: { id: id, rows: rows } });
    });
  }
});
