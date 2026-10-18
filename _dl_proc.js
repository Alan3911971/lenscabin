/* ======================================================================
 * 加工台 · 数据层（新增）
 * 设计稿的 DOM / class / onclick 一行未改（含 .pc 卡片、.steps 四步进度条、
 * .assign 分配块、.src 商品开关来源标注、.bench 门店说明、okOut 外包校验）。
 * 只做：填真实加工队列、处方缺失如实标"轴位?"、分配/开工/外包走真实接口。
 *
 * 加工判据（不变）：商品列表里的「需要加工」勾选框，本店自己加工，无工厂推送。
 * ====================================================================== */
(function () {
  'use strict';
  var F = AppFmt;
  if (!AppToken.get()) { location.href = 'login.html'; return; }

  var sc = document.getElementById('sc1');
  var box = sc.querySelector('.scroll');
  var CUR = null;                 // 当前选中订单
  var qid = new URLSearchParams(location.search).get('id');
  var filter = 'PENDING';

  /* 加工状态枚举 → 库里真实取值（MerchantProcessingController.PROCESSING_STATUS_PROGRESS） */
  var STEPS = ['PRESCRIPTION_PENDING', 'PENDING', 'PROCESSING', 'QC', 'READY'];
  var STEP_CN = {
    'PRESCRIPTION_PENDING': '处方待确认', 'PENDING': '待开工', 'PROCESSING': '加工中',
    'QC': '质检', 'READY': '待交付'
  };
  /* 库里脏值：processing_status 混进了中文「已发货」2 条 */
  function stepOf(o) {
    var s = o.processingStatus;
    if (!s) return 'PENDING';
    return STEPS.indexOf(s) >= 0 ? s : 'OTHER';
  }

  /* 处方摘要：任一球镜为空就说"处方未录入"，轴位缺失单独标"轴位?" */
  function rxParts(o) {
    if (o.leftSph === null && o.rightSph === null) return null;
    var od = o.rightSph === null ? '<span class="miss">未录入</span>'
          : F.esc(F.rxEye(o.rightSph, o.rightCyl, o.rightAxis));
    var os = o.leftSph === null ? '<span class="miss">未录入</span>'
          : F.esc(F.rxEye(o.leftSph, o.leftCyl, o.leftAxis));
    var pd = (o.leftPd !== null && o.leftPd !== undefined) ? o.leftPd : o.rightPd;
    return { od: od, os: os, pd: pd === null || pd === undefined ? '—' : pd };
  }

  /* 四步进度条：按库里真实 processing_status 定位，不自己编 */
  function stepsHtml(cur) {
    var idx = STEPS.indexOf(cur);
    if (idx < 0) idx = 1;
    var names = ['开单<br>入队', '待开工', '加工中', '质检', '交付'];
    var html = '';
    for (var i = 0; i < 5; i++) {
      var cls = i === 0 ? 'done' : (i === idx ? 'now' : '');
      var d = i === 0 ? '✓' : String(i);
      var nm = i === 0 ? '开单<br>入队' : (STEP_CN[STEPS[i]] || names[i]);
      html += '<div class="s ' + cls + '"><div class="d">' + d + '</div><div class="t">' + nm + '</div></div>';
    }
    return html;
  }

  function card(o) {
    var el = document.createElement('div');
    el.className = 'pc';
    var st = stepOf(o);
    var tag = st === 'OTHER'
      ? '<span class="tag tg-err">状态异常</span>'
      : (o.processingStatus === 'PROCESSING' ? '<span class="tag tg-store">到店</span>' : '');
    var urgent = o.urgent ? ' <span class="tag tg-urgent">顾客在等</span>' : '';
    var rx = rxParts(o);
    var mine = o.processorName;

    // 注意：need_processing 勾选框在**商品表**（lc_merchant_product）上，订单表没有这两列。
    // 所以这里如实说明判定依据，不假装订单上带着这个标记。
    var src = '';
    if (o.frameName) {
      src += '<span class="lv lv-item">商品开关</span><b>' + F.esc(o.frameName) + '</b><br>';
    }
    if (o.lensName) {
      src += '<span class="lv lv-cat">镜片</span>' + F.esc(o.lensName) + ' · ' +
             '加工判定按商品表「需要加工」勾选框';
    }

    el.innerHTML =
      '<div class="ph"><div class="who"><div class="nm">' + F.esc(F.dash(o.consumerName)) +
        tag + urgent + '</div>' +
        '<div class="sub">' + F.ago(o.createdAt) + '下单 · ' +
          F.esc(F.dash(o.deliveryMode)) + ' · ' + F.esc(F.money0(o.actualPayAmount)) +
          (o.orderNo ? ' · ' + F.esc(o.orderNo) : '') + '</div></div></div>' +
      (src ? '<div class="src">' + src + '</div>' : '') +
      '<div class="assign"><div class="who2">' + (mine ? '👓' : '⏳') + '</div>' +
        '<div class="tx"><div class="t"' + (mine ? '' : ' style="color:#b45309"') + '>' +
          (mine ? F.esc(mine) + (o.outsourced ? '（外包）' : '（本店加工）')
                : '未分配加工人') + '</div>' +
          '<div class="d">' +
            (mine
              ? (o.processingStartAt ? '开工 ' + F.ago(o.processingStartAt) : '已分配') +
                (o.processWage ? ' · 工费 ' + F.esc(F.money(o.processWage)) + '/副' : '')
              : '已排队 ' + F.ago(o.createdAt)) +
          '</div></div>' +
        '<div class="chg" onclick="assignDlg(' + o.id + ')">' + (mine ? '换人' : '分配') + '</div></div>' +
      (rx
        ? '<div class="rx"><div class="t">处方（磨片依据）</div><div class="eyes">' +
            '<div class="eye"><div class="el">右眼 OD</div><div class="ev">' + rx.od + '</div></div>' +
            '<div class="eye"><div class="el">左眼 OS</div><div class="ev">' + rx.os + '</div></div>' +
          '</div><div class="pd">PD ' + rx.pd + 'mm' +
            (o.leftAxis === null && o.rightAxis === null ? ' · <b style="color:#64748b">轴位未录入（磨片依据不完整）</b>' : '') +
          '</div></div>'
        : '<div class="rx"><div class="t">处方</div>' +
          '<div class="ev" style="color:#b45309">处方未录入 —— <b>不能开工</b>，先补录或拍验光单</div></div>') +
      '<div class="steps">' + stepsHtml(st) + '</div>' +
      '<div class="acts">' +
        '<button class="b" onclick="openDetail(' + o.id + ')">' + (rx ? '核对处方' : '补录处方') + '</button>' +
        (mine && o.processingStatus === 'PROCESSING'
          ? '<button class="b pri" onclick="advance(' + o.id + ',\'QC\')">完成加工→质检</button>'
          : (mine
              ? '<button class="b pri" onclick="advance(' + o.id + ',\'PROCESSING\')">开始加工</button>'
              : '<button class="b pri" onclick="assignDlg(' + o.id + ')">分配加工人</button>')) +
      '</div>';
    return el;
  }

  /* 顶部 chips 数字同步真实分布 */
  function paintChips(dist) {
    var chips = sc.querySelectorAll('.chips .chip');
    var map = ['PRESCRIPTION_PENDING', 'PENDING', 'PROCESSING', 'QC', 'READY'];
    for (var i = 0; i < chips.length && i < 5; i++) {
      var v = dist[map[i]];
      chips[i].innerHTML = (map[i] === 'PRESCRIPTION_PENDING' ? '处方待确认' : STEP_CN[map[i]]) +
        ' <span class="c">' + (v === null || v === undefined ? '—' : v) + '</span>';
    }
    chips[0].classList.toggle('on', filter === 'PENDING');
    chips[1].classList.toggle('on', filter === 'PROCESSING');
    chips[2].classList.toggle('on', filter === 'QC');
    chips[3].classList.toggle('on', filter === 'READY');
    Array.prototype.forEach.call(chips, function (el, i) {
      el.setAttribute('data-f', map[i === 0 ? 1 : i]);
      el.onclick = function () { filter = this.getAttribute('data-f'); load(); };
    });
  }

  function paintBench(counts, staffCnt, outsourced) {
    var bench = sc.querySelector('.bench');
    if (!bench) return;
    var vs = bench.querySelectorAll('.cnt .v');
    if (vs[0]) vs[0].textContent = counts.PROCESSING === null || counts.PROCESSING === undefined ? '—' : counts.PROCESSING;
    if (vs[1]) vs[1].textContent = staffCnt === null || staffCnt === undefined ? '—' : staffCnt;
    if (vs[2]) vs[2].textContent = (outsourced === null || outsourced === undefined) ? '—' : outsourced;
  }

  function load() {
    Promise.all([
      AppApi.processing({ status: filter, size: 30 }),
      AppApi.staff()
    ]).then(function (res) {
      var r = res[0], st = res[1];
      if (!r.success) {
        var bench0 = sc.querySelector('.bench');
        var olds0 = [];
        var n0 = box.firstChild;
        while (n0) { var nx0 = n0.nextSibling; if (n0 !== bench0) olds0.push(n0); n0 = nx0; }
        olds0.forEach(function (e) { box.removeChild(e); });
        box.querySelectorAll('.pc').forEach(function (e) { e.remove(); });
        var e0 = document.createElement('div');
        e0.style.cssText = 'background:#fff;border:1px dashed #d4d4d8;border-radius:10px;' +
          'padding:22px 14px;text-align:center;color:#71717a;font-size:12px;line-height:1.7';
        e0.innerHTML = '<div style="font-size:22px;margin-bottom:5px">📡</div>' +
          '<b style="color:#52525b">加载失败</b><br>' +
          '<span style="font-size:11px;color:#a1a1aa">' + F.esc(r.message || '网络异常') + ' —— 下拉重试</span>';
        box.appendChild(e0);
        toast(sc, r.message || '加载失败');
        return;
      }
      var list = r.list || [];
      paintChips(r.counts || {});
      paintBench(r.counts || {}, (st && st.success && st.list) ? st.list.length : null, r.outsourcedCount);

      // 清掉设计稿假卡片，只留 .bench
      var bench = sc.querySelector('.bench');
      var olds = [];
      var n = box.firstChild;
      while (n) { var nx = n.nextSibling; if (n !== bench) olds.push(n); n = nx; }
      olds.forEach(function (e) { box.removeChild(e); });
      // 双保险：设计稿的三张 .pc 示例卡必须全部清掉
      box.querySelectorAll('.pc').forEach(function (e) { e.remove(); });

      if (!list.length) {
        var e = document.createElement('div');
        e.style.cssText = 'background:#fff;border:1px dashed #d4d4d8;border-radius:10px;' +
          'padding:22px 14px;text-align:center;color:#71717a;font-size:12px;line-height:1.7';
        e.innerHTML = '<div style="font-size:22px;margin-bottom:5px">📭</div>' +
          '<b style="color:#52525b">没有' + (STEP_CN[filter] || '该状态') + '的加工单</b><br>' +
          '<span style="font-size:11px;color:#a1a1aa">新开单会自动进入本店加工队列</span>';
        box.appendChild(e);
        window.__READY = true;
        return;
      }
      list.forEach(function (o) { box.appendChild(card(o)); });
      window.__READY = true;
    });
  }

  /* ---------- 分配加工人 ---------- */
  function assignDlg(id) {
    var names = [];
    AppApi.staff().then(function (r) {
      if (r.success && r.list) names = r.list.map(function (x) { return x.realName || x.username; });
      var opts = names.length ? names.join(' / ') : '（本店还没有可分配的员工）';
      var v = prompt('分配给哪位加工师傅？\n本店在岗：' + opts);
      if (!v) return;
      AppApi.assignProcessor({ orderId: id, processorName: v.trim() }).then(function (res) {
        if (res.success) { toast(sc, '已分配给 ' + v.trim()); load(); }
        else toast(sc, res.message || '分配失败');
      });
    });
  }

  /* ---------- 推进加工状态 ---------- */
  function advance(id, to) {
    if (to === 'PROCESSING') {
      // 开始加工前必须先有加工人，否则等于没人干活
      AppApi.processing({ status: 'PROCESSING', size: 60 }).then(function (r) {
        var o = (r.list || []).filter(function (x) { return String(x.id) === String(id); })[0];
        if (o && !o.processorName) { toast(sc, '⛔ 先分配加工人再开工'); return; }
        if (o && o.leftSph === null && o.rightSph === null) {
          toast(sc, '⛔ 处方未录入，不能开工 —— 先补录或拍验光单'); return;
        }
        doAdvance(id, to);
      });
    } else {
      doAdvance(id, to);
    }
  }
  function doAdvance(id, to) {
    AppApi.assignProcessor({ orderId: id, processingStatus: to }).then(function (r) {
      if (r.success) {
        toast(sc, '已更新为「' + (STEP_CN[to] || to) + '」'
          + (to === 'READY' ? '，订单已转待交付' : ''));
        load();
      } else toast(sc, r.message || '更新失败');
    });
  }

  /* ---------- 详情 / 外包（设计稿屏2、屏3 的入口） ---------- */
  function openDetail(id) {
    AppApi.processing({ status: 'PROCESSING', size: 60 }).then(function (r) {
      var o = (r.list || []).filter(function (x) { return String(x.id) === String(id); })[0];
      if (!o) { toast(sc, '这一单不在加工中列表里，可能状态已变'); return; }
      CUR = o;
      var d = window.__PROC_DETAIL;
      if (d) d(o);
    });
  }

  /* 保留设计稿的 okOut：它校验「外包方/单价/原因」三样必填，
     这里只在最后一步接真实接口（改动的只是"提交去哪"，不是校验逻辑）。 */
  var _okOut = okOut;
  okOut = function () {
    if (!CUR) { toast(sc, '没有选中的加工单'); return; }
    _okOut();
    var who = document.getElementById('who3');
    var cost = document.getElementById('cost3');
    var why = document.getElementById('why3');
    if (!who || !who.value.trim() || !cost.value.trim() || !why.value) return;
    AppApi.outsource({
      orderId: CUR.id,
      outsourced: true,
      outsourcedTo: who.value.trim(),
      outsourceCost: cost.value.trim(),
      outsourceReason: why.options[why.selectedIndex] ? why.options[why.selectedIndex].text : ''
    }).then(function (r) {
      if (r.success) toast(sc, '已标记为外包，记得登记寄出并跟踪');
      else toast(sc, r.message || '提交失败');
    });
  };

  load();
})();
