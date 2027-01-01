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

  var state = { list: [], byId: {}, kw: '', cat: '', seq: 0, loaded: false, shelfBusy: false };

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function toast(m) { if (typeof AppToast === 'function') AppToast(m); }

  /* 品类色标（2026-12-01）：按 type 优先给「框/片/成/阳/童」各自一色，扫一眼就能分品类；
     没有 type 时回退 productCategory。零库存另加红描边（out）。 */
  var ICON_BY_TYPE = {
    FRAME:      { k: 'frame', t: '框' },
    LENS:       { k: 'lens',  t: '片' },
    FINISHED:   { k: 'fin',   t: '成' },
    SUNGLASSES: { k: 'sun',   t: '阳' },
    KIDS:       { k: 'kids',  t: '童' }
  };
  var ICON_BY_CAT = {
    FRAME: { k: 'frame', t: '框' }, LENS: { k: 'lens', t: '片' },
    FINISHED: { k: 'fin', t: '成' }, CARE: { k: 'care', t: '护' }, SERVICE: { k: 'svc', t: '服' }
  };
  function icOf(p) {
    var c = (p && p.productCategory ? String(p.productCategory) : '').toUpperCase();
    var t = (p && p.type ? String(p.type) : '').toUpperCase();
    var nm = (p && p.name ? String(p.name) : '');
    var sun = t.indexOf('SUN') > -1 || c.indexOf('SUN') > -1 || /太阳镜|偏光|墨镜/.test(nm);
    if (sun) return { k: 'sun', t: '阳' };
    if (t === 'KIDS' || c.indexOf('KIDS') > -1 || c.indexOf('儿童') > -1 || /儿童/.test(nm)) return { k: 'kids', t: '童' };
    if (t === 'LENS' || c.indexOf('LENS') > -1 || c.indexOf('镜片') > -1) return { k: 'lens', t: '片' };
    if (t === 'FRAME' || c.indexOf('FRAME') > -1 || c.indexOf('镜框') > -1 || c.indexOf('镜架') > -1) return { k: 'frame', t: '框' };
    if (t === 'FINISHED' || c.indexOf('FINISHED') > -1 || c.indexOf('成镜') > -1) return { k: 'fin', t: '成' };
    if (c.indexOf('CARE') > -1 || c.indexOf('护理') > -1) return { k: 'care', t: '护' };
    if (c.indexOf('SERVICE') > -1 || c.indexOf('服务') > -1) return { k: 'svc', t: '服' };
    return { k: 'other', t: '品' };
  }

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
    var ic = icOf(p);
    var s = p.stock;
    var hasStock = !(s === null || s === undefined || s === '');
    var n = hasStock ? Number(s) : null;
    var zero = hasStock && !isNaN(n) && n <= 0;
    var sub = cat + (p.brand ? ' · ' + p.brand : '') + (p.barcode ? ' · ' + p.barcode : '');
    var price = F.money(p.retailPrice);
    return '<button class="entry" data-gd="' + esc(p.id) + '">' +
      '<span class="ic cat-' + ic.k + (zero ? ' out' : '') + '">' + esc(ic.t) + '</span>' +
      '<span class="tx"><b>' + esc(p.name || '未命名商品') + '</b>' +
      '<small>' + esc(sub) + '</small></span>' +
      '<span class="rt"><b>' + esc(price === null ? '—' : price) + '</b><br>' +
      '<b' + (zero ? ' style="color:var(--seal)"' : '') + '>' +
      esc(hasStock ? (isNaN(n) ? '—' : n + ' 件') : '—') + '</b></span>' +
      '</button>';
  }

  /* 厂家级口径说明：列表里的商品是本厂家下全部门店共用的，
     不加这句店员会以为这是「本店商品清单」。
     容器由 JS 动态插在列表上方（不改编 goods.html 的 DOM，零 html 改动），
     复用既有 .tag amber + .menote，不新增任何 CSS 规则。 */
  function paintScope(notice) {
    var list = el('gdList');
    if (!list) return;
    var box = el('gdScope');
    if (!box) {
      box = document.createElement('div');
      box.id = 'gdScope';
      box.style.display = 'none';
      box.style.margin = '0 2px 8px';
      if (list.parentNode) list.parentNode.insertBefore(box, list);
    }
    if (!notice) { box.innerHTML = ''; box.style.display = 'none'; return; }
    box.style.display = 'block';
    box.innerHTML = '<span class="tag amber">厂家级口径</span> ' +
      '<span class="menote" style="display:inline;margin:0">' + esc(notice) + '</span>';
  }

  /* ---------- 顶部品类切换（2026-12-01） ---------- */
  var CAT_LABEL = { frame: '镜框', lens: '镜片', fin: '成镜', sun: '太阳镜', kids: '儿童', care: '护理', svc: '服务', other: '未分类' };

  function viewList() {
    if (!state.cat) return state.list;
    return state.list.filter(function (p) { return icOf(p).k === state.cat; });
  }

  function paintChips() {
    var list = el('gdList');
    if (!list || !list.parentNode) return;
    var box = el('gdCat');
    if (!box) {
      box = document.createElement('div');
      box.id = 'gdCat';
      box.className = 'gcats';
      var anchor = el('gdScope') || list;
      list.parentNode.insertBefore(box, anchor);
      box.addEventListener('click', function (e) {
        var b = e.target.closest ? e.target.closest('button[data-cat]') : null;
        if (!b) return;
        state.cat = b.getAttribute('data-cat') || '';
        paintChips();
        renderList();
        try { var sc = document.querySelector('.screen.on .scroll') || document.querySelector('.scroll'); if (sc) sc.scrollTop = 0; } catch (err) {}
      });
    }
    var counts = {}, total = state.list.length;
    state.list.forEach(function (p) { var k = icOf(p).k; counts[k] = (counts[k] || 0) + 1; });
    var order = ['frame', 'sun', 'fin', 'lens', 'kids', 'care', 'svc', 'other'];
    var html = '<button data-cat=""' + (state.cat ? '' : ' class="on"') + '>全部<b>' + total + '</b></button>';
    order.forEach(function (k) {
      if (!counts[k]) return;
      html += '<button data-cat="' + k + '"' + (state.cat === k ? ' class="on"' : '') + '>' +
        CAT_LABEL[k] + '<b>' + counts[k] + '</b></button>';
    });
    box.innerHTML = html;
  }

  function renderList() {
    var box = el('gdList');
    if (!box) return;
    paintChips();
    var arr = viewList();
    var cnt = el('gdCnt');
    if (cnt) {
      cnt.textContent = state.kw
        ? ('搜「' + state.kw + '」' + arr.length + ' 个')
        : (arr.length + ' 个');
    }
    if (!arr.length) {
      box.innerHTML = '<div class="mempty">' +
        (state.kw ? '没搜到匹配「' + esc(state.kw) + '」的商品' : (state.cat ? '这个品类暂时没有在售商品' : '这家店还没有在售商品')) +
        '<br><span>' + (state.kw ? '换个名称 / 条码 / 货号 / 品牌再试' : '商品由电脑端建档，App 可上架/下架到商城') +
        '</span></div>';
      return;
    }
    box.innerHTML = arr.map(rowHtml).join('');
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
    var on = p.shelfLabel === '在架';
    var d = document.createElement('div');
    d.className = 'memask';
    d.id = 'gdMask';
    d.innerHTML = '<div class="mecard">' +
      '<h3>' + esc(p.name || '未命名商品') + '</h3>' +
      '<p>' + esc(catOf(p)) + (p.brand ? ' · ' + esc(p.brand) : '') +
      ' · 售价 ' + esc(F.money(p.retailPrice) || '—') + '</p>' +
      row('商城状态', p.shelfLabel || '已下架') +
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
      /* 上架按钮放详情卡，不放列表行：列表行整块是 <button class="entry">，
         套 button 是非法 HTML 且会抢点击事件。 */
      '<div class="mebtn">' +
      '<button class="btn ' + (on ? 'ghost' : '') + '" data-gdshelf="' + esc(p.id) + '"' +
      ' data-gdshelfact="' + (on ? 'OFF' : 'ON') + '">' +
      (on ? '从商城下架' : '上架到商城') + '</button>' +
      '<button class="btn ghost" data-gdclose="1">关闭</button></div>' +
      '</div>';
    document.body.appendChild(d);
    d.addEventListener('click', function (e) {
      if (e.target === d || (e.target.closest && e.target.closest('[data-gdclose]'))) closeOne();
    });
  }

  /* 执行上架/下架：ON=上架 INACTIVE→ACTIVE，OFF=下架 ACTIVE→INACTIVE。
     动作不可逆（顾客端立刻可见），所以执行前再确认一次，不做「一点就生效」。 */
  function doShelf(id, action, btn) {
    var p = state.byId[id];
    if (!p || state.shelfBusy) return;
    var name = p.name || '该商品';
    var tip = action === 'ON'
      ? '把「' + name + '」上架到商城？上架后本厂家下全部门店的顾客都能看到。'
      : '把「' + name + '」从商城下架？顾客端将不再展示。';
    /* AppConfirm 的真实签名：收 {title,message,okText,danger} 返回 Promise<boolean>。
       2026-11-18 修：此前按 (字符串, 回调) 调用 —— 弹窗不显示文案、回调永不触发，
       真机上点了「确定」什么都不会发生。 */
    if (typeof AppConfirm === 'function') {
      AppConfirm({
        title: action === 'ON' ? '确认上架' : '确认下架',
        message: tip,
        okText: action === 'ON' ? '确认上架' : '确认下架'
      }).then(function (ok) {
        if (ok) sendShelf(id, action, btn);
      });
      return;
    }
    if (!window.confirm(tip)) return;
    sendShelf(id, action, btn);
  }

  function sendShelf(id, action, btn) {
    if (state.shelfBusy) return;
    state.shelfBusy = true;
    var old = btn ? btn.textContent : '';
    if (btn) { btn.disabled = true; btn.textContent = '处理中…'; }
    AppApi.productShelf(id, action).then(function (r) {
      state.shelfBusy = false;
      if (btn) { btn.disabled = false; btn.textContent = old; }
      if (!r || !r.success) {
        toast((r && r.message) || '操作失败，请稍后重试');
        return;
      }
      toast(r.message || '已完成');
      if (r.scopeNotice) toast(r.scopeNotice);
      closeOne();
      load(state.kw);
    }).catch(function () {
      state.shelfBusy = false;
      if (btn) { btn.disabled = false; btn.textContent = old; }
      toast('网络异常，操作没执行');
    });
  }

  /* ---------- 加载 ---------- */

  function load(kw) {
    var my = ++state.seq;
    state.kw = kw || '';
    /* 2026-11-18：改用 /products/shelf-list。
       为什么不用原来的 /products：那个端点被 6 个屏共用（开单选品 / 扫码建单 / 进销存…），
       内部是 findByStatus("ACTIVE")，只给在架商品 —— 那是营收关键路径，混入已下架商品
       会让店员给已下架商品开单。要上架的货恰恰是「已下架」的那批，只能从新端点拿。 */
    AppApi.productShelfList().then(function (r) {
      if (my !== state.seq) return;             // 竞态：只认最后一次
      if (!r || !r.success) {
        toast((r && r.message) || '商品加载失败，下拉重试');
        return;
      }
      var all = r.list || [];
      // 防御：同 id 重复时只留一条
      var seen = {}, list = [];
      for (var i = 0; i < all.length; i++) {
        var id = all[i].id;
        if (id !== null && id !== undefined) {
          if (seen[id]) continue;
          seen[id] = 1;
        }
        list.push(all[i]);
      }
      // 关键词过滤放在前端：AppApi.productShelfList() 按签名只取全量，
      // 搜索框原来依赖服务端 keyword，现在改成本地过滤同一份清单（口径不变）。
      var kw = state.kw;
      if (kw) {
        var lower = kw.toLowerCase();
        list = list.filter(function (p) {
          var hay = [p.name, p.brand, p.productCode, p.productNo].join(' ');
          return String(hay).toLowerCase().indexOf(lower) >= 0;
        });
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
      paintScope(r.scopeNotice);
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
    /* 2026-11-18 修：上架按钮的点击委托原本完全没绑（只有 data-gd / data-gdclose 两条），
       真机上点「上架到商城」毫无反应。放在 data-gd 之前判断：按钮在详情卡里，不在列表行里。 */
    var sh = t.closest('[data-gdshelf]');
    if (sh) {
      doShelf(sh.getAttribute('data-gdshelf'),
              sh.getAttribute('data-gdshelfact'), sh);
      return;
    }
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

  /* 2027-01-01 新增商品建档成功后广播刷新，保留当前搜索词与品类筛选 */
  document.addEventListener('goods:reload', function () { load(state.kw); });
})();


/* ---------- v9b：底部技术说明默认折叠 ---------- */
(function () {
  var n = document.getElementById('gdNote');
  if (!n) return;
  n.addEventListener('click', function (e) {
    if (e.target.closest && e.target.closest('a')) return;
    n.classList.toggle('open');
  });
})();
