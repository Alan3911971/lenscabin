/* split-src/page-aierp.js —— 单据文本解析（s-aierp）接真实 App 接口
 * 2026-11-09 第 2 批最后 3 屏之一。
 *
 * 数据源：
 *   读  GET  /merchant/api/app/products                   手选商品用（未匹配行要人工兜）
 *   解析 POST /merchant/api/app/inventory/ai-parse        {docType:'IN'|'OUT'|'PD', text}
 *        成功 {success:true, rows:[{productId,name,barcode,qty,matched,reason}],
 *              matchedCount, unmatchedCount, message}
 *   落库 复用 page-erpnew.js 的 window.AppErpDoc.submit()（同一条落库路径）：
 *        IN  → POST /merchant/api/app/inventory/inbound
 *        OUT → POST /merchant/api/app/inventory/outbound
 *        PD  → POST /merchant/api/app/stocktake
 *
 * ===================================================================
 * ★ 这是**确定性文本解析**；页面只处理文字，不处理图片、视频或音频。
 *   如实标注「粘贴单据文字 → 结构化草稿」「文本解析，非 OCR / 非大模型」。
 *   预览稿的三个采集入口（aipCam 拍照 / aipCamV 视频 / aipAlbum 相册）是演示件：
 *   生成器已把它们从 HTML 移除，本屏再给一个明确置灰的「端上识别未接入」提示，
 *   绝不留「可点但点了没反应」的假按钮。
 *
 * ★ 未匹配行 matched=false 且带 reason → 标「待核对」，允许手选商品或删除；
 *   **数量以人工确认为准**：解析出来的 qty 只是草稿值，每行都能改。
 *
 * ★ 服务端 message 一律原样回显（解析失败、建单失败、403 限权都算），
 *   不改写、不吞掉、不按 role 字符串预判权限。
 * ===================================================================
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var SIZE = 200;
  var DOC = { in: 'IN', out: 'OUT', pd: 'PD' };
  var TABS = ['in', 'out', 'pd'];
  var DOC_CN = { in: '入库单', out: '出库单', pd: '盘点单' };

  var S = {
    tab: 'in',                        // 小写页签，docType = DOC[tab]
    text: '',                         // 粘贴的原始文字（重绘不丢）
    rows: [],                         // 草稿行 {pid,name,barcode,qty,unitPrice,matched,reason,manual}
    parseInfo: null,                  // {matchedCount, unmatchedCount, message}
    parsed: false,
    products: [],
    prodState: 'idle',
    prodMsg: '',
    form: {
      supplierName: '', outboundType: '', relatedOrderNo: '',
      stocktakeType: 'RANDOM', remark: ''
    },
    busy: false,
    parseBusy: false,
    result: null,                     // 建单结果 {ok,text,orderNo,status}
    patched: false
  };

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }
  function docType() { return DOC[S.tab] || 'IN'; }
  function msgOf(r, dft) { return (r && (r.message || r.error)) || dft; }
  function num(v, dft) {
    var n = Number(v);
    return (isNaN(n) || !isFinite(n)) ? dft : n;
  }

  /* 同一落库路径：优先复用 page-erpnew.js 导出的分派器。
     只有它没加载（单独引本文件的场景）才用同一组 App 接口兜底，绝不变成死屏。 */
  function submitDoc(dt, body) {
    if (window.AppErpDoc && typeof window.AppErpDoc.submit === 'function') {
      return window.AppErpDoc.submit(dt, body);
    }
    if (dt === 'IN') return AppApi.createInbound(body);
    if (dt === 'OUT') return AppApi.createOutbound(body);
    return AppApi.createStocktake(body);
  }

  /* ---------- 首屏静态件改造（幂等） ---------- */
  function patchShell() {
    if (S.patched) return;
    var scr = el('s-aierp');
    if (!scr) return;

    var bar = scr.querySelector('.dgbar');
    if (bar && bar.parentNode) bar.parentNode.removeChild(bar);

    // 标题「AI 录入」名不副实 → 改成如实的能力名
    var h1 = scr.querySelector('.topbar h1');
    if (h1) h1.textContent = '单据文本解析';
    var docTag = el('aipDoc');
    if (docTag) docTag.textContent = '文本解析';

    // 进销存列表（s-erp）里那条「AI 录入 · 语音 / 摄像头」是本屏唯一入口，
    // 预览稿的自我描述是假能力，一并改掉（不动 DOM 结构，只改两行文字）。
    var aiBar = document.querySelector('#s-erp .ai-bar');
    if (aiBar) {
      var b = aiBar.querySelector('.tx b');
      var sm = aiBar.querySelector('.tx small');
      if (b) b.textContent = '粘贴单据文字 → 结构化草稿';
      if (sm) sm.textContent = '文本解析，非 OCR / 非大模型；端上识别未接入';
    }

    var note = el('aipNote');
    if (note) {
      note.innerHTML =
        '<div class="hh"><b>粘贴单据文字 → 结构化草稿</b>' +
        '<span class="tag jade"><i></i>已接 App</span></div>' +
        '<p><b>文本解析，非 OCR / 非大模型</b>：把单据上的商品名 / 条码 / 货号与数量按行粘进输入框，' +
        '<code>POST /merchant/api/app/inventory/ai-parse</code> 做确定性文本解析并与本店商品匹配；' +
        '本屏只处理文字，不处理图片、视频或音频。<br>' +
        '服务端返回 <code>matched=false</code> 的行会标「待核对」并带 reason，' +
        '你可以手选商品或删掉；<b>数量以人工确认为准</b>，解析出来的数不直接当实数。<br>' +
        '确认后与「手动建单」<b>走同一条落库路径</b>：入库单仍是 PENDING、' +
        '出库绑单据仍由服务端强校验、盘点只建 DRAFT 不改账面数。<br>' +
        '<b>拍照 / 视频 / 相册：端上识别未接入</b>，三个采集入口已从页面移除，' +
        '这里不留点了没反应的假按钮。所有提交结果按服务端 message 原文回显。</p>';
    }
    S.patched = true;
  }

  /* ---------- 商品列表（未匹配行手选用） ---------- */
  function loadProducts() {
    if (S.prodState === 'loading') return;
    S.prodState = 'loading';
    S.prodMsg = '';
    render();
    AppApi.products('', SIZE).then(function (r) {
      if (!r || !r.success) {
        S.prodState = 'err';
        S.prodMsg = msgOf(r, '商品列表没拉到，未匹配行无法手选');
        render();
        return;
      }
      var all = (r.frames || []).concat(r.lenses || []);
      if (!r.frames && !r.lenses && r.list) all = r.list;
      var seen = {}, list = [];
      for (var i = 0; i < all.length; i++) {
        var p = all[i];
        if (!p || p.id === undefined || p.id === null) continue;
        var id = String(p.id);
        if (seen[id]) continue;
        seen[id] = 1;
        list.push({ id: p.id, name: p.name || ('商品#' + id), code: p.barcode || p.productNo || '' });
      }
      S.products = list;
      S.prodState = 'ok';
      S.prodMsg = (all.length >= SIZE)
        ? '本次取回 ' + all.length + ' 条，可能已被截断；手选时请核对名称'
        : '';
      render();
    }).catch(function (e) {
      S.prodState = 'err';
      S.prodMsg = '网络异常：' + ((e && e.message) || '未知错误');
      render();
    });
  }

  function productById(pid) {
    var k = String(pid);
    for (var i = 0; i < S.products.length; i++) {
      if (String(S.products[i].id) === k) return S.products[i];
    }
    return null;
  }

  /* ---------- 渲染小件 ---------- */
  function capHtml() {
    // 明确置灰的「端上识别未接入」：disabled 按钮，点了不会有任何假反应
    return '<div class="block" style="padding:11px 13px;margin-bottom:9px;border-color:#e6d6ac;' +
      'background:var(--amber-soft)">' +
      '<div style="font-size:12.5px;font-weight:600;color:#6b4d10;line-height:1.7">' +
      '粘贴单据文字 → 结构化草稿</div>' +
      '<div style="font-size:11.5px;color:#6b4d10;line-height:1.7;margin-top:3px">' +
      '文本解析，非 OCR / 非大模型。把单据文字按行粘到下面，解析后逐行人工核对再生成单据。</div>' +
      '<div style="margin-top:9px;display:flex;align-items:center;gap:8px;flex-wrap:wrap">' +
      '<button class="btn sm ghost" disabled style="opacity:.5;cursor:not-allowed">端上识别未接入</button>' +
      '<span style="font-size:11px;color:var(--sub-2)">拍照 / 视频 / 相册三个入口已移除</span>' +
      '</div></div>';
  }

  function fieldHtml(label, key, val, ph, hint) {
    return '<div style="padding:9px 0;border-bottom:1px solid var(--line-2)">' +
      '<div style="font-size:11.5px;color:var(--sub);margin-bottom:5px">' + esc(label) + '</div>' +
      '<input data-aif="' + esc(key) + '" value="' + esc(val) + '" placeholder="' + esc(ph) + '"' +
      ' style="width:100%;box-sizing:border-box;height:36px;border:1px solid var(--line);' +
      'border-radius:8px;background:var(--card);padding:0 10px;font:inherit;font-size:12.5px;color:var(--ink)">' +
      (hint ? '<div style="font-size:11px;color:var(--sub-2);margin-top:4px;line-height:1.6">' +
        esc(hint) + '</div>' : '') + '</div>';
  }

  function extraFieldsHtml() {
    var h = '<div class="grp"><b>单据信息</b><em>按真实单据补</em></div>' +
      '<div class="block" style="padding:2px 14px">';
    if (S.tab === 'in') {
      h += fieldHtml('供应商名称', 'supplierName', S.form.supplierName,
        '可留空', '入库单生成后待确认，到「进销存 → 待确认入库」点「确认入库」才加库存。');
    } else if (S.tab === 'out') {
      h += fieldHtml('出库类型', 'outboundType', S.form.outboundType,
        '按电脑端口径填写（如 SALE / DAMAGE）', '取值由服务端校验，前端不预判。');
      h += fieldHtml('关联单据号', 'relatedOrderNo', S.form.relatedOrderNo,
        '加工领用绑订单号 / 报损绑报损单号',
        '必填提示：出库绑单据由服务端强校验；为空或无效时服务端会拒绝，原文会回显在这里。');
    } else {
      h += '<div style="padding:9px 0;border-bottom:1px solid var(--line-2)">' +
        '<div style="font-size:11.5px;color:var(--sub);margin-bottom:5px">盘点方式</div>' +
        '<select data-aif="stocktakeType" style="width:100%;box-sizing:border-box;height:36px;' +
        'border:1px solid var(--line);border-radius:8px;background:var(--card);padding:0 10px;' +
        'font:inherit;font-size:12.5px;color:var(--ink)">' +
        '<option value="RANDOM"' + (S.form.stocktakeType === 'RANDOM' ? ' selected' : '') + '>抽盘（RANDOM）</option>' +
        '<option value="FULL"' + (S.form.stocktakeType === 'FULL' ? ' selected' : '') + '>全盘（FULL）</option>' +
        '</select><div style="font-size:11px;color:var(--sub-2);margin-top:4px;line-height:1.6">' +
        '只建 DRAFT，不改账面数；实盘数由人工确认。</div></div>';
    }
    return h + '</div>';
  }

  function textareaHtml() {
    return '<div class="grp"><b>粘贴单据文字</b><em>' + esc(DOC_CN[S.tab]) + '</em></div>' +
      '<div class="block" style="padding:10px 14px">' +
      '<textarea id="aipText" rows="6" placeholder="一行一件：写商品名 / 条码 / 货号与数量，按行粘贴"' +
      ' style="width:100%;box-sizing:border-box;border:1px solid var(--line);border-radius:8px;' +
      'background:var(--card);color:var(--ink);padding:9px 10px;font:inherit;font-size:12.5px;' +
      'line-height:1.7;resize:vertical">' + esc(S.text) + '</textarea>' +
      '<div style="font-size:11px;color:var(--sub-2);margin-top:5px;line-height:1.6">' +
      '文本解析：按商品名 / 条码 / 货号匹配本店在售商品；解析结果只是草稿，不会自动入账。</div>' +
      '<div style="margin-top:10px">' +
      '<button class="btn" style="width:100%" data-aipact="parse"' +
      (S.parseBusy || S.busy ? ' disabled' : '') + '>' +
      (S.parseBusy ? '解析中…' : '解析为草稿') + '</button></div></div>';
  }

  function parseInfoHtml() {
    if (!S.parseInfo) return '';
    var p = S.parseInfo;
    return '<div class="block" style="padding:10px 13px;margin-bottom:9px;border-color:' +
      (p.ok ? 'var(--jade-soft)' : '#e6d6ac') + ';background:' +
      (p.ok ? 'var(--jade-soft)' : 'var(--amber-soft)') + '">' +
      '<div style="font-size:12px;line-height:1.7;color:' + (p.ok ? 'var(--ink)' : '#6b4d10') + '">' +
      (p.ok ? '<span class="tag jade"><i></i>解析完成</span> '
            : '<span class="tag amber"><i></i>解析失败</span> ') +
      esc(p.message) + '</div>' +
      (p.ok
        ? '<div style="font-size:11px;color:var(--sub);margin-top:6px">' +
          '服务端计数：匹配 ' + esc(p.matchedCount == null ? '—' : p.matchedCount) +
          ' 行 · 未匹配 ' + esc(p.unmatchedCount == null ? '—' : p.unmatchedCount) +
          ' 行 · 共 ' + esc(S.rows.length) + ' 行待人工确认</div>'
        : '') +
      '</div>';
  }

  function pickOptionsHtml(row) {
    var h = '<option value="">选择本店商品…</option>';
    for (var i = 0; i < S.products.length; i++) {
      var p = S.products[i];
      h += '<option value="' + esc(p.id) + '"' +
        (String(row.pid) === String(p.id) ? ' selected' : '') + '>' +
        esc(p.name + (p.code ? ' · ' + p.code : '')) + '</option>';
    }
    return h;
  }

  function rowHtml(row, i) {
    var pending = !row.pid;
    var inputStyle = 'width:66px;height:32px;text-align:center;border:1px solid var(--line);' +
      'border-radius:8px;font-family:var(--mono);font-size:13px;color:var(--ink);background:var(--card)';
    var h = '<div class="item-row" data-airow="' + i + '" style="flex-wrap:wrap;align-items:center">' +
      '<div style="flex:1 1 100%;display:flex;align-items:center;gap:6px;flex-wrap:wrap">' +
      '<b style="font-size:12.5px">' + esc(row.name || ('第 ' + (i + 1) + ' 行')) + '</b>' +
      (row.barcode ? '<span class="mono" style="font-size:10.5px;color:var(--sub)">' +
        esc(row.barcode) + '</span>' : '') +
      (pending
        ? '<span class="tag amber"><i></i>待核对</span>'
        : (row.manual ? '<span class="tag jade"><i></i>已手选</span>'
                      : '<span class="tag jade"><i></i>已匹配</span>')) +
      '</div>';
    if (row.reason) {
      h += '<div style="flex:1 1 100%;font-size:11px;color:#b4461f;line-height:1.6">' +
        esc(row.reason) + '</div>';
    }
    h += '<span style="font-size:11px;color:var(--sub);flex:none">数量</span>' +
      '<input type="number" min="1" step="1" inputmode="numeric" data-aiq="' + i + '"' +
      ' value="' + esc(row.qty) + '" style="' + inputStyle + '">';
    if (S.tab === 'in') {
      h += '<span style="font-size:11px;color:var(--sub);flex:none">单价</span>' +
        '<input type="number" min="0" step="0.01" inputmode="decimal" data-aip="' + i + '"' +
        ' value="' + esc(row.unitPrice) + '" placeholder="0.00" style="' +
        inputStyle.replace('width:66px', 'width:78px') + '">';
    }
    h += '<button class="btn sm ghost" data-aidel="' + i + '"' +
      ' style="height:32px;min-height:32px;padding:0 10px;margin-left:auto">删</button>';
    if (pending) {
      h += '<div style="flex:1 1 100%;display:flex;gap:8px;align-items:center;margin-top:2px">' +
        '<select data-aipick="' + i + '" style="flex:1;min-width:0;height:34px;' +
        'border:1px solid var(--line);border-radius:8px;background:var(--card);' +
        'padding:0 8px;font:inherit;font-size:12px;color:var(--ink)">' +
        pickOptionsHtml(row) + '</select></div>';
      if (S.prodState !== 'ok') {
        h += '<div style="flex:1 1 100%;font-size:11px;color:var(--sub-2);line-height:1.6">' +
          esc(S.prodMsg || '商品列表未就绪，正在加载…') + '</div>';
      }
    }
    return h + '</div>';
  }

  function rowsHtml() {
    if (!S.parsed) return '';
    var h = '<div class="grp"><b>草稿明细</b><em>数量以人工确认为准</em></div>';
    if (!S.rows.length) {
      return h + '<div class="block"><div class="mempty" style="padding:20px 12px">' +
        '解析结果没有可提交的行<span>改一改文字重新解析，或回「手动建单」逐行添加</span></div></div>';
    }
    h += '<div class="block" style="padding:4px 14px">' + S.rows.map(rowHtml).join('') + '</div>';
    h += '<div style="font-size:11px;color:var(--sub-2);line-height:1.6;margin:8px 2px 0">' +
      '「待核对」行必须手选本店商品或删掉；已匹配行的数量也请逐行核对，确认后才落库。</div>';
    // ⚠️ 不能用 class="btn block"，.block 是卡片类会把深色底盖成白底（坑 #253）
    h += '<div style="margin:14px 0 6px">' +
      '<button class="btn" style="width:100%" data-aipact="confirm"' +
      (S.busy || S.parseBusy ? ' disabled' : '') + '>' +
      (S.busy ? '提交中…' : '确认生成单据') + '</button></div>';
    return h;
  }

  function resultHtml() {
    if (!S.result) return '';
    var r = S.result;
    var extra = '';
    if (r.ok && (r.orderNo || r.status)) {
      extra = '<div style="font-size:11px;color:var(--sub);margin-top:6px;line-height:1.6">' +
        (r.orderNo ? '单号 <span class="mono">' + esc(r.orderNo) + '</span>' : '') +
        (r.status ? ' · 状态 <span class="mono">' + esc(r.status) + '</span>' : '') + '</div>';
    }
    var link = r.ok
      ? '<div style="margin-top:8px"><button class="btn sm ghost" data-go="erp" data-ertab="' +
        esc(S.tab) + '">去进销存看单据 ›</button></div>'
      : '';
    return '<div class="block" style="padding:11px 13px;margin-bottom:9px;border-color:' +
      (r.ok ? 'var(--jade-soft)' : '#e6d6ac') + ';background:' +
      (r.ok ? 'var(--jade-soft)' : 'var(--amber-soft)') + '">' +
      '<div style="font-size:12px;line-height:1.7;color:' +
      (r.ok ? 'var(--ink)' : '#6b4d10') + '">' +
      (r.ok ? '<span class="tag jade"><i></i>已生成</span> '
            : '<span class="tag amber"><i></i>未生成</span> ') +
      esc(r.text) + '</div>' + extra + link +
      '<div style="margin-top:8px"><button class="btn sm ghost" data-aipact="dismiss">知道了</button></div>' +
      '</div>';
  }

  function render() {
    patchShell();
    var btns = document.querySelectorAll('#aipTab button[data-aipdoc]');
    for (var i = 0; i < btns.length; i++) {
      btns[i].classList.toggle('on', btns[i].getAttribute('data-aipdoc') === S.tab);
    }
    var box = el('aipBody');
    if (!box) return;
    box.innerHTML = capHtml() + resultHtml() + extraFieldsHtml() + textareaHtml() +
      parseInfoHtml() + rowsHtml();
  }

  /* ---------- 解析 ---------- */
  function parse() {
    if (S.parseBusy || S.busy) return;
    var ta = el('aipText');
    var text = ta ? String(ta.value || '') : S.text;
    S.text = text;
    if (!text.trim()) { toast('请先粘贴单据文字'); return; }
    S.parseBusy = true;
    S.result = null;
    render();
    AppApi.parseInventoryDoc(docType(), text).then(function (r) {
      S.parseBusy = false;
      var textMsg = msgOf(r, '解析完成，但服务端没有返回说明');
      S.parseInfo = {
        ok: !!(r && r.success === true), message: textMsg,
        matchedCount: r && r.matchedCount, unmatchedCount: r && r.unmatchedCount
      };
      if (!r || r.success !== true) {
        // 失败：服务端 message 原文留在卡片里；草稿清空，文字保留，方便改完重解析
        S.rows = [];
        S.parsed = false;
        render();
        toast(textMsg);
        return;
      }
      var list = (r.rows || []).filter(function (x) { return x && typeof x === 'object'; });
      S.rows = list.map(function (x) {
        var pid = (x.productId === null || x.productId === undefined || x.productId === '') ? null : x.productId;
        return {
          pid: pid,
          name: x.name || '',
          barcode: x.barcode || '',
          qty: num(x.qty, 1),
          unitPrice: '',
          matched: x.matched === true,
          reason: x.reason || '',
          manual: false
        };
      });
      S.parsed = true;
      render();
      toast(textMsg);
    }).catch(function (e) {
      S.parseBusy = false;
      var t = '网络异常，解析请求没发出去：' + ((e && e.message) || '未知错误');
      S.parseInfo = { ok: false, message: t, matchedCount: null, unmatchedCount: null };
      S.rows = [];
      S.parsed = false;
      render();
      toast(t);
    });
  }

  /* ---------- 确认生成单据 ---------- */
  function buildBody() {
    var items = [];
    for (var i = 0; i < S.rows.length; i++) {
      var r = S.rows[i];
      if (S.tab === 'pd') items.push({ productId: r.pid, actualQty: num(r.qty, 0) });
      else if (S.tab === 'in') {
        items.push({ productId: r.pid, qty: num(r.qty, 0), unitPrice: num(r.unitPrice, 0) });
      } else items.push({ productId: r.pid, qty: num(r.qty, 0) });
    }
    if (S.tab === 'in') {
      return { supplierName: S.form.supplierName, remark: S.form.remark || '来源：单据文本解析草稿（人工确认）', items: items };
    }
    if (S.tab === 'out') {
      return {
        outboundType: S.form.outboundType, relatedOrderNo: S.form.relatedOrderNo,
        remark: S.form.remark || '来源：单据文本解析草稿（人工确认）', items: items
      };
    }
    return { stocktakeType: S.form.stocktakeType || 'RANDOM', items: items };
  }

  function confirm() {
    if (S.busy || S.parseBusy) return;
    if (!S.rows.length) { toast('没有可提交的草稿行'); return; }
    var i;
    for (i = 0; i < S.rows.length; i++) {
      if (!S.rows[i].pid) { toast('第 ' + (i + 1) + ' 行还是「待核对」，请手选商品或删掉'); return; }
      if (!(num(S.rows[i].qty, 0) > 0)) { toast('第 ' + (i + 1) + ' 行数量要大于 0'); return; }
    }
    S.busy = true;
    render();
    submitDoc(docType(), buildBody()).then(function (r) {
      S.busy = false;
      var textMsg = msgOf(r, '提交完成，但服务端没有返回说明');
      if (!r || r.success !== true) {
        // 服务端拒绝（含 403 限权）：message 原文留在卡片里，不改写成自己的话
        S.result = { ok: false, text: textMsg };
        render();
        toast(textMsg);
        return;
      }
      S.result = { ok: true, text: textMsg, orderNo: r.orderNo, status: r.status };
      S.rows = [];
      S.parsed = false;
      S.parseInfo = null;
      S.text = '';
      render();
      toast(textMsg);
    }).catch(function (e) {
      S.busy = false;
      // catch 是网络层失败，服务端没有返回 message：明确标注来源，不冒充服务端原文
      S.result = { ok: false, text: '网络异常，请求没发出去：' + ((e && e.message) || '未知错误') };
      render();
      toast(S.result.text);
    });
  }

  /* ---------- 事件 ---------- */
  document.addEventListener('input', function (e) {
    var t = e.target;
    if (!t || !t.getAttribute) return;
    if (t.id === 'aipText') { S.text = t.value; return; }
    var f = t.getAttribute('data-aif');
    if (f !== null) { S.form[f] = t.value; return; }
    var q = t.getAttribute('data-aiq');
    if (q !== null) { var i = Number(q); if (S.rows[i]) S.rows[i].qty = t.value; return; }
    var p = t.getAttribute('data-aip');
    if (p !== null) { var j = Number(p); if (S.rows[j]) S.rows[j].unitPrice = t.value; }
  });

  document.addEventListener('change', function (e) {
    var t = e.target;
    if (!t || !t.getAttribute) return;
    var f = t.getAttribute('data-aif');
    if (f !== null) { S.form[f] = t.value; return; }
    var pick = t.getAttribute('data-aipick');
    if (pick !== null) {
      var i = Number(pick);
      if (!S.rows[i]) return;
      var p = productById(t.value);
      if (!p) {
        S.rows[i].pid = null;
        S.rows[i].manual = false;
      } else {
        S.rows[i].pid = p.id;
        S.rows[i].name = p.name;
        S.rows[i].manual = true;
      }
      render();
    }
  });

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;

    var tabBtn = t.closest('#aipTab button[data-aipdoc]');
    if (tabBtn) {
      e.preventDefault();
      var want = tabBtn.getAttribute('data-aipdoc');
      if (TABS.indexOf(want) < 0 || want === S.tab) return;
      S.tab = want;
      S.rows = [];
      S.parsed = false;
      S.parseInfo = null;
      S.result = null;
      render();
      return;
    }

    var del = t.closest('#s-aierp [data-aidel]');
    if (del) {
      e.preventDefault();
      var k = Number(del.getAttribute('data-aidel'));
      if (k >= 0 && k < S.rows.length) { S.rows.splice(k, 1); render(); }
      return;
    }

    var act = t.closest('#s-aierp [data-aipact]');
    if (!act) return;
    e.preventDefault();
    var a = act.getAttribute('data-aipact');
    if (a === 'parse') { parse(); return; }
    if (a === 'confirm') { confirm(); return; }
    if (a === 'dismiss') { S.result = null; render(); return; }
    if (a === 'reload') { loadProducts(); return; }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'aierp') return;
    var p = e.detail.params || {};
    var want = p.doc || p.aipdoc;
    if (TABS.indexOf(want) >= 0 && want !== S.tab) {
      S.tab = want;
      S.rows = [];
      S.parsed = false;
      S.parseInfo = null;
      S.result = null;
    }
    render();
    if (S.prodState === 'idle' || S.prodState === 'err') loadProducts();
  });

  /* 壳改造不依赖「进过本屏」：s-erp 的入口文案一加载就要如实 */
  patchShell();

  /* 深链直接落在 #s-aierp 时，screen:enter 已在脚本加载前广播过 → 补一次 */
  var scr = el('s-aierp');
  if (scr && scr.classList && scr.classList.contains('on')) {
    var p0 = window.__screenParams || {};
    var w0 = p0.doc || p0.aipdoc;
    if (TABS.indexOf(w0) >= 0) S.tab = w0;
    render();
    loadProducts();
  }
})();
