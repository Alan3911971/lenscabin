/* page-home-mkt.js —— 工作台首页「营销活动」段接真实数据（LC-APP-HOME-IA-1229）
 *
 * 为什么有这段：
 *   首页原有一段写死的演示营销数据（依视路 ¥169 / 学生套餐 ¥399 / 满800减100 / 非球面 ¥199），
 *   标题却写「3 在跑 · 1 待审」。店员会把演示数字当成真实经营数据 —— 这违反项目铁律
 *   「不许拿演示数字冒充真实经营数据」（page-home.js 头部铁律 2）。
 *   本段改为接 GET /merchant/api/app/marketing/activities：该接口汇总本店真实的
 *   券 / 秒杀 / 拼团，并自带「不摆假待审列表」的口径（见 MerchantAppMarketingController）。
 *
 * 角色边界：
 *   该接口类级 @RequireAppRole(MANAGER) —— 导购调用返回 403。
 *   按项目既有惯例（applyContentCell：数字照实显示但不给点不通的入口），
 *   导购看不到营销段（整段不渲染），不做「点了报 403」的假入口。
 *
 * 空态口径：
 *   接口通、但本店没有活动 → 显示「本店还没有营销活动」，不占位、不补 0。
 *   接口不可用（403 / 网络异常）→ 整段不渲染，绝不显示假内容。
 */
(function () {
  'use strict';
  if (!window.AppToken || !AppToken.get()) return;

  var grp = document.getElementById('mkGrp');
  var sec = document.getElementById('mkSec');
  var sum = document.getElementById('mkSum');
  if (!grp || !sec || !window.AppApi || !AppApi.marketingActivities) return;

  var esc = (window.AppFmt && AppFmt.esc) ? function (s) { return AppFmt.esc(s); }
    : function (s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c];
    }); };

  var TYPE_META = {
    COUPON: { label: '优惠券', go: 'coupon', ic: '券' },
    FLASH:  { label: '秒杀',   go: 'seckill', ic: '秒' },
    GROUP:  { label: '拼团',   go: 'groupbuy', ic: '拼' }
  };

  function money(it) {
    // 券有面额、秒杀/拼团有活动价；接口给了哪个用哪个，都没有就不写价格（不编）。
    if (it.amount != null && it.amount !== '' && Number(it.amount) > 0) {
      return '¥' + Number(it.amount);
    }
    if (it.price != null && it.price !== '' && Number(it.price) > 0) {
      return '¥' + Number(it.price);
    }
    if (it.salePrice != null && it.salePrice !== '' && Number(it.salePrice) > 0) {
      return '¥' + Number(it.salePrice);
    }
    return '';
  }

  function sub(it) {
    var bits = [];
    if (it.statusCn) bits.push(String(it.statusCn));
    if (it.totalQty != null && it.totalQty !== '') {
      var issued = it.issuedQty != null ? it.issuedQty : '';
      if (issued !== '') bits.push('发 ' + issued + '/' + it.totalQty);
      else bits.push('库存 ' + it.totalQty);
    }
    if (it.minAmount != null && it.minAmount !== '' && Number(it.minAmount) > 0) {
      bits.push('满 ' + Number(it.minAmount) + ' 可用');
    }
    return bits.join(' · ');
  }

  function itemHtml(it, meta) {
    var price = money(it);
    var s = sub(it);
    var tagCls = it.running ? 'jade' : 'ghost';
    var tagText = it.running ? '进行中' : (it.statusCn || '未开始');
    return '<div class="mkrow">' +
      '<span class="ic ' + (it.running ? 'jade' : 'steel') + '">' + esc(meta.ic) + '</span>' +
      '<span class="tx"><b>' + esc(it.name || meta.label) + '</b>' +
      (s ? '<small>' + esc(s) + '</small>' : '') + '</span>' +
      (price ? '<span class="px">' + esc(price) + '</span>' : '') +
      '<span class="tag ' + tagCls + '"><i></i>' + esc(tagText) + '</span>' +
      '</div>';
  }

  function render(data) {
    var sections = (data && data.sections) || [];
    var rows = [];
    var running = Number(data.runningCount) || 0;
    var total = 0;

    sections.forEach(function (secItem) {
      var meta = TYPE_META[secItem.type] || { label: secItem.label || '活动', go: 'mkt', ic: '活' };
      var items = secItem.items || [];
      total += Number(secItem.total) || 0;
      if (!items.length) return;
      rows.push('<div class="mksec-hd"><b>' + esc(meta.label) + '</b>' +
        '<em>' + (Number(secItem.total) || 0) + ' 个 · 进行中 ' + (Number(secItem.runningCount) || 0) + '</em></div>');
      items.forEach(function (it) {
        rows.push(itemHtml(it, meta));
      });
    });

    // 真有活动才占位；一条都没有也给一句诚实空态，不留空白也不编数字。
    if (!rows.length) {
      rows.push('<div class="mkempty">本店还没有营销活动。' +
        '在电脑端商家后台「营销中心」创建券 / 秒杀 / 拼团后，这里会显示实时状态。</div>');
    }

    sec.innerHTML = rows.join('');
    grp.style.display = '';
    sec.style.display = '';

    if (sum) {
      sum.textContent = total > 0
        ? (running + ' 个进行中 · 共 ' + total + ' 个')
        : '共 ' + total + ' 个';
    }
  }

  AppApi.marketingActivities().then(function (r) {
    if (!r || !r.success) return;          // 403（导购）/ 其它失败 → 整段不渲染
    render(r.data || r);
  }).catch(function () { /* 静默：接口不可用就不显示营销段，不挡其它内容 */ });
})();
