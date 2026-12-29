/* split/page-home.js —— 工作台 s-home 接真数据（P0 首屏链路，2026-11-09）
 *
 * 接口（生产已存在，AppApi 来自 app-core.js）：
 *   GET /merchant/api/app/my    → profile.realName / role（★没有店名字段，不造假店名）
 *   GET /merchant/api/app/todo  → counts{pendingDelivery, readyPickup, pendingProcess, refundReview}
 *                                 + 四组待办列表（字段同生产 todo.html）
 *   GET /merchant/api/app/fission/withdraws?status=PENDING → list + pendingCount
 *
 * 铁律（预览稿 §bizana 备注 + 生产共同口径）：
 *   1. 接口取不到的指标一律显示「—」并写明原因，不补 0；
 *      （2026-11-12 更正：新会员/内容发布不是「后端没有数据」，是之前没暴露给非店长角色。
 *        /my.performance 现已返回本店口径的 storeNewMembers* / storeContent*。）
 *   2. 无接口的演示区块（营销 / 待我审批 / 内容与到店）在真数据模式下整体隐藏，
 *      等对应接口落地再恢复 —— 不许拿演示数字冒充真实经营数据；
 *   3. 补一段「今日待办」真实列表（/todo 四组 + 提现），让 P0 判据的
 *      登录→待办→单据 链路当天就能走通。
 *
 * 2026-11-11 修正：经营雷达旧版被整体写死「—」并注「接口未建」——结论过期。
 * board/stats（11-09 上线）就有今日交易额/订单数/客单价/试戴/内容 69 项，
 * 只是限 MANAGER；导购退回 /my.performance 个人口径。详见下方雷达段与坑 2026-11-11-10。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    AppGo('login.html?ret=' + encodeURIComponent('home.html'));
    return;
  }
  var F = AppFmt;
  var home = document.getElementById('s-home');
  if (!home) return;
  var scroll = home.querySelector('.scroll');
  var gotTodo = false, gotFission = false;
  var minePerf = null, boardState = 'pending';   // 经营雷达两级取数的共享状态

  /* ---------- 客户端日期（非接口数据，但也不是演示值） ---------- */
  (function () {
    var now = new Date();
    var b = home.querySelector('.date-line b');
    var s = home.querySelector('.date-line span');
    if (b) b.textContent = (now.getMonth() + 1) + '月' + now.getDate() + '日';
    if (s) s.textContent = '周' + '日一二三四五六'.charAt(now.getDay());
  })();

  /* 头像字：店长张 → 张，导购小王 → 王；其他名字取首字 */
  function avatarChar(n) {
    if (!n || n === '—') return '·';
    var s = String(n);
    var m = /^(店主|店长|导购|店员|经理|店助|实习|收银)(.+)$/.exec(s);
    if (m) { var rest = m[2]; return rest.charAt(rest.length - 1); }
    return s.charAt(0);
  }

  /* ---------- 身份：/my ---------- */
  AppApi.my().then(function (r) {
    if (!r || !r.success) return;                      // 拉不到保持原样，不挡待办
    var p = r.profile || {};
    var name = F.dash(p.realName);
    // 左上角放品牌与营业状态，姓名只出现在右上角，避免同一行重复两个「店长张（#1）」
    // 个人业绩：店长拿不到 board/stats 时的兜底数据源（导购只有这份）
    if (r.performance) {
      minePerf = r.performance;
      if (boardState === 'fail') fillRadarMine(minePerf);
      // 店长口径已经画完时，只补第 5、6 格（这两项只有 /my 有）
      else if (boardState === 'ok') { applyMemberCell(minePerf); }
    }
    var btn = home.querySelector('.me-entry');
    if (btn) {
      var av = avatarChar(name);
      /* 括号里给门店编号（865/866）。原来塞的是 staffId，显示成「店长张（#1）」，
         那是库内主键，店员看不懂、也容易和门店编号混。 */
      var codeTag = p.storeCode ? ('（' + p.storeCode + '）')
        : (p.staffId ? ('（#' + p.staffId + '）') : '');
      btn.innerHTML = '<span class="av">' + F.esc(av) + '</span>' + F.esc(name + codeTag);
    }
  }).catch(function () { /* 静默：身份拉不到不影响待办 */ });

  /* ---------- 经营雷达：接真数据（2026-11-11 修正旧结论） ----------
     旧版把 6 格全部写死「—」并注「接口未建」，这是错的：GET /merchant/api/app/board/stats
     早就在（与 PC 运营大屏 statsFor 同一套取数），返回「今日交易额 / 今日订单数 / 客单价 /
     今日试戴人次 / 内容总量 / 待审核内容」等 69 项指标。
     但该接口限 MANAGER，而 App 首页默认是导购在用（导购拿 403），所以分两级取数：
       · 店长（board/stats 成功）→ 门店口径：今日 + 累计
       · 其他角色（403 / 未绑定厂商）→ /my.performance：本人累计业绩 + 本月单量
     仍然没有统计口径的（新会员：后端无「新增会员」）保留「—」并写明具体原因，不补 0。 */
  var radarCells = [];
  (function () {
    var box = home.querySelector('.radar');
    if (box) radarCells = Array.prototype.slice.call(box.children);
    for (var i = 0; i < radarCells.length; i++) {      // 先把预览稿的假数字抹掉，别让人先看到 8,420
      var v = radarCells[i].querySelector('.v');
      var d = radarCells[i].querySelector('.d');
      if (v) v.textContent = '…';
      if (d) { d.textContent = ''; d.className = 'd'; d.style.color = 'var(--sub)'; }
    }
  })();

  /** 找到「经营概览」分组标题右侧的口径标记（今日 / 我的）
   *  2026-12-29（LC-APP-HOME-IA-1229）：分组标题由「经营雷达」改为「经营概览」，
   *  这里两个名字都认，避免以后再改标题就静默失效。 */
  function radarEm() {
    var gs = home.querySelectorAll('.scroll .grp');
    for (var i = 0; i < gs.length; i++) {
      var b = gs[i].querySelector('b');
      if (!b) continue;
      var t = (b.textContent || '').replace(/\s/g, '');
      if (t === '经营概览' || t === '经营雷达') return gs[i].querySelector('em');
    }
    return null;
  }

  /** tone: up=涨(绿) / dn=跌(红) / 其他=中性灰 */
  function setRadar(i, main, unit, sub, tone, tip) {
    var cell = radarCells[i];
    if (!cell) return;
    var v = cell.querySelector('.v');
    if (v) v.innerHTML = F.esc(main == null || main === '' ? '—' : main) + (unit ? '<small>' + F.esc(unit) + '</small>' : '');
    var d = cell.querySelector('.d');
    if (d) {
      d.textContent = sub || '';
      d.className = 'd' + (tone === 'dn' ? ' dn' : '');
      d.style.color = (tone === 'up' || tone === 'dn') ? '' : 'var(--sub)';
    }
    // 空值格降一档底色（CSS: .radar > div[data-empty]），让「—」不与真实数字抢注意力
    if (main == null || main === '' || main === '—') cell.setAttribute('data-empty', '1');
    else cell.removeAttribute('data-empty');
    if (tip) cell.setAttribute('title', tip); else cell.removeAttribute('title');
  }

  function numOf(s) {
    var n = Number(String(s == null ? '' : s).replace(/[^\d.\-]/g, ''));
    return isFinite(n) ? n : null;
  }

  /** 千分位（仅整数部分） */
  function grp(s) {
    var ps = String(s).split('.');
    return ps[0].replace(/\B(?=(\d{3})+(?!\d))/g, ',') + (ps[1] ? '.' + ps[1] : '');
  }

  /** 金额紧凑化：≥1 万走「万元」，否则「元」——120px 的格子塞不下 8 位数字 */
  function cmoney(v) {
    var n = Number(v);
    if (!isFinite(n)) return null;
    if (Math.abs(n) >= 10000) return { v: grp((n / 10000).toFixed(2).replace(/\.?0+$/, '')), u: '万元' };
    return { v: grp(n.toFixed(2).replace(/\.00$/, '')), u: '元' };
  }

  /** 改格子眉标（同一格在不同角色下是不同指标，标签必须跟着换） */
  function setRadarLabel(i, text) {
    var cell = radarCells[i];
    if (!cell) return;
    var k = cell.querySelector('.k');
    if (k && k.textContent !== text) k.textContent = text;
  }

  /* 第 5 格「新会员」——两个角色共用一份数据源，只是标签不同。
     数据来源：GET /merchant/api/app/my → performance.storeNewMembersToday / ...Month
     （2026-11-12 新增）。生产实测：本店 25 人、今日 +2、本月 +8。
     ★ 口径边界：lc_store_member 没有 guide_id 列，会员不归属到导购，
       所以这一格对导购也只是「本店」口径，绝不能标成「我的」。 */
  function applyMemberCell(p) {
    setRadarLabel(4, '新会员');
    var today = p ? p.storeNewMembersToday : null;
    var month = p ? p.storeNewMembersMonth : null;
    if (month === null || month === undefined) {
      setRadar(4, '—', null, '本店新增未取到', 'sub',
        '本店本月/今日新增会员；取不到时留「—」，不补 0');
      return;
    }
    // 主值 = 本月合计，副值 = 今日（今日 ⊂ 本月，与第 2 格「累计 / 本月」同一套大小关系）
    var hasToday = (today !== null && today !== undefined);
    setRadar(4, Number(month), '人', hasToday ? ('本店今日 +' + today) : '本店本月',
      'sub', '本店本月/今日新增会员（会员不归属到导购，非本人业绩）');
  }

  /* 第 5 格（导购口径）：会员表没有导购列，拆不出「我拉来的会员」，
     所以导购这一格给的是「本人服务顾客数」= 本人名下订单手机号去重。
     层级关系必须是「店长 ⊇ 导购」：店长 8 人（本店会员）/ 导购 4 人（本人顾客），
     两者绝不共用同一个数——否则导购会以为全店会员都是自己拉的。 */
  function applyGuideCustomerCell(p) {
    setRadarLabel(4, '顾客');
    var t = p ? p.myCustomersTotal : null;
    var mo = p ? p.myCustomersMonth : null;
    if (t === null || t === undefined) {
      setRadar(4, '—', null, '无顾客口径', 'sub',
        '本人名下订单顾客数；取不到时留「—」，不补 0');
      return;
    }
    var hasMonth = (mo !== null && mo !== undefined);
    setRadar(4, Number(t), '人', hasMonth ? ('本月 +' + mo) : '累计',
      'sub', '本人名下订单手机号去重（无手机号的单无法归并，实际顾客可能略多）');
  }

  /* 第 6 格「内容发布」——数据来源：/my → performance.storeContentTotal / ...Pending，
     与 PC「内容总量」同源同口径（store_id + deleted=0），两处数字必然一致。
     生产实测：本店 11 条、待审 2、分发记录 61 条。 */
  function applyContentCell(p) {
    // 内容流水的创建人是后台账号（lc_ai_content_pipeline.user_id 指向 lc_user 的
    // ADMIN / FACTORY_ADMIN），没有导购归属 ⇒ 这一格对导购也是门店资产。
    // 所以眉标写「本店内容」而不是「内容发布」，避免导购把全店 11 条当成自己的产出。
    setRadarLabel(5, '本店内容');
    // 2026-11-24：内容流水线后端是 @RequireAppRole(MANAGER)，导购点进去只会拿到
    // 「该操作仅店长可执行」—— 数字照实显示，但不留一个点不通的入口，点一下给出口说明。
    var contentCell = radarCells[5];
    if (contentCell) {
      contentCell.removeAttribute('data-go');
      contentCell.style.cursor = 'default';
      if (!contentCell.__roleGate) {
        contentCell.__roleGate = true;
        contentCell.addEventListener('click', function () {
          if (window.AppToast) AppToast('内容流水线仅店长可查看，请用店长账号或到电脑端商家后台');
        });
      }
      contentCell.title = '本店内容；内容流水线仅店长可查看';
    }
    var total = p ? p.storeContentTotal : null;
    if (total === null || total === undefined) {
      setRadar(5, '—', null, '内容数据未取到', 'sub',
        '本店内容生产量；内容模块未开通或本次未取到，不补 0');
      return;
    }
    var pending = (p.storeContentPending === null || p.storeContentPending === undefined)
      ? 0 : Number(p.storeContentPending);
    setRadar(5, Number(total), '条', pending > 0 ? ('待审 ' + pending) : '本店内容',
      pending > 0 ? 'dn' : 'sub',
      '本店内容生产总量与待审核数（不含已删除，与 PC「内容总量」同一口径）');
  }

  /** 门店口径（店长）：board/stats 的 kpi Map，值为 [主值, 副值] */
  function fillRadarStore(kpi) {
    kpi = kpi || {};
    var em = radarEm(); if (em) em.textContent = '今日';

    var a = kpi['今日交易额'];
    if (a && a.length) {
      var m = cmoney(numOf(a[0]));
      setRadar(0, m ? m.v : '—', m ? m.u : null, a[1] || '', 'sub',
        '门店今日交易额；与 PC「全渠道运营控制大屏」同一个取数方法，两处数字必然一致');
    } else setRadar(0, '—', null, '无交易数据', 'sub', 'board/stats 本次未返回「今日交易额」');

    var b = kpi['今日订单数'];
    if (b && b.length) setRadar(1, b[0], '单', b[1] || '', 'sub', '门店今日开单数');
    else setRadar(1, '—', null, '无订单数据', 'sub', 'board/stats 本次未返回「今日订单数」');

    var c = kpi['客单价'];
    if (c && c.length) {
      var m2 = cmoney(numOf(c[0]));
      // 副标题原来是「累计口径 18,570.37 / 88」，118px 的格子放不下会被省略号截断
      // （实测 dOverflow=true）。累计金额第 1 格已经有了，这里只留关系说明。
      var cSub = (c[1] || '');
      if (cSub.length > 12) cSub = '累计口径';
      setRadar(2, m2 ? m2.v : '—', m2 ? m2.u : null, cSub, 'sub', '门店客单价');
    } else setRadar(2, '—', null, '无客单价', 'sub', 'board/stats 本次未返回「客单价」');

    var t = kpi['今日试戴人次'];
    if (t && t.length) setRadar(3, t[0], '人次', t[1] || '', 'sub', '门店今日试戴人次');
    else {
      var dev = kpi['试戴机在线'];
      if (dev && dev.length) setRadar(3, dev[0], '台在线', dev[1] || '', 'sub', '试戴人次本次未输出，改显试戴机在线台数');
      else setRadar(3, '—', null, '无试戴数据', 'sub', 'board/stats 未返回试戴口径');
    }

    // 新会员：数据源是 /my.performance.storeNewMembers*（见 applyMemberCell）
    applyMemberCell(minePerf);

    var ct = kpi['内容总量'];
    if (ct && ct.length) {
      var pv = kpi['待审核内容'];
      var pn = pv && pv.length ? numOf(pv[0]) : null;
      setRadar(5, ct[0], '条', pn === null ? (ct[1] || '') : ('待审 ' + pn), pn > 0 ? 'dn' : 'sub',
        '内容生产总量与待审核数（内容模块未开通时后端不输出）');
    } else setRadar(5, '—', null, '无门店内容口径', 'sub', '内容模块未对本店开通，或本次未输出');
  }

  /** 个人口径（非店长）：/my.performance，只有本人名下数据 */
  function fillRadarMine(p) {
    p = p || {};
    var em = radarEm(); if (em) em.textContent = '我的';
    var mon = (p.monthOrders === null || p.monthOrders === undefined) ? '—' : p.monthOrders;

    var m = cmoney(p.monthSales);
    setRadar(0, m ? m.v : '—', m ? m.u : null, '累计实收', 'sub',
      '本人名下订单实收合计（不是整店营收；整店口径仅店长可见）');

    setRadar(1, (p.totalOrders === null || p.totalOrders === undefined) ? '—' : p.totalOrders, '单',
      '本月 ' + mon + ' 单', 'sub', '本人名下累计开单数');

    var avg = cmoney(p.avgTicket);
    setRadar(2, avg ? avg.v : '—', avg ? avg.u : null, '累计均单', 'sub', '本人名下订单平均成交额');

    setRadar(3, (p.tryonCount === null || p.tryonCount === undefined) ? '—' : p.tryonCount, '次',
      (p.tryonConversion === null || p.tryonConversion === undefined) ? '本人名下试戴' : ('成交转化 ' + p.tryonConversion + '%'),
      'sub', '本人名下试戴记录数（库里多数记录未绑导购，可能偏少）');

    applyGuideCustomerCell(p);
    applyContentCell(p);
  }

  // 门店口径优先；拿不到（403 / 门店未绑定厂商）再退回个人口径
  AppApi.boardStats().then(function (r) {
    if (r && r.success && r.kpi) {
      boardState = 'ok';
      fillRadarStore(r.kpi);
      return;
    }
    boardState = 'fail';
    if (minePerf) fillRadarMine(minePerf);
  }).catch(function () {
    boardState = 'fail';
    if (minePerf) fillRadarMine(minePerf);
  });

  /* ---------- 无接口演示段隐藏：已退役（2026-12-29 LC-APP-HOME-IA-1229） ----------
     原逻辑按分组标题文字命中「营销 / 待我审批 / 内容与到店」并整段 display:none。
     本轮已把营销段改为 page-home-mkt.js 接真实接口动态渲染，
     「待我审批」「内容与到店」两段直接从 HTML 删除（无接口，不摆假数据），
     因此不再需要「按标题文字隐藏」这套脆弱机制 ——
     它依赖分组标题一个字都不能改，而且极易被样式表的 display:!important 盖掉
     （见坑 2026-12-29-11：上一轮 home-v3.css 的 .quick{display:grid!important}
       就把内联 display:none 顶掉了，导致营销宫格漏出 5 个孤儿按钮）。
     保留此处注释是为了让后来的改动者知道「为什么不再有隐藏逻辑」。 */

  /* ---------- 今日待办：/todo 四组 + 提现，注入到「常用」之后 ---------- */
  var SEGS = {
    pendingDelivery: { seg: 'ship',   label: '待发货', tag: 'amber' },
    readyPickup:     { seg: 'order',  label: '待取镜', tag: 'jade' },
    pendingProcess:  { seg: 'process',label: '待加工', tag: 'steel' },
    refundReview:    { seg: 'refund', label: '退费待审', tag: 'seal' }
  };

  function entryRow(title, sub, tagCls, tagText, goSeg) {
    var btn = document.createElement('button');
    btn.className = 'entry';
    btn.setAttribute('data-go', 'orders');
    if (goSeg) btn.setAttribute('data-seg', goSeg);
    btn.innerHTML =
      '<span class="ic ' + (tagCls === 'seal' ? 'seal' : '') + '">' + title.charAt(0) + '</span>' +
      '<span class="tx"><b>' + F.esc(title) + '</b><small>' + F.esc(sub) + '</small></span>' +
      '<span class="tag ' + tagCls + '"><i></i>' + F.esc(tagText) + '</span>';
    return btn;
  }

  function todoSection(counts, lists) {
    var frag = document.createDocumentFragment();
    var total = ['pendingDelivery', 'readyPickup', 'pendingProcess', 'refundReview']
      .reduce(function (a, k) { return a + (Number(counts[k]) || 0); }, 0);
    var grp = document.createElement('div');
    grp.className = 'grp';
    grp.innerHTML = '<b>今日待办</b><em>' + (total || '—') + '</em>' +
      '<a href="#" data-go="orders">单据 ›</a>';
    frag.appendChild(grp);

    var added = 0;
    ['pendingDelivery', 'readyPickup', 'pendingProcess', 'refundReview'].forEach(function (k) {
      var cfg = SEGS[k];
      var list = lists[k + 'List'] || [];
      list.slice(0, 2).forEach(function (o) {
        var name = (o.consumerName || '顾客');
        var sub = (o.orderNo || ('#' + o.id)) + ' · ' + (F.money(o.actualPayAmount) || '—');
        frag.appendChild(entryRow(cfg.label + ' · ' + name, sub, cfg.tag, cfg.label, cfg.seg));
        added++;
      });
      if (!list.length && counts[k]) {          // 有计数但列表没带回（截断/权限），只给计数行
        frag.appendChild(entryRow(cfg.label, '共 ' + counts[k] + ' 单，点进单据看全量', cfg.tag, String(counts[k]), cfg.seg));
        added++;
      }
    });

    if (!added) {
      var e = document.createElement('div');
      e.className = 'block';
      e.style.cssText = 'padding:16px 14px;text-align:center;color:var(--sub);font-size:13px';
      e.textContent = '现在没有待处理的单子 —— 新开单与售后会自动出现在这里';
      frag.appendChild(e);
    }
    return frag;
  }

  function fissionSection(pendingCount, list) {
    var frag = document.createDocumentFragment();
    var grp = document.createElement('div');
    grp.className = 'grp';
    grp.innerHTML = '<b>知遇会员提现待打款</b><em>' + (pendingCount === null || pendingCount === undefined ? '—' : pendingCount) + '</em>' +
      '<a href="#" data-go="cash">提现审核 ›</a>';
    frag.appendChild(grp);
    (list || []).slice(0, 2).forEach(function (o) {
      var btn = document.createElement('button');
      btn.className = 'entry';
      btn.setAttribute('data-go', 'cash');
      btn.innerHTML =
        '<span class="ic steel">提</span>' +
        '<span class="tx"><b>提现 ' + (F.money(o.amount) || '—') + ' · 会员#' + F.esc(F.dash(o.userId)) + '</b>' +
        '<small>' + F.esc(F.dash(o.payMethod)) + (o.realName ? ' · ' + F.esc(o.realName) : '') + '</small></span>' +
        '<span class="tag amber"><i></i>待打款</span>';
      frag.appendChild(btn);
    });
    if (!list || !list.length) {
      if (pendingCount) {
        var e = document.createElement('div');
        e.className = 'block';
        e.style.cssText = 'padding:14px;color:var(--sub);font-size:12.5px';
        e.textContent = '有 ' + pendingCount + ' 笔待打款，进「提现审核」处理';
        frag.appendChild(e);
      }
    }
    return frag;
  }

  function insertTodo(node) {
    if (!scroll || !node) return;
    /* 2026-12-29（LC-APP-HOME-IA-1229）：原先靠「第一个被隐藏的演示节点」当锚点，
       营销段改为动态渲染后已无隐藏节点，待办会被甩到页面最末（营销段之后）。
       改为固定插到「快捷动作」宫格之后 —— 今日待办属于「今日必办」段，
       应紧跟 KPI 四格，而不是掉到快捷动作/营销后面。
       插在快捷动作宫格之后、且晚于 KPI 与待办注入本身，多段依次注入不会倒序。 */
    var anchor = null;
    var q = scroll.querySelector('.quick.q6');
    if (q && q.parentNode === scroll) anchor = q.nextSibling;
    if (!anchor) {
      for (var i = 0; i < scroll.children.length; i++) {
        var c = scroll.children[i];
        if (c.style && c.style.display === 'none') { anchor = c; break; }
      }
    }
    scroll.insertBefore(node, anchor);
  }

  var fissionNode = null;
  AppApi.fissionWithdraws({ status: 'PENDING' }).then(function (r) {
    if (!r || !r.success) return;
    gotFission = true;
    fissionNode = fissionSection(r.pendingCount, r.list || []);
    if (gotTodo) insertTodo(fissionNode);
  }).catch(function () { /* 拉不到就不显示提现段，不挡待办 */ });

  AppApi.todo().then(function (r) {
    if (!r.success) {
      if (window.AppToast) AppToast(r.message || '待办加载失败，下拉重试');
      return;
    }
    gotTodo = true;
    var counts = r.counts || {};

    // 待办条 4 格：前三格来自 /todo counts，第 4 格「待确认入库」见下方 inventory 段
    var ledger = home.querySelector('.ledger');
    if (ledger) {
      var cells = ledger.children;
      var KEY = ['pendingProcess', 'pendingDelivery', 'refundReview', null];
      for (var i = 0; i < cells.length && i < 4; i++) {
        var n = cells[i].querySelector('.n');
        if (!n) continue;
        var k = KEY[i];
        if (!k) continue;                            // 第 4 格「待确认入库」由 /inventory/orders 单独填（见下）
        var v = counts[k];
        if (v === null || v === undefined) {
          n.textContent = '—';
          n.className = 'n';
        } else {
          n.textContent = v;
          n.className = 'n' + (v > 0 ? ' alert' : '');
        }
      }
    }

    var node = todoSection(counts, {
      pendingDeliveryList: r.pendingDeliveryList,
      readyPickupList: r.readyPickupList,
      pendingProcessList: r.pendingProcessList,
      refundReviewList: r.refundReviewList
    });
    insertTodo(node);
    if (gotFission && fissionNode) insertTodo(fissionNode);
  }).catch(function () {
    if (window.AppToast) AppToast('网络异常，待办没拉到，下拉重试');
  });

  /* ---------- 待确认入库（待办条第 4 格） ----------
     GET /merchant/api/app/inventory/orders?type=IN 的 pending 字段就是「待确认」单数
     （DRAFT / IN_PROGRESS 入库单）。该接口限 OPERATOR（含 STAFF，不含 GUIDE）⇒
     导购静默保留「—」并写明原因，不补 0、不拿演示值 1 冒充。 */
  (function () {
    var ledger = home.querySelector('.ledger');
    if (!ledger || !ledger.children[3]) return;
    var cell = ledger.children[3];
    var n0 = cell.querySelector('.n');
    if (n0) { n0.textContent = '…'; n0.className = 'n'; }   // 先抹掉预览稿的假「1」

    AppApi.inventoryOrders('IN', 1).then(function (r) {
      var n = cell.querySelector('.n');
      if (!n) return;
      if (r && r.success && r.pending !== null && r.pending !== undefined) {
        var v = Number(r.pending) || 0;
        n.textContent = v;
        n.className = 'n' + (v > 0 ? ' alert' : '');
        cell.setAttribute('title', '待确认入库 ' + v + ' 单（进销存）');
      } else {
        n.textContent = '—';
        n.className = 'n';
        cell.setAttribute('title', '待确认入库：该接口限操作员，导购不可见');
      }
    }).catch(function () {
      var n = cell.querySelector('.n');
      if (n) { n.textContent = '—'; n.className = 'n'; }
      cell.setAttribute('title', '待确认入库：网络异常，下拉重试');
    });
  })();

  /* 拍照建档 -> AI 进销存「商品上架」类型锁（2026-11-30）
     店主来了新款，拍一张就能出建档表单，不用先找「＋」再挑类型。 */
  document.addEventListener('click', function (e) {
    var t = e.target;
    var b = t && t.closest ? t.closest('#btnIntake') : null;
    if (!b) return;
    if (e.preventDefault) e.preventDefault();
    AppGo('ai.html#s-chat&agent=GOODS&intent=PRODUCT_SHELF');
  });

  /* 下拉刷新（2026-12-12 修）
     事故：原来只判「手指下移 > 70px」就 location.reload()，不看内容是否已在顶部。
     用户在首页往下滑回看上面的内容，手指自然下移几十像素就被整页刷新，
     表现为「滑不下去 + 自动刷新」。
     正确条件：① 手势起点、终点都在顶部 ② 竖向位移 > 80 ③ 竖向明显大于横向
              ④ 不在弹层 / 输入框 / 横滑胶囊里起手。 */
  (function () {
    var sx = 0, sy = 0, tracking = false, topAtStart = false;
    function scroller() { return document.querySelector('.screen.on .scroll'); }
    function atTop() {
      var sc = scroller();
      var doc = document.scrollingElement || document.documentElement;
      return Math.max(window.pageYOffset || 0, doc.scrollTop || 0, sc ? sc.scrollTop : 0) <= 0;
    }
    document.addEventListener('touchstart', function (e) {
      if (e.touches.length !== 1) { tracking = false; return; }
      var t = e.touches[0], el = e.target;
      if (el && el.closest && el.closest('.mask,.sheet,.ord-sheet,.ts-mask,input,textarea,select,.chips')) {
        tracking = false; return;
      }
      sx = t.clientX; sy = t.clientY; tracking = true; topAtStart = atTop();
    }, { passive: true });
    document.addEventListener('touchmove', function (e) {
      if (!tracking) return;
      var t = e.touches[0], dy = t.clientY - sy, dx = t.clientX - sx;
      if (dy < -6 || Math.abs(dx) > Math.abs(dy)) tracking = false;  // 先上滑 / 先横滑，就不算下拉
    }, { passive: true });
    document.addEventListener('touchend', function (e) {
      if (!tracking) return;
      tracking = false;
      if (window.__screenId !== 'home') return;
      var t = e.changedTouches[0], dy = t.clientY - sy, dx = t.clientX - sx;
      if (!topAtStart || !atTop()) return;              // 起点和终点都得在顶部
      if (dy < 80 || Math.abs(dx) > dy * 0.6) return;   // 明确的竖向下拉
      location.reload();
    }, { passive: true });
    document.addEventListener('touchcancel', function () { tracking = false; }, { passive: true });
  })();
})();

/* fix-dupname 2026-12-01 */
