/* split-src/page-biz.js —— 经营页接线（P0 阶段只做两件事：登录态守卫 + 全部功能目录可用化）
 *
 * biz.html 有 28 屏，除「全部功能」（s-all）是纯导航目录外，其余全是要对接后端的功能屏
 * （进销存 / 营销 / 财务 / 装修 / 系统 / 数字员工），属计划第 2~3 批，现在只有预览稿的静态结构。
 *
 * 本文件做两件事：
 *   1. **不留死链**：s-all 里 60+ 个入口中，只有 19 个屏真正接了 App 真数据。
 *      其余点进去要么是空 pane、要么是演示数据 —— 统一标成「第 N 批」置灰，
 *      点击给 toast 说明去电脑端，不让人以为功能坏了。
 *      白名单随批次推进更新：**新接完一屏就把它的 key 加进 READY**。
 *   2. **让目录能搜**：预览稿的搜索框在 split 里没有脚本，input 是死的。
 *      这里按条目文字做前端过滤（纯前端，不涉及数据）。
 *
 * 为什么不直接删掉未实现的条目：这是「功能清单」，删了就不知道 App 还缺什么。
 * 标灰 + 说明批次，比删掉更有用（验收时也是一张对照表）。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }

  /* 已接 App 真数据的屏（2026-11-09：第 1 批 9 个功能位对应的 19 屏） */
  /* 已接真数据的屏。判据只有一条：**内容由 page-*.js 在 screen:enter 时渲染**。
     2026-11-09 更正：ai/airoster/aiconf 原来错列在这里 —— 它们没有任何脚本渲染，
     是预览稿硬编码（s-ai 那屏写着 GEO 提及率 41%、扣费 ¥0.86），点进去数字看着像真的。
     aipick 保留：它是 s-chat（智能开单）唯一入口，且无金额/业绩类假数据，
     给它置灰等于把已经能用的 AI 开单堵死。 */
  var READY = {
    home: 1, all: 1,
    orders: 1, detail: 1, gate: 1,
    /* 2026-11-17 补全：pipe/pipeone 已由 page-pipe.js 接管真数据
       （后端 MerchantAppContentPipelineController 三接口，列表/计数/详情/审核），
       从置灰恢复到 READY。pipenew 发起屏刻意不接 —— 创建链要跑大模型+绑账号，
       工位级操作仍在电脑端，App 发起屏只给诚实引导，故 pipenew 保持置灰。 */
    pipe: 1, pipeone: 1,
    member: 1, members: 1, order: 1,
    aipick: 1, chat: 1,
    tryon: 1, me: 1, goods: 1, staff: 1,
    scan: 1, erp: 1, paylist: 1, bills: 1, fin: 1, rec: 1,
    /* 2026-11-09：营收明细（page-fin.js 第 5 个 IIFE）与经营分析（page-bizana.js）接真数据 */
    revdetail: 1, bizana: 1,
    /* 2026-11-09：顾客消费明细 + 消费凭证（page-cust.js 两个 IIFE）。
       归因键是手机号不是 member_id —— 生产上同一手机号挂着 4 个账号。 */
    revcust: 1, recdetail: 1,
    /* 2026-11-09：折扣（page-discount.js）。两个页签成熟度差很远：
       多副折扣生产 0 行且结算不读这张表 → 只读；首单折扣真生效 → 可改。
       目录里「多副折扣」「首单折扣」两条入口靠 data-tab 各落各的页签。 */
    discount: 1,
    /* 2026-11-19：优惠券 / 秒杀 / 拼团三屏由 page-mktops.js 接真数据
       （MerchantAppMarketingController 三个只读 GET）。按本文件开头立的规矩
       「新接完一屏就把它的 key 加进 READY」同步登记：否则目录里仍标「第 3 批」、
       点击仍被捕获阶段拦住，等于屏做完了却点不进去。写操作仍在 PC 商家后台。 */
    coupon: 1, seckill: 1, groupbuy: 1,
    /* 2026-11-19 第二批：经营页剩余 11 屏 + s-mkt 演示条。
       ★ 判据是「**是否接了真数据**」，不是「有没有脚本」（规格 §3.4）。
         只有拿到后台真实记录、有真实接口的屏才放进 READY；
         只给「去电脑端」真话、不接数据的屏留在 BATCH3 —— 标着「第 3/4 批」
         比放行更诚实：放行了却点进去是空页，不如一开始就说明还没做。
       READY 里这 6 个都接了真数据：
         mkt      营销概览（/marketing/overview，服务端算 runningCount）
         mktc     营销活动汇总（/marketing/activities，三类真实活动）
         mktflow  AI 营销（/marketing/tasks 本店任务 + /marketing/skills 平台级技能目录）
         box      开盲盒（/blind-boxes + /blind-boxes/{id}/prizes + /blind-box-records）
         deco     店铺装修（/decorations，方案列表）
         charge   知遇会员（/zy/overview + 六个子态复用既有真端点）
       写操作一律仍需到 PC 商家后台，App 端只读。 */
    mkt: 1, mktc: 1, mktflow: 1, box: 1, deco: 1, charge: 1,
    /* 2026-11-09：经营首页（page-bizhome.js），biz 页默认屏。
       四个已上线接口聚合，零新增后端；board/stats 限 MANAGER ⇒ 导购静默降级。 */
    biz: 1,
    /* 2026-11-09：提现审核（page-cash.js，第 2 批第 14 屏）。四个接口 10-18 就齐了，
       以前没接所以目录挂着写死的「2 笔待审」。★ pay 真发起微信商家转账：
       进屏无条件重拉、写权限服务端裁决、结果只用服务端 message 原文。 */
    cash: 1,
    /* 2026-11-09：第 2 批最后 3 屏接真数据 —— 判据同样是「内容由 page-*.js 在
       screen:enter 渲染」。移出 BATCH2 后目录不再置灰、不再拦点击：
       erpnew  手动建单（入库 / 出库 / 盘点），写 /inventory/inbound|outbound + /stocktake
       aierp   单据文字解析（非 OCR / 非大模型）→ 草稿 → 复用 erpnew 同一落库路径
       pricezone 专区列表 / 新建编辑 / 启停，写权限由服务端 403 裁决 */
    erpnew: 1, aierp: 1, pricezone: 1,
    /* 2026-11-13 接入 App 只读列表（后端 /merchant/api/app/ai/automation） */
    agenttask: 1,
    /* 2026-11-13 接入 App 只读总览（后端 /merchant/api/app/ai/monitor，发布台账口径） */
    monitor: 1,
    /* 2026-11-13 接入成员与微信绑定（后端 /merchant/api/app/ai/members，只读） */
    aimember: 1,
    /* 2026-11-13 接入 GEO 巡检总览（后端 /merchant/api/app/ai/geo，只读；触发巡检仍在 PC） */
    ai: 1,
    /* 2026-11-13 接入数字员工名册（后端 /merchant/api/app/ai/roster，与 PC 同一份取数代码） */
    airoster: 1,
    /* 2026-11-13 接入 Agent 营销只读快照（后端 /merchant/api/app/ai/wx；群发与应急仍在 PC） */
    wxagent: 1
  };

  /* 未实现屏的批次归属（照 docs/App开发计划_基于预览稿_v1.md 的批次表）
     2026-11-09：aierp / erpnew / pricezone 已接真数据 → 移入 READY，本表现在为空。
     保留空表与 batchOf 的分支，是为了以后新增未实现屏时不用再改函数结构。 */
  var BATCH2 = {};
  var BATCH3 = {
    /* 2026-11-19 第二批：mkt / mktc / mktflow / box / deco / charge 已移入上面的 READY
       （它们接了真数据），此处同步删掉，避免同一个 key 既算「已接」又算「第 3 批」
       —— batchOf 虽然先看 READY，但留着会误导读代码的人。
       仍在 BATCH3 的是这一批「**没有真数据、只给真话**」的屏：
         mktnew   新建活动 —— 后端无活动主表，PC 写走 session
         mktaudit 活动审核 —— 全仓无审核状态机/审核表
         mktpub   活动发布 —— 无发布流水表
         mktbuy   顾客怎么买 —— 第 4 批 C 端承接
         mktgap   还差什么 —— 第 4 批 C 端承接
         boxdraw  开盒瞬间 —— 开奖接口无 HTTP 出口，做出来必是假动画
       这几屏在 App 上会显示「去电脑端 / 第 4 批」的真话，而不是占位横幅。 */
    mktnew: 1, mktgap: 1, mktaudit: 1, mktpub: 1, mktbuy: 1,
    boxdraw: 1,
    sys: 1, publish: 1, scanx: 1,
    aiconf: 1, wxwork: 1, techop: 1
  };

  function batchOf(key) {
    if (READY[key]) return 0;
    if (BATCH2[key]) return 2;
    if (BATCH3[key]) return 3;
    return 2;   // 没登记的按最早批次算：宁说早，不说好
  }

  function el(id) { return document.getElementById(id); }

  /* ---------- 目录计数：分组人数 / 总数 / 组数全按 DOM 算 ----------
   * 生成器已经把 s-all 里写死的计数清空（topbar 写 61 实际 63 条、「系统设置」写 7 实际 6 条、
   * 搜索框写「9 组」）。计数这类东西写死必然过期，改成进屏时现算。
   */
  function syncCounts() {
    var scr = el('s-all');
    if (!scr) return 0;
    var nodes = scr.querySelectorAll('.scroll > .grp, .scroll > .entry');
    var total = 0, groups = 0, cur = null, c = 0;
    function flush() {
      if (!cur) return;
      var em = cur.querySelector('em');
      if (em) em.textContent = c ? String(c) : '';
    }
    for (var i = 0; i < nodes.length; i++) {
      if (nodes[i].classList.contains('grp')) {
        flush(); cur = nodes[i]; c = 0; groups++;
      } else { total++; c++; }
    }
    flush();
    var top = el('allCnt');
    if (top) top.textContent = total ? String(total) : '';
    return groups;
  }

  /* ---------- 目录：标注未实现项 ---------- */

  function markAll() {
    var scr = el('s-all');
    if (!scr) return;
    var entries = scr.querySelectorAll('[data-go]');
    var pending = 0;
    for (var i = 0; i < entries.length; i++) {
      var e = entries[i];
      var b = batchOf(e.getAttribute('data-go'));
      if (!b) continue;
      pending++;
      e.setAttribute('data-pending', String(b));
      // 副标题补「第 N 批」：比只在视觉上置灰更能说明原因
      var tx = e.querySelector('.tx');
      var small = e.querySelector('.tx small');
      if (!small && tx) {
        // 原来没有副标题的条目（如「导购业绩报表」）：造一个，否则置灰了却说不出为什么
        small = document.createElement('small');
        tx.appendChild(small);
      }
      if (small) {
        var t = small.textContent || '';
        if (t.indexOf('第 ' + b + ' 批') < 0) {
          small.textContent = (t ? t + ' · ' : '') + '第 ' + b + ' 批';
        }
      }
    }
    if (!pending) return;
    // 顶部说明（只在目录屏内插一次）
    var scroll = scr.querySelector('.scroll');
    if (scroll && !scr.querySelector('.allnote')) {
      var n = document.createElement('div');
      n.className = 'menote allnote';
      n.style.margin = '0 2px 10px';
      n.innerHTML = '<b>灰项还没接 App</b>：' + pending + ' 个入口属于第 2~4 批，' +
        '现在只有电脑端后台有；点一下会提示批次，不会跳进空页。' +
        '已接真数据的是工作台、单据、会员、开单、AI 开单、试戴、我的、商品、门店与员工，' +
        '以及经营页的<b>营销概览、营销活动汇总、AI 营销、开盲盒、店铺装修、知遇会员</b>与' +
        '<b>优惠券、秒杀、拼团</b>。';
      scroll.insertBefore(n, scroll.firstChild);
    }
  }

  /* ---------- 目录搜索（预览稿的搜索框在 split 里没有脚本） ---------- */

  function applyFilter(kw) {
    var scr = el('s-all');
    if (!scr) return;
    var q = String(kw || '').trim().toLowerCase();
    var nodes = scr.querySelectorAll('.scroll > .grp, .scroll > .entry');
    var list = [];
    for (var i = 0; i < nodes.length; i++) list.push(nodes[i]);
    var shown = 0, curGrp = null, grpShown = 0;
    list.forEach(function (node) {
      if (node.classList.contains('grp')) {
        if (curGrp && !grpShown) curGrp.style.display = 'none';
        curGrp = node;
        grpShown = 0;
        node.style.display = '';
        return;
      }
      var hit = !q || (node.textContent || '').toLowerCase().indexOf(q) >= 0;
      node.style.display = hit ? '' : 'none';
      if (hit) { shown++; grpShown++; }
    });
    if (curGrp && !grpShown) curGrp.style.display = 'none';
    var badge = scr.querySelector('.search .n');
    if (badge) badge.textContent = q ? ('找到 ' + shown) : (syncCounts() + ' 组');
  }

  document.addEventListener('input', function (e) {
    var t = e.target;
    if (!t || !t.closest || !t.closest('#s-all')) return;
    applyFilter(t.value);
  });

  /* ---------- 点击：未实现项拦住并说明 ---------- */

  // 捕获阶段先拦：screens.js 的委托挂在冒泡阶段，这里 stopPropagation 之后它拿不到事件
  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var p = t.closest('[data-pending]');
    if (!p) return;
    e.preventDefault();
    e.stopPropagation();
    var b = p.getAttribute('data-pending');
    var name = p.querySelector('.tx b');
    if (typeof AppToast === 'function') {
      AppToast('「' + (name ? name.textContent : '该功能') + '」在第 ' + b +
        ' 批做，App 还没接 —— 现在请用电脑端');
    }
  }, true);

  /* ---------- 启动 ---------- */

  markAll();

  // 进屏时重算计数：文字被 markAll 改过（补「第 N 批」）也不影响计数，但搜索结果要复位
  document.addEventListener('screen:enter', function (e) {
    if (!e || !e.detail || e.detail.id !== 'all') return;
    var s = el('s-all');
    var ipt = s && s.querySelector('.search input');
    if (ipt) ipt.value = '';
    applyFilter('');
  });

  var scr = el('s-all');
  if (scr && scr.classList && scr.classList.contains('on')) applyFilter('');
  else syncCounts();
})();
