/* ======================================================================
 * 手动开单 · 数据层（新增）
 * 设计稿的 DOM / class / onclick 一行未改。
 * 特别说明：**金额算法（calc/backCalc/applyCpn）全部保留设计稿原版**，
 * 它是照抄后台 guide-orders.html 的（含「限制打折商品不乘整体折扣」）。
 * 提交时不重算，只把原始项与折扣参数交给后端 GuideOrderPricingService 算一次，
 * 前后两边结果必须一致 —— 不一致时以后端为准并提示。
 * ====================================================================== */
(function () {
  'use strict';
  var F = AppFmt;
  if (!AppToken.get()) { location.href = 'login.html'; return; }

  var sc = document.getElementById('sc1');
  var PICKED = [];        // 已选商品 [{id,name,price,qty,discount,notDiscountable,itemType}]
  var FROM_TRYON = null;

  /* 从记录页跳过来时带试戴信息（试戴表只有顾客+镜架，没有处方） */
  try {
    var raw = sessionStorage.getItem('lc_from_tryon');
    if (raw) {
      FROM_TRYON = JSON.parse(raw);
      sessionStorage.removeItem('lc_from_tryon');
    }
  } catch (e) { FROM_TRYON = null; }

  /* ---------- 表单填值：用设计稿的 fieldOf 按 label 定位，不新增 DOM ---------- */
  function setField(label, val) {
    var el = fieldOf(sc, label);
    if (el) { el.value = val === null || val === undefined ? '' : val; }
    return el;
  }
  function getField(label) {
    var el = fieldOf(sc, label);
    return el ? el.value.trim() : '';
  }

  /* ---------- 已选商品表格 ----------
     行的 DOM 结构照抄设计稿（7 列：标记/名称/单价/数量/小计/折扣/删除），
     这样设计稿原版 calc() 能直接用上 —— 它遍历 tr 取 ins[0]=单价 ins[1]=数量、
     再找 input[disabled] 判断「限制打折」，列序变了它就全算错。 */
  function paintTable() {
    var tb = document.getElementById('items1');
    if (!tb) return;
    if (!PICKED.length) {
      // 空态：必须给 input，否则 calc() 里 ins[0].value 会抛 "reading 'value'"
      tb.innerHTML = '<tr><td></td>' +
        '<td class="nm"><div class="nm-t">还没选商品</div>' +
          '<div class="sub">点上方「搜索商品」或「＋ 现场建档」</div></td>' +
        '<td><input value="0" readonly></td><td><input value="1" readonly></td>' +
        '<td>¥0.00</td><td><input value="100" readonly></td>' +
        '<td class="del" style="opacity:.3">✕</td></tr>';
      if (typeof calc === 'function') calc(1);
      return;
    }
    var html = '';
    PICKED.forEach(function (it, i) {
      var mark = it.notDiscountable ? '<td class="no-lock">🔒</td>'
        : (it.builtNew ? '<td>🆕</td>' : '<td></td>');
      var sub = it.notDiscountable ? ('¥' + F.money0(it.price) + ' · 不参与打折')
              : ('¥' + F.money0(it.price));
      html += '<tr>' + mark +
        '<td class="nm"><div class="nm-t">' + F.esc(it.name) + '</div>' +
          '<div class="sub">' + sub + '</div></td>' +
        '<td><input value="' + it.price + '" oninput="upd(' + i + ',1,this.value)"></td>' +
        '<td><input value="' + (it.qty || 1) + '" oninput="upd(' + i + ',2,this.value)"></td>' +
        '<td class="sub" style="font-weight:600">¥' +
          ((it.price || 0) * (it.qty || 1)).toFixed(2) + '</td>' +
        (it.notDiscountable
          ? '<td><input value="' + (it.discount === null ? '—' : it.discount) + '" disabled></td>'
          : '<td><input value="' + (it.discount === null ? '—' : it.discount) +
            '" oninput="upd(' + i + ',3,this.value)"></td>') +
        '<td class="del" onclick="delIt(' + i + ')">✕</td>' +
      '</tr>';
    });
    tb.innerHTML = html;
    if (typeof calc === 'function') calc(1);
  }

  /* 表格内联编辑 → 同步到 PICKED（设计稿的 calc 会重算金额） */
  function upd(i, f, v) {
    var it = PICKED[i];
    if (!it) return;
    if (f === 1) it.price = parseFloat(v) || 0;
    if (f === 2) it.qty = parseInt(v, 10) || 1;
    if (f === 3) it.discount = parseFloat(v);
    if (typeof calc === 'function') calc(1);
  }
  function delIt(i) { PICKED.splice(i, 1); paintTable(); }
  /* 设计稿原有 delItem(this)：从 DOM 反查下标 */
  function delItem(el) {
    var tr = el.closest ? el.closest('tr') : null;
    var idx = tr ? Array.prototype.indexOf.call(tr.parentNode.children, tr) : -1;
    if (idx >= 0) delIt(idx);
  }

  /* ---------- 商品搜索：接后台已有的 search-frames / search-lenses ---------- */
  function doSearch(kw) {
    if (!kw) { toast(sc, '输入商品名或条码再搜'); return; }
    AppApi.products(kw).then(function (r) {
      if (!r.success) { toast(sc, r.message || '搜索失败'); return; }
      // 接口按 type=='FRAME' || productCategory=='镜框' 双条件分了 frames/lenses（后台同口径）
      var all = (r.frames || []).concat(r.lenses || [])
        .filter(function (x) { return x && x.name; });
      if (!all.length) {
        toast(sc, '没搜到「' + kw + '」—— 可点「＋ 现场建档」新建');
        return;
      }
      // 搜到直接加进表格（多选：搜一次加一批，符合后台开单页的操作习惯）
      all.slice(0, 8).forEach(function (x) {
        addItem({
          id: x.id,
          name: x.name || x.frameName || x.lensName,
          price: x.retailPrice !== undefined ? x.retailPrice : (x.price || 0),
          // need_processing 是 bit(1) 且三态：01=需要加工 / NULL=没勾。NULL ≠ 0
          itemType: x.productCategory || null,
          isFrame: (r.frames || []).indexOf(x) >= 0,
          // need_processing 是 Boolean 可空：true=需要 / false=明确不需要 / null=没勾（≠不需要）
          needProcessing: x.needProcessing,
          notDiscountable: !!x.notDiscountable,
          discount: x.notDiscountable ? null : 100,
          stock: x.stock
        });
      });
      toast(sc, '已加入 ' + Math.min(8, all.length) + ' 件');
    });
  }

  function addItem(it) {
    it.qty = it.qty || 1;
    PICKED.push(it);
    paintTable();
  }

  /* ---------- 现场建档：名称+售价+标签照三项必填 ---------- */
  function mkProd() {
    var n = prompt('商品名（必填）');
    if (!n) return;
    var p = prompt('售价（必填）', '0');
    if (p === null) return;
    if (isNaN(parseFloat(p))) { toast(sc, '售价必须是数字'); return; }
    // 标签照是店长事后审价格填得对不对的唯一依据，没有照片的建档一律拦住
    var inp = document.createElement('input');
    inp.type = 'file'; inp.accept = 'image/*';
    inp.style.display = 'none';
    document.body.appendChild(inp);
    inp.addEventListener('change', function () {
      var f = inp.files && inp.files[0];
      document.body.removeChild(inp);
      if (!f) { toast(sc, '⛔ 必须拍商品标签照才能建档 —— 没照片店长事后没法审价格'); return; }
      addItem({
        id: null, name: n.trim(), price: parseFloat(p), qty: 1,
        notDiscountable: false, discount: 100, builtNew: true, tagPhoto: f.name
      });
      toast(sc, '已建档并加入：' + n.trim() + '（标签照 ' + f.name + '）');
    });
    inp.click();
  }

  /* ---------- 提交：走后端算价，不用设计稿的本地结果 ---------- */
  function submit1() {
    var go = document.getElementById('go1');
    if (go && go.classList.contains('dis')) {
      toast(go, '请先选商品 / 补齐必填项');
      return;
    }
    if (!PICKED.length) { toast(go, '⛔ 还没选商品'); return; }

    // 必填项逐个检查，差什么说什么
    var name = getField('姓名'), phone = getField('电话');
    var miss = [];
    if (!name) miss.push('姓名');
    if (!phone) miss.push('电话');
    // 设计稿里电话是脱敏占位（138****6666），真提交必须是完整 11 位
    if (phone && phone.indexOf('*') > -1) miss.push('电话是脱敏占位，请填完整 11 位手机号');
    else if (phone && !/^1\d{10}$/.test(phone)) miss.push('手机号格式不对');
    if (miss.length) { toast(go, '⛔ 还差：' + miss.join(' · ')); return; }

    var rx = {
      rightSph: numOrNull(fieldOf(sc, '右眼度数')),
      rightCyl: numOrNull(fieldOf(sc, '右眼散光')),
      leftSph: numOrNull(fieldOf(sc, '左眼度数')),
      leftCyl: numOrNull(fieldOf(sc, '左眼散光'))
    };
    var hasAny = rx.rightSph !== null || rx.leftSph !== null;

    var payload = {
      consumerName: name,
      consumerPhone: phone,
      items: PICKED,
      processingFee: parseFloat(getField('加工费')) || 0,
      discount: parseFloat(getField('整体折扣')) || 100,
      paymentMethod: getField('支付方式') || 'CASH',
      pickupMethod: getField('取镜方式') || 'STORE_PICKUP',
      applyFirstOrder: !!document.getElementById('tg1'),
      prescription: hasAny ? rx : null
    };
    // 地址：选了快递才要
    var addr = document.getElementById('addr1');
    if (addr && addr.offsetParent !== null && addr.value.trim()) payload.shippingAddress = addr.value.trim();

    go.textContent = '提交中…';
    AppApi.createOrder(payload).then(function (r) {
      if (r && r.success) {
        toast(go, '✅ 已开单 ' + (r.orderNo || '') + ' 实收 ' + F.money0(r.actualPayAmount));
        PICKED = [];
        setTimeout(function () { location.href = 'orders.html?id=' + r.orderId; }, 1200);
      } else {
        go.textContent = '确认开单';
        toast(go, (r && r.message) || '开单失败');
      }
    }).catch(function () {
      go.textContent = '确认开单';
      toast(go, '请求异常，请重试');
    });
  }

  function numOrNull(el) {
    if (!el) return null;
    var v = el.value.trim();
    if (!v) return null;
    var n = parseFloat(v);
    return isNaN(n) ? null : n;
  }
  function submit2() { submit1(); }

  /* ---------- 从试戴记录带入 ---------- */
  if (FROM_TRYON) {
    setField('姓名', FROM_TRYON.consumerName || '');
    setField('电话', FROM_TRYON.consumerPhone || '');
    var extra = FROM_TRYON.frameName ? ('试戴镜架：' + FROM_TRYON.frameName) : '';
    toast(sc, '已带入顾客与手机号。' + extra +
      ' 注意：试戴记录表没有处方字段，度数要另外验光或手填');
  }

  if (document.getElementById('items1')) paintTable();
  window.__READY = true;
})();
