/* split-src/page-scan.js —— 扫码盘点（s-scan）接真数据（第 2 批第 1 屏，2026-11-09）
 *
 * 数据源两个：
 *   读  GET  /merchant/api/app/products?keyword=&size=   已存在，按 barcode/productNo/名称搜，带 stock
 *   写  POST /merchant/api/app/stocktake                 本轮新增（MerchantAppWriteController#createStocktake）
 *
 * ★ 三条必须守住的边界（写之前逐条核过源码，不是推测）：
 *   1. **只建 DRAFT，账面数不变**。提交后要回电脑端 /merchant/inventory/stocktakes 复核并点「完成」
 *      才改 product.stock（PC 端 complete() 才写库存）。所以这一屏**不提供「确认入库/完成盘点」按钮**
 *      —— 后端也没有对应 App 接口，放上去就是假按钮。
 *   2. **账面数以后端为准**。扫到商品时把 /products 返回的 stock 显示成「账面」，
 *      提交只传 actualQty；systemQty 与 diff 由后端重算（前端传了也被忽略）。
 *      前端这份 stock 只用于展示与即时算差异，参与不了落库。
 *   3. **没有货架概念**。预览稿标题写「盘点 · 3 号货架」、按钮「换货架」，但 lc_stocktake 没有货架列，
 *      stocktake_type 只有 FULL / RANDOM。所以「换货架」改成「全盘 / 抽盘」切换，标题改成「扫码盘点」，
 *      不装一个查不到货架的按钮。
 *
 * 扫码枪当键盘用：输入框收到 Enter 即录入。WebView 里没有摄像头解码能力，
 * 预览稿那个取景框只做视觉占位，真输入来源是扫码枪或手输 —— 提示文案如实这么写。
 *
 * 默认实盘数 = 账面数（扫到即「账实一致」起点），店员只改有差异的那几行。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var SIZE = 50;                 // 后端无分页，一次拉够；条码命中通常 1 条
  var state = { items: [], type: 'RANDOM', busy: false, seq: 0, patched: false };

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }

  function idxOf(productId) {
    for (var i = 0; i < state.items.length; i++) {
      if (state.items[i].productId === productId) return i;
    }
    return -1;
  }

  function diffTotal() {
    var t = 0;
    for (var i = 0; i < state.items.length; i++) {
      t += (state.items[i].actualQty - state.items[i].systemQty);
    }
    return t;
  }

  /* ---------- 首屏静态件改造（幂等，只在 enter 时跑一次） ----------
   * 预览稿这屏的标题/按钮/提示都是「别的功能」留下的：标题写死「盘点 · 3 号货架」、
   * 右上角写着「换货架」。lc_stocktake 既无货架列，后端也没有按货架取数的接口，
   * 留着按钮就是让人点了没反应。这里换成真存在的维度（FULL / RANDOM）。
   */
  function patchShell() {
    if (state.patched) return;
    var scr = el('s-scan');
    if (!scr) return;

    var t = el('stTitle');
    if (t) t.textContent = '扫码盘点';

    var shelfBtn = scr.querySelector('[data-stact="shelf"]');
    if (shelfBtn) {
      shelfBtn.textContent = '抽盘';
      shelfBtn.setAttribute('data-stact', 'mode');
      shelfBtn.title = '点击切换：抽盘（RANDOM）/ 全盘（FULL）';
    }

    var tip = el('stTip');
    if (tip) tip.textContent = '扫码枪或键盘输入条码，回车录入';

    // 生产实况：11 个在售商品里只有 2 个录了 barcode（store 1 实测），
    // 所以不能只让人扫 —— 手输名称/货号同样是有效入口，这句写进空态副标，不靠猜。
    var empty = el('stEmpty');
    if (empty) {
      var sub = empty.querySelector('span');
      if (sub) sub.textContent = '账面数取 merchant_product.stock · 没录条码的商品可手输名称或货号';
    }

    // 这屏已经接真数据了，别再挂「设计稿数据 / 数字不能用于对账」的横幅
    var bar = scr.querySelector('.dgbar');
    if (bar && bar.parentNode) bar.parentNode.removeChild(bar);

    state.patched = true;
  }

  /* ---------- 渲染 ---------- */

  function rowHtml(it, i) {
    var d = it.actualQty - it.systemQty;
    var dtxt = d === 0 ? '一致' : (d > 0 ? '+' + d + ' 盘盈' : d + ' 盘亏');
    var dcls = d === 0 ? 'ghost' : (d > 0 ? 'seal' : 'steel');
    return '<div class="item-row" data-sc="' + i + '">' +
      '<span class="nm">' + esc(it.name || ('商品#' + it.productId)) +
        '<small>' + esc(it.code || '无条码') + ' · 账面 ' + it.systemQty + '</small></span>' +
      '<input type="number" min="0" step="1" inputmode="numeric" data-scq="' + i + '"' +
        ' value="' + it.actualQty + '"' +
        ' style="width:62px;height:30px;text-align:center;border:1px solid #e8e9ee;border-radius:8px;' +
        'font-family:var(--mono);font-size:14px;color:#14161a;background:#fff">' +
      '<span class="tag ' + dcls + '"><i></i>' + esc(dtxt) + '</span>' +
      '<button class="btn sm ghost" data-scdel="' + i + '"' +
        ' style="height:30px;padding:0 9px;margin-left:2px">删</button>' +
      '</div>';
  }

  function render() {
    var box = el('stList');
    var empty = el('stEmpty');
    if (!box) return;

    box.innerHTML = state.items.map(rowHtml).join('');
    if (empty) empty.hidden = state.items.length > 0;

    var cn = el('stCount');
    if (cn) cn.textContent = '已扫 ' + state.items.length + ' 项';

    var dt = diffTotal();
    var de = el('stDiff');
    if (de) {
      de.textContent = '差异 ' + (dt > 0 ? '+' + dt : String(dt));
      de.style.color = dt === 0 ? '' : (dt > 0 ? '#c8332f' : '#3056d3');
    }

    var sn = el('stScanN');
    if (sn) sn.textContent = String(state.items.length);

    var sub = el('stSubmit');
    if (sub) {
      sub.disabled = state.busy || state.items.length === 0;
      sub.textContent = state.busy ? '提交中…' : '提交盘点单';
    }

    var mode = document.querySelector('#s-scan [data-stact="mode"]');
    if (mode) {
      mode.textContent = state.type === 'FULL' ? '全盘' : '抽盘';
    }
  }

  /* ---------- 扫码入库 ---------- */

  function accept(p) {
    var i = idxOf(p.id);
    if (i >= 0) {
      state.items[i].actualQty += 1;
      toast('「' + (p.name || '商品') + '」实盘 +1');
      render();
      return;
    }
    var sys = (p.stock === null || p.stock === undefined) ? 0 : Number(p.stock);
    state.items.push({
      productId: p.id,
      name: p.name,
      code: p.barcode || p.productNo || '',
      systemQty: sys,
      actualQty: sys          // 默认账实一致，只改有差异的
    });
    render();
  }

  function scan(code) {
    var kw = String(code || '').trim();
    if (!kw) return;
    if (state.busy) return;
    state.seq += 1;
    var my = state.seq;

    AppApi.products(kw, SIZE).then(function (r) {
      if (my !== state.seq) return;               // 后一次输入已经覆盖
      if (!r || !r.success) {
        toast((r && r.message) || '商品没查到');
        return;
      }
      var all = (r.frames || []).concat(r.lenses || []);
      if (!all.length) {
        toast('没找到「' + kw + '」，换个条码或后 6 位试试');
        return;
      }
      // 先认完全相等的条码/货号，再退到名称包含（后端 keyword 是模糊匹配）
      var low = kw.toLowerCase();
      var exact = null;
      for (var i = 0; i < all.length; i++) {
        var b = String(all[i].barcode || '').toLowerCase();
        var n = String(all[i].productNo || '').toLowerCase();
        if (b === low || n === low) { exact = all[i]; break; }
      }
      accept(exact || all[0]);
      if (!exact && all.length > 1) {
        toast('模糊匹配到 ' + all.length + ' 个，取了第一个；请核对');
      }
    }).catch(function () {
      toast('商品没查到，检查网络');
    });
  }

  /* ---------- 提交 ---------- */

  function submit() {
    if (state.busy) return;
    if (!state.items.length) { toast('还没扫到商品'); return; }
    state.busy = true;
    render();

    AppApi.createStocktake({
      stocktakeType: state.type,
      items: state.items.map(function (x) {
        return { productId: x.productId, actualQty: x.actualQty };
      })
    }).then(function (r) {
      state.busy = false;
      if (!r || !r.success) {
        render();
        toast((r && r.message) || '提交失败');
        return;
      }
      toast(r.message || ('盘点单已提交：' + (r.stocktakeNo || '')));
      state.items = [];
      render();
    }).catch(function () {
      state.busy = false;
      render();
      toast('提交失败，检查网络后重试');
    });
  }

  /* ---------- 事件 ---------- */

  document.addEventListener('keydown', function (e) {
    var t = e.target;
    if (!t || t.id !== 'stInput') return;
    if (e.key !== 'Enter') return;
    e.preventDefault();
    var v = String(t.value || '').trim();
    t.value = '';
    scan(v);
  });

  /* 实盘数就地更新：不重画整行，否则输入框每敲一位就丢焦点 */
  document.addEventListener('input', function (e) {
    var t = e.target;
    if (!t || !t.getAttribute) return;
    var i = t.getAttribute('data-scq');
    if (i === null) return;
    var n = parseInt(String(t.value || '').replace(/[^\d-]/g, ''), 10);
    if (isNaN(n) || n < 0) n = 0;
    state.items[Number(i)].actualQty = n;
    var dt = diffTotal();
    var de = el('stDiff');
    if (de) {
      de.textContent = '差异 ' + (dt > 0 ? '+' + dt : String(dt));
      de.style.color = dt === 0 ? '' : (dt > 0 ? '#c8332f' : '#3056d3');
    }
    var sub = el('stSubmit');
    if (sub) sub.disabled = state.items.length === 0;
  });

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;

    var del = t.closest('[data-scdel]');
    if (del) {
      e.preventDefault();
      var k = Number(del.getAttribute('data-scdel'));
      if (k >= 0 && k < state.items.length) {
        state.items.splice(k, 1);
        render();
      }
      return;
    }

    var act = t.closest('#s-scan [data-stact]');
    if (!act) return;
    var a = act.getAttribute('data-stact');
    if (a === 'submit') { e.preventDefault(); submit(); return; }
    if (a === 'more') {
      e.preventDefault();
      var inp = el('stInput');
      if (inp) inp.focus();
      return;
    }
    if (a === 'mode') {
      e.preventDefault();
      state.type = state.type === 'FULL' ? 'RANDOM' : 'FULL';
      render();
      toast(state.type === 'FULL' ? '全盘：整店商品' : '抽盘：抽到哪些算哪些');
    }
  });

  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'scan') return;
    patchShell();
    render();
  });

  /* 深链直接落在 #s-scan 时，screen:enter 已在脚本加载前广播过 → 补一次 */
  var scr = el('s-scan');
  if (scr && scr.classList && scr.classList.contains('on')) {
    patchShell();
    render();
  }
})();
