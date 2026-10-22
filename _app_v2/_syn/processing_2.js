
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
  /* 2026-10-21：加工卡的「开工 / 完成 / 分配 / 详情」是渲染出来的内联 onclick，
     函数在本 IIFE 内 → 挂 window，否则点了完全没反应 */
  window.advance = advance;
  window.assignDlg = assignDlg;
  window.openDetail = openDetail;
  var F = AppFmt;
  if (!AppToken.get()) { AppGo('login.html'); return; }

  var sc = document.getElementById('sc1');
  var box = sc.querySelector('.scroll');
  var CUR = null;                 // 当前选中订单
  /* 2026-10-22：补录处方要按 id 回查这一单（预填已有度数、显示顾客名），
     加工台列表是本地按 filter 过滤的，把服务端返回的全量留一份。 */
  var ROWS = [];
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
    /* ★ 2026-10-22 修：map 顺序原来与 HTML 标记顺序相反（首项是处方待确认），
       导致「高亮」和「点到的筛选值」都错位。这里按标记顺序一一对应：
       待开工 / 加工中 / 质检 / 待交付 / 处方待确认 */
    var map = ['PENDING', 'PROCESSING', 'QC', 'READY', 'PRESCRIPTION_PENDING'];
    var names = ['待开工', '加工中', '质检', '待交付', '处方待确认'];
    for (var i = 0; i < chips.length && i < 5; i++) {
      var v = dist[map[i]];
      chips[i].innerHTML = names[i] + ' <span class="c">' +
        (v === null || v === undefined ? '—' : v) + '</span>';
      chips[i].classList.toggle('on', filter === map[i]);
      chips[i].style.cursor = 'pointer';
      chips[i].setAttribute('data-f', map[i]);
      chips[i].onclick = function () { filter = this.getAttribute('data-f'); load(); };
    }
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
      /* ★ 2026-10-22 修：后端 /processing 只认 processingStatus，传 status 会被忽略 →
         以前无论点哪个筛选条，列表都是全量 61 条。这里一次取全量（60），
         用 counts 画筛选条、本地按 filter 过滤列表，切换筛选不再打服务端。 */
      AppApi.processing({ size: 60 }),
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
      var allRows = r.list || [];
      ROWS = allRows;
      var list = allRows.filter(function (o) {
        return String(o.processingStatus || '') === filter;
      });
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

  /* ---------- 分配加工人 ----------
     ★ 2026-10-21：原来用 window.prompt，WebView 壳没有 WebChromeClient → 真机上弹不出来，
       点「分配」完全没反应（浏览器里正常）。改成站内输入弹层。 */
  function assignDlg(id) {
    AppApi.staff().then(function (r) {
      var names = (r && r.success && r.list)
        ? r.list.map(function (x) { return x.realName || x.username; })
        : [];
      AppPrompt({
        title: '分配加工人',
        message: names.length
          ? '本店在岗：' + names.join(' / ')
          : '本店还没有可分配的员工 —— 需要先在后台加员工并设为在岗',
        placeholder: '加工师傅姓名'
      }).then(function (v) {
        if (!v || !v.trim()) return;
        AppApi.assignProcessor({ orderId: id, processorName: v.trim() }).then(function (res) {
          if (res.success) { toast(sc, '已分配给 ' + v.trim()); load(); }
          else toast(sc, res.message || '分配失败');
        });
      });
    });
  }

  /* ---------- 推进加工状态 ---------- */
  // ★ 2026-10-21 修：原实现里两个前置校验只 toast 不 return，
  //   拦完仍会继续往下走 doAdvance —— 用户看到「⛔ 先分配加工人再开工」的同时，
  //   状态其实已经被推进了。改为口径统一的拦截：
  //   拿不到该单信息 → 直接拦（不猜）；加工人为空 / 处方为空 → 拦。
  function advance(id, to) {
    if (to !== 'PROCESSING') { doAdvance(id, to); return; }
    AppApi.processing({ status: 'PROCESSING', size: 60 }).then(function (r) {
      var o = (r.list || []).filter(function (x) { return String(x.id) === String(id); })[0];
      if (!o) { toast(sc, '⛔ 没查到这一单，无法开工（可能状态已变，下拉刷新）'); return; }
      if (!o.processorName) { toast(sc, '⛔ 先分配加工人再开工'); return; }
      if (o.leftSph === null && o.rightSph === null) {
        toast(sc, '⛔ 处方未录入，不能开工 —— 先补录或拍验光单'); return;
      }
      doAdvance(id, to);
    });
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

  /* ---------- 处方：补录 / 核对 ----------
     ★ 2026-10-22 修「点了完全没反应」（两轮）：
       第一轮：原来 openDetail 只把单子赋给 CUR 就结束 —— 渲染回调 window.__PROC_DETAIL
       在整个文件里**只被读取、从没被赋值过**，点「补录处方 / 核对处方」永远什么都不发生。
       第二轮：临时改成跳 orders.html 详情（有反应了），但**补录不了** ——
       整个 App 根本没有一处能把验光度数写回订单，处方空的单子因此永远推进不到「待开工」
       （advance() 会先拦「处方未录入，不能开工」）。这才是店员真正卡住的地方。
       现在：站内表单直接调 POST /merchant/api/app/orders/{id}/prescription 落库，
       后端口径 PRESCRIPTION_PENDING → PENDING，保存完列表就地刷新。

     ★ 不用 window.prompt：WebView 没设 WebChromeClient 时 prompt 直接返回 null（真机死按钮），
       所以自己画弹层，样式与 AppPrompt 一致。 */
  function hasRx(o) {
    return !!(o && (o.leftSph !== null && o.leftSph !== undefined
                 || o.rightSph !== null && o.rightSph !== undefined));
  }

  function rxDlg(id) {
    var o = null;
    for (var i = 0; i < ROWS.length; i++) {
      if (String(ROWS[i].id) === String(id)) { o = ROWS[i]; break; }
    }

    var old = document.getElementById('_rxDlg');
    if (old && old.parentNode) old.parentNode.removeChild(old);

    var mask = document.createElement('div');
    mask.id = '_rxDlg';
    mask.style.cssText = 'position:fixed;inset:0;z-index:320;background:rgba(17,20,28,.45);' +
      'display:flex;align-items:center;justify-content:center;padding:14px;' +
      'font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,"PingFang SC","Microsoft YaHei",sans-serif';

    function cell(lab, rid, lid, ph, valR, valL) {
      return '<div style="display:flex;align-items:center;gap:6px;margin-bottom:8px">' +
        '<div style="width:70px;flex-shrink:0;font-size:11.5px;color:#6d7480;line-height:1.2">' + lab + '</div>' +
        '<input id="_rx_' + rid + '" inputmode="decimal" value="' + F.esc(valR) + '" placeholder="' + ph + '" ' +
          'style="flex:1;min-width:0;height:38px;border:1px solid #e8e9ee;border-radius:9px;' +
          'padding:0 8px;font-size:13px;color:#14161a;outline:0;background:#fff">' +
        '<input id="_rx_' + lid + '" inputmode="decimal" value="' + F.esc(valL) + '" placeholder="' + ph + '" ' +
          'style="flex:1;min-width:0;height:38px;border:1px solid #e8e9ee;border-radius:9px;' +
          'padding:0 8px;font-size:13px;color:#14161a;outline:0;background:#fff">' +
      '</div>';
    }

    function v(o2, k) {
      var x = o2 ? o2[k] : null;
      return (x === null || x === undefined) ? '' : String(x);
    }

    var isEdit = hasRx(o);
    mask.innerHTML =
      '<div style="width:100%;max-width:340px;background:#fff;border-radius:16px;padding:15px;' +
        'box-shadow:0 18px 40px rgba(17,20,28,.22);max-height:88vh;overflow-y:auto">' +
        '<div style="font-size:16px;font-weight:700;color:#14161a;margin-bottom:3px">' +
          (isEdit ? '核对处方' : '补录处方') + '</div>' +
        '<div style="font-size:11.5px;color:#8b909a;margin-bottom:11px">' +
          F.esc(o ? (F.dash(o.consumerName) + ' · ' + F.dash(o.orderNo)) : '订单 #' + id) + '</div>' +
        '<div style="display:flex;gap:6px;margin-bottom:9px">' +
          '<div style="flex:1"></div>' +
          '<div style="flex:1;min-width:0;text-align:center;font-size:11px;color:#3056d3;font-weight:600">右眼 OD</div>' +
          '<div style="flex:1;min-width:0;text-align:center;font-size:11px;color:#3056d3;font-weight:600">左眼 OS</div>' +
        '</div>' +
        cell('球镜 SPH', 'rSph', 'lSph', '-3.25', v(o, 'rightSph'), v(o, 'leftSph')) +
        cell('散光 CYL', 'rCyl', 'lCyl', '-0.75', v(o, 'rightCyl'), v(o, 'leftCyl')) +
        cell('轴位 AXIS', 'rAxis', 'lAxis', '180', v(o, 'rightAxis'), v(o, 'leftAxis')) +
        cell('瞳距 PD', 'rPd', 'lPd', '31', v(o, 'rightPd'), v(o, 'leftPd')) +
        '<div style="font-size:11px;line-height:1.6;color:#8b909a;margin:8px 0 12px">' +
          '留空 = 该字段没数据（不会填 0 冒充）。存盘后「处方待确认」自动转「待开工」；' +
          '已开工/已交付的单只改度数，不回退状态。</div>' +
        '<div style="display:flex;gap:9px">' +
          '<button id="_rxCancel" style="flex:1;height:42px;border-radius:11px;border:1px solid #e8e9ee;' +
            'background:#fff;color:#14161a;font-size:14px;font-weight:600">取消</button>' +
          '<button id="_rxSave" style="flex:1;height:42px;border-radius:11px;border:0;' +
            'background:#3056d3;color:#fff;font-size:14px;font-weight:600">保存</button>' +
        '</div>' +
      '</div>';
    document.body.appendChild(mask);

    function close() { if (mask.parentNode) mask.parentNode.removeChild(mask); }
    function g(k) {
      var e = mask.querySelector('#_rx_' + k);
      return e ? String(e.value || '').trim() : '';
    }
    function numOk(s) { return s === '' || !isNaN(parseFloat(s)) && isFinite(Number(s)); }

    mask.querySelector('#_rxCancel').onclick = close;
    mask.addEventListener('click', function (e) { if (e.target === mask) close(); });

    mask.querySelector('#_rxSave').onclick = function () {
      var body = {
        rightSph: g('rSph'), leftSph: g('lSph'),
        rightCyl: g('rCyl'), leftCyl: g('lCyl'),
        rightAxis: g('rAxis'), leftAxis: g('lAxis'),
        rightPd: g('rPd'), leftPd: g('lPd')
      };
      // 前端只做"明显填错"的拦截，区间校验以后端为准（避免两边口径漂移）
      if (!numOk(body.rightSph) || !numOk(body.leftSph) || !numOk(body.rightCyl) ||
          !numOk(body.leftCyl) || !numOk(body.rightPd) || !numOk(body.leftPd)) {
        toast(sc, '度数要填数字（近视/远视用负号或正号，如 -3.25）');
        return;
      }
      if ((body.rightAxis !== '' && isNaN(parseInt(body.rightAxis, 10))) ||
          (body.leftAxis !== '' && isNaN(parseInt(body.leftAxis, 10)))) {
        toast(sc, '轴位要填 0~180 的整数');
        return;
      }
      if (body.rightSph === '' && body.leftSph === '') {
        toast(sc, '至少填一只眼的球镜（SPH）—— 没有度数不能开工');
        return;
      }
      var btn = this;
      btn.disabled = true;
      btn.textContent = '保存中…';
      AppApi.savePrescription(id, body).then(function (res) {
        close();
        if (res.success) {
          toast(sc, res.message || '处方已保存');
          load();
        } else {
          toast(sc, res.message || '保存失败');
        }
      });
    };
  }

  function openDetail(id) {
    rxDlg(id);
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

