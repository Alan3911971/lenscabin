/* ======================================================================
 * 屏3 售后 · 数据层（新增）
 * 设计稿的 DOM / class / onclick 一行未改（6 个真实售后类型 + 3 个处理方向
 * + 判定说明/金额双必填 + chkRf/doRefund 的拦截逻辑全部保留）。
 * 只做：填真实售后单、把「编造的售后单号」换成真实可得的标识、
 *      点确认走真实审核接口。
 * ====================================================================== */
(function () {
  'use strict';
  var F = AppFmt;
  if (!AppToken.get()) { location.href = 'login.html'; return; }

  var sc = document.getElementById('sc3');
  var box = document.getElementById('s3');
  var CUR = null;
  var PICKED_TYPE = null;     // 第一步选中的售后类型（after_sale_type）
  var PICKED_DIR = null;      // 第二步选中的处理方向（refund_type）
  var qid = new URLSearchParams(location.search).get('id');

  // 抓设计稿里的选中态
  var _pickType = pickType;
  pickType = function (el) {
    _pickType(el);
    PICKED_TYPE = stripEmoji(el.textContent);
  };
  var _pickVd = pickVd;
  pickVd = function (el) {
    _pickVd(el);
    PICKED_DIR = stripEmoji(el.textContent);
  };

  /* 库里真实枚举 → 中文（与 app.js 的 F.afterSale / F.refundType 同一份） */
  var TYPE_CN = {
    'ONLY_REFUND': '仅退款', 'RETURN_REFUND': '退货退款', 'REMAKE': '度数重配',
    'REPAIR': '镜框维修', 'LENS_CHANGE': '镜片更换', 'CARE': '售后保养'
  };
  var DIR_CN = { 'RETURN': '退货退款', 'EXCHANGE': '换货', 'REFUND': '仅退款' };
  var CN_TYPE = {}; Object.keys(TYPE_CN).forEach(function (k) { CN_TYPE[TYPE_CN[k]] = k; });
  var CN_DIR = {};  Object.keys(DIR_CN).forEach(function (k) { CN_DIR[DIR_CN[k]] = k; });

  function markVerdict(wrapId, cn) {
    var wrap = document.getElementById(wrapId);
    if (!wrap) return false;
    var hit = null;
    Array.prototype.forEach.call(wrap.querySelectorAll('.v'), function (v) {
      if (stripEmoji(v.textContent).indexOf(cn) === 0) hit = v;
    });
    if (!hit) return false;
    Array.prototype.forEach.call(wrap.children, function (c) { c.classList.remove('on'); });
    hit.classList.add('on');
    return true;
  }

  function paint(o) {
    CUR = o;
    // 标题与卡片：售后表**没有单号列**（只有退货运单号），只能显示「售后 #id + 关联订单号」
    var h1 = sc.querySelector('.topbar h1');
    if (h1) h1.textContent = '售后审核 · #' + o.id + (o.orderNo ? ' ' + o.orderNo : '');

    // 设计稿第一张之后的 .ocard 是「开箱验货」示例卡（含编造的破损照），
    // 库里没有开箱照字段，真实数据下必须删掉 —— 显示假照片比不显示更糟。
    var cards = box.querySelectorAll(':scope > .ocard');
    for (var i = 1; i < cards.length; i++) cards[i].remove();
    var card = cards[0];
    if (card) {
      var t = TYPE_CN[o.afterSaleType] || '常规售后';
      var d = DIR_CN[o.refundType] || '—';
      card.innerHTML =
        '<div class="oh"><div class="who">' +
          '<div class="nm">' + F.esc(F.dash(o.customerName)) +
            ' <span class="tag tg-ref">' + F.esc(t) + '</span></div>' +
          '<div class="ph">售后 #' + o.id +
            (o.orderNo ? ' · 订单 ' + F.esc(o.orderNo) : '') +
            ' · 申请 ' + F.ago(o.createdAt) + '</div>' +
        '</div>' +
        '<div class="amt" style="color:#dc2626">-' + F.esc(F.money0(o.refundAmount)) + '</div></div>' +
        '<div class="info">' +
          '<div class="r"><span>🔗</span><span>关联订单 <b>' +
            F.esc(o.orderNo ? o.orderNo : ('#' + (o.orderId || '—'))) + '</b></span></div>' +
          '<div class="r"><span>📋</span><span>售后类型：<b>' + F.esc(t) + '</b> · 方向 <b>' + F.esc(d) + '</b></span></div>' +
          '<div class="r"><span>💳</span><span>付款 ' + F.esc(F.dash(o.paymentMethod)) +
            (o.payNo ? ' · 支付单号 ' + F.esc(o.payNo) : ' · 支付单号 —') + '</span></div>' +
          '<div class="r"><span>🚚</span><span>退货方式：<b>' +
            (o.returnExpressNo ? '已寄回（' + F.esc(F.dash(o.returnExpressCompany)) + ' ' + F.esc(o.returnExpressNo) + '）'
                               : '未寄回') + '</b></span></div>' +
          '<div class="r"><span>📝</span><span>顾客原因：' +
            (o.reason ? F.esc(o.reason) : '<b style="color:#b45309">未填写</b>') + '</span></div>' +
        '</div>';
    }

    // 归位已选类型与方向（库里已有值就预选，不让店员重选一遍）
    PICKED_TYPE = TYPE_CN[o.afterSaleType] || null;
    PICKED_DIR = DIR_CN[o.refundType] || null;
    if (PICKED_TYPE) markVerdict('vdType', PICKED_TYPE);
    if (PICKED_DIR) markVerdict('vd', PICKED_DIR);

    // 金额预填库里已有值
    var amt = document.getElementById('rfamt3');
    if (amt && o.refundAmount !== null && o.refundAmount !== undefined) amt.value = F.money(o.refundAmount);
    // 库里 NULL 的 16 条 → 说明字段为空，不替店员编一个原因
    var rm = document.getElementById('rfrm3');
    if (rm && !rm.value.trim() && o.reason) rm.value = o.reason;

    // 逐项核对：库里没有核对字段 → 全部显「待人工核对」，不预填假结论
    var grp = box.querySelectorAll('.grp')[0];
    if (grp) {
      var steps = grp.querySelectorAll('.scan-step');
      var labels = ['镜片外观', '镜架是否退回', '度数是否与订单一致', '配件（镜盒/镜布/发票）'];
      Array.prototype.forEach.call(steps, function (s, i) {
        s.className = 'scan-step wait';
        s.querySelector('.ic').textContent = '⏳';
        s.querySelector('.q').textContent = '待查';
        var t2 = s.querySelector('.t');
        if (t2) t2.innerHTML = labels[i] + '<span style="font-size:11px;opacity:.8"> · 需人工核对</span>';
      });
      grp.querySelector('.gh .n').textContent = steps.length + ' 项';
    }

    if (typeof chkRf === 'function') chkRf();
    window.__READY = true;
  }

  /* ---------- 确认退款：接真实审核接口 ---------- */
  var _doRefund = doRefund;
  doRefund = function (i) {
    var go = document.getElementById('rfGo');
    if (!CUR) { toast(go, '⛔ 没有选中的售后单'); return; }
    var rm = document.getElementById('rfrm3');
    var amt = document.getElementById('rfamt3');
    if (!PICKED_TYPE) { toast(go, '⛔ 请先选「售后类型」（第一步）'); return; }
    if (!PICKED_DIR) { toast(go, '⛔ 请先选「处理方向」（第二步）'); return; }
    if (!rm.value.trim()) { toast(go, '⛔ 还差判定说明 —— 这段话会同步给顾客，写清楚能避免二次纠纷'); return; }
    if (!amt.value.trim() || isNaN(parseFloat(amt.value))) { toast(go, '⛔ 还差退款金额'); return; }

    go.disabled = true;
    go.textContent = '提交中…';
    AppApi.auditRefund({
      refundId: CUR.id,
      action: 'APPROVE',
      afterSaleType: CN_TYPE[PICKED_TYPE] || PICKED_TYPE,
      refundType: CN_DIR[PICKED_DIR] || PICKED_DIR,
      refundAmount: parseFloat(amt.value),
      reason: rm.value.trim()
    }).then(function (r) {
      go.disabled = false;
      if (r && r.success) {
        toast(go, '✅ 已提交退款，原路退回');
        setTimeout(function () { location.href = 'todo.html'; }, 1200);
      } else {
        go.textContent = '确认退款';
        toast(go, (r && r.message) || '提交失败');
      }
    }).catch(function () {
      go.disabled = false;
      go.textContent = '确认退款';
      toast(go, '请求异常，请重试');
    });
  };

  /* ---------- 列表入口：不带 id 时先列待审售后 ---------- */
  if (!qid) {
    // 标题栏先置中性文案（设计稿写死了"售后审核 · SH20261017001"，库里根本没有这个单号）
    var h1 = sc.querySelector('.topbar h1');
    if (h1) h1.textContent = '售后审核';
    // 先把设计稿的示例卡清掉（含编造的「赵先生 / SH20261017001 / 破损照」）
    box.querySelectorAll(':scope > .ocard').forEach(function (e) { e.remove(); });
    var listBox = document.createElement('div');
    AppApi.refunds({ status: 'SUBMITTED', size: 30 }).then(function (r) {
      if (!r.success || !r.list || !r.list.length) {
        listBox.innerHTML = '<div style="background:#fff;border:1px dashed #d4d4d8;border-radius:10px;' +
          'padding:22px 14px;text-align:center;color:#71717a;font-size:12px;line-height:1.7">' +
          '<div style="font-size:22px;margin-bottom:5px">📭</div>' +
          '<b style="color:#52525b">当前没有待审核的售后</b><br>' +
          '<span style="font-size:11px;color:#a1a1aa">顾客提交的售后会出现在这里</span></div>';
        box.insertBefore(listBox, box.firstChild);
        window.__READY = true;
        return;
      }
      var html = '<div class="grp"><div class="gh"><span class="dot" style="background:#dc2626"></span>' +
        '<span class="nm">待审核</span><span class="n">' + r.list.length + '</span></div>';
      r.list.forEach(function (x) {
        var t = TYPE_CN[x.afterSaleType] || '常规售后';
        html += '<div class="ocard" onclick="location.href=\'refunds.html?id=' + x.id + '\'">' +
          '<div class="oh"><div class="who"><div class="nm">' + F.esc(F.dash(x.customerName)) +
            ' <span class="tag tg-ref">' + F.esc(t) + '</span></div>' +
            '<div class="ph">' + F.esc(F.phone(x.customerPhone)) + ' · ' + F.ago(x.createdAt) + '</div></div>' +
            '<div class="amt" style="color:#dc2626">-' + F.esc(F.money0(x.refundAmount)) + '</div></div>' +
          '<div class="info"><div class="r"><span>❓</span><span>' +
            (x.reason ? F.esc(x.reason) : '顾客未填写原因') + '</span></div></div>' +
          '<div class="acts"><button class="b dan">审核这单 ›</button></div></div>';
      });
      html += '</div>';
      listBox.innerHTML = html;
      box.insertBefore(listBox, box.firstChild);
      window.__READY = true;
    });
    return;
  }

  AppApi.refunds({ size: 50 }).then(function (r) {
    if (!r.success) { toast(sc, r.message || '加载失败'); return; }
    var o = (r.list || []).filter(function (x) { return String(x.id) === String(qid); })[0];
    if (!o) { toast(sc, '售后单不存在或已被处理'); return; }
    paint(o);
  });
})();
