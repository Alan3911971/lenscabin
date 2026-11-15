/* split-src/page-goods.js —— 商品（s-goods）接真数据（P0 第 8 屏，2026-11-09）
 *
 * 数据源只有一个：GET /merchant/api/app/products?keyword=&size=
 *   返回 {success, frames[], lenses[], total}
 *   每项字段：id / name / brand / retailPrice / costPrice / stock / type /
 *             productCategory / barcode / productNo / notDiscountable / needProcessing
 *
 * ★ 接口实况（读 MerchantAppReadController#products 源码 + 生产数据核实）：
 *   1. **没有 page 参数**。服务端 productRepo.findByStatus("ACTIVE") 取全量后按 size 截断，
 *      total 是 frames.size()+lenses.size()，即**本次返回条数，不是全库总数**。
 *      size 不传默认 30 —— 商品多的门店会静默少货、而 total 看着「自洽」。
 *      本页显式传 SIZE=200，并在「返回条数 == SIZE」时标可能被截断。
 *   2. **没有 ORDER BY**（findByStatus 无排序）。预览稿的「最近商品」是编的 ——
 *      接口给不出「最近」，所以本页按名称排序（前端加工，不伪造时间）。
 *   3. **没有返回 safetyStock**（表 lc_merchant_product 有该列，实体默认 10）。
 *      所以「低于安全库存」算不出来，不能拿 10 硬编码冒充 —— 不同商品阈值不同。
 *      本页只给 stock 能支撑的硬指标：零库存条数、最低库存。
 *   4. **frames/lenses 的分组不是「镜架/镜片」**。分组判据是 isLensProduct：
 *      type=LENS 或 type 为空且名称像镜片（含「镜片/隐形/护理液/美瞳/老花镜/近视镜」…）。
 *      生产实测 lenses 里混着「渐进多焦点老花镜」（成镜）和「隐形眼镜护理液」——
 *      把它们叫「镜片」是错的。所以本页**不用接口的分组名**，按 productCategory
 *      （FRAME/LENS/FINISHED/CARE）打真实分类标签。
 *   5. 预览稿的「配镜套餐 / 品牌 / 分类」三个 tab、进销存 4 键、「新增」按钮都没有
 *      App 端接口（进销存属第 2 批；quick-create 是 OPERATOR 及以上的写操作且必须拍照），
 *      生成期已整段删除，本文件不处理。
 *
 * 中文分类映射取生产 GROUP BY product_category 的真值：FRAME/LENS/FINISHED/CARE。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var CAT_CN = { FRAME: '镜框', LENS: '镜片', FINISHED: '成镜', CARE: '护理', SERVICE: '服务' };
  var SIZE = 200;          // 接口无分页，一次拉够；到顶就提示可能截断
  var DEBOUNCE = 300;

  var state = { list: [], byId: {}, kw: '', seq: 0, loaded: false };

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }

  function catOf(p) {
    var c = p && p.productCategory ? String(p.productCategory).toUpperCase() : '';
    return CAT_CN[c] || (c || '未分类');
  }

  /* ---------- 顶部三格 ---------- */

  function cell(n, label, cls) {
    return '<div style="cursor:default"><div class="n' + (cls ? ' ' + cls : '') + '">' +
      esc(n) + '</div><div class="l">' + esc(label) + '</div></div>';
  }

  function paintLedger(list, truncated) {
    var box = el('gdLedger');
    if (!box) return;
    var zero = 0, min = null, known = 0;
    for (var i = 0; i < list.length; i++) {
      var s = list[i].stock;
      if (s === null || s === undefined || s === '') continue;
      var n = Number(s);
      if (isNaN(n)) continue;
      known++;
      if (n <= 0) zero++;
      if (min === null || n < min) min = n;
    }
    box.innerHTML =
      cell(list.length + (truncated ? '+' : ''), '在售 SKU') +
      cell(zero, '零库存', zero > 0 ? 'alert' : (known ? 'zero' : '')) +
      cell(min === null ? '—' : min, '最低库存（件）');
    var top = el('gdTop');
    if (top) top.textContent = list.length + (truncated ? '+' : '') + ' 个';
  }

  /* ---------- 列表 ---------- */

  function rowHtml(p) {
    var cat = catOf(p);
    var s = p.stock;
    var hasStock = !(s === null || s === undefined || s === '');
    var n = hasStock ? Number(s) : null;
    var zero = hasStock && !isNaN(n) && n <= 0;
    var sub = cat + (p.brand ? ' · ' + p.brand : '') + (p.barcode ? ' · ' + p.barcode : '');
    var price = F.money(p.retailPrice);
    return '<button class="entry" data-gd="' + esc(p.id) + '">' +
      '<span class="ic' + (zero ? ' seal' : '') + '">' + esc(cat.charAt(0)) + '</span>' +
      '<span class="tx"><b>' + esc(p.name || '未命名商品') + '</b>' +
      '<small>' + esc(sub) + '</small></span>' +
      '<span class="rt"><b>' + esc(price === null ? '—' : price) + '</b><br>' +
      '<b' + (zero ? ' style="color:var(--seal)"' : '') + '>' +
      esc(hasStock ? (isNaN(n) ? '—' : n + ' 件') : '—') + '</b></span>' +
      '</button>';
  }

  function renderList() {
    var box = el('gdList');
    if (!box) return;
    var cnt = el('gdCnt');
    if (cnt) {
      cnt.textContent = state.kw
        ? ('搜「' + state.kw + '」' + state.list.length + ' 个')
        : (state.list.length + ' 个');
    }
    if (!state.list.length) {
      box.innerHTML = '<div class="mempty">' +
        (state.kw ? '没搜到匹配「' + esc(state.kw) + '」的商品' : '这家店还没有在售商品') +
        '<br><span>' + (state.kw ? '换个名称 / 条码 / 货号 / 品牌再试' : '商品由电脑端建好上架，App 只能查') +
        '</span></div>';
      return;
    }
    box.innerHTML = state.list.map(rowHtml).join('');
  }

  /* ---------- 说明 ---------- */

  function paintNote(list, truncated) {
    var box = el('gdNote');
    if (!box) return;
    var html =
      '<b>条数</b>：接口 <code>/products</code> 只有 keyword + size，<b>没有分页</b>，' +
      '本页一次拉 ' + SIZE + ' 条';
    if (truncated) {
      html += '，<b style="color:var(--seal)">已经拉满 ' + SIZE + ' 条，可能还有商品没显示</b>' +
        '（接口的 total 只是本次返回条数，不是全库总数）';
    }
    html += '。<br>' +
      '<b>顺序</b>：服务端 <code>findByStatus("ACTIVE")</code> 没有 ORDER BY，' +
      '预览稿的「最近商品」给不出来 —— 本页按名称排序。<br>' +
      '<b>没上屏的数</b>：「低于安全库存」算不出，接口没返回 <code>safetyStock</code>' +
      '（表里有该列、实体默认 10，但每个商品的实际阈值不同，硬编码就是编数）；' +
      '「本月待盘」App 端没有盘点接口（第 2 批）。<br>' +
      '<b>没有入口的</b>：配镜套餐 / 品牌 / 分类三个 tab 无 App 接口；' +
      '入库 / 出库 / 盘点 / 总览在第 2 批；「新增」走 <code>/products/quick-create</code>' +
      '（OPERATOR 及以上、不含导购，且必须拍照留档），本轮不做。';
    box.innerHTML = html;
  }

  /* ---------- 详情弹层 ---------- */

  function row(label, value) {
    return '<div class="gdrow"><span>' + esc(label) + '</span><span>' +
      esc(value === null || value === undefined || value === '' ? '—' : value) + '</span></div>';
  }

  function closeOne() {
    var m = el('gdMask');
    if (m && m.parentNode) m.parentNode.removeChild(m);
  }

  function openOne(id) {
    var p = state.byId[id];
    if (!p) return;
    closeOne();
    var d = document.createElement('div');
    d.className = 'memask';
    d.id = 'gdMask';
    d.innerHTML = '<div class="mecard">' +
      '<h3>' + esc(p.name || '未命名商品') + '</h3>' +
      '<p>' + esc(catOf(p)) + (p.brand ? ' · ' + esc(p.brand) : '') +
      ' · 售价 ' + esc(F.money(p.retailPrice) || '—') + '</p>' +
      row('库存', (p.stock === null || p.stock === undefined || p.stock === '')
        ? null : p.stock + ' 件') +
      row('条码', p.barcode) +
      row('货号', p.productNo) +
      row('分类码', p.productCategory ? esc(catOf(p)) : null) +
      row('是否参与折扣', p.notDiscountable === true
        ? '不参与（整单折扣不含它）'
        : (p.notDiscountable === false ? '参与' : null)) +
      row('是否需加工', p.needProcessing === true
        ? '需要'
        : (p.needProcessing === false ? '不需要' : '未设置（bit 三态：NULL 不等于否）')) +
      '<div class="mebtn"><button class="btn ghost" data-gdclose="1">关闭</button></div>' +
      '</div>';
    document.body.appendChild(d);
    d.addEventListener('click', function (e) {
      if (e.target === d || (e.target.closest && e.target.closest('[data-gdclose]'))) closeOne();
    });
  }

  /* ---------- 加载 ---------- */

  function load(kw) {
    var my = ++state.seq;
    state.kw = kw || '';
    AppApi.products(state.kw, SIZE).then(function (r) {
      if (my !== state.seq) return;             // 竞态：只认最后一次
      if (!r || !r.success) {
        toast((r && r.message) || '商品加载失败，下拉重试');
        return;
      }
      var all = (r.frames || []).concat(r.lenses || []);
      // 防御：同 id 在两个分组里都出现时只留一条（服务端是 if/else，理论上不会）
      var seen = {}, list = [];
      for (var i = 0; i < all.length; i++) {
        var id = all[i].id;
        if (id !== null && id !== undefined) {
          if (seen[id]) continue;
          seen[id] = 1;
        }
        list.push(all[i]);
      }
      // 按名称排序（接口无 ORDER BY，前端给一个稳定且不伪造时间的顺序）
      list.sort(function (a, b) {
        return String(a.name || '').localeCompare(String(b.name || ''), 'zh-Hans-CN');
      });
      var byId = {};
      list.forEach(function (p) { byId[String(p.id)] = p; });
      state.list = list;
      state.byId = byId;
      state.loaded = true;
      var truncated = all.length >= SIZE;
      paintLedger(list, truncated);
      renderList();
      paintNote(list, truncated);
    }).catch(function () {
      if (my !== state.seq) return;
      toast('网络异常，商品没拉到');
    });
  }

  /* ---------- 事件 ---------- */

  var timer = null;
  document.addEventListener('input', function (e) {
    var t = e.target;
    if (!t || t.id !== 'gdKw') return;
    var kw = String(t.value || '').trim();
    if (timer) clearTimeout(timer);
    timer = setTimeout(function () { load(kw); }, DEBOUNCE);
  });

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var one = t.closest('[data-gd]');
    if (one) { openOne(one.getAttribute('data-gd')); return; }
    if (t.closest('[data-gdclose]')) { closeOne(); return; }
  });

  document.addEventListener('screen:enter', function (e) {
    var id = e && e.detail && e.detail.id;
    if (id === 'goods' && !state.loaded) load('');
    if (id !== 'goods' && el('gdMask')) closeOne();
  });

  /* ---------- 启动 ---------- */
  // goods.html 的默认屏就是 s-goods，落地即拉（不像 home 页要等进屏）
  var scr = el('s-goods');
  if (scr && scr.classList && scr.classList.contains('on')) load('');
})();
