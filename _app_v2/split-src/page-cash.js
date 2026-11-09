/**
 * 提现审核（s-cash）—— 第 2 批第 14 屏
 * 2026-11-09 接真数据，接口 MerchantFissionAppApiController
 *   GET  /merchant/api/app/fission/withdraws          列表
 *   GET  /merchant/api/app/fission/withdraws/{id}      详情（含可打款性自检）
 *   POST /merchant/api/app/fission/withdraws/{id}/pay    ★真发起微信商家转账
 *   POST /merchant/api/app/fission/withdraws/{id}/reject 驳回并退余额
 * 四个接口与 app-core.js 的 fissionWithdraws / fissionWithdraw / fissionPay /
 * fissionReject 早在 2026-10-18 就齐了 —— 本屏**零新增后端接口**。
 *
 * ═══════════════════════════════════════════════════════════════════════════
 * 这屏不是「又一个只读报表」，点下去是真的把钱转出去。四条铁律：
 *
 * ① **每次进屏无条件重拉**。待审列表不能缓存：店长在别的手机上已经打过款、
 *    或者会员刚撤了申请，拿旧列表点「通过并打款」就是重复放款。
 *    后端 pay 会挡状态非 PENDING，但前端不该把人送到那一步。
 *
 * ② **不按 role 字符串预判写权限**。AppRoleGuard 认
 *    {MANAGER, STORE_ADMIN, FACTORY_ADMIN, OWNER}，前端再存一份判定必然漂移，
 *    猜错会把真店长挡在打款之外。pay/reject 一律真发请求，由服务端 403 裁决；
 *    403 发生在打款之前，不会产生资金动作（规矩 316 的推论）。
 *
 * ③ **打款结果只显示服务端 message 原文**。后端明确区分
 *    SUCCESS「已打款成功」/ WAIT_USER_CONFIRM「等对方确认收款」/
 *    ACCEPTED·PROCESSING「已受理，以回调为准」。受理 ≠ 到账，
 *    前端绝不把任何 success:true 都渲染成「打款成功」。
 *
 * ④ **驳回原因必填且留痕**。后端 remark 空直接拒，原因会同步给会员；
 *    前端先拦一次，失败信息留在卡片里而不是一闪而过的 toast（钱的事要能回看）。
 *
 * 附：预览稿「已处理 最近 3 天」是假口径。后端列表本来就是全量按时间倒序，
 *     审核场景隐藏历史反而危险 ⇒ 改为「已处理（全部 N 笔）」，不假装只查 3 天。
 * ═══════════════════════════════════════════════════════════════════════════
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var S = {
    loading: false,
    err: false,
    list: [],
    pendingCount: null,
    pendingAmount: null,
    detail: {},       // id -> detail 返回（含 blockReason / payable / 自检）
    mode: {},         // id -> 'detail' | 'pay' | 'reject'
    draft: {},        // id -> { realName, remark }：重绘不丢输入
    busy: {},         // id -> true，防连点重复放款
    result: {},       // id -> { ok, text }
    flash: null,      // 操作成功后的页头留痕（刷新列表后仍可见）
    ruleOpen: true
  };

  function el(id) { return document.getElementById(id); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function num(v) { var n = Number(v); return isNaN(n) ? 0 : n; }
  function amt(v) { var m = F.money(v); return m === null ? '—' : m; }
  function msgOf(r, dft) { return (r && (r.message || r.error)) || dft; }
  function draft(id) {
    if (!S.draft[id]) S.draft[id] = { realName: '', remark: '' };
    return S.draft[id];
  }
  function isPending(w) { return w && w.status === 'PENDING'; }

  /* ---------- 拉取 ---------- */
  function load() {
    if (S.loading) return;
    S.loading = true;
    S.err = false;
    render();
    AppApi.fissionWithdraws({ status: 'ALL' }).then(function (r) {
      S.loading = false;
      if (!r || !r.success) {
        S.err = true;
        S.list = [];
        S.pendingCount = null;
        render();
        return;
      }
      S.list = r.list || [];
      S.pendingCount = r.pendingCount === undefined ? null : num(r.pendingCount);
      S.pendingAmount = r.pendingAmount;
      // 已处理掉的单不能再留在展开态/结果态里，否则下次进屏看到旧确认框
      var live = {};
      for (var i = 0; i < S.list.length; i++) if (isPending(S.list[i])) live[String(S.list[i].id)] = 1;
      for (var k in S.mode) if (!live[k]) delete S.mode[k];
      render();
    }).catch(function () {
      S.loading = false;
      S.err = true;
      render();
    });
  }

  /** 详情：打款确认区必须拿到服务端自检结果才能用 */
  function loadDetail(id, then) {
    if (S.detail[id]) { if (then) then(); return; }
    AppApi.fissionWithdraw(id).then(function (r) {
      if (r && r.success) S.detail[id] = r;
      else S.result[id] = { ok: false, text: msgOf(r, '详情没拉到') };
      render();
      if (then && r && r.success) then();
    }).catch(function () {
      S.result[id] = { ok: false, text: '详情没拉到，检查网络' };
      render();
    });
  }

  /* ---------- 小组件 ---------- */
  function loadingBlock(t) {
    return '<div class="block" style="padding:18px 14px;text-align:center;color:var(--sub);font-size:12px">' +
      esc(t) + '</div>';
  }
  function errBlock(t) {
    return '<div class="block" style="padding:16px 14px;text-align:center;color:var(--sub);font-size:12px">' +
      esc(t) + '<div class="inline-in" style="margin-top:10px">' +
      '<button data-cact="reload">重新加载</button></div></div>';
  }
  function resultRow(id) {
    var r = S.result[id];
    if (!r) return '';
    return '<div style="margin:8px 0 0;padding:8px 10px;border-radius:8px;font-size:11.5px;' +
      'line-height:1.5;background:' + (r.ok ? 'var(--jade-soft)' : 'var(--amber-soft)') +
      ';color:' + (r.ok ? 'var(--ink)' : '#6b4d10') + '">' + esc(r.text) +
      ' <button data-cact="dismiss" data-cid="' + esc(id) + '" ' +
      'style="border:0;background:none;padding:0 0 0 6px;color:inherit;' +
      'text-decoration:underline;font-size:11px">知道了</button></div>';
  }

  /* ---------- 页头 + 目录徽标 ---------- */
  function renderHead() {
    var box = el('cashHead');
    if (!box) return;
    var flash = '';
    if (S.flash) {
      // 失败/驳回/打款三种结果不能共用一句脚注：失败时说「以回调为准」会让人
      // 以为钱已经出去了；驳回成功说「打款结果」更是文不对题。
      var note = !S.flash.ok
        ? '这次没有产生资金动作，单据仍在待审；核对后可重试或驳回。'
        : (S.flash.kind === 'reject'
          ? '金额已退回会员余额；这条会落到「已处理」。'
          : '打款结果以微信回调为准；「已处理」里的状态才是最终状态。');
      flash = '<div style="margin-top:9px;padding:9px 10px;border-radius:8px;font-size:11.5px;' +
        'line-height:1.55;background:' + (S.flash.ok ? 'var(--jade-soft)' : 'var(--amber-soft)') +
        ';color:' + (S.flash.ok ? 'var(--ink)' : '#6b4d10') + '">' + esc(S.flash.text) +
        '<br><span style="font-size:10.5px;opacity:.75">' + note + '</span></div>';
    }
    if (S.err) { box.innerHTML = ''; return; }
    var n = S.pendingCount;
    box.innerHTML =
      '<div class="block" style="background:var(--ink);color:var(--paper);border-color:var(--ink)">' +
        '<div style="font-size:11.5px;color:rgba(244,241,233,.6)">本店会员提现 · 待你审核</div>' +
        '<div style="display:flex;align-items:baseline;gap:10px;margin:3px 0">' +
          '<div style="font-family:var(--mono);font-size:30px;font-weight:600">' +
            (n === null ? '—' : n +
              '<span style="font-size:13px;font-weight:400;margin-left:3px">笔</span>') +
            '</div>' +
          '<div style="font-family:var(--mono);font-size:12px;color:rgba(244,241,233,.72)">' +
            (S.pendingAmount === null || S.pendingAmount === undefined
              ? '' : '合计 ' + amt(S.pendingAmount)) + '</div>' +
        '</div>' +
        '<div style="font-size:10.5px;color:rgba(244,241,233,.62)">' +
          '钱是知遇会员的佣金 / 分红，不是门店结算款；打款真调微信商家转账</div>' +
      '</div>' + flash;
  }

  /** 目录「提现审核 · 2 笔待审」是预览稿写死的，接完真数据必须一起联动。
   *  #bzWd 由 page-bizhome.js 管（它也要拿 pendingCount 做待办条），这里不抢；
   *  带 data-suf 的是 s-fin 目录条目，只有本屏能填。 */
  function syncBadges() {
    var ns = document.querySelectorAll('.wdpend[data-suf]');
    var txt = S.err ? '—' : (S.pendingCount === null ? '—' : num(S.pendingCount) + ' 笔待审');
    for (var i = 0; i < ns.length; i++) {
      var suf = ns[i].getAttribute('data-suf') || '';
      ns[i].textContent = (txt === '—') ? '—' : txt + suf;
    }
  }

  /* ---------- 待审卡片 ---------- */
  function selfCheck(d, showReason) {
    if (!d) return '';
    var rows = [];
    rows.push(['收款 openid', d.hasOpenid ? '已绑定' : '缺失 · 发不出去', !!d.hasOpenid]);
    if (d.needRealName) {
      rows.push(['≥2,000 元实名', d.realName ? esc(d.realName) : '未填 · 微信会拒', !!d.realName]);
    }
    rows.push(['基础条件（openid / 状态）', d.payable ? '通过' : '未通过', !!d.payable]);
    var h = '<div style="margin-top:8px;padding:8px 10px;border-radius:8px;' +
      'background:var(--paper);font-size:11px;line-height:1.7">';
    for (var i = 0; i < rows.length; i++) {
      h += '<div style="display:flex;justify-content:space-between;gap:8px">' +
        '<span style="color:var(--sub)">' + rows[i][0] + '</span>' +
        '<span class="mono" style="color:' + (rows[i][2] ? 'var(--ink)' : '#b4461f') + '">' +
        rows[i][1] + '</span></div>';
    }
    if (showReason !== false && d.blockReason) {
      h += '<div style="margin-top:5px;color:#b4461f;font-size:10.5px;line-height:1.5">' +
        esc(d.blockReason) + '</div>';
    }
    return h + '</div>';
  }

  /** 详情四行（套餐 / 余额 / 累计 / 团队），不含自检 —— 打款确认区自己会渲染自检，
   *  两块都塞进去会让同一份自检在一张卡里出现两遍。 */
  function infoBlock(d) {
    if (!d) return '';
    var kv = [
      ['所属套餐', d.planTitle || '—'],
      ['会员当前余额', amt(d.memberBalance)],
      ['累计获得', amt(d.memberTotalEarned)],
      ['直接 / 团队', num(d.directCount) + ' / ' + num(d.teamCount) + ' 人']
    ];
    var h = '<div style="margin-top:8px;padding:8px 10px;border-radius:8px;' +
      'background:var(--paper);font-size:11px;line-height:1.7">';
    for (var i = 0; i < kv.length; i++) {
      h += '<div style="display:flex;justify-content:space-between;gap:8px">' +
        '<span style="color:var(--sub)">' + kv[i][0] + '</span>' +
        '<span class="mono">' + esc(kv[i][1]) + '</span></div>';
    }
    return h + '</div>';
  }

  /** 「查看详情」模式：四行详情 + 完整自检（含 blockReason 原文）。 */
  function detailBlock(d) {
    if (!d) return '';
    return infoBlock(d) + selfCheck(d, true);
  }

  function payBlock(w, d) {
    var id = String(w.id), dr = draft(id);
    /* ★ blockReason 有两种，不能一律禁用：
         · 无 openid / 状态非 PENDING ⇒ payable=false，硬阻断，按钮必须禁用；
         · 金额 ≥2,000 缺真实姓名 ⇒ 后端 payable 仍可能是 true（detail 的 payable
           只判 openid + 状态），pay 接口接受 body.realName 补齐 ⇒ **软阻断**，
           要显示姓名输入框让店长补，不能把大额单堵死在这屏（规矩 309 同源）。 */
    var hardBlocked = d && d.payable === false;
    var softName = !!(d && d.needRealName && !d.realName);
    var needName = softName;
    var h = '<div style="margin-top:9px;padding:10px;border-radius:8px;' +
      'border:1px solid #e6d6ac;background:var(--amber-soft)">' +
      '<div style="font-size:11.5px;font-weight:600;color:#6b4d10">' +
        '确认向该会员打款 ' + amt(w.amount) + '？</div>' +
      '<div style="font-size:10.5px;line-height:1.6;color:#6b4d10;margin:4px 0 7px">' +
        '这会真的发起微信商家转账，钱进会员微信零钱，需要对方在微信里确认收款；' +
        '<b>提交后不能撤销</b>。请核对金额与收款人。</div>';
    if (!d) {
      h += '<div style="font-size:10.5px;color:var(--sub)">正在读取打款前自检…</div>';
    } else {
      h += selfCheck(d, false);   // 原因已由下方输入框提示，不重复第三遍
      if (needName) {
        h += '<div style="margin-top:7px;font-size:10.5px;color:#6b4d10">' +
          '金额 ≥ 2,000 元，微信要求收款人真实姓名：</div>' +
          '<input data-cfield="realName" data-cid="' + esc(id) + '" placeholder="填收款人真实姓名" ' +
          'value="' + esc(dr.realName) + '" style="width:100%;margin-top:4px;padding:7px 9px;' +
          'border:1px solid var(--line);border-radius:7px;font-size:12px">';
      }
    }
    h += '<div class="ops" style="margin-top:9px">' +
      '<button class="btn w" data-cact="pay-do" data-cid="' + esc(id) + '"' +
        ((hardBlocked || !d || S.busy[id]) ? ' disabled' : '') + '>' +
        (S.busy[id] ? '提交中…' : '确认打款') + '</button>' +
      '<button class="btn ghost" data-cact="cancel" data-cid="' + esc(id) + '">取消</button>' +
      '</div></div>';
    return h;
  }

  function rejectBlock(w) {
    var id = String(w.id), dr = draft(id);
    return '<div style="margin-top:9px;padding:10px;border-radius:8px;' +
      'border:1px solid var(--line);background:var(--paper)">' +
      '<div style="font-size:11.5px;font-weight:600">驳回这笔 ' + amt(w.amount) + ' 的提现</div>' +
      '<div style="font-size:10.5px;line-height:1.6;color:var(--sub);margin:4px 0 6px">' +
        '金额原样退回会员余额，<b>原因会同步给会员</b>，不能空着。</div>' +
      '<textarea data-cfield="remark" data-cid="' + esc(id) + '" rows="2" ' +
      'placeholder="填驳回原因（会同步给顾客）" style="width:100%;padding:7px 9px;' +
      'border:1px solid var(--line);border-radius:7px;font-size:12px;resize:vertical">' +
      esc(dr.remark) + '</textarea>' +
      '<div class="ops" style="margin-top:8px">' +
      '<button class="btn w" data-cact="reject-do" data-cid="' + esc(id) + '"' +
        (S.busy[id] ? ' disabled' : '') + '>' +
        (S.busy[id] ? '提交中…' : '确认驳回') + '</button>' +
      '<button class="btn ghost" data-cact="cancel" data-cid="' + esc(id) + '">取消</button>' +
      '</div></div>';
  }

  function pendCard(w) {
    var id = String(w.id);
    var nm = w.realName || ('会员 #' + (w.userId === undefined ? '—' : w.userId));
    var meta = [];
    if (w.createdText) meta.push(w.createdText);
    if (w.payMethod) meta.push(w.payMethod);
    if (w.statusCn) meta.push(w.statusCn);
    var h = '<div class="mcard" style="background:var(--card);border:1px solid var(--line);' +
      'border-radius:var(--r-l);padding:12px 14px;margin-bottom:9px">' +
      '<div class="t1"><span class="tt">' + esc(nm) + '</span>' +
      '<span class="mono" style="font-size:16px;font-weight:600;color:var(--ink)">' +
      amt(w.amount) + '</span></div>' +
      '<div class="meta" style="margin-top:3px">' + esc(meta.join(' · ') || ('提现单 #' + id)) + '</div>';
    var mode = S.mode[id];
    if (mode === 'detail') h += detailBlock(S.detail[id]);
    // 打款确认区自带同一份自检，这里只补详情四行，不重复渲染
    if (mode === 'pay') h += infoBlock(S.detail[id]);
    if (mode === 'pay') h += payBlock(w, S.detail[id]);
    if (mode === 'reject') h += rejectBlock(w);
    h += resultRow(id);
    if (!mode || mode === 'detail') {
      h += '<div class="ops">' +
        '<button class="btn sm ghost" data-cact="detail" data-cid="' + esc(id) + '">' +
          (S.detail[id] ? '收起详情' : '查看详情 · 打款自检') + '</button>' +
        '<button class="btn sm" data-cact="pay-open" data-cid="' + esc(id) + '">通过并打款</button>' +
        '<button class="btn sm ghost" data-cact="reject-open" data-cid="' + esc(id) + '">驳回</button>' +
        '</div>';
    }
    return h + '</div>';
  }

  function doneRow(w) {
    var nm = w.realName || ('会员 #' + (w.userId === undefined ? '—' : w.userId));
    var sub = [];
    if (w.createdText) sub.push(w.createdText);
    // 驳回原因不重复写「原因：」前缀，省下的宽度留给内容本身；
    // 完整文本放 title，列表里被 ellipsis 截掉时仍可回看（手机上长按也有提示）。
    if (w.auditRemark) sub.push(w.auditRemark);
    if (w.transferStatus) sub.push(w.transferStatus);
    var meta = sub.join(' · ') || w.statusCn || '';
    return '<div class="lr" title="' + esc(meta) + '"><span class="nm" style="width:auto;min-width:46px">' +
      esc(nm) + '</span><span class="mid">' + esc(meta || '') +
      '</span><span class="amt">' + esc(w.statusCn || w.status || '') + ' ' +
      amt(w.amount) + '</span></div>';
  }

  /* ---------- 主渲染 ---------- */
  function render() {
    renderHead();
    syncBadges();
    var pend = el('cashPend'), done = el('cashDone');
    var np = el('cashPendN'), nd = el('cashDoneN');
    var pr = [], dr = [];
    for (var i = 0; i < S.list.length; i++) {
      if (isPending(S.list[i])) pr.push(S.list[i]); else dr.push(S.list[i]);
    }
    if (np) np.textContent = S.err ? '—' : (S.pendingCount === null ? '' : num(pr.length) + ' 笔');
    if (nd) nd.textContent = S.err ? '' : (S.loading && !S.list.length ? '—' : '全部 ' + num(dr.length) + ' 笔');

    if (S.err) {
      if (pend) pend.innerHTML = errBlock('提现列表没拉到，未显示任何待审单');
      if (done) done.innerHTML = '';
      return;
    }
    if (S.loading && !S.list.length) {
      if (pend) pend.innerHTML = loadingBlock('正在读取本店提现申请…');
      if (done) done.innerHTML = '';
      return;
    }
    if (!pr.length) {
      if (pend) pend.innerHTML = '<div class="block" style="padding:16px 14px;text-align:center;' +
        'color:var(--sub);font-size:12px">现在没有待审的提现申请' +
        '<br><span style="font-size:11px">会员在小程序发起提现后会自动出现在这里</span></div>';
    } else if (pend) {
      pend.innerHTML = pr.map(pendCard).join('');
    }
    if (done) {
      done.innerHTML = dr.length ? dr.map(doneRow).join('')
        : '<div class="lr"><span class="mid" style="text-align:center;width:100%">' +
          '本店还没有已处理的提现记录</span></div>';
    }
  }

  /* ---------- 动作 ---------- */
  function setMode(id, mode) {
    for (var k in S.mode) if (k !== id) delete S.mode[k];
    if (mode) S.mode[id] = mode; else delete S.mode[id];
    delete S.result[id];
    render();
  }

  function afterWrite(id, r, okDefault) {
    S.busy[id] = false;
    var ok = !!(r && r.success);
    // ★ 不自己拼「打款成功」：受理中 / 等用户确认收款 / 微信拒绝，全用服务端原文
    var text = ok ? msgOf(r, okDefault) : msgOf(r, okDefault + '失败');
    if (!ok && r && /403|权限|店长/.test(String(r.message || ''))) {
      text = '当前账号没有店长权限，不能' + (okDefault.indexOf('驳回') >= 0 ? '驳回' : '打款') +
        '（服务端已拒绝，未产生任何资金动作）';
    }
    S.flash = { ok: ok, text: text,
      kind: okDefault.indexOf('驳回') >= 0 ? 'reject' : 'pay' };
    if (ok) { delete S.mode[id]; delete S.result[id]; }
    else S.result[id] = { ok: false, text: text };
    render();
    if (ok) load();   // 成功后重拉：状态可能已从 PENDING 变成 PAID / 已驳回
    toast(text);
  }

  function doPay(id) {
    var w = null;
    for (var i = 0; i < S.list.length; i++) if (String(S.list[i].id) === id) w = S.list[i];
    if (!w || !isPending(w)) { toast('这笔提现状态已变化，请重新加载'); load(); return; }
    var d = S.detail[id];
    if (!d) { toast('自检结果还没拿到，请稍候'); return; }
    if (d.payable === false) { toast(d.blockReason || '这笔不满足打款条件'); return; }
    S.busy[id] = true;
    render();
    var body = {};
    if (d.needRealName && !d.realName) {
      var rn = String(draft(id).realName || '').trim();
      if (!rn) { S.busy[id] = false; toast('金额 ≥ 2,000 元，必须填收款人真实姓名'); render(); return; }
      body.realName = rn;
    }
    AppApi.fissionPay(id, body).then(function (r) {
      afterWrite(id, r, '打款已提交');
    }).catch(function () {
      afterWrite(id, { success: false, message: '打款请求没发出去，检查网络' }, '打款已提交');
    });
  }

  function doReject(id) {
    var remark = String(draft(id).remark || '').trim();
    if (!remark) { toast('请填驳回原因（会同步给顾客）'); return; }
    S.busy[id] = true;
    render();
    AppApi.fissionReject(id, remark).then(function (r) {
      if (r && r.success) delete S.draft[id];
      afterWrite(id, r, '已驳回');
    }).catch(function () {
      afterWrite(id, { success: false, message: '驳回请求没发出去，检查网络' }, '已驳回');
    });
  }

  /* ---------- 事件 ---------- */
  document.addEventListener('input', function (e) {
    var t = e.target;
    if (!t || !t.getAttribute) return;
    var f = t.getAttribute('data-cfield');
    if (!f) return;
    var id = t.getAttribute('data-cid');
    if (id) draft(id)[f] = t.value;
  });

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    // 预览稿 topbar 的「提现规则」是死按钮 → 切说明块
    var rule = t.closest('#s-cash [data-act="cash-rule"]');
    if (rule) {
      e.preventDefault();
      S.ruleOpen = !S.ruleOpen;
      var rb = el('cashRule');
      if (rb) rb.style.display = S.ruleOpen ? '' : 'none';
      return;
    }
    var a = t.closest('#s-cash [data-cact]');
    if (!a) return;
    e.preventDefault();
    var act = a.getAttribute('data-cact');
    var id = a.getAttribute('data-cid');
    if (act === 'reload') { S.flash = null; load(); return; }
    if (!id) return;
    if (act === 'dismiss') { delete S.result[id]; render(); return; }
    if (act === 'cancel') { setMode(id, null); return; }
    if (act === 'detail') { setMode(id, S.mode[id] === 'detail' ? null : 'detail'); loadDetail(id); return; }
    if (act === 'pay-open') {
      setMode(id, 'pay');
      loadDetail(id);   // 确认区必须先拿到服务端自检，不能跳过
      return;
    }
    if (act === 'reject-open') { setMode(id, 'reject'); render(); return; }
    if (act === 'pay-do') { doPay(id); return; }
    if (act === 'reject-do') { doReject(id); return; }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'cash') return;
    S.flash = null;
    S.mode = {};
    load();                      // 铁律①：进屏无条件重拉，不用缓存
  });

  // 深链直接落在 #s-cash 时，脚本加载完已经错过 screen:enter
  var scr = el('s-cash');
  if (scr && scr.classList && scr.classList.contains('on')) load();
})();
