/* page-home-mkt-v5.js —— 工作台首页 v5「营销活动」段（LC-APP-HOME-V5-1229）
 * 接 GET /merchant/api/app/marketing/activities，无权限（403/导购）或失败整段不渲染；
 * 接口通但无活动显示诚实空态。服务端文本一律 textContent。
 */
(function () {
  'use strict';
  if (!window.AppToken || !AppToken.get()) return;
  var grp = document.getElementById('mkGrp');
  var sec = document.getElementById('mkSec');
  var sum = document.getElementById('mkSum');
  if (!grp || !sec || !window.AppApi || !AppApi.marketingActivities) return;

  var TYPE_META = {
    COUPON: { label: '优惠券', ic: '券' },
    FLASH:  { label: '秒杀', ic: '秒' },
    GROUP:  { label: '拼团', ic: '拼' }
  };
  function el(tag, cls, text) {
    var n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text != null) n.textContent = String(text);
    return n;
  }
  function money(it) {
    if (it.amount != null && it.amount !== '' && Number(it.amount) > 0) return '¥' + Number(it.amount);
    if (it.price != null && it.price !== '' && Number(it.price) > 0) return '¥' + Number(it.price);
    if (it.salePrice != null && it.salePrice !== '' && Number(it.salePrice) > 0) return '¥' + Number(it.salePrice);
    return '';
  }
  function sub(it) {
    var bits = [];
    if (it.statusCn) bits.push(String(it.statusCn));
    if (it.totalQty != null && it.totalQty !== '') {
      var issued = it.issuedQty != null ? it.issuedQty : '';
      bits.push(issued !== '' ? ('发 ' + issued + '/' + it.totalQty) : ('库存 ' + it.totalQty));
    }
    if (it.minAmount != null && it.minAmount !== '' && Number(it.minAmount) > 0) {
      bits.push('满 ' + Number(it.minAmount) + ' 可用');
    }
    return bits.join(' · ');
  }
  function itemRow(it, meta) {
    var price = money(it), s = sub(it);
    var tagText = it.running ? '进行中' : (it.statusCn || '未开始');
    var b = el('button', 'h5-row');
    b.type = 'button';
    b.appendChild(el('span', 'h5-ic' + (it.running ? '' : ' blue'), meta.ic));
    var tx = el('span', 'h5-tx');
    tx.appendChild(el('b', '', it.name || meta.label));
    if (s) tx.appendChild(el('small', '', s));
    b.appendChild(tx);
    if (price) b.appendChild(el('span', 'h5-px', price));
    b.appendChild(el('span', 'h5-tag' + (it.running ? '' : ' ghost'), tagText));
    return b;
  }
  function render(data) {
    var sections = (data && data.sections) || [];
    var rows = [];
    var running = Number(data.runningCount) || 0;
    var total = 0;
    sections.forEach(function (secItem) {
      var meta = TYPE_META[secItem.type] || { label: secItem.label || '活动', ic: '活' };
      var items = secItem.items || [];
      total += Number(secItem.total) || 0;
      if (!items.length) return;
      var hd = el('div', 'h5-subhd');
      hd.appendChild(el('b', '', meta.label));
      hd.appendChild(el('em', '', (Number(secItem.total) || 0) + ' 个 · 进行中 ' + (Number(secItem.runningCount) || 0)));
      rows.push(hd);
      items.forEach(function (it) { rows.push(itemRow(it, meta)); });
    });
    if (!rows.length) {
      rows.push(el('div', 'h5-empty', '本店还没有营销活动。在电脑端商家后台「营销中心」创建券 / 秒杀 / 拼团后，这里会显示实时状态。'));
    }
    sec.textContent = '';
    rows.forEach(function (r) { sec.appendChild(r); });
    grp.style.display = '';
    sec.style.display = '';
    if (sum) sum.textContent = total > 0 ? (running + ' 个进行中 · 共 ' + total + ' 个') : ('共 ' + total + ' 个');
  }

  AppApi.marketingActivities().then(function (r) {
    if (!r || !r.success) return;
    render(r.data || r);
  }).catch(function () {});
})();
