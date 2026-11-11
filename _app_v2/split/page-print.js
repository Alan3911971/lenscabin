/* =============================================================
 * 蓝牙打印（2026-11-11 v1.0.7）—— 只在店员端 App（WebView 壳）里生效
 *
 * 壳侧 MainActivity 注入 window.AndroidPrint（PrintBridge.java）：
 *   listDevices() / connect(address) / print(json) / disconnect()
 *   paper() / setPaper(w)
 * 结果统一走 window.__onPrintEvent(type, payloadJson) 回调。
 *
 * 本文件做三件事：
 *   1. window.LcPrint.printDoc(lines) —— 确保已连接后按行协议送壳打印；
 *      没连过打印机就弹设备选择浮层。
 *   2. 设备选择浮层（原生 HTML，样式内联，不依赖 css 文件）——
 *      列出系统已配对的蓝牙设备让店员点选，纸宽 58/80 一并选。
 *   3. __onPrintEvent 回调分发：连接/打印结果用 AppToast 提示。
 *
 * 普通 PC 浏览器里 window.AndroidPrint 不存在，本文件第一行就退出，
 * 不会给页面加任何东西——打印入口由调用方用 LcPrint.available() 判断。
 *
 * 行协议（PrintBridge.render 的输入）：
 *   {"paper":58|80, "lines":[
 *     {"t":"title","text":"配镜单"},
 *     {"t":"div"},
 *     {"t":"kv","k":"单号","v":"..."},            // key 加粗
 *     {"t":"kvRight","k":"应收","v":"¥128.00"},   // 左键右值，粗体
 *     {"t":"item","name":"镜架X","qty":"1","amount":"¥100.00"},
 *     {"t":"text","text":"..."},                  // 自动折行
 *     {"t":"center","text":"谢谢惠顾"},
 *     {"t":"br","n":4}
 *   ]}
 * ============================================================= */
(function () {
  if (typeof window === 'undefined' || !window.AndroidPrint || !window.AndroidPrint.print) return;

  var LS_DEV = 'lc_print_device';       // {name,address}
  var LS_PAPER = 'lc_print_paper';      // 58 | 80
  var sheetEl = null;
  var pendingDoc = null;                // 选完设备后要打的那张单

  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function toast(msg) { if (window.AppToast) window.AppToast(msg); }

  /* ---------- 设备选择浮层 ---------- */

  function openDeviceSheet(afterPick) {
    pendingDoc = afterPick || null;
    if (sheetEl) sheetEl.remove();
    var paper = Number(localStorage.getItem(LS_PAPER) || '58') === 80 ? '80' : '58';
    sheetEl = document.createElement('div');
    sheetEl.id = 'lcPrintSheet';
    sheetEl.style.cssText = 'position:fixed;inset:0;z-index:9999;background:rgba(15,23,42,.45);display:flex;align-items:flex-end';
    sheetEl.innerHTML =
      '<div style="background:#fff;width:100%;border-radius:16px 16px 0 0;padding:16px 16px 24px;' +
      'box-sizing:border-box;font-family:inherit">' +
      '<div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:10px">' +
      '<b style="font-size:16px;color:#111827">选择打印机</b>' +
      '<span data-prclose style="color:#6b7280;font-size:13px;padding:6px 10px;cursor:pointer">关闭</span></div>' +
      '<div id="lcPrList" style="color:#6b7280;font-size:13px;padding:16px 0;text-align:center">正在读取已配对设备…</div>' +
      '<div style="display:flex;align-items:center;gap:8px;margin-top:12px;border-top:1px solid #f1f5f9;padding-top:12px">' +
      '<span style="font-size:13px;color:#374151">纸宽</span>' +
      '<button data-prpaper="58" class="lcPrPaper" style="padding:6px 18px;border-radius:8px;border:1px solid #cbd5e1;background:#fff;font-size:13px;color:#374151">58mm</button>' +
      '<button data-prpaper="80" class="lcPrPaper" style="padding:6px 18px;border-radius:8px;border:1px solid #cbd5e1;background:#fff;font-size:13px;color:#374151">80mm</button>' +
      '<span style="font-size:11px;color:#94a3b8;margin-left:auto">打印小票一般是 58mm</span></div>' +
      '</div>';
    document.body.appendChild(sheetEl);
    markPaper(paper);
    window.AndroidPrint.listDevices();

    sheetEl.addEventListener('click', function (e) {
      var t = e.target.closest ? e.target.closest('[data-prclose],[data-prdev],[data-prpaper]') : null;
      if (!t) return;
      if (t.hasAttribute('data-prclose')) { sheetEl.remove(); sheetEl = null; return; }
      if (t.hasAttribute('data-prpaper')) { markPaper(t.getAttribute('data-prpaper')); return; }
      var name = t.getAttribute('data-prdev');
      var addr = t.getAttribute('data-praddr');
      localStorage.setItem(LS_DEV, JSON.stringify({ name: name, address: addr }));
      toast('连接 ' + name + ' …');
      window.AndroidPrint.connect(addr);
      sheetEl.remove(); sheetEl = null;
      if (pendingDoc) { var d = pendingDoc; pendingDoc = null; setTimeout(function () { printDoc(d); }, 600); }
    });
  }

  function markPaper(w) {
    localStorage.setItem(LS_PAPER, w);
    if (!sheetEl) return;
    var btns = sheetEl.querySelectorAll('[data-prpaper]');
    for (var i = 0; i < btns.length; i++) {
      var on = btns[i].getAttribute('data-prpaper') === String(w);
      btns[i].style.background = on ? '#2563eb' : '#fff';
      btns[i].style.color = on ? '#fff' : '#374151';
      btns[i].style.borderColor = on ? '#2563eb' : '#cbd5e1';
    }
    if (window.AndroidPrint.setPaper) window.AndroidPrint.setPaper(Number(w));
  }

  /* ---------- 主入口：lines = 行协议数组 ---------- */

  function printDoc(lines) {
    if (!window.AndroidPrint || !window.AndroidPrint.print) return;
    if (!lines || !lines.length) { toast('没有要打印的内容'); return; }
    var dev = null;
    try { dev = JSON.parse(localStorage.getItem(LS_DEV) || 'null'); } catch (e) { /* 忽略脏数据 */ }
    var paper = Number(localStorage.getItem(LS_PAPER) || '58') === 80 ? 80 : 58;
    if (window.AndroidPrint.setPaper) window.AndroidPrint.setPaper(paper);
    if (!dev || !dev.address) { openDeviceSheet(lines); return; }
    var doc = JSON.stringify({ paper: paper, lines: lines });
    window.AndroidPrint.print(doc);
  }

  /* ---------- 壳回调分发 ---------- */

  window.__onPrintEvent = function (type, payloadJson) {
    var p = null;
    try { p = JSON.parse(payloadJson || '{}'); } catch (e) { return; }
    if (type === 'devices') {
      if (p.error === 'off') { toast('请先打开手机蓝牙'); fillList('<div style="padding:16px;text-align:center;color:#6b7280;font-size:13px">蓝牙未开启，去系统设置打开后重试</div>'); return; }
      if (p.error === 'denied') { toast('需要「附近设备」权限才能读打印机'); return; }
      if (p.error) { toast('读取设备失败：' + p.error); return; }
      var devs = p.devices || [];
      if (!devs.length) { fillList('<div style="padding:16px;text-align:center;color:#6b7280;font-size:13px">还没有已配对的蓝牙打印机。<br>先到系统设置里和打印机配对，再回到这里选。</div>'); return; }
      var h = '';
      for (var i = 0; i < devs.length; i++) {
        h += '<div data-prdev="' + esc(devs[i].name) + '" data-praddr="' + esc(devs[i].address) + '" ' +
          'style="display:flex;align-items:center;justify-content:space-between;padding:12px 8px;' +
          'border-bottom:1px solid #f1f5f9;cursor:pointer">' +
          '<span style="font-size:14px;color:#111827">' + esc(devs[i].name) + '</span>' +
          '<span style="font-size:11px;color:#94a3b8">' + esc(devs[i].address) + '</span></div>';
      }
      fillList(h);
    } else if (type === 'connect') {
      if (p.closed) { toast('已断开打印机'); return; }
      if (p.ok) { toast('打印机已连接'); }
      else if (p.error === 'off') { toast('请先打开手机蓝牙'); }
      else if (p.error === 'denied') { toast('需要「附近设备」权限'); }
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
