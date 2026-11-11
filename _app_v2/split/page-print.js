/* =============================================================
 * 蓝牙打印（2026-11-11 v1.0.8）—— 只在店员端 App（WebView 壳）里生效
 *
 * 壳侧 MainActivity 注入 window.AndroidPrint（PrintBridge.java v2）：
 *   listDevices() / connect(address) / print(json) / disconnect()
 *   paper() / setPaper(w)
 * 连接自动双协议：BLE(服务 18F0/兼容 FF00) 优先于单模 LE 设备，
 * 经典 SPP(00001101) 给台式机；双模设备 SPP 失败自动回落 BLE。
 * 结果统一走 window.__onPrintEvent(type, payloadJson) 回调。
 *
 * 打印方式两种（设备浮层里可切）：
 *   位图（默认）：网页把小票渲染成 PNG（58mm=384px / 80mm=576px），
 *                壳转 GS v 0 光栅输出 —— 不依赖打印机字库，中文绝不乱
 *                （对齐参照物「位图方式打印，中文不乱码」）。
 *   文本：GBK + 打印机内置字库，更锐利省纸，但杂牌机可能缺中文字库。
 *
 * 行协议（两种方式共用同一套 lines）：
 *   {"t":"title","text":"配镜单"}                居中大字加粗
 *   {"t":"div"}                                  分隔线
 *   {"t":"kv","k":"单号","v":"..."}              键值行，key 加粗
 *   {"t":"kvRight","k":"应收","v":"¥128.00"}     左键右值（粗体）
 *   {"t":"item","name":"镜架X","qty":"1","amount":"¥100.00"}
 *   {"t":"text","text":"..."}                    自动折行
 *   {"t":"center","text":"谢谢惠顾"}
 *   {"t":"br","n":4}
 * ============================================================= */
(function () {
  if (typeof window === 'undefined' || !window.AndroidPrint || !window.AndroidPrint.print) return;

  var LS_DEV = 'lc_print_device';
  var LS_PAPER = 'lc_print_paper';      // 58 | 80
  var LS_MODE = 'lc_print_mode';        // 'bitmap'（默认）| 'text'
  var sheetEl = null;
  var pendingDoc = null;

  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function toast(msg) { if (window.AppToast) window.AppToast(msg); }
  function getMode() { return localStorage.getItem(LS_MODE) === 'text' ? 'text' : 'bitmap'; }
  function getPaper() { return Number(localStorage.getItem(LS_PAPER) || '58') === 80 ? 80 : 58; }

  /* ==================== 位图渲染：lines → canvas → base64 PNG ==================== */

  function renderBitmap(lines, paper) {
    var W = paper === 80 ? 576 : 384;     // 58mm 可打印宽 384 点，80mm 576 点
    var PAD = 8, LH = 22, LH2 = 30;
    var rows = [], H = PAD * 2;
    var meas = document.createElement('canvas').getContext('2d');

    // 单遍排版：文字行 + kvRight/item 左右结构行
    function layoutWrap(text, font, align, lh) {
      meas.font = font;
      if (!text) { rows.push({ t: '', f: font, a: align, lh: lh }); H += lh; return; }
      var cur = '';
      for (var k = 0; k < text.length; k++) {
        if (meas.measureText(cur + text[k]).width > W - PAD * 2) {
          rows.push({ t: cur, f: font, a: align, lh: lh }); H += lh;
          cur = '';
        }
        cur += text[k];
      }
      rows.push({ t: cur, f: font, a: align, lh: lh }); H += lh;
    }

    for (var j = 0; j < lines.length; j++) {
      var L = lines[j];
      switch (L.t) {
        case 'title': layoutWrap(String(L.text || ''), 'bold 28px sans-serif', 'center', LH2); break;
        case 'div':
          rows.push({ t: repeatStr('=', paper === 80 ? 60 : 42), f: '14px sans-serif', a: 'left', lh: LH });
          H += LH; break;
        case 'kv': layoutWrap(String(L.k || '') + ': ' + String(L.v || ''), '14px sans-serif', 'left', LH); break;
        case 'kvRight':
          rows.push({ k: String(L.k || ''), v: String(L.v || ''), f: 'bold 15px sans-serif', a: 'kvRight', lh: LH });
          H += LH; break;
        case 'item':
          layoutWrap(String(L.name || ''), '14px sans-serif', 'left', LH);
          rows.push({ k: '  x' + String(L.qty || '1'), v: String(L.amount || ''), f: '14px sans-serif', a: 'item', lh: LH });
          H += LH; break;
        case 'text': layoutWrap(String(L.text || ''), '14px sans-serif', 'left', LH); break;
        case 'center': layoutWrap(String(L.text || ''), '14px sans-serif', 'center', LH); break;
        case 'br': {
          var nn = Math.min(10, Number(L.n) || 1);
          for (var m = 0; m < nn; m++) { rows.push({ t: '', f: '14px sans-serif', a: 'left', lh: 14 }); H += 14; }
          break;
        }
      }
    }

    var c = document.createElement('canvas');
    c.width = W;
    c.height = Math.max(H + PAD, 40);
    var x = c.getContext('2d');
    x.fillStyle = '#ffffff';
    x.fillRect(0, 0, W, c.height);
    x.fillStyle = '#000000';
    x.textBaseline = 'top';
    var y = PAD;
    for (var q = 0; q < rows.length; q++) {
      var R = rows[q];
      x.font = R.f;
      if (R.a === 'kvRight') {
        var vw = x.measureText(R.v).width, kw = x.measureText(R.k).width;
        if (vw + kw + 12 > W - PAD * 2) {
          x.fillText(R.k, PAD, y);
          x.fillText(R.v, W - PAD - vw, y + LH);
          y += LH * 2;
        } else {
          x.fillText(R.k, PAD, y);
          x.fillText(R.v, W - PAD - vw, y);
          y += R.lh || LH;
        }
      } else if (R.a === 'item') {
        x.fillText(R.k, PAD, y);
        x.fillText(R.v, W - PAD - x.measureText(R.v).width, y);
        y += R.lh || LH;
      } else if (R.a === 'center') {
        x.fillText(R.t, (W - x.measureText(R.t).width) / 2, y);
        y += R.lh || LH;
      } else {
        x.fillText(R.t, PAD, y);
        y += R.lh || LH;
      }
    }
    return c.toDataURL('image/png').split(',')[1];
  }

  function repeatStr(ch, n) { var s = ''; for (var i = 0; i < n; i++) s += ch; return s; }

  /* ==================== 主入口 ==================== */

  function printDoc(lines) {
    if (!window.AndroidPrint || !window.AndroidPrint.print) return;
    if (!lines || !lines.length) { toast('没有要打印的内容'); return; }
    var dev = null;
    try { dev = JSON.parse(localStorage.getItem(LS_DEV) || 'null'); } catch (e) { /* 脏数据忽略 */ }
    var paper = getPaper(), mode = getMode();
    if (window.AndroidPrint.setPaper) window.AndroidPrint.setPaper(paper);
    if (!dev || !dev.address) { openDeviceSheet(lines); return; }
    sendPrint(lines, paper, mode);
  }

  function sendPrint(lines, paper, mode) {
    var doc;
    if (mode === 'bitmap') {
      var b64;
      try { b64 = renderBitmap(lines, paper); } catch (e) { toast('小票渲染失败，改用文本模式'); mode = 'text'; }
      doc = { paper: paper, bitmap: b64 };
    }
    if (!doc) doc = { paper: paper, lines: lines };
    window.AndroidPrint.print(JSON.stringify(doc));
  }

  function testLines() {
    var d = new Date();
    var pad = function (n) { return (n < 10 ? '0' : '') + n; };
    return [
      { t: 'title', text: '测试小票' },
      { t: 'div' },
      { t: 'kv', k: '时间', v: d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()) + ' ' + pad(d.getHours()) + ':' + pad(d.getMinutes()) },
      { t: 'kv', k: '方式', v: getMode() === 'bitmap' ? '位图（GS v 0）' : '文本（GBK 字库）' },
      { t: 'kv', k: '纸宽', v: getPaper() + 'mm' },
      { t: 'div' },
      { t: 'text', text: '中文笔画测试：验光配镜舱，金额 ¥128.50，单号 GD20261111001' },
      { t: 'kvRight', k: '合计', v: '¥128.50' },
      { t: 'div' },
      { t: 'center', text: '如果这行中文清晰 → 打印正常' },
      { t: 'br', n: 4 }
    ];
  }

  /* ==================== 设备浮层 ==================== */

  function openDeviceSheet(afterPick) {
    pendingDoc = afterPick || null;
    if (sheetEl) sheetEl.remove();
    sheetEl = document.createElement('div');
    sheetEl.id = 'lcPrintSheet';
    sheetEl.style.cssText = 'position:fixed;inset:0;z-index:9999;background:rgba(15,23,42,.45);display:flex;align-items:flex-end';
    sheetEl.innerHTML =
      '<div style="background:#fff;width:100%;border-radius:16px 16px 0 0;padding:16px 16px 24px;' +
      'box-sizing:border-box;font-family:inherit;max-height:86vh;overflow:auto">' +
      '<div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:10px">' +
      '<b style="font-size:16px;color:#111827">蓝牙打印机</b>' +
      '<span data-prclose style="color:#6b7280;font-size:13px;padding:6px 10px;cursor:pointer">关闭</span></div>' +
      '<div id="lcPrList" style="color:#6b7280;font-size:13px;padding:12px 0;text-align:center">正在读取已配对设备…</div>' +
      '<div style="display:flex;align-items:center;gap:8px;margin-top:12px;border-top:1px solid #f1f5f9;padding-top:12px">' +
      '<span style="font-size:13px;color:#374151">纸宽</span>' +
      '<button data-prpaper="58" class="lcPrTog" style="padding:6px 16px;border-radius:8px;border:1px solid #cbd5e1;background:#fff;font-size:13px;color:#374151">58mm</button>' +
      '<button data-prpaper="80" class="lcPrTog" style="padding:6px 16px;border-radius:8px;border:1px solid #cbd5e1;background:#fff;font-size:13px;color:#374151">80mm</button>' +
      '</div>' +
      '<div style="display:flex;align-items:center;gap:8px;margin-top:10px">' +
      '<span style="font-size:13px;color:#374151">方式</span>' +
      '<button data-prmode="bitmap" class="lcPrTog" style="padding:6px 16px;border-radius:8px;border:1px solid #cbd5e1;background:#fff;font-size:13px;color:#374151">位图·中文稳</button>' +
      '<button data-prmode="text" class="lcPrTog" style="padding:6px 16px;border-radius:8px;border:1px solid #cbd5e1;background:#fff;font-size:13px;color:#374151">文本·更锐</button>' +
      '<button data-prtest style="margin-left:auto;padding:6px 14px;border-radius:8px;border:1px solid #cbd5e1;background:#fff;font-size:13px;color:#2563eb">打印测试小票</button>' +
      '</div>' +
      '<div style="font-size:11px;color:#94a3b8;margin-top:10px;line-height:1.6">' +
      '打印机要先在系统蓝牙里配对；若列表为空，说明它没配过对或没开机。' +
      '位图模式任何机型中文都不乱；文本模式更快更省，试打后看中文是否清晰再定。</div>' +
      '</div>';
    document.body.appendChild(sheetEl);
    markTog('data-prpaper', String(getPaper()));
    markTog('data-prmode', getMode());
    window.AndroidPrint.listDevices();

    sheetEl.addEventListener('click', function (e) {
      var t = e.target.closest ? e.target.closest('[data-prclose],[data-prdev],[data-prpaper],[data-prmode],[data-prtest]') : null;
      if (!t) return;
      if (t.hasAttribute('data-prclose')) { sheetEl.remove(); sheetEl = null; return; }
      if (t.hasAttribute('data-prpaper')) { localStorage.setItem(LS_PAPER, t.getAttribute('data-prpaper')); markTog('data-prpaper', String(getPaper())); if (window.AndroidPrint.setPaper) window.AndroidPrint.setPaper(getPaper()); return; }
      if (t.hasAttribute('data-prmode')) { localStorage.setItem(LS_MODE, t.getAttribute('data-prmode')); markTog('data-prmode', getMode()); return; }
      if (t.hasAttribute('data-prtest')) { sendPrint(testLines(), getPaper(), getMode()); return; }
      var name = t.getAttribute('data-prdev');
      var addr = t.getAttribute('data-praddr');
      localStorage.setItem(LS_DEV, JSON.stringify({ name: name, address: addr }));
      toast('连接 ' + name + ' …');
      window.AndroidPrint.connect(addr);
      sheetEl.remove(); sheetEl = null;
      if (pendingDoc) { var d = pendingDoc; pendingDoc = null; setTimeout(function () { printDoc(d); }, 800); }
    });
  }

  function markTog(attr, val) {
    if (!sheetEl) return;
    var btns = sheetEl.querySelectorAll('[' + attr + ']');
    for (var i = 0; i < btns.length; i++) {
      var on = btns[i].getAttribute(attr) === val;
      btns[i].style.background = on ? '#2563eb' : '#fff';
      btns[i].style.color = on ? '#fff' : '#374151';
      btns[i].style.borderColor = on ? '#2563eb' : '#cbd5e1';
    }
  }

  /* ==================== 壳回调分发 ==================== */

  window.__onPrintEvent = function (type, payloadJson) {
    var p = null;
    try { p = JSON.parse(payloadJson || '{}'); } catch (e) { return; }
    if (type === 'devices') {
      if (p.error === 'off') { toast('请先打开手机蓝牙'); fillList('<div style="padding:16px;text-align:center;color:#6b7280;font-size:13px">蓝牙未开启，去系统设置打开后重试</div>'); return; }
      if (p.error === 'denied') { toast('需要「附近设备」权限才能读打印机'); return; }
      if (p.error) { toast('读取设备失败：' + p.error); return; }
      var devs = p.devices || [];
      if (!devs.length) { fillList('<div style="padding:16px;text-align:center;color:#6b7280;font-size:13px">还没有已配对的蓝牙设备。<br>先到系统设置里和打印机配对，再回到这里选。</div>'); return; }
      var h = '';
      for (var i = 0; i < devs.length; i++) {
        h += '<div data-prdev="' + esc(devs[i].name) + '" data-praddr="' + esc(devs[i].address) + '" ' +
          'style="display:flex;align-items:center;justify-content:space-between;padding:12px 8px;' +
          'border-bottom:1px solid #f1f5f9;cursor:pointer">' +
          '<span style="font-size:14px;color:#111827">' + esc(devs[i].name) + '</span>' +
          '<span style="font-size:11px;color:#94a3b8">' + esc(devs[i].address) +
          (devs[i].type ? ' · ' + esc(devs[i].type) : '') + '</span></div>';
      }
      fillList(h);
    } else if (type === 'connect') {
      if (p.closed) { toast(p.error === 'gatt_disconnected' ? '打印机连接断了（断电或超范围）' : '已断开打印机'); return; }
      if (p.ok) { toast(p.mode === 'ble' ? '已连接（BLE）' : '已连接（经典蓝牙）'); }
      else if (p.error === 'off') { toast('请先打开手机蓝牙'); }
      else if (p.error === 'denied') { toast('需要「附近设备」权限'); }
      else if (p.error === 'no_write_char') { toast('这台设备不是打印机（找不到打印通道）'); }
      else { toast('连接失败：' + (p.error || '请确认打印机已开机')); }
    } else if (type === 'print') {
      if (p.ok) toast('已送打印');
      else if (p.error === 'no_connection') { toast('未连接打印机'); localStorage.removeItem(LS_DEV); }
      else toast('打印失败：' + (p.error || '请确认打印机开机且在范围内'));
    }
  };

  function fillList(html) {
    var box = sheetEl && document.getElementById('lcPrList');
    if (box) box.innerHTML = html;
  }

  window.LcPrint = {
    available: function () { return !!(window.AndroidPrint && window.AndroidPrint.print); },
    printDoc: printDoc,
    chooseDevice: function () { openDeviceSheet(null); }
  };
})();
