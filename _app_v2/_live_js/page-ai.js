/* split-src/page-ai.js —— AI 屏接真数据（P0 第 5 屏：选 Agent + 智能开单会话）
 *
 * 数据源（全部生产现成接口，App token 鉴权那一套）：
 *   GET  /merchant/api/app/ai/drafts?limit=5   最近 PENDING 草稿
 *   POST /merchant/api/app/ai/upload           图片/视频/语音上传（返回 url + kind）
 *   POST /merchant/api/app/ai/recognize        imageUrl | videoUrl → 识别 → 落草稿
 *   POST /merchant/api/app/ai/text             一句话 → 理解 → 落草稿
 *   POST /merchant/api/app/ai/audio            录音 → 服务端 ASR → 落草稿（带回 transcript）
 *   POST /merchant/api/app/ai/confirm          两段式：不带 finalConfirm = 预检；带 = 建单 + 出付款码
 *
 * ★ 本屏最容易犯的错是「界面比能力大」：
 *   - 12 张卡片按能力分流：7 个 ENGINE 真对话（/ai/agent/chat + /ai/agent/task/{id}），
 *     4 个 REDIRECT 跳本店只读屏看真数据，ORDER 走原开单链路；没有引擎的岗位
 *     绝不编一个通用 LLM 对话冒充能力。
 *   - 预览稿写「12 · 需授权 1」，两个数都是编的 → 换成真实口径。
 *   - 处方缺字段就是 null，显「未提供」，绝不拿相邻数字推算。
 *   - 只列草稿表真实存在的字段（姓名/手机/处方/镜架/镜片/实收）；表里没有的项不展示。
 *
 * ★ 确认开单是两段式（2026-10-22 定稿）：
 *   第一段 aiConfirm(draftId) → needConfirm + 整单快照（商品/套餐/券/余额/取镜/缺项）
 *   第二段 aiConfirm(draftId, {finalConfirm:true, ...}) → 建单 + 出付款码
 *   前端只做「展示与上限夹取」，金额一律以后端回查账本为准（前端能被绕过）。
 */
(function () {
  'use strict';

  var F = AppFmt;
  var here = location.pathname.split('/').pop() + location.search + location.hash;
  if (!AppToken.get()) {
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }

  var PICKUP_CN = { STORE_PICKUP: '到店自取', AGENT_DELIVERY: '代发货', EXPRESS: '快递' };
  /* App 能力表（与后端 AppAgentCatalog 同源口径）：
     ORDER 走原开单；ENGINE 才进会话屏；REDIRECT 跳本店只读屏；UNAVAILABLE 置灰。
     WXWORK/FINANCE/HR 本期无卡片，仍写进口径，避免点击未知 code 时弹裸码。 */
  var APP_AGENTS = {
    ORDER: { kind: 'ORDER' },
    CHIEF: { kind: 'ENGINE' }, MARKETING: { kind: 'ENGINE' }, OPERATIONS: { kind: 'ENGINE' },
    CONCIERGE: { kind: 'ENGINE' }, GOODS: { kind: 'ENGINE' }, SERVICE: { kind: 'ENGINE' },
    DATA: { kind: 'ENGINE' },
    CONTENT: { kind: 'REDIRECT', go: 'monitor',
      notice: '内容创作在 App 端提供只读「内容监测」，任务下达请到电脑端' },
    GEO: { kind: 'REDIRECT', go: 'ai',
      notice: 'GEO 巡检在 App 端只提供只读报告，优化任务请到电脑端' },
    WECHAT: { kind: 'REDIRECT', go: 'wxagent',
      notice: '微信营销在 App 端只提供只读数据，群发任务请到电脑端' },
    WXWORK: { kind: 'REDIRECT', go: 'wxagent',
      notice: '企业微信在 App 端可查看客户数据，运营任务请到电脑端' },
    TECH: { kind: 'REDIRECT', go: 'techop',
      notice: '技术运维在 App 端只提供只读巡检视图，变更与发布请到电脑端' },
    FINANCE: { kind: 'UNAVAILABLE', notice: '该岗位在 App 端尚未接入，请到电脑端使用' },
    HR: { kind: 'UNAVAILABLE', notice: '该岗位在 App 端尚未接入，请到电脑端使用' }
  };
  var AGENT_CN = {
    ORDER: '智能开单', CHIEF: '总管家', MARKETING: '营销推广', OPERATIONS: '智能运营官',
    CONCIERGE: '会员关怀', CONTENT: '内容创作', GOODS: '进销存', SERVICE: '服务质检',
    DATA: '经营分析', GEO: 'GEO 优化', WECHAT: '微信营销', WXWORK: '企业微信',
    FINANCE: '财务助手', HR: '人事助手', TECH: '技术运维'
  };

  var S = {
    draft: null,      // 当前草稿（AiSalesAgentOrderDraft 的 JSON）
    drafts: {},       // 一次拍照识别的多张草稿 { id: draft }，按人拆单时每张独立确认
    selectedFrame: null, // AI 试戴选好框后点「智能开单」带过来的镜架（可选，不是必填步骤）
    frames: [],       // 本店商品库镜架列表（/products 的 frames 组）
    busy: false,      // 确认中，防连点
    seq: 0,           // 请求序号，丢弃过期响应
    chatInited: false,
    currentAgent: 'ORDER', // 当前会话的 Agent；默认走原开单链路
    chatHist: {},          // 非开单 Agent 的会话记忆 { code: [{role,text}] }
    pollTimer: null,       // 通用 Agent 任务轮询句柄
    shelfBusy: false,      // 上架确认中，防连点（不可逆写操作）
    intent: '',            // 进销存类型锁（''=自动判断 / INBOUND / OUTBOUND / STOCKTAKE / GOODS / PRODUCT_SHELF）
    productDraft: null,    // 「商品上架」表单当前草稿（识别结果，未落库）
    pendingMsg: ''         // 从入口屏带进会话的一句话（不依赖 screens.js 的 EXTRA 传参）
  };

  /* 进销存类型：中文名 + 该类型下 AI 只做这件事的口径 */
  var INTENTS = {
    INBOUND: { cn: '入库', rule: '只做入库：核对单据→生成入库草稿，不要做出库、盘点、上架动作' },
    OUTBOUND: { cn: '出库', rule: '只做出库：必须绑单据，缺单据先问清楚，不要生成入库或盘点' },
    STOCKTAKE: { cn: '盘点', rule: '只做盘点：生成盘点单（DRAFT，不改账面数），不要直接调整库存' },
    GOODS: { cn: '商品管理', rule: '只做商品管理：查商品、查库存、改资料建议；上下架请切「商品上架」' },
    PRODUCT_SHELF: { cn: '商品上架', rule: '只做商品建档上架：按后台字段出完整表单，等我确认后再落库' }
  };

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function money(v) { var s = F.money(v); return s === null || s === undefined ? '—' : s; }

  /* ==================== 消息流 ==================== */

  function scrollBox() { return el('aiBody'); }

  function chatBody() {
    var b = scrollBox();
    if (!b) return null;
    var c = b.querySelector('.chat-body');
    if (!c) {
      c = document.createElement('div');
      c.className = 'chat-body';
      b.appendChild(c);
    }
    return c;
  }

  function toBottom() {
    var b = scrollBox();
    if (b) b.scrollTop = b.scrollHeight;
  }

  function push(role, html) {
    var c = chatBody();
    if (!c) return null;
    var empty = el('ai6cEmpty');
    if (empty) empty.style.display = 'none';
    /* v6.2：开单操作台常驻，对话与失败态都不隐藏，避免整页只剩一条报错 + 大片空白 */
    var dock = el('ai6cDock');
    if (dock) dock.style.display = '';
    var d = document.createElement('div');
    d.className = 'msg ' + role;
    if (role === 'ai' && /理解失败|积分不足|执行异常|识别失败/.test(String(html || ''))) {
      d.className += ' ai6c-err';
    }
    d.innerHTML = html;
    c.appendChild(d);
    toBottom();
    return d;
  }

  function sayAi(text) { return push('ai', esc(text)); }
  function sayMe(text) { return push('me', esc(text)); }
  function thinking(text) {
    return push('ai', '<span class="typing"><i></i><i></i><i></i></span>'
      + (text ? '<div style="font-size:12px;color:#6b7280;margin-top:4px">' + esc(text) + '</div>' : ''));
  }

  function drop(node) {
    if (node && node.parentNode) node.parentNode.removeChild(node);
  }

  /* ==================== 草稿卡 ==================== */

  /* 处方三联：缺 SPH 就整行「未提供」，不拿别的值凑（旧 chat.html 同口径） */
  function rxLine(sph, cyl, axis) {
    if (sph === null || sph === undefined || sph === '') return null;
    var p = [sph];
    if (cyl !== null && cyl !== undefined && cyl !== '') p.push(cyl);
    if (axis !== null && axis !== undefined && axis !== '' && Number(axis) > 0) p.push(axis);
    return p.join(' / ');
  }

  function draftMissing(d) {
    var rx = d.prescription || {};
    var od = rxLine(rx.rightSph, rx.rightCyl, rx.rightAxis);
    var os = rxLine(rx.leftSph, rx.leftCyl, rx.leftAxis);
    var pay = d.actualPayAmount;
    var miss = [];
    if (!d.consumerName) miss.push('姓名');
    if (!d.consumerPhone) miss.push('手机号');
    if (!od || !os) miss.push('处方');
    if (!d.frameName) miss.push('镜架');
    if (!d.lensName) miss.push('镜片');
    if (pay === null || pay === undefined || Number(pay) <= 0) miss.push('实收金额');
    return miss;
  }

  /* 2026-12-30 v6 摘要卡：顾客 + 金额为主，明细两列，缺失中性灰不刺眼。
     保留 .extract 外层与 data-draft-card / data-draft-fix / data-draft-ok 三个钩子。 */
  function draftView(d) {
    var rx = d.prescription || {};
    var od = rxLine(rx.rightSph, rx.rightCyl, rx.rightAxis);
    var os = rxLine(rx.leftSph, rx.leftCyl, rx.leftAxis);
    var pd = (rx.rightPd !== null && rx.rightPd !== undefined && rx.rightPd !== '')
      ? rx.rightPd : rx.leftPd;
    var pay = d.actualPayAmount;
    if (pay === null || pay === undefined || Number(pay) <= 0) pay = null;
    var miss = draftMissing(d);

    function row(k, v, missing) {
      return '<div class="ai6c-kv"><span>' + k + '</span>'
        + '<b' + (missing ? ' class="ai6c-miss"' : '') + '>'
        + esc(missing ? '—' : v) + '</b></div>';
    }

    var h = '<div class="extract" data-draft-card="' + (d.id == null ? '' : d.id) + '" data-consumer="' + esc(d.consumerName || '') + '">'
      + '<div class="ai6c-head"><div>'
      + '<span class="ai6c-name">' + esc(d.consumerName || '未命名顾客') + '</span>'
      + '<span class="ai6c-id">草稿 #' + esc(d.id == null ? '—' : d.id) + '</span>'
      + '</div><div class="ai6c-amt">' + (pay === null ? '待确认' : money(pay))
      + '<small>' + (pay === null ? '实收金额' : '实收') + '</small></div></div>'
      + '<div class="ai6c-grid">'
      + row('镜架', d.frameName || '', !d.frameName)
      + row('镜片', d.lensName || '', !d.lensName)
      + row('镜架单价', (d.framePrice !== null && d.framePrice !== undefined && Number(d.framePrice) > 0) ? money(d.framePrice) : '', !(d.framePrice !== null && d.framePrice !== undefined && Number(d.framePrice) > 0))
      + row('加工费', (d.processingFee !== null && d.processingFee !== undefined && Number(d.processingFee) > 0) ? money(d.processingFee) : '', !(d.processingFee !== null && d.processingFee !== undefined && Number(d.processingFee) > 0))
      + row('右眼', od || '', !od)
      + row('左眼', os || '', !os)
      + row('PD', (pd === null || pd === undefined || pd === '') ? '' : pd + ' mm', pd === null || pd === undefined || pd === '')
      + row('手机号', d.consumerPhone ? F.phone(d.consumerPhone) : '', !d.consumerPhone)
      + '</div>';

    /* AI 从单据读到的原文摘录与复核提示（后端存 recommend_reason）。 */
    if (d.notes) {
      h += '<div class="ai6c-note">' + esc(d.notes) + '</div>';
    }

    if (miss.length) {
      h += '<div class="ai6c-tip">还缺 ' + miss.length + ' 项：' + esc(miss.join(' · '))
        + '。直接说一句补上（如「手机号 138…」）</div>';
    } else {
      h += '<div class="ai6c-ok">信息齐了，核对无误就能开单</div>';
    }

    h += '<div class="ai6c-acts">'
      + '<button type="button" data-draft-fix="1">改一下</button>'
      + '<button type="button" data-draft-ok="1"'
      + (miss.length ? ' disabled' : '') + '>'
      + (miss.length ? '还缺 ' + miss.length + ' 项' : '确认开单') + '</button>'
      + '</div></div>';
    return h;
  }

  /* 新卡追加。按人拆单时同一张照片产生多张草稿，各卡独立确认，不互相禁用 */
  function showDraft(d) {
    if (!d) return;
    S.draft = d;
    if (d.id != null) S.drafts[d.id] = d;
    var c = chatBody();
    if (!c) return;
    var empty = el('ai6cEmpty');
    if (empty) empty.style.display = 'none';
    var dock = el('ai6cDock');
    if (dock) dock.style.display = '';
    var box = document.createElement('div');
    box.innerHTML = draftView(d);
    c.appendChild(box.firstChild);
    toBottom();
  }

  /* ==================== 整单确认层（第一段返回） ==================== */

  function closePreview() {
    var m = el('aiPreviewMask');
    if (m && m.parentNode) m.parentNode.removeChild(m);
  }

  function closePayQr() {
    var m = el('aiPayMask');
    if (m && m.parentNode) m.parentNode.removeChild(m);
  }

  function showPreview(r) {
    window.__aiPreview = r;
    closePreview();
    var mask = document.createElement('div');
    mask.id = 'aiPreviewMask';
    mask.style.cssText = 'position:fixed;inset:0;background:rgba(0,0,0,.55);z-index:9998;'
      + 'display:flex;align-items:center;justify-content:center;padding:16px;';
    var card = document.createElement('div');
    card.style.cssText = 'background:#fff;border-radius:14px;padding:18px 16px;width:100%;max-width:340px;'
      + 'max-height:88vh;overflow-y:auto;box-shadow:0 8px 30px rgba(0,0,0,.25);';

    var h = '<div style="font-size:16px;font-weight:600;color:#111">整单确认</div>'
      + '<div style="font-size:12px;color:#6b7280;margin:2px 0 10px">'
      + '核对后生成订单并出付款码；金额以后端账本为准</div>';

    if (r.missing && r.missing.length) {
      h += '<div style="background:#fef2f2;border:1px solid #fecaca;border-radius:8px;padding:8px 10px;margin-bottom:10px">'
        + '<div style="font-size:13px;font-weight:600;color:#b91c1c;margin-bottom:4px">还缺以下信息</div>'
        + '<div style="font-size:12px;color:#b91c1c">' + esc(r.missing.join(' · '))
        + '</div><div style="font-size:11px;color:#b91c1c;margin-top:4px">回对话补上再来确认</div></div>';
    }

    if (r.items && r.items.length) {
      h += '<div style="font-size:13px;font-weight:600;color:#111;margin:8px 0 4px">商品</div>';
      r.items.forEach(function (it) {
        h += '<div style="display:flex;justify-content:space-between;font-size:12px;color:#374151;padding:3px 0">'
          + '<span style="flex:1;padding-right:8px">' + esc(it.name || '')
          + (it.spec ? '（' + esc(it.spec) + '）' : '')
          + (it.matched === false ? ' <em style="font-style:normal;color:#b45309">库外</em>' : '')
          + ' ×' + (it.qty || 1) + '</span>'
          + '<span style="white-space:nowrap">' + money(it.price)
          + (it.discountable === false ? ' 不打折' : '') + '</span></div>';
      });
    }

    if (r.unmatchedCodes && r.unmatchedCodes.length) {
      h += '<div style="font-size:12px;color:#b45309;background:#fffbeb;border-radius:6px;padding:6px 8px;margin-top:6px">'
        + '商品库没有：' + esc(r.unmatchedCodes.join('、'))
        + '（按自定义商品开单，单价取自单据，请核对）</div>';
    }

    if (r.package) {
      h += '<div style="font-size:12px;color:#065f46;background:#ecfdf5;border-radius:6px;padding:6px 8px;margin-top:6px">'
        + '命中套餐「' + esc(r.package.name || '') + '」，套餐价 ' + money(r.package.price)
        + '（省 ' + money(r.package.saving) + '）</div>';
    } else if (r.packageCandidates && r.packageCandidates.length > 1) {
      h += '<div style="font-size:12px;color:#b45309;background:#fffbeb;border-radius:6px;padding:6px 8px;margin-top:6px">'
        + '检测到 ' + r.packageCandidates.length + ' 个可用套餐，选一个：</div>';
      r.packageCandidates.forEach(function (c) {
        h += '<label style="display:flex;align-items:center;font-size:12px;color:#374151;padding:3px 0">'
          + '<input type="radio" name="aiPkgSel" value="' + c.id + '" style="margin-right:6px">'
          + esc(c.name || '') + ' ' + money(c.price) + '（省 ' + money(c.saving) + '）</label>';
      });
    }

    /* 券：只让「系统能算准面额」的券可选；折扣券标线下抵扣且禁用（不替门店猜金额） */
    if (r.coupons && r.coupons.length) {
      h += '<div style="font-size:13px;font-weight:600;color:#111;margin:8px 0 4px">优惠券</div>'
        + '<label style="display:flex;align-items:center;font-size:12px;color:#374151;padding:2px 0">'
        + '<input type="radio" name="aiCpnSel" value="" checked data-deduct="" onchange="aiRecalc()"'
        + ' style="margin-right:6px">不使用</label>';
      r.coupons.forEach(function (c) {
        var ded = (c.deduct === null || c.deduct === undefined || c.deduct === '') ? null : Number(c.deduct);
        h += '<label style="display:flex;align-items:center;font-size:12px;color:#374151;padding:2px 0">'
          + '<input type="radio" name="aiCpnSel" value="' + c.recordId + '"'
          + ' data-deduct="' + (ded === null ? '' : ded) + '"'
          + (ded === null ? ' disabled' : '') + ' onchange="aiRecalc()" style="margin-right:6px">'
          + esc(c.title || '')
          + (c.thresholdAmount ? '（满 ' + money(c.thresholdAmount) + '）' : '')
          + (ded === null ? ' <span style="color:#9ca3af">线下抵扣</span>'
            : ' <span style="color:#b91c1c">-' + money(ded) + '</span>')
          + '</label>';
      });
    }

    if (r.balance && r.balance.hasWallet && Number(r.balance.available) > 0) {
      h += '<div style="font-size:13px;font-weight:600;color:#111;margin:8px 0 4px">会员余额</div>'
        + '<label style="display:flex;align-items:center;font-size:12px;color:#374151;padding:2px 0">'
        + '<input type="checkbox" id="aiUseBal" onchange="aiRecalc()" style="margin-right:6px">'
        + '用余额抵扣（可用 ' + money(r.balance.available) + '）</label>'
        + '<input type="number" id="aiBalAmt" min="0" step="0.01" value="0" oninput="aiRecalc()"'
        + ' style="width:100%;margin-top:4px;border:1px solid #d1d5db;border-radius:8px;padding:6px 8px;'
        + 'font-size:12px;box-sizing:border-box" placeholder="抵扣金额">';
    }

    h += '<div style="border-top:1px dashed #e5e7eb;margin-top:10px;padding-top:8px">'
      + '<div style="display:flex;justify-content:space-between;font-size:12px;color:#6b7280">'
      + '<span>原价合计</span><span>' + money(r.goodsTotal) + '</span></div>'
      + '<div style="display:flex;justify-content:space-between;font-size:15px;font-weight:600;color:#111;margin-top:2px">'
      + '<span>实收金额</span><span>' + money(r.declaredAmount) + '</span></div>'
      + '<div id="aiPvPay" style="margin-top:4px"></div></div>';

    h += '<div style="font-size:13px;font-weight:600;color:#111;margin:10px 0 4px">取镜方式</div>';
    ['STORE_PICKUP', 'AGENT_DELIVERY', 'EXPRESS'].forEach(function (k) {
      var checked = (r.pickupMethod || 'STORE_PICKUP') === k ? ' checked' : '';
      h += '<label style="display:flex;align-items:center;font-size:13px;color:#374151;padding:3px 0">'
        + '<input type="radio" name="aiPickupSel" value="' + k + '"' + checked + ' style="margin-right:6px">'
        + PICKUP_CN[k] + '</label>';
    });
    h += '<textarea id="aiPreviewAddr" rows="2" placeholder="收货地址（代发货/快递必填）"'
      + ' style="width:100%;margin-top:6px;border:1px solid #d1d5db;border-radius:8px;padding:6px 8px;'
      + 'font-size:12px;box-sizing:border-box;font-family:inherit">'
      + esc(r.shippingAddress || '') + '</textarea>';

    var disabled = (r.missing && r.missing.length) ? 'opacity:.5;pointer-events:none;' : '';
    h += '<div style="display:flex;gap:10px;margin-top:12px">'
      + '<div onclick="aiClosePreview()" style="flex:1;padding:9px 0;background:#f3f4f6;border-radius:8px;'
      + 'font-size:14px;color:#374151;text-align:center;cursor:pointer">再想想</div>'
      + '<div id="aiPreviewOk" onclick="aiFinalConfirm()" style="flex:2;padding:9px 0;background:#111;'
      + 'border-radius:8px;font-size:14px;color:#fff;text-align:center;cursor:pointer;' + disabled + '">确认开单</div>'
      + '</div>';

    card.innerHTML = h;
    mask.appendChild(card);
    document.body.appendChild(mask);
    recalc();
  }

  /* 券/余额抵扣 → 待扫码金额。前端只夹上限，真金额后端再判一次 */
  function recalc() {
    var r = window.__aiPreview;
    if (!r) return;
    var declared = Number(r.declaredAmount || 0);
    var cpn = 0;
    var sel = document.querySelector('input[name="aiCpnSel"]:checked');
    if (sel && sel.getAttribute('data-deduct')) cpn = Number(sel.getAttribute('data-deduct')) || 0;
    if (cpn > declared) cpn = declared;

    var avail = (r.balance && r.balance.hasWallet) ? Number(r.balance.available || 0) : 0;
    var maxBal = Math.max(0, Math.min(avail, declared - cpn));
    var cb = el('aiUseBal'), inp = el('aiBalAmt'), bal = 0;
    if (cb && cb.checked && inp) {
      if (!inp.value || Number(inp.value) === 0) inp.value = maxBal.toFixed(2);
      bal = Number(inp.value) || 0;
      if (bal > maxBal) { bal = maxBal; inp.value = maxBal.toFixed(2); }
      if (bal < 0) { bal = 0; inp.value = '0'; }
    } else if (inp) {
      inp.value = '0';
    }
    var pay = Math.max(0, declared - cpn - bal);
    var box = el('aiPvPay');
    if (!box) return;
    function line(label, amt) {
      return '<div style="display:flex;justify-content:space-between;font-size:12px;color:#374151">'
        + '<span>' + label + '</span><span>-' + money(amt) + '</span></div>';
    }
    box.innerHTML = (cpn > 0 ? line('券抵扣', cpn) : '') + (bal > 0 ? line('余额抵扣', bal) : '')
      + '<div style="display:flex;justify-content:space-between;font-size:13px;font-weight:600;margin-top:2px;color:'
      + (pay > 0 ? '#111' : '#047857') + '"><span>'
      + (pay > 0 ? '待扫码支付' : '已全额抵扣，无需扫码') + '</span><span>' + money(pay) + '</span></div>';
  }

  /* 第二段：finalConfirm。缺项/地址前端先拦，后端还有校验兜底 */
  function finalConfirm() {
    var r = window.__aiPreview;
    if (!r || !S.draft) return;
    if (r.missing && r.missing.length) { toastMsg('还缺：' + r.missing.join(' · ')); return; }

    var pm = 'STORE_PICKUP';
    var sel = document.querySelector('input[name="aiPickupSel"]:checked');
    if (sel) pm = sel.value;
    var addrEl = el('aiPreviewAddr');
    var addr = addrEl ? String(addrEl.value || '').trim() : '';
    if ((pm === 'AGENT_DELIVERY' || pm === 'EXPRESS') && !addr) {
      toastMsg(PICKUP_CN[pm] + '必须填写收货地址');
      return;
    }

    var pkgSel = document.querySelector('input[name="aiPkgSel"]:checked');
    var cpnSel = document.querySelector('input[name="aiCpnSel"]:checked');
    var couponRecordId = (cpnSel && cpnSel.value) ? Number(cpnSel.value) : undefined;
    var cb = el('aiUseBal'), balEl = el('aiBalAmt');
    var balanceAmount = (cb && cb.checked && balEl) ? (Number(balEl.value) || 0) : 0;

    var btn = el('aiPreviewOk');
    if (btn) { btn.textContent = '提交中…'; btn.style.pointerEvents = 'none'; }

    AppApi.aiConfirm(S.draft.id, {
      finalConfirm: true,
      pickupMethod: pm,
      shippingAddress: addr,
      paymentMethod: balanceAmount > 0 ? 'BALANCE' : 'WECHAT',
      couponRecordId: couponRecordId,
      balanceAmount: balanceAmount > 0 ? balanceAmount : undefined,
      packageId: pkgSel ? Number(pkgSel.value) : undefined
    }).then(function (res) {
      if (res && res.needConfirm) {
        closePreview();
        showPreview(res);
        return;
      }
      if (btn) { btn.textContent = '确认开单'; btn.style.pointerEvents = ''; }
      if (res && res.success) { closePreview(); onCreated(res); return; }
      toastMsg((res && res.message) || '确认失败');
    }).catch(function () {
      if (btn) { btn.textContent = '确认开单'; btn.style.pointerEvents = ''; }
      toastMsg('网络异常，没确认成功');
    });
  }

  /* 建单成功后的分支：已收款 / 券+余额抵完 / 出码 / 待支付 */
  function onCreated(r) {
    // 2026-12-30：自定义商品补全提示放在最前面，无论走哪个分支都要提示。
    // 它是一条会话消息而非弹层，不会挡住付款码。
    if (r && r.archivedProducts && r.archivedProducts.length) {
      promptIncomplete(r.archivedProducts);
    }
    if (r.alreadyPaid) { toastMsg('该订单已收款，无需重复收款'); return; }
    if (r.paidByDeduction) {
      sayAi(r.message || '券与余额已全额抵扣，本单已收款');
      toastMsg(r.message || '已全额抵扣，本单已收款');
      return;
    }
    if (r.codeUrl) { showPayQr(r); return; }
    if (r.payFailed) {
      toastMsg((r.message || '订单已生成，但付款码生成失败') + '——再点一次「确认开单」补码');
      return;
    }
    sayAi('已生成待支付订单 ' + (r.orderNo || '') + '，去「单据 → 订单」里收款');
    toastMsg('已生成订单 ' + (r.orderNo || ''));
  }

  /* ==================== 2026-12-30 自定义商品补全（LC-PROD-KIND-1230） ====================
   * AI 开单遇到商品库没有的货，后端会自动建档 + 自动入库 + 开单后自动出库。
   * 这些商品只有单据上的名称与单价，补全前禁止上架商城。
   * 补全入口只做 App 端（用户 2026-12-30 明确）。 */
  function promptIncomplete(list) {
    if (!list || !list.length) return;
    var names = list.map(function (p) { return p.name; }).join('、');
    var box = push('ai',
      '<div style="font-size:13px;font-weight:600;color:#111;margin-bottom:4px">有 ' + list.length
      + ' 款商品信息待补全</div>'
      + '<div style="font-size:12px;color:#374151;line-height:1.6">' + esc(names) + '</div>'
      + '<div style="font-size:12px;color:#b45309;background:#fffbeb;border-radius:6px;'
      + 'padding:6px 8px;margin-top:6px">已自动入库并出库，但规格/品牌/成本未知，'
      + '补全前不能在商城上架。</div>'
      + '<button type="button" id="aiIncompleteGo" style="margin-top:8px;width:100%;min-height:44px;'
      + 'border:0;border-radius:10px;background:#0f766e;color:#fff;font-size:14px;font-weight:600;'
      + 'cursor:pointer">去补全商品信息</button>');
    if (!box) return;
    var btn = box.querySelector('#aiIncompleteGo');
    if (btn) {
      btn.addEventListener('click', function () { openCompleteSheet(list); });
    }
  }

  /* 补全弹层：逐个商品填品牌/货号/售价/材质/折射率，逐个提交 */
  function openCompleteSheet(list) {
    var old = el('aiCompleteMask');
    if (old && old.parentNode) old.parentNode.removeChild(old);
    var mask = document.createElement('div');
    mask.id = 'aiCompleteMask';
    mask.style.cssText = 'position:fixed;inset:0;background:rgba(0,0,0,.55);z-index:9999;'
      + 'display:flex;align-items:flex-end;justify-content:center';
    var card = document.createElement('div');
    card.style.cssText = 'background:#fff;border-radius:16px 16px 0 0;padding:18px 16px 24px;'
      + 'width:100%;max-width:420px;max-height:82vh;overflow-y:auto;box-shadow:0 -8px 30px rgba(0,0,0,.2)';

    var h = '<div style="font-size:16px;font-weight:700;color:#111;margin-bottom:4px">补全商品信息</div>'
      + '<div style="font-size:12px;color:#6b7280;margin-bottom:12px">'
      + '补全后该商品才允许上架商城；不补全也不影响开单与库存。</div>';
    list.forEach(function (p, i) {
      h += '<div style="border:1px solid #e5e7eb;border-radius:10px;padding:10px;margin-bottom:10px" '
        + 'data-idx="' + i + '">'
        + '<div style="font-size:13px;font-weight:600;color:#111;margin-bottom:8px">' + esc(p.name) + '</div>'
        + '<input data-f="brand" placeholder="品牌" style="width:100%;min-height:40px;margin-bottom:6px;'
        + 'padding:0 10px;border:1px solid #d1d5db;border-radius:8px;font-size:13px">'
        + '<input data-f="productCode" placeholder="货号 / 编码" style="width:100%;min-height:40px;'
        + 'margin-bottom:6px;padding:0 10px;border:1px solid #d1d5db;border-radius:8px;font-size:13px">'
        + '<input data-f="retailPrice" placeholder="售价（元）" inputmode="decimal" style="width:100%;'
        + 'min-height:40px;margin-bottom:6px;padding:0 10px;border:1px solid #d1d5db;border-radius:8px;'
        + 'font-size:13px">'
        + '<input data-f="material" placeholder="材质（选填）" style="width:100%;min-height:40px;'
        + 'margin-bottom:6px;padding:0 10px;border:1px solid #d1d5db;border-radius:8px;font-size:13px">'
        + '<button type="button" data-save="' + i + '" style="width:100%;min-height:44px;border:0;'
        + 'border-radius:10px;background:#0f766e;color:#fff;font-size:14px;font-weight:600;'
        + 'cursor:pointer">保存这款</button>'
        + '</div>';
    });
    h += '<button type="button" id="aiCompleteClose" style="width:100%;min-height:44px;border:1px solid #d1d5db;'
      + 'border-radius:10px;background:#fff;color:#374151;font-size:14px;cursor:pointer">稍后再说</button>';
    card.innerHTML = h;
    mask.appendChild(card);
    document.body.appendChild(mask);

    card.querySelector('#aiCompleteClose').addEventListener('click', function () {
      if (mask.parentNode) mask.parentNode.removeChild(mask);
    });
    var savers = card.querySelectorAll('[data-save]');
    for (var i = 0; i < savers.length; i++) {
      (function (btn) {
        btn.addEventListener('click', function () {
          var idx = Number(btn.getAttribute('data-save'));
          var p = list[idx];
          if (!p) return;
          var row = btn.parentNode;
          var body = { productId: p.id };
          ['brand', 'productCode', 'retailPrice', 'material'].forEach(function (f) {
            var inp = row.querySelector('[data-f="' + f + '"]');
            var v = inp ? String(inp.value || '').trim() : '';
            if (v) body[f] = v;
          });
          btn.textContent = '保存中…';
          btn.style.pointerEvents = 'none';
          AppApi.completeProduct(body).then(function (res) {
            btn.textContent = '保存这款';
            btn.style.pointerEvents = '';
            if (res && res.success) {
              btn.textContent = '已补全';
              btn.disabled = true;
              btn.style.background = '#9ca3af';
              toastMsg('「' + p.name + '」已补全，现在可以上架商城');
            } else {
              toastMsg((res && res.message) || '补全失败');
            }
          }).catch(function () {
            btn.textContent = '保存这款';
            btn.style.pointerEvents = '';
            toastMsg('网络异常，没保存成功');
          });
        });
      })(savers[i]);
    }
  }

  function showPayQr(r) {
    closePayQr();
    var mask = document.createElement('div');
    mask.id = 'aiPayMask';
    mask.style.cssText = 'position:fixed;inset:0;background:rgba(0,0,0,.55);z-index:9999;'
      + 'display:flex;align-items:center;justify-content:center;padding:16px';
    var card = document.createElement('div');
    card.style.cssText = 'background:#fff;border-radius:14px;padding:22px 20px;width:280px;'
      + 'max-width:100%;text-align:center;box-shadow:0 8px 30px rgba(0,0,0,.25)';
    card.innerHTML = '<div style="font-size:16px;font-weight:600;color:#111">请顾客扫码支付</div>'
      + '<div style="margin:6px 0 12px;font-size:13px;color:#6b7280">订单号：'
      + esc(r.orderNo || r.outTradeNo || '—') + '</div>'
      + '<div id="aiPayQrBox" style="display:flex;justify-content:center;min-height:180px"></div>'
      + '<div id="aiPayLink" style="display:none;color:#2563eb;font-size:12px;word-break:break-all;margin-top:8px"></div>'
      + '<div style="color:#9ca3af;font-size:12px;margin-top:10px">支付成功后自动确认收款</div>'
      + '<div onclick="aiClosePayQr()" style="margin-top:12px;padding:9px 0;background:#f3f4f6;border-radius:8px;'
      + 'font-size:14px;color:#374151;cursor:pointer">先收着，稍后扫</div>';
    mask.appendChild(card);
    document.body.appendChild(mask);
    var box = el('aiPayQrBox');
    if (typeof QRCode === 'function') {
      /* eslint-disable no-new */
      new QRCode(box, { text: r.codeUrl, width: 180, height: 180 });
    } else {
      /* 离线库没加载出来 → 至少给可复制的链接，不能白屏 */
      if (box) box.style.display = 'none';
      var link = el('aiPayLink');
      if (link) { link.style.display = 'block'; link.textContent = '付款链接：' + r.codeUrl; }
    }
  }

  /* ==================== 输入：文字 / 拍照 / 视频 / 语音 ==================== */

  function toastMsg(msg) {
    if (typeof AppToast === 'function') AppToast(msg);
  }

  function sendText(raw) {
    var text = String(raw == null ? '' : raw).trim();
    if (!text) return;
    if (S.currentAgent === 'ORDER') {
      sayMe(text);
      var inp = el('aiInput');
      if (inp) inp.value = '';
      var tip = thinking();
      var seq = ++S.seq;
      AppApi.aiSendText(text).then(function (r) {
        if (seq !== S.seq) return;      // 过期响应丢掉（连发时旧结果不能盖新结果）
        drop(tip);
        if (!r || !r.success) {
          sayAi((r && r.message) || '没听懂。补一句就行，比如「张三 13800000000 右眼 350 散光 100 左眼 325」');
          return;
        }
        if (r.draft) {
          sayAi(r.summary || '已按你说的更新草稿');
          showDraft(r.draft);
        } else {
          sayAi(r.summary || '这句没识别出开单信息，换个说法试试');
        }
      }).catch(function () {
        if (seq !== S.seq) return;
        drop(tip);
        sayAi('网络异常，这句没发出去');
      });
      return;
    }

    /* 通用 Agent：只提交文本任务，不触发任何开单/发送/发布动作 */
    var agent = S.currentAgent;
    /* 选了「商品上架」又只打字：同样走建档识别，出表单卡，而不是让 Agent 空聊 */
    if (agent === 'GOODS' && S.intent === 'PRODUCT_SHELF') {
      sayMe(text);
      var inpP = el('aiInput');
      if (inpP) inpP.value = '';
      var tipP = thinking();
      var seqP = ++S.seq;
      AppApi.aiProductDraftText(text).then(function (r) {
        applyProductDraft(r, tipP, seqP);
      }).catch(function () {
        if (seqP !== S.seq) return;
        drop(tipP);
        sayAi('网络异常，这句没发出去');
      });
      return;
    }
    /* 进销存类型锁（2026-11-24）：选了类型就把口径塞进这句话，
       让 Agent 只在这个框子里办事；没选（intent='') 才让它自己判断。 */
    var sentText = text;
    if (S.intent && INTENTS[S.intent]) {
      sentText = '【本次类型：' + INTENTS[S.intent].cn + '】' + INTENTS[S.intent].rule + '。用户说：' + text;
    }
    sayMe(text);
    remember(agent, 'me', sentText);
    var inp2 = el('aiInput');
    if (inp2) inp2.value = '';
    var tip2 = thinking();
    var seq2 = ++S.seq;
    AppApi.agentChat(agent, sentText).then(function (r) {
      if (seq2 !== S.seq) return;
      drop(tip2);
      if (!r || !r.success) { sayAi((r && r.message) || '任务没提交成功，稍后再试'); return; }
      sayAi('已接到任务，正在执行…');
      pollAgentTask(r.taskId, seq2, agent);
    }).catch(function () {
      if (seq2 !== S.seq) return;
      drop(tip2);
      sayAi('网络异常，这句没发出去');
    });
  }

  /* 非开单会话的记忆：只留最近 40 条，避免长会话撑大内存与请求体 */
  function remember(agent, role, text) {
    if (!agent || !text) return;
    if (!S.chatHist[agent]) S.chatHist[agent] = [];
    S.chatHist[agent].push({ role: role, text: text });
    if (S.chatHist[agent].length > 40) S.chatHist[agent].shift();
  }

  /* 通用 Agent 任务轮询：1.5s 一次、上限 225s；seq 变化或离屏立即停 */
  function pollAgentTask(taskId, seq, agent) {
    if (!taskId) return;
    if (S.pollTimer) { clearTimeout(S.pollTimer); S.pollTimer = null; }
    var started = Date.now();
    var who = agent || S.currentAgent;
    var mySeq = seq == null ? S.seq : seq;
    function offScreen() { return window.__screenId && window.__screenId !== 'chat'; }
    function tick() {
      S.pollTimer = null;
      if (mySeq !== S.seq || offScreen()) return;
      if (Date.now() - started > 225000) {
        sayAi('任务还在执行，稍后到「经营 › 数字员工」看结果');
        return;
      }
      AppApi.agentTask(taskId).then(function (r) {
        if (mySeq !== S.seq || offScreen()) return;
        if (!r || !r.success) {
          sayAi((r && r.message) || '任务状态读取失败，稍后再试');
          S.pollTimer = setTimeout(tick, 1500);
          return;
        }
        if (r.status === 'COMPLETED') {
          var answer = r.answer || '任务已完成，没有返回文本';
          sayAi(answer);
          remember(who, 'ai', answer);
          if (r.pending && r.pending.length) {
            /* shelf_goods 是本 App 支持执行的动作 → 给「确认上架」按钮；
               其它工具的 pending 仍是纯文本「需到电脑端确认」（它们在 PC 侧才有执行通道）。
               ★ 只有后端标了 executable=true 的才给按钮（2026-11-18 QA 发现）：
               引擎的闸门是无条件入队的，工具体检失败时也会塞一条进来，
               那种动作点下去必然失败 —— 渲染死按钮比不渲染更糟。
               判据只认后端的 executable 字段，不靠文案前缀猜。 */
            var lines = [];
            for (var i = 0; i < r.pending.length; i++) {
              var item = r.pending[i];
              var txt = item.confirmText || item.tool || '待确认动作';
              if (item.tool === 'shelf_goods') {
                if (item.executable === true) {
                  push('ai', '<div style="margin:6px 0">' +
                    '<div style="font-size:13px;line-height:1.6">' + esc(txt) + '</div>' +
                    '<button class="btn" data-shelvexec="' + esc(taskId) + ':' + i + '"' +
                    ' style="margin-top:6px;font-size:13px">确认上架</button></div>');
                } else {
                  /* 体检未通过：只显示原因，不给任何执行入口 */
                  push('ai', '<div style="margin:6px 0;font-size:13px;line-height:1.6">' +
                    esc(txt) + '<br><span style="font-size:12px;color:var(--sub)">' +
                    '这个动作没通过上架前检查，不能在这里执行，请让 Agent 重新生成一次。</span></div>');
                }
              } else {
                lines.push((lines.length + 1) + '. ' + txt);
              }
            }
            if (lines.length) {
              sayAi('以下动作只生成了建议，需到电脑端确认：' + lines.join('；'));
            }
          }
          if (r.children && r.children.length) {
            var ids = [];
            for (var j = 0; j < r.children.length; j++) ids.push('#' + r.children[j].taskId);
            sayAi('已派出子任务：' + ids.join('、'));
          }
          return;
        }
        if (r.status === 'FAILED') {
          sayAi('执行失败：' + (r.error || '未知原因'));
          return;
        }
        S.pollTimer = setTimeout(tick, 1500);
      }).catch(function () {
        if (mySeq !== S.seq || offScreen()) return;
        S.pollTimer = setTimeout(tick, 1500);
      });
    }
    S.pollTimer = setTimeout(tick, 1500);
  }

  function pickFile(kind) {
    var inp = document.createElement('input');
    inp.type = 'file';
    inp.style.display = 'none';
    if (kind === 'video') { inp.accept = 'video/*'; }
    else if (kind === 'doc') {
      /* 2026-11-24：商品上架要吃品牌样册 PDF / 报价单 Excel */
      inp.accept = '.pdf,.xlsx,.xls,.csv,application/pdf,'
        + 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet';
    }
    else {
      inp.accept = 'image/*';
      if (kind === 'cam') inp.capture = 'environment';
      /* 2026-11-29：商品上架要能一次挑多张（多副眼镜一起建档），拍照仍是单张 */
      else if (S.intent === 'PRODUCT_SHELF') inp.multiple = true;
    }
    document.body.appendChild(inp);
    inp.addEventListener('change', function () {
      var fs = inp.files;
      var f = fs && fs[0];
      try { document.body.removeChild(inp); } catch (e) { /* 已移除 */ }
      if (!f) return;
      closePlusMenu();
      var n = fs.length || 1;
      sayMe(kind === 'video' ? '（视频）' + f.name
        : (kind === 'doc' ? '（文档）' + f.name : '（照片）' + f.name + (n > 1 ? ' 等 ' + n + ' 张' : '')));
      /* 选了「商品上架」：图片/文档一律走建档识别，不再当开单图片识别。
         2026-11-24：文档（PDF/Excel）即使没选类型也一律走建档——
         否则自动判断会把 100MB+ 的画册当「验光单图片」传给模型，直接 400 OversizeImage。 */
      if (S.intent === 'PRODUCT_SHELF' || kind === 'doc') {
        if (kind === 'doc' && f.size > 20 * 1024 * 1024) {
          sayAi('样册 ' + Math.round(f.size / 1048576) + 'MB，正在上传，大文件要等 1-2 分钟，别按返回键');
        }
        if (kind !== 'doc' && n > 1) {
          startProductIntakeFiles(Array.prototype.slice.call(fs));
          return;
        }
        startProductIntake(f, kind === 'doc');
        return;
      }
      var tip = thinking();
      var seq = ++S.seq;
      var task = (kind === 'video')
        ? (AppApi.aiRecognizeVideo
            ? AppApi.aiRecognizeVideo(f)
            : Promise.resolve({ success: false, message: '当前版本不支持视频识别' }))
        : AppApi.aiRecognize(f, S.selectedFrame);
      task.then(function (r) {
        if (seq !== S.seq) return;
        drop(tip);
        if (r && r.success) {
          sayAi(r.summary || '已识别，核对下面这张卡');
          var ds = (r.drafts && r.drafts.length) ? r.drafts : (r.draft ? [r.draft] : []);
          for (var di = 0; di < ds.length; di++) showDraft(ds[di]);
        } else {
          sayAi((r && r.message) || '识别失败，可以手动说一句，或重拍一张更清楚的');
        }
      }).catch(function () {
        if (seq !== S.seq) return;
        drop(tip);
        sayAi('上传失败，检查网络后重试');
      });
    });
    inp.click();
    /* 2026-11-24：以前这里挂过「1.5s 没反应就提示 App 版本太旧」的兜底，
       但用户在选择器里挑文件本来就会超过 1.5s，提示反而误报（v1.0.11 真机实测）。
       现在壳已支持选择器，这条兜底直接去掉。 */
  }

  /* ==================== 商品上架（2026-11-24 新增） ====================
     用户「＋」里选「商品上架」后，把镜架照片 / 品牌样册 PDF / 文字丢进来：
     ① 服务端 PRODUCT_INTAKE Agent 按后台商品字段出草稿；
     ② 这里渲染成一张可改的表单卡（不是直接落库）；
     ③ 用户点「确认上架」才调 /product-intake/confirm 建档并置 ACTIVE。
     上架在本系统 = lc_product.status=ACTIVE（lc_store_product 为空表）。 */

  /* 2026-11-24 重排：第一行「商品正面照」（小程序试戴 + 商城首图），第二行才是商品名称，
     其余按后台商品档案的分组顺序（基本信息 / 规格 / 价格与库存 / 详情），字段名与商品页一致。 */
  /* 字段顺序对齐京东后台商品属性：基础信息 → 京东类目属性 → 毫米尺寸 → 价格库存 → 详情。
     京东属性不是「能省则省」的附加项，是上传京东的必填口径，空着也留位置。 */
  var PF = [
    ['name', '商品名称', 'text', '必填，自动为「型号 编号」', '1 基本信息'],
    ['brand', '品牌', 'text', '', '1 基本信息'],
    ['model', '型号', 'text', '如 CP-201', '1 基本信息'],
    ['code', '编号 / 色号', 'text', '如 C01-17', '1 基本信息'],
    ['productNo', '货号', 'text', '自动=型号-编号', '1 基本信息'],
    ['type', '类型', 'select', '', '1 基本信息'],
    ['productCategory', '商品分类', 'select', '', '1 基本信息'],
    ['kind', '类别', 'text', '京东：成镜', '2 京东类目属性'],
    ['style', '风格', 'text', '国潮风 / 文艺风 / 运动风 / 通勤风 / 优雅风 / 休闲风 / 商务风', '2 京东类目属性'],
    ['gender', '适用性别', 'text', '男女通用 / 男 / 女', '2 京东类目属性'],
    ['crowd', '适用人群', 'text', '男女通用 / 男士 / 女士 / 儿童', '2 京东类目属性'],
    ['face_shape', '适合脸型', 'text', '椭圆脸 / 圆脸 / 方脸 / 长脸 / 心形脸', '2 京东类目属性'],
    ['scenario', '适用场景', 'text', '驾驶 / 街拍 / 运动 / 通勤办公 / 商务场合 / 休闲', '2 京东类目属性'],
    ['frame_feature', '镜架特点', 'text', '轻量化 / 防滑 / 可调节鼻托 / 超薄镜腿 / 弹性镜腿', '2 京东类目属性'],
    ['lens_shape', '镜片面型', 'text', '非球面 / 球面', '2 京东类目属性'],
    ['frame_shape', '镜框形状', 'text', '方形 / 椭圆框 / 圆框 / 蝶形 / 多边形 / 飞行员 / 猫眼', '2 京东类目属性'],
    ['frame_style', '镜框款式', 'text', '全框 / 半框 / 无框', '2 京东类目属性'],
    ['frame_material', '镜架材质', 'text', '塑料 / 金属 / 钛金属 / 醋酯纤维 / TR90', '2 京东类目属性'],
    ['sun_type', '太阳镜类型', 'text', '偏光太阳镜 / 非偏光太阳镜', '2 京东类目属性'],
    ['rim', '边框', 'text', '全框 / 半框 / 无框', '2 京东类目属性'],
    ['lens_material', '镜片材质', 'text', '树脂 / TAC / PC / 玻璃', '2 京东类目属性'],
    ['reading_power', '老花度数', 'text', '+1.00 ~ +4.00', '2 京东类目属性'],
    ['lens_width', '镜片宽(mm)', 'text', '如 53', '3 毫米尺寸'],
    ['bridge_width', '鼻梁宽(mm)', 'text', '如 18', '3 毫米尺寸'],
    ['temple_length', '镜腿长(mm)', 'text', '如 142', '3 毫米尺寸'],
    ['frame_width', '镜框总宽(mm)', 'text', '', '3 毫米尺寸'],
    ['lens_height', '镜片高(mm)', 'text', '', '3 毫米尺寸'],
    ['material', '材质', 'text', '原料描述，如纯钛/板材', '4 规格'],
    ['color', '颜色', 'text', '多个用顿号隔开', '4 规格'],
    ['size', '规格 / 尺寸', 'text', '如 53□18-142', '4 规格'],
    ['unit', '单位', 'text', '副/片/盒', '4 规格'],
    ['degreeRange', '度数范围', 'text', '镜片填', '4 规格'],
    ['retailPrice', '零售价', 'number', '必填', '5 价格与库存'],
    ['marketPrice', '市场价', 'number', '吊牌价', '5 价格与库存'],
    ['supplyPrice', '进货价', 'number', '', '5 价格与库存'],
    ['costPrice', '成本价', 'number', '', '5 价格与库存'],
    ['stock', '初始库存', 'number', '', '5 价格与库存'],
    ['safetyStock', '安全库存', 'number', '低于它报警', '5 价格与库存'],
    ['weight', '重量(kg)', 'number', '', '5 价格与库存'],
    ['description', '商品描述', 'textarea', '商城详情页展示', '6 详情'],
    ['seoKeywords', '搜索关键词', 'text', '逗号分隔', '6 详情'],
    ['lensRefractiveIndex', '折射率', 'text', '镜片填', '6 详情'],
    ['lensFunction', '镜片功能', 'text', '镜片填', '6 详情'],
    ['barcode', '条码', 'text', '', '6 详情']
  ];
  var TYPE_OPTS = [['FRAME', '镜架'], ['LENS', '镜片'], ['SUNGLASSES', '太阳镜'],
    ['KIDS', '儿童镜'], ['SPORTS', '运动镜'], ['READING', '老花镜'], ['OTHER', '其他']];
  var CAT_OPTS = [['镜框', '镜框'], ['镜片', '镜片'], ['成镜', '成镜'], ['护理', '护理'], ['服务', '服务']];

  function optHtml(field, val) {
    var opts = field === 'type' ? TYPE_OPTS : CAT_OPTS;
    var h = '';
    var has = false;
    for (var i = 0; i < opts.length; i++) {
      var sel = String(val || '') === opts[i][0] ? ' selected' : '';
      if (sel) has = true;
      h += '<option value="' + esc(opts[i][0]) + '"' + sel + '>' + esc(opts[i][1]) + '</option>';
    }
    if (!has) h = '<option value="" selected>请选择</option>' + h;
    return h;
  }

  function applyProductDraft(r, tip, seq) {
    if (seq !== S.seq) return;
    drop(tip);
    if (!r || !r.success) {
      var msg = (r && r.message) || '识别失败';
      if (/404|not found|不支持/i.test(msg)) {
        msg += '（商品上架接口还没发版到这台机器，先按「商品管理」查库存，或等发版）';
      }
      sayAi(msg);
      return;
    }
    var items = (r.items && r.items.length) ? r.items : [{
      fields: r.fields || {}, imageUrl: r.imageUrl || '',
      confidence: r.confidence, missing: r.missing, notes: r.notes
    }];
    var multi = items.length > 1;
    S.productDraft = { fields: items[0].fields || {}, imageUrl: items[0].imageUrl || '', shelf: true };
    /* 2026-11-25：样册可能是几十页，一次只读 12 页。记下文档地址和页窗口，
       批量条上给一个「继续识别后面的页」，不用再传一遍文件。 */
    if (r._docUrl && r.pages) {
      S.productDoc = {
        url: r._docUrl, hasMore: !!r.pages.hasMore, nextFrom: r.pages.nextFrom || 0,
        from: r.pages.from, to: r.pages.to, total: r.pages.total
      };
    }
    sayAi((r.message || '已按后台字段整理好，核对后确认上架')
      + (multi ? '' : (r.confidence ? '（识别可信度 ' + r.confidence + '）' : ''))
      + (multi && r.notes ? '\n' + r.notes : ''));
    if (multi) batchBar(items.length, r.pages || null);
    for (var i = 0; i < items.length; i++) {
      var it = items[i];
      productFormCard({ fields: it.fields || {}, imageUrl: it.imageUrl || '', category: it.category || null }, {
        missing: it.missing, notes: it.notes, compact: multi, index: i + 1, total: items.length
      });
    }
  }

  /* 批量单顶部：款数 + 一键全部上架（样册超出 12 页时再加一个「继续识别后面的页」） */
  function batchBar(count, pages) {
    var pag = pages && pages.total
      ? '<div style="font-size:11px;color:#9ca3af;margin-top:2px">样册共 ' + pages.total + ' 页，本次读第 '
        + pages.from + '–' + pages.to + ' 页</div>'
      : '';
    var more = (pages && pages.hasMore && pages.nextFrom)
      ? '<button type="button" data-pf-act="more" style="flex:0 0 auto;padding:9px 12px;border-radius:9px;'
        + 'border:1px solid #d1d5db;background:#fff;color:#111;font-size:12px;font-weight:600">'
        + '继续第 ' + pages.nextFrom + ' 页</button>'
      : '';
    var h = '<div data-pf-bar="1" style="background:#fff;border:1px solid var(--line,#e5e7eb);'
      + 'border-radius:12px;padding:11px 12px;max-width:100%;display:flex;align-items:center;gap:8px">'
      + '<div style="flex:1;min-width:0">'
      + '<div style="font-size:13px;font-weight:600;color:#111">本次识别到 ' + count + ' 款商品</div>'
      + '<div style="font-size:11px;color:#6b7280;line-height:1.6">每款一张单，可逐条确认；也可以一键全部上架（会逐条落库）</div>'
      + pag
      + '</div>'
      + more
      + '<button type="button" data-pf-act="all" style="flex:0 0 auto;padding:9px 14px;border-radius:9px;border:0;'
      + 'background:#111;color:#fff;font-size:12.5px;font-weight:600">全部上架</button>'
      + '</div>';
    var node = push('ai', h);
    if (!node) return;
    node.addEventListener('click', function (ev) {
      var t = ev.target;
      while (t && t !== node && !(t.getAttribute && t.getAttribute('data-pf-act'))) t = t.parentNode;
      if (!t || t === node) return;
      if (t.getAttribute('data-pf-act') === 'more') { continueDoc(node); return; }
      confirmAll(node);
    });
    toBottom();
  }

  /* 2026-11-25：同一份样册读下一批页（第 N 页起），结果接在下面，也是一批卡片 */
  function continueDoc(barNode) {
    var doc = S.productDoc;
    if (!doc || !doc.url || !doc.nextFrom) { toastMsg('没有可继续的样册'); return; }
    var btn = barNode.querySelector('[data-pf-act="more"]');
    if (btn) { btn.disabled = true; btn.style.opacity = '0.5'; btn.textContent = '识别中…'; }
    var seq = ++S.seq;
    var tip = thinking();
    sayAi('继续识别第 ' + doc.nextFrom + ' 页起，大约 1-2 分钟');
    AppApi.aiProductDraftPages(doc.url, doc.nextFrom).then(function (r) {
      /* 识别失败（比如输出被截断）要把按钮放开，不然用户没法再点一次 */
      if (btn && (!r || !r.success)) {
        btn.disabled = false; btn.style.opacity = '1';
        btn.textContent = '继续第 ' + doc.nextFrom + ' 页';
      }
      applyProductDraft(r, tip, seq);
    }).catch(function () {
      if (seq !== S.seq) return;
      drop(tip);
      sayAi('继续识别失败，稍后再点一次');
      if (btn) { btn.disabled = false; btn.style.opacity = '1'; btn.textContent = '继续第 ' + doc.nextFrom + ' 页'; }
    });
  }

  function pendingCards() {
    var out = [];
    var nodes = document.querySelectorAll('[data-product-card="1"]');
    for (var i = 0; i < nodes.length; i++) {
      if (!nodes[i].getAttribute('data-pf-done')) out.push(nodes[i]);
    }
    return out;
  }

  function confirmAll(barNode) {
    var cards = pendingCards();
    if (!cards.length) { toastMsg('没有待确认的单了'); return; }
    var btn = barNode.querySelector('[data-pf-act="all"]');
    if (btn) { btn.disabled = true; btn.style.opacity = '.5'; btn.textContent = '上架中…'; }
    var okCount = 0, failCount = 0;
    var chain = Promise.resolve();
    cards.forEach(function (card) {
      chain = chain.then(function () {
        return confirmProduct(true, card, true).then(function (ok) {
          if (ok) okCount++; else failCount++;
        });
      });
    });
    chain.then(function () {
      sayAi('批量完成：成功 ' + okCount + ' 款' + (failCount ? '，失败 ' + failCount + ' 款（看上面提示改完再点）' : '') + '。商城为本厂家统一可见。');
      if (btn) { btn.disabled = false; btn.style.opacity = ''; btn.textContent = '全部上架'; }
    });
  }

  function startProductIntake(file, isDoc) {
    var tip = thinking();
    var seq = ++S.seq;
    AppApi.aiProductDraftFile(file, isDoc).then(function (r) {
      applyProductDraft(r, tip, seq);
    }).catch(function () {
      if (seq !== S.seq) return;
      drop(tip);
      sayAi('上传失败，检查网络后重试');
    });
  }

  /* 2026-11-29：多张商品照一次建档（多副眼镜一起出确认单） */
  function startProductIntakeFiles(files) {
    var tip = thinking(files.length + ' 张照片正在识别，大约 1-2 分钟');
    var seq = ++S.seq;
    var task = AppApi.aiProductDraftImages
      ? AppApi.aiProductDraftImages(files)
      : Promise.resolve({ success: false, message: '当前版本不支持多张识别，请一张一张来' });
    task.then(function (r) {
      applyProductDraft(r, tip, seq);
    }).catch(function () {
      if (seq !== S.seq) return;
      drop(tip);
      sayAi('上传失败，检查网络后重试');
    });
  }

  /* 2026-11-29：分类结论。已有分类 → 直接归入；缺分类 → 给「自动创建」和「归入已有分类」两个选择。
     默认状态必须写进 markup（历史回放只认 push 时的 HTML，后 setAttribute 不会进历史）。 */
  function catBoxHtml(cat) {
    if (!cat) return '';
    var wear = esc(cat.wearType || cat.guess || '');
    var opts = cat.options || [];
    var bs = 'padding:6px 9px;border-radius:7px;border:1px solid #fcd34d;background:#fff;'
      + 'color:#92400e;font-size:11.5px';
    var h = '<div data-pf-catbox="1" style="border-radius:9px;padding:8px 9px;margin-bottom:10px;'
      + 'font-size:11.5px;line-height:1.7;';
    if (cat.exists) {
      return h + 'background:#f0fdf4;border:1px solid #bbf7d0;color:#166534">'
        + '眼镜类型：<b>' + wear + '</b>　已归入分类「' + esc(cat.name) + '」</div>';
    }
    h += 'background:#fffbeb;border:1px solid #fde68a;color:#92400e">'
      + '<div>AI 判断眼镜类型：<b>' + wear + '</b></div>'
      + '<div>店里还没有「' + esc(cat.name) + '」这个分类</div>'
      + '<div style="display:flex;flex-wrap:wrap;gap:6px;margin-top:7px">'
      + '<button type="button" data-pf-act="catnew" data-catname="' + esc(cat.name) + '" style="' + bs + '">'
      + '自动创建「' + esc(cat.name) + '」</button>';
    for (var i = 0; i < opts.length; i++) {
      h += '<button type="button" data-pf-act="catuse" data-catid="' + esc(String(opts[i].id)) + '" '
        + 'data-catname="' + esc(opts[i].name) + '" style="' + bs + '">归入「' + esc(opts[i].name) + '」</button>';
    }
    h += '</div><div data-pf-catmsg="1" style="margin-top:6px;color:#6b7280">'
      + (opts.length
        ? '默认不新建，归入「' + esc(opts[0].name) + '」（' + esc(opts[0].reason || '门类相近') + '）；也可以点左边直接建这个分类'
        : '本店没有可归入的分类，建议直接新建')
      + '</div></div>';
    return h;
  }

  function catMsg(node, txt) {
    var m = node.querySelector('[data-pf-catmsg]');
    if (m) m.textContent = txt;
  }

  function markCatBtn(node, btn) {
    var all = node.querySelectorAll('[data-pf-catbox] button');
    for (var i = 0; i < all.length; i++) {
      all[i].style.borderColor = '#fcd34d';
      all[i].style.background = '#fff';
      all[i].style.fontWeight = '400';
    }
    if (btn) {
      btn.style.borderColor = '#111';
      btn.style.background = '#111';
      btn.style.color = '#fff';
      btn.style.fontWeight = '600';
    }
  }

  function productFormCard(d, meta) {
    var c = chatBody();
    if (!c) return;
    var f = d.fields || {};
    var img = d.imageUrl || '';
    var cat = d.category || null;
    var catAttr = '';
    if (cat) {
      catAttr = ' data-pf-cat-wear="' + esc(cat.wearType || cat.guess || '') + '"';
      if (cat.exists && cat.id) {
        catAttr += ' data-pf-cat-id="' + esc(String(cat.id)) + '" data-pf-cat-name="' + esc(cat.name) + '"';
      } else if (!cat.exists) {
        if (cat.suggestId) {
          catAttr += ' data-pf-cat-id="' + esc(String(cat.suggestId)) + '" data-pf-cat-name="' + esc(cat.suggestName) + '"';
        }
        catAttr += ' data-pf-cat-new="' + esc(cat.name) + '"';
      }
    }
    var compact = !!(meta && meta.compact);
    var idxTxt = (meta && meta.total) ? ' ' + meta.index + '/' + meta.total : '';
    /* 原始识别字段整包挂到卡片上：即使某些京东属性没渲染成输入框，
       确认时也能原样带回后端，不会因为前端字段少而丢掉。 */
    var rawAttr = '';
    try { rawAttr = ' data-pf-raw="' + esc(JSON.stringify(f || {})) + '"'; } catch (eRaw) { rawAttr = ''; }
    /* data-pf-img 必须写进 markup：会话历史是按 HTML 回放的，push 之后再 setAttribute
       的属性不会进历史，重进 App 后确认单就丢了正面照地址（2026-11-24 真机发现） */
    var h = '<div data-product-card="1" data-pf-img="' + esc(img || '') + '"' + rawAttr + catAttr + ' '
      + 'style="background:#fff;border:1px solid var(--line,#e5e7eb);'
      + 'border-radius:12px;padding:12px 12px 10px;max-width:100%">'
      + '<div style="font-size:14px;font-weight:600;color:#111;margin-bottom:2px">商品上架确认单'
      + esc(idxTxt) + '</div>'
      + '<div style="font-size:11.5px;color:#6b7280;line-height:1.6;margin-bottom:10px">'
      + (compact
        ? '核对无误点「确认上架」；字段不对点「改字段」展开修改。'
        : '字段按后台商品档案对齐，改完点「确认上架」才真正落库；选「只建档不上架」先留着不上商城。')
      + '</div>';

    /* 第 1 行：商品正面照（试戴/首图）——以前没有这一行，用户点名要放最上面 */
    h += '<div style="display:flex;gap:10px;margin-bottom:12px">'
      + '<div data-pf-imgbox="1" style="width:96px;height:96px;flex:0 0 auto;border-radius:10px;'
      + 'border:1px dashed #d1d5db;background:#f9fafb;overflow:hidden;display:flex;'
      + 'align-items:center;justify-content:center">'
      + (img
        ? '<img src="' + esc(img) + '" style="width:100%;height:100%;object-fit:cover">'
        : '<span style="font-size:11px;color:#9ca3af;text-align:center;line-height:1.5">正面照<br>待上传</span>')
      + '</div>'
      + '<div style="flex:1;min-width:0">'
      + '<div style="font-size:11.5px;color:#4b5563;margin-bottom:2px">商品正面照'
      + '<span style="color:#9ca3af"> · 小程序 AI 试戴 + 商城首图都用这张</span></div>'
      + '<div style="font-size:11px;color:#9ca3af;line-height:1.6;margin-bottom:6px">'
      + '建议白底、正面平放，整只镜架在画面里</div>'
      + '<button type="button" data-pf-act="img" style="padding:7px 12px;border-radius:8px;'
      + 'border:1px solid #e5e7eb;background:#fff;color:#111;font-size:12.5px">'
      + (img ? '换一张' : '上传正面照') + '</button></div></div>';
    h += catBoxHtml(cat);

    if (meta && meta.missing && meta.missing.length) {
      h += '<div style="font-size:11.5px;color:#b45309;background:#fffbeb;border:1px solid #fde68a;'
        + 'border-radius:8px;padding:6px 8px;margin-bottom:8px;line-height:1.6">待核对：'
        + esc(meta.missing.join('、')) + '</div>';
    }
    if (meta && meta.notes) {
      h += '<div style="font-size:11px;color:#6b7280;margin-bottom:8px;line-height:1.6">'
        + esc(meta.notes) + '</div>';
    }

    /* 批量单先收起字段，只露关键几项，避免 5-12 张单刷满屏 */
    if (compact) {
      var bits = [];
      if (f.productNo) bits.push('型号 ' + f.productNo);
      if (f.color) bits.push('颜色 ' + f.color);
      if (f.size) bits.push('规格 ' + f.size);
      if (f.material) bits.push(f.material);
      if (f.retailPrice) bits.push('零售 ¥' + f.retailPrice);
      h += '<div style="font-size:12px;color:#111;line-height:1.7;margin-bottom:8px">'
        + '<div style="font-weight:600;font-size:12.5px;margin-bottom:2px">' + esc(f.name || '未命名') + '</div>'
        + '<div style="color:#6b7280;font-size:11.5px">' + esc(bits.join(' · ') || '字段待补') + '</div>'
        + '</div>';
    }
    h += '<div data-pf-fields="1"' + (compact ? ' style="display:none"' : '') + '>';
    var lastGroup = '';
    for (var i = 0; i < PF.length; i++) {
      var k = PF[i][0], label = PF[i][1], typ = PF[i][2], hint = PF[i][3], group = PF[i][4] || '';
      if (group && group !== lastGroup) {
        lastGroup = group;
        h += '<div style="font-size:11px;color:#111;font-weight:600;letter-spacing:.2px;'
          + 'margin:10px 0 6px;padding-top:' + (i === 0 ? '0' : '8px') + ';border-top:'
          + (i === 0 ? '0' : '1px solid #f1f2f4') + '">' + esc(group.replace(/^\d+\s/, '')) + '</div>';
      }
      var v = f[k] === null || f[k] === undefined ? '' : f[k];
      var base = 'width:100%;box-sizing:border-box;border:1px solid #e5e7eb;border-radius:8px;'
        + 'background:#fff;padding:7px 9px;font:inherit;font-size:12.5px;color:#111';
      var inp;
      if (typ === 'select') inp = '<select data-pf="' + k + '" style="' + base + '">' + optHtml(k, v) + '</select>';
      else if (typ === 'textarea') inp = '<textarea data-pf="' + k + '" rows="2" style="' + base + '">' + esc(v) + '</textarea>';
      else inp = '<input data-pf="' + k + '" type="' + (typ === 'number' ? 'number' : 'text') + '" value="'
        + esc(v) + '" style="' + base + '">';
      h += '<div style="margin-bottom:7px">'
        + '<div style="font-size:11.5px;color:#4b5563;margin-bottom:3px">' + esc(label)
        + (hint ? '<span style="color:#9ca3af"> · ' + esc(hint) + '</span>' : '') + '</div>'
        + inp + '</div>';
    }
    h += '</div>';
    h += '<div style="display:flex;gap:8px;margin-top:6px">'
      + (compact ? '<button type="button" data-pf-act="more" style="flex:0 0 auto;padding:9px 12px;'
        + 'border-radius:8px;border:1px solid #e5e7eb;background:#fff;color:#111;font-size:12.5px">改字段</button>' : '')
      + '<button type="button" data-pf-act="skip" style="flex:1;padding:9px 0;border-radius:8px;border:1px solid #e5e7eb;'
      + 'background:#f9fafb;color:#374151;font-size:13px">只建档不上架</button>'
      + '<button type="button" data-pf-act="ok" style="flex:2;padding:9px 0;border-radius:8px;border:0;'
      + 'background:#111;color:#fff;font-size:13px;font-weight:600">确认上架</button>'
      + '</div></div>';
    var node = push('ai', h);
    if (!node) return;
    node.setAttribute('data-pf-img', img || '');
    node.addEventListener('click', function (ev) {
      var t = ev.target;
      while (t && t !== node && !(t.getAttribute && t.getAttribute('data-pf-act'))) t = t.parentNode;
      if (!t || t === node) return;
      var act = t.getAttribute('data-pf-act');
      if (act === 'img') { pickProductPhoto(node); return; }
      if (act === 'more') {
        var box = node.querySelector('[data-pf-fields]');
        var open = box && box.style.display !== 'none';
        if (box) box.style.display = open ? 'none' : '';
        t.textContent = open ? '改字段' : '收起字段';
        return;
      }
      if (act === 'catnew') {
        var newName = t.getAttribute('data-catname') || '';
        node.removeAttribute('data-pf-cat-id');
        node.setAttribute('data-pf-cat-create', newName);
        catMsg(node, '将新建分类「' + newName + '」并归入这款商品');
        markCatBtn(node, t);
        return;
      }
      if (act === 'catuse') {
        var useId = t.getAttribute('data-catid') || '';
        var useName = t.getAttribute('data-catname') || '';
        node.removeAttribute('data-pf-cat-create');
        node.setAttribute('data-pf-cat-id', useId);
        node.setAttribute('data-pf-cat-name', useName);
        catMsg(node, '不新建分类，归入「' + useName + '」');
        markCatBtn(node, t);
        return;
      }
      confirmProduct(act === 'ok', node);
    });
    toBottom();
  }

  /* 确认单里换「商品正面照」：只上传拿地址，不重新识别其它字段 */
  function pickProductPhoto(cardNode) {
    var inp = document.createElement('input');
    inp.type = 'file';
    inp.accept = 'image/*';
    inp.style.display = 'none';
    document.body.appendChild(inp);
    inp.addEventListener('change', function () {
      var f = inp.files && inp.files[0];
      try { document.body.removeChild(inp); } catch (e) { /* 已移除 */ }
      if (!f) return;
      var tip = thinking();
      AppApi.aiUploadImage(f).then(function (url) {
        drop(tip);
        if (!url) { toastMsg('上传失败'); return; }
        if (S.productDraft) S.productDraft.imageUrl = url;
        cardNode.setAttribute('data-pf-img', url);
        var box = cardNode.querySelector('[data-pf-imgbox]');
        if (box) {
          box.innerHTML = '<img src="' + esc(url) + '" style="width:100%;height:100%;object-fit:cover">';
        }
        var btn = cardNode.querySelector('[data-pf-act="img"]');
        if (btn) btn.textContent = '换一张';
        toastMsg('正面照已更新');
      }).catch(function () {
        drop(tip);
        toastMsg('上传失败，检查网络后重试');
      });
    });
    inp.click();
  }

  function confirmProduct(shelf, cardNode, quiet) {
    var card = cardNode || chatBody();
    if (!card || !card.getAttribute || card.getAttribute('data-pf-done')) return Promise.resolve(false);
    var inputs = card.querySelectorAll('[data-pf]');
    var fields = {};
    for (var i = 0; i < inputs.length; i++) {
      var k = inputs[i].getAttribute('data-pf');
      fields[k] = String(inputs[i].value || '').trim();
    }
    /* 卡片上挂的原始识别字段整包回传：京东属性即使没显示成输入框也不丢 */
    try {
      var raw = JSON.parse(card.getAttribute('data-pf-raw') || '{}');
      for (var rk in raw) {
        if (!Object.prototype.hasOwnProperty.call(raw, rk)) continue;
        if (fields[rk] === undefined || fields[rk] === null || fields[rk] === '') fields[rk] = raw[rk];
      }
    } catch (eRaw) { /* 老卡片没有原始字段，按输入框为准 */ }
    if (!fields.name) { toastMsg('商品名称不能为空'); return Promise.resolve(false); }
    if (!fields.retailPrice || Number(fields.retailPrice) <= 0) { toastMsg('零售价必须大于 0'); return Promise.resolve(false); }

    var btns = card.querySelectorAll('button[data-pf-act]');
    for (var j = 0; j < btns.length; j++) { btns[j].disabled = true; btns[j].style.opacity = '.5'; }
    var cardImg = cardNode && cardNode.getAttribute ? (cardNode.getAttribute('data-pf-img') || '') : '';
    if (!cardImg) {
      /* 兜底：历史回放的卡片可能没有属性，但预览图还在 DOM 里 */
      var ib = card.querySelector('[data-pf-imgbox] img');
      if (ib) cardImg = ib.getAttribute('src') || '';
    }
    if (!cardImg && S.productDraft && S.productDraft.imageUrl) cardImg = S.productDraft.imageUrl;
    /* 2026-11-29：分类选择。data-pf-cat-create 优先（用户点了「自动创建」），否则用 data-pf-cat-id */
    var catBody = null;
    if (cardNode && cardNode.getAttribute) {
      var cNew = cardNode.getAttribute('data-pf-cat-create') || '';
      var cId = cardNode.getAttribute('data-pf-cat-id') || '';
      if (cNew) catBody = { createCategory: cNew };
      else if (cId) catBody = { categoryId: cId };
    }
    return AppApi.aiProductConfirm(fields, shelf, cardImg, catBody).then(function (r) {
      if (r && r.success) {
        if (!quiet) sayAi((r.message || '已建档') + (r.scopeNotice ? '\n' + r.scopeNotice : ''));
        toastMsg(shelf ? '已上架' : '已建档（未上架）');
        card.setAttribute('data-pf-done', '1');
        for (var j4 = 0; j4 < btns.length; j4++) {
          btns[j4].style.display = 'none';
        }
        var done = document.createElement('div');
        done.style.cssText = 'font-size:12px;color:#15803d;background:#f0fdf4;border:1px solid #bbf7d0;'
          + 'border-radius:8px;padding:7px 9px;margin-top:6px';
        done.textContent = (shelf ? '已上架：' : '已建档（未上架）：') + (r.message || '').replace(/^已建档并上架[：:]\s*/, '');
        card.appendChild(done);
        S.productDraft = null;
        return true;
      }
      for (var j2 = 0; j2 < btns.length; j2++) { btns[j2].disabled = false; btns[j2].style.opacity = ''; }
      toastMsg((r && r.message) || '保存失败');
      return false;
    }).catch(function () {
      for (var j3 = 0; j3 < btns.length; j3++) { btns[j3].disabled = false; btns[j3].style.opacity = ''; }
      toastMsg('网络异常，没保存成功');
      return false;
    });
  }

  function clearProductDraft() { S.productDraft = null; }

  /* ---- 语音：录音上传走服务端 ASR；麦克风不给就退系统录音机 ---- */
  var V = {
    hasRec: !!(window.MediaRecorder && navigator.mediaDevices && navigator.mediaDevices.getUserMedia),
    rec: null, chunks: [], stream: null, sendAfter: false, broken: false, holding: false
  };

  function upVoice(file) {
    if (!file) return;
    var tip = thinking();
    var seq = ++S.seq;
    AppApi.aiAudio(file).then(function (r) {
      if (seq !== S.seq) return;
      drop(tip);
      /* 先把「AI 听到了什么」亮出来，听错才有得改 */
      if (r && r.transcript) sayMe('（语音）' + r.transcript);
      else sayMe('（语音）');
      if (r && r.success) {
        if (r.draft) { sayAi(r.summary || '已按语音更新草稿'); showDraft(r.draft); }
        else sayAi(r.summary || '没听出开单信息，再说一次或改用键盘');
      } else {
        sayAi((r && r.message) || '语音识别失败');
      }
    }).catch(function () {
      if (seq !== S.seq) return;
      drop(tip);
      sayAi('语音上传失败，检查网络后重试');
    });
  }

  function startMedia() {
    navigator.mediaDevices.getUserMedia({ audio: true }).then(function (stream) {
      V.stream = stream; V.chunks = [];
      var mime = '';
      try {
        if (MediaRecorder.isTypeSupported('audio/webm;codecs=opus')) mime = 'audio/webm;codecs=opus';
        else if (MediaRecorder.isTypeSupported('audio/mp4')) mime = 'audio/mp4';
      } catch (e) { /* 老 WebView 无 isTypeSupported */ }
      V.rec = mime ? new MediaRecorder(stream, { mimeType: mime }) : new MediaRecorder(stream);
      V.rec.ondataavailable = function (ev) { if (ev.data && ev.data.size) V.chunks.push(ev.data); };
      V.rec.onstop = function () {
        try { V.stream.getTracks().forEach(function (t) { t.stop(); }); } catch (e) { /* 已停 */ }
        var type = (V.rec && V.rec.mimeType) || 'audio/webm';
        var blob = new Blob(V.chunks, { type: type });
        var send = V.sendAfter;
        V.rec = null; V.stream = null; V.chunks = [];
        if (!send || !blob.size) return;      // 取消的录音直接丢
        var ext = type.indexOf('mp4') >= 0 ? '.m4a' : '.webm';
        upVoice(new File([blob], 'voice' + ext, { type: type }));
      };
      V.rec.start();
    }).catch(function () {
      V.broken = true;
      if (V.sendAfter) { toastMsg('麦克风不可用，请用系统录音机录一段'); pickVoiceFile(); }
    });
  }

  function pickVoiceFile() {
    var inp = document.createElement('input');
    inp.type = 'file';
    inp.accept = 'audio/*';
    inp.capture = 'microphone';
    inp.style.display = 'none';
    document.body.appendChild(inp);
    inp.addEventListener('change', function () {
      var f = inp.files && inp.files[0];
      try { document.body.removeChild(inp); } catch (e) { /* 已移除 */ }
      if (f) upVoice(f);
    });
    inp.click();
  }

  function voiceStart() {
    V.sendAfter = false;
    if (window.AndroidVoice && window.AndroidVoice.start) {
      try { window.AndroidVoice.start(); return; } catch (e) { /* 桥异常退下面的通路 */ }
    }
    if (V.hasRec && !V.broken) startMedia();
  }

  function voiceStop(send) {
    V.sendAfter = !!send;
    if (V.rec && V.rec.state === 'recording') {
      try { V.rec.stop(); } catch (e) { /* 已停 */ }
      return;
    }
    if (send && !(window.AndroidVoice && window.AndroidVoice.start) && (!V.hasRec || V.broken)) {
      pickVoiceFile();
    }
  }

  /* 系统语音识别回传（MainActivity.VoiceBridge → evaluateJavascript） */
  window.__onVoiceResult = function (text, err) {
    if (err) {
      if (err === 'cancelled') return;
      toastMsg(err === 'no_recognizer' ? '本机没有语音识别服务，请用键盘或录音' : '没听清，再说一次');
      return;
    }
    if (text) sendText(text);
  };

  /* ---- 输入条交互 ---- */
  function closePlusMenu() {
    var m = el('aiPlusMenu');
    if (m) m.classList.remove('on');
  }

  function bindComposer() {
    /* v6 空态主按钮：直接复用拍照/上传文件链路，不另造上传逻辑 */
    var camBtn = el('ai6cCamBtn');
    if (camBtn) camBtn.addEventListener('click', function () { pickFile('file'); });
    var textBtn = el('ai6cTextBtn');
    if (textBtn) textBtn.addEventListener('click', function () {
      var inp = el('aiInput');
      if (inp) inp.focus();
    });

    var input = el('aiInput');
    if (input) {
      input.addEventListener('keydown', function (e) {
        if (e && e.keyCode === 13) { e.preventDefault(); sendText(input.value); }
      });
    }
    var send = el('aiSend');
    if (send) send.addEventListener('click', function () { sendText(input ? input.value : ''); });

    var plus = el('aiPlus');
    var menu = el('aiPlusMenu');
    if (plus && menu) {
      /* 预览稿菜单只有 拍照 / 上传文件；视频开单接口已存在（/ai/recognize 收 videoUrl），补一个入口 */
      if (!menu.querySelector('[data-pick="video"]')) {
        var vb = document.createElement('button');
        vb.type = 'button';
        vb.setAttribute('data-pick', 'video');
        vb.innerHTML = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8">'
          + '<rect x="2.5" y="6" width="13" height="12" rx="2"/><path d="m15.5 12 6-3.5v7z"/></svg>拍视频';
        menu.appendChild(vb);
      }
      plus.addEventListener('click', function (e) {
        if (e) e.stopPropagation();
        menu.classList.toggle('on');
      });
      var chip0 = el('aiIntentChip');
      if (chip0) chip0.addEventListener('click', function (e) {
        if (e) e.stopPropagation();
        menu.classList.toggle('on');
      });
      menu.addEventListener('click', function (e) {
        var t = e.target;
        while (t && t !== menu && !(t.getAttribute
          && (t.getAttribute('data-pick') || t.getAttribute('data-mode'))) ) t = t.parentNode;
        if (!t || t === menu) return;
        var mk = t.getAttribute('data-mode');
        if (mk) { setIntent(mk === 'auto' ? '' : mk); return; }
        var kind = t.getAttribute('data-pick');
        if (kind === 'cam' || kind === 'file' || kind === 'video' || kind === 'doc') pickFile(kind);
      });
      document.addEventListener('click', function (e) {
        if (!menu.classList.contains('on')) return;
        if (menu.contains(e.target) || (plus && plus.contains(e.target))) return;
        closePlusMenu();
      });
    }

    /* 键盘 / 语音切换：加 .voice 类，CSS 负责显隐 */
    var mode = el('aiMode');
    var bar = document.querySelector('#s-chat .ai-in');
    if (mode && bar) {
      mode.addEventListener('click', function () {
        bar.classList.toggle('voice');
        if (!bar.classList.contains('voice')) V.holding = false;
      });
    }

    var hold = el('aiHold');
    if (hold) {
      function down(e) {
        if (e && e.cancelable) e.preventDefault();
        V.holding = true;
        hold.textContent = '松开 结束';
        hold.style.background = 'var(--seal)';
        hold.style.color = '#fff';
        voiceStart();
      }
      function up() {
        if (!V.holding) return;
        V.holding = false;
        hold.textContent = '按住 说话';
        hold.style.background = '';
        hold.style.color = '';
        voiceStop(true);
      }
      hold.addEventListener('touchstart', down);
      hold.addEventListener('touchend', up);
      hold.addEventListener('touchcancel', up);
      hold.addEventListener('mousedown', down);
      hold.addEventListener('mouseup', up);
      hold.addEventListener('mouseleave', function () { if (V.holding) up(); });
      hold.addEventListener('contextmenu', function (e) { if (e) e.preventDefault(); });
    }
  }

  /* ==================== 进销存类型锁（2026-11-24） ====================
     用户诉求：＋ 里要能选「入库 / 出库 / 盘点 / 商品管理 / 商品上架」；
     不选就让 AI 自己判断；选了就必须在所选类型里办事，不许串到别的动作。 */
  function setIntent(code) {
    S.intent = code || '';
    closePlusMenu();
    var chip = el('aiIntentChip');
    if (chip) {
      if (S.intent && INTENTS[S.intent]) {
        chip.className = 'ai-intent on';
        chip.innerHTML = '<b>类型：' + esc(INTENTS[S.intent].cn) + '</b><span class="x">切换</span>';
      } else {
        chip.className = 'ai-intent';
        chip.innerHTML = '';
      }
    }
    var inp = el('aiInput');
    if (inp) {
      if (S.intent === 'PRODUCT_SHELF') inp.placeholder = '商品上架：发镜架照片/样册PDF，或直接说型号与价格';
      else if (S.intent) inp.placeholder = '类型：' + INTENTS[S.intent].cn + ' — 直接说要办什么';
      else inp.placeholder = '说一句话，或者拍张照';
    }
    var menu = el('aiPlusMenu');
    if (menu) {
      var ms = menu.querySelectorAll('[data-mode]');
      for (var i = 0; i < ms.length; i++) {
        var mk = ms[i].getAttribute('data-mode');
        var on = (S.intent ? mk === S.intent : mk === 'auto');
        ms[i].className = on ? 'on' : '';
      }
    }
    if (S.intent !== 'PRODUCT_SHELF') clearProductDraft();
    toastMsg(S.intent ? '已锁定类型：' + INTENTS[S.intent].cn : '已切回自动判断');
  }

  /* ==================== 进入会话 ==================== */

  /* 会话页顶部的「试戴带过来的镜架」条（可选上下文） */
  /* 会话页顶部的「试戴带过来的镜架」条：只在 AI 试戴选好框后点智能开单时出现。
     正常开单不选镜架，镜架由 AI 从照片/口述里读，读不出就留空让导购核对。 */
  function syncChatFrame() {
    var bar = el('ai6ChatFrame');
    if (!bar) return;
    var name = el('ai6ChatFrameName');
    var show = !!(S.selectedFrame && S.selectedFrame.name);
    bar.style.display = show ? '' : 'none';
    if (name) name.textContent = show ? S.selectedFrame.name : '';
    var clr = el('ai6ChatFrameClear');
    if (clr && !clr.getAttribute('data-bound')) {
      clr.setAttribute('data-bound', '1');
      clr.addEventListener('click', function () {
        S.selectedFrame = null;
        try { sessionStorage.removeItem(FRAME_CTX_KEY); } catch (e) { /* 忽略 */ }
        syncChatFrame();
        toastMsg('已取消这款镜架，镜架改由 AI 从照片里读');
      });
    }
  }

  /* AI 试戴选好镜框 → 点「智能开单」时，试戴页把镜框写进 sessionStorage，
     这里读出来当开单上下文（可选，不是必填步骤）。 */
  var FRAME_CTX_KEY = 'lc_tryon_order_frame';
  function readTryonFrame() {
    try {
      var raw = sessionStorage.getItem(FRAME_CTX_KEY);
      if (!raw) return;
      var f = JSON.parse(raw);
      if (f && f.name) S.selectedFrame = { id: f.id, name: String(f.name), price: f.price };
    } catch (e) { /* 读不到就当没有 */ }
  }

  function enterChat(params) {
    var p = params || {};
    var prev = S.currentAgent;
    /* screens.js 的 EXTRA 没登记 data-agent-chat（不能改那个公共文件），
       所以 jumper 上的编码在这里直接读；params.agent 供深链/其它入口使用。 */
    var code = p.agent || (jumper && jumper.getAttribute('data-agent-chat')) || S.currentAgent || 'ORDER';
    if (!APP_AGENTS[code]) code = 'ORDER';
    S.currentAgent = code;
    if (code !== 'GOODS' && S.intent) {
      /* 类型锁只在进销存里有意义，切到别的 Agent 就静默清掉 */
      S.intent = '';
      var ch = el('aiIntentChip');
      if (ch) { ch.className = 'ai-intent'; ch.innerHTML = ''; }
      var ip0 = el('aiInput');
      if (ip0) ip0.placeholder = '说一句话，或者拍张照';
    }
    var switched = code !== prev;
    var h = el('aiTitle');
    if (h) h.textContent = AGENT_CN[code] || APP_AGENTS[code] || code;
    if (switched) {
      var body = chatBody();
      if (body) body.innerHTML = '';
      var emptyBack = el('ai6cEmpty');
      if (emptyBack) emptyBack.style.display = '';
      var dockBack = el('ai6cDock');
      if (dockBack) dockBack.style.display = '';
      if (S.pollTimer) { clearTimeout(S.pollTimer); S.pollTimer = null; }
    }

    if (code === 'ORDER') {
      syncChatFrame();
      if (!S.chatInited) {
        S.chatInited = true;
        /* v6 极简对话：首屏由 #ai6cEmpty 承担引导，不再堆开场白长文；
           仅在近 24h 有实质内容的 PENDING 草稿时才调出核对。 */
        loadLatestDraft();
      }
    } else if (code === 'GOODS') {
      /* 2026-11-18：进销存新增了上下架能力，开场白如实说明两段式（出卡→你确认才生效） */
      if (!S.chatInited) {
        S.chatInited = true;
        sayAi('你好，我是进销存。直接说出你要做的事：查库存、补货建议、新货建档，'
          + '或者把某款商品上架/下架到商城——上下架我会先生成待确认卡片，'
          + '你点了「确认上架」才会真正生效。');
        sayAi('2026-11-24 新增：点输入框右边的「＋」可以先选类型（入库 / 出库 / 盘点 / 商品管理 / 商品上架）。'
          + '不选就由我判断；选了「商品上架」，你把镜架照片或品牌样册 PDF 发给我，'
          + '我按后台商品字段填好一整张表单，你点「确认上架」才落库上商城。');
      } else if (switched) {
        var hist = S.chatHist[code] || [];
        for (var k = 0; k < hist.length; k++) push(hist[k].role, esc(hist[k].text));
      }
    } else {
      if (!S.chatInited) {
        S.chatInited = true;
        sayAi('你好，我是' + (AGENT_CN[code] || code) + '。直接说出你要做的事，'
          + '我会给出建议文本，不替你发送或建单。');
      } else if (switched) {
        var hist = S.chatHist[code] || [];
        for (var k = 0; k < hist.length; k++) push(hist[k].role, esc(hist[k].text));
      }
    }
    var pending = p.msg || S.pendingMsg || '';
    S.pendingMsg = '';
    if (pending) {
      /* 从入口屏带过来的那句话，直接当用户输入发出去 */
      setTimeout(function () { sendText(pending); }, 0);
    }
  }

  /* 空壳草稿判定：姓名/手机号/镜架/镜片/处方/金额全无的低质量草稿不进首屏 */
  function isUsefulDraft(d) {
    if (!d) return false;
    if (d.consumerName || d.consumerPhone || d.frameName || d.lensName) return true;
    if (Number(d.actualPayAmount || d.totalAmount || 0) > 0) return true;
    var rx = d.prescription || {};
    return (rx.rightSph !== null && rx.rightSph !== undefined && rx.rightSph !== '')
      || (rx.leftSph !== null && rx.leftSph !== undefined && rx.leftSph !== '');
  }

  function loadLatestDraft() {
    var seq = ++S.seq;
    AppApi.aiDrafts(5).then(function (r) {
      if (seq !== S.seq) return;
      var list = (r && r.success && r.list) ? r.list : [];
      var fresh = list.filter(function (d) {
        if (!isUsefulDraft(d)) return false;
        var ts = Date.parse(d.createdAt || '');
        return isNaN(ts) || (Date.now() - ts) <= 24 * 3600 * 1000;
      });
      if (fresh.length) {
        sayAi('有一张待核对草稿：');
        showDraft(fresh[0]);
      }
    }).catch(function () { /* 没草稿/失败都不打扰店员，直接等输入 */ });
  }

  /* ==================== 选 Agent 屏 ==================== */

  /* 同页跳屏不能直接改 location.hash（screens.js 只监听 popstate，改 hash 不激活屏）。
     造一个隐藏的 data-go 按钮走它的点击委托：pushState + 广播 screen:enter + 返回键都正常。 */
  var jumper = null;
  function goChat(msg, agentCode) {
    var screen = el('s-aipick');
    if (!screen) return;
    if (!jumper) {
      jumper = document.createElement('button');
      jumper.setAttribute('data-go', 'chat');
      jumper.style.display = 'none';
      screen.appendChild(jumper);
    }
    /* 不传时默认 ORDER：保留既有调用点的开单行为 */
    jumper.setAttribute('data-agent-chat', agentCode || 'ORDER');
    if (msg) jumper.setAttribute('data-msg', msg);
    else jumper.removeAttribute('data-msg');
    S.pendingMsg = msg || '';
    jumper.click();
  }

  /* REDIRECT 岗位跳本店只读屏：复用 screens.js 的 data-go 点击委托，不改 location.hash。
     monitor/ai/wxagent/techop 已在 screens.js 的 NAV_SCREENS 登记且都在 ai.html。 */
  var redirJumper = null;
  function goReadonly(screen) {
    if (!screen) return;
    var host = el('s-aipick') || document.body;
    if (!redirJumper) {
      redirJumper = document.createElement('button');
      redirJumper.style.display = 'none';
      host.appendChild(redirJumper);
    }
    redirJumper.setAttribute('data-go', screen);
    redirJumper.click();
  }

  /* 输入短语按关键词进入对应真实 Agent（前端分流，不假装 AI 已理解语义） */
  function routeByText(v) {
    var rules = [
      [/卖得|营收|销售|业绩|数据|图表|多少单/, 'DATA'],
      [/召回|会员|顾客|客户|联系|回访/, 'CONCIERGE'],
      [/补货|库存|进货|批次|盘点|入库|出库|上架/, 'GOODS'],
      [/营销|活动|文案|推广|促销/, 'MARKETING'],
      [/诊断|异常|归因/, 'OPERATIONS'],
      [/退款|补偿|话术|客服/, 'SERVICE'],
      [/拆给|汇总|安排/, 'CHIEF']
    ];
    for (var i = 0; i < rules.length; i++) {
      if (rules[i][0].test(v)) return rules[i][1];
    }
    return 'ORDER';
  }

  function wirePick() {
    var screen = el('s-aipick');
    if (!screen) return;

    /* 0) 抽屉开关：换岗位 */
    var postSheet = screen.querySelector('#ai6PostSheet');
    function openSheet(which) {
      if (which === 'post' && postSheet) postSheet.hidden = false;
    }
    function closeSheet(which) {
      if (which === 'post' && postSheet) postSheet.hidden = true;
    }
    var closers = screen.querySelectorAll('[data-close]');
    for (var c = 0; c < closers.length; c++) {
      (function (btn) {
        btn.addEventListener('click', function () { closeSheet(btn.getAttribute('data-close')); });
      })(closers[c]);
    }

    /* 1) 能力口径由 APP_AGENTS 实时计算，不写死「可对话 7 · 可查询 4」 */
    var chatN = 0, readonlyN = 0;
    Object.keys(APP_AGENTS).forEach(function (k) {
      var kind = APP_AGENTS[k].kind;
      if (kind === 'ENGINE' || kind === 'ORDER') chatN++;
      else if (kind === 'REDIRECT') readonlyN++;
    });
    var cap = screen.querySelector('#ai6Cap');
    if (cap) {
      cap.textContent = 'App 内可对话 ' + chatN + ' 个 · 本店只读 ' + readonlyN +
        ' 个；AI 生成的草稿都要你核对后才生效。';
    }
    var postCnt = screen.querySelector('#ai6PostCount');
    if (postCnt) postCnt.textContent = '可对话 ' + chatN + ' · 只读 ' + readonlyN;

    /* 2) Agent 行按能力分流：ENGINE/ORDER 进会话，REDIRECT 跳只读屏，UNAVAILABLE 置灰 */
    var postName = screen.querySelector('#ai6PostName');
    function syncPostName() {
      if (postName) postName.textContent = AGENT_CN[S.currentAgent] || S.currentAgent;
    }
    syncPostName();
    var cards = screen.querySelectorAll('[data-agent]');
    for (var i = 0; i < cards.length; i++) {
      (function (card) {
        var key = card.getAttribute('data-agent');
        var spec = APP_AGENTS[key];
        var badge = card.querySelector('.ai6-kind');
        if (badge) {
          if (spec && (spec.kind === 'ENGINE' || spec.kind === 'ORDER')) {
            badge.className = 'ai6-kind';
            badge.textContent = '可对话';
          } else if (spec && spec.kind === 'REDIRECT') {
            badge.className = 'ai6-kind readonly';
            badge.textContent = '只读';
          } else {
            badge.className = 'ai6-kind desktop';
            badge.textContent = '电脑端';
          }
        }
        if (!spec || spec.kind === 'UNAVAILABLE') card.classList.add('off');
        card.addEventListener('click', function () {
          if (!spec) {
            toastMsg('「' + (AGENT_CN[key] || key) + '」暂未开放，请到电脑端使用');
            return;
          }
          if (spec.kind === 'UNAVAILABLE') {
            toastMsg(spec.notice);
            return;
          }
          closeSheet('post');
          if (spec.kind === 'REDIRECT') {
            /* 只给实话 + 跳只读屏，不建任务、不进会话，杜绝「已帮你分析」式假对话 */
            toastMsg(spec.notice);
            goReadonly(spec.go);
            return;
          }
          S.currentAgent = key;
          syncPostName();
          goChat('', key);
        });
      })(cards[i]);
    }

    /* 3) 快捷语：每个都带真实路由与短语，不再拦一句「先选 Agent」 */
    var chips = screen.querySelectorAll('.ai6-chip[data-route]');
    for (var j = 0; j < chips.length; j++) {
      (function (chip) {
        chip.addEventListener('click', function () {
          var route = chip.getAttribute('data-route') || 'ORDER';
          var prompt = chip.getAttribute('data-prompt') || '';
          S.currentAgent = route;
          syncPostName();
          goChat(prompt, route);
        });
      })(chips[j]);
    }

    /* 4) 输入框：按关键词进入对应 Agent 并带上原话（Enter 发送，Shift+Enter 换行） */
    var inp = screen.querySelector('#ai6Ask');
    var go = screen.querySelector('#ai6Send');
    function autoGrow() {
      if (!inp) return;
      inp.style.height = 'auto';
      inp.style.height = Math.min(132, inp.scrollHeight) + 'px';
    }
    function submitAsk() {
      var v = inp ? String(inp.value || '').trim() : '';
      if (!v) { toastMsg('先说一句话，或点左边的拍照开单'); return; }
      if (inp) { inp.value = ''; autoGrow(); }
      var route = routeByText(v);
      S.currentAgent = route;
      syncPostName();
      goChat(v, route);
    }
    if (go) go.addEventListener('click', submitAsk);
    if (inp) {
      inp.addEventListener('input', autoGrow);
      inp.addEventListener('keydown', function (e) {
        if (e && e.keyCode === 13 && !e.shiftKey) { e.preventDefault(); submitAsk(); }
      });
    }

    /* 5) 拍照开单：直接拍、 directly 进会话，没有任何前置步骤。
       镜架由 AI 从照片里读；只有 AI 试戴带过来的镜框才作为上下文锁定。 */
    var cam = screen.querySelector('#ai6Cam');
    if (cam) {
      cam.addEventListener('click', function () {
        S.currentAgent = 'ORDER';
        syncPostName();
        goChat('', 'ORDER');
        pickFile('cam');
      });
    }

    /* 6) 换岗位入口 */
    var postBtn = screen.querySelector('#ai6PostBtn');
    if (postBtn) postBtn.addEventListener('click', function () { openSheet('post'); });

    /* 7) 顶部「最近草稿」：/ai/drafts 只能给最近草稿，按钮文案用真实含义 */
    var hist = screen.querySelector('[data-act="aipick-hist"]');
    if (hist) {
      hist.textContent = '最近草稿';
      hist.addEventListener('click', function (e) {
        if (e) e.stopPropagation();
        S.currentAgent = 'ORDER';
        syncPostName();
        goChat('', 'ORDER');
      });
    }
  }

  /* ==================== 数字员工屏：自动化任务（s-agenttask，App 只读） ====================
   * 数据源 GET /merchant/api/app/ai/automation（s-agenttask 在 ai.html）。
   * ★ 新建 / 启停都在电脑端，App 端只读：不弹假表单、不拿本地对象冒充任务。
   * ★ 只登记真正接了数据的屏，其余数字员工屏保持占位，绝不假装有数据。
   */

  function agMsg(r, dft) { return (r && (r.message || r.error)) || dft; }

  function agLoading(text) {
    return '<div class="block" style="padding:18px 14px;text-align:center;color:var(--sub);font-size:12px">' +
      esc(text) + '</div>';
  }

  /* 每屏的分区标题（<em id>）：错误态要连标题一起藏 —— 留着空标题比不渲染更难看 */
  var AG_GRP = {
    agenttask: ['agenttaskN', 'agenthistN'],
    monitor: ['monitorPlatN', 'monitorRecentN'],
    aimember: ['memberN', 'memberBindN'],
    ai: ['geoProjN', 'geoRunN'],
    airoster: ['rosterN', 'rosterBadN'],
    wxagent: ['wxAcctN', 'wxTaskN']
  };

  function agGrpShow(sid, show) {
    var ids = AG_GRP[sid] || [];
    for (var i = 0; i < ids.length; i++) {
      var e = el(ids[i]);
      if (e && e.parentNode) e.parentNode.style.display = show ? '' : 'none';
    }
  }

  function agErr(box, text, sid) {
    if (!box) return;
    agGrpShow(sid, false);
    box.innerHTML = '<div class="block" style="padding:16px 14px;text-align:center;color:var(--sub);font-size:12px">' +
      esc(text) + '<div class="inline-in" style="margin-top:10px">' +
      '<button data-agact="reload" data-ag="' + esc(sid) + '">重新加载</button></div></div>';
  }

  function agStatusTag(s) {
    if (s === 'SCHEDULED') return '<span class="tag jade">定时中</span>';
    if (s === 'PAUSED') return '<span class="tag ghost">已暂停</span>';
    if (s === 'RUNNING') return '<span class="tag seal">运行中</span>';
    return '<span class="tag ghost">' + esc(s || '—') + '</span>';
  }

  function renderAgentTask() {
    var box = el('agenttaskList');
    if (!box) return;
    box.innerHTML = agLoading('正在读取本店自动化任务…');
    agGrpShow('agenttask', true);

    AppApi.aiAutomation().then(function (r) {
      if (!r || !r.success) {
        agErr(box, agMsg(r, '自动化任务没拉到'), 'agenttask');
        return;
      }

      /* ---------- 定时任务 ---------- */
      var tasks = r.tasks || [];
      var tn = el('agenttaskN');
      if (tn) tn.textContent = tasks.length ? tasks.length + ' 个' : '';

      if (!tasks.length) {
        box.innerHTML = '<div class="block" style="padding:18px 14px;text-align:center;color:var(--sub);font-size:12px">' +
          '本店还没有定时任务' +
          '<br><span style="font-size:11px">任务在电脑端「经营 › 数字员工 › 自动化任务」创建；App 端只读</span></div>';
      } else {
        box.innerHTML = '<div class="block">' + tasks.map(function (t) {
          /* 后端空值返回 "—"：别把它当时间渲染成「上次 —」 */
          var last = t && t.lastRun && t.lastRun !== '—'
            ? '<br><span style="font-size:11px">上次 ' + esc(F.ago(t.lastRun)) + '</span>'
            : '';
          return '<div class="gdrow"><span style="flex:1;min-width:0">' + esc(t && t.name) + last +
            '</span><span>' + agStatusTag(t && t.status) + '</span></div>';
        }).join('') + '</div>';
      }

      /* ---------- 执行历史 ----------
       * 后端与 PC 同窗口返回最近 100 条（不牺牲数据），App 只展示最近 20 条并明示总数 */
      var histAll = r.history || [];
      var hist = histAll.slice(0, 20);
      var hn = el('agenthistN');
      if (hn) hn.textContent = histAll.length ? histAll.length + ' 条' : '';
      var hbox = el('agenthistList');
      if (hbox) {
        if (!histAll.length) {
          hbox.innerHTML = '<div class="block" style="padding:14px;text-align:center;color:var(--sub);font-size:12px">' +
            '最近没有执行记录</div>';
        } else {
          hbox.innerHTML = '<div class="block">' + hist.map(function (x) {
            var title = String((x && x.task) || '').replace('[立即执行] ', '');
            var meta = esc((x && x.time) || '');
            if (x && x.result) meta += ' · ' + esc(x.result);
            return '<div class="gdrow"><span style="flex:1;min-width:0;color:var(--ink)">' + esc(title) +
              '<br><span style="font-size:11px;color:var(--sub)">' + meta + '</span></span><span>' +
              (x && x.ok ? '<span class="tag jade">成功</span>' : '<span class="tag seal">失败</span>') +
              '</span></div>';
          }).join('') + '</div>'
            + (histAll.length > hist.length
              ? '<div class="menote">仅显示最近 ' + hist.length + ' 条，共 ' + histAll.length + ' 条</div>'
              : '');
        }
      }

      var note = el('agenttaskNote');
      if (note) {
        note.textContent = '数据来自本店的自动化任务与执行记录；App 端只读，新建与启停请在电脑端操作。';
      }
    }).catch(function () {
      agErr(box, '网络异常，自动化任务没拉到', 'agenttask');
    });
  }

  /* ==================== 数字员工屏：内容监测（s-monitor） ====================
   * 数据源 GET /merchant/api/app/ai/monitor（发布台账 lc_ai_publish_task，只统计本店）。
   * ★ 这里回答的是「真的发到平台上了没有」，不是「流水线跑到第几步」——
   *   两者不是一回事，绝不拿流水线进度冒充发布结果。
   * ★ 台账由发布器执行后回写，存在执行中的延迟，页面要自己说清这一点。
   */

  function monStatusTag(s) {
    if (s === 'PUBLISHED') return '<span class="tag jade">已发布</span>';
    if (s === 'FAILED') return '<span class="tag seal">发布失败</span>';
    if (s === 'SKIPPED') return '<span class="tag ghost">已跳过</span>';
    return '<span class="tag ghost">待发布</span>';
  }

  /* .led3 的一行：名称(定宽) + 说明 + 数值。名称超过 4 字会被 56px 定宽裁掉，只放短词 */
  function monRow(nm, mid, v) {
    return '<div class="lr"><span class="nm">' + esc(nm) + '</span>' +
      '<span class="mid">' + esc(mid) + '</span>' +
      '<span class="amt">' + esc(v == null ? 0 : v) + '</span></div>';
  }

  function monEmpty(text) {
    return '<div class="block" style="padding:14px;text-align:center;color:var(--sub);font-size:12px">' +
      esc(text) + '</div>';
  }

  function renderMonitor() {
    var kpi = el('monitorKpi'), pl = el('monitorPlatList'), rc = el('monitorRecentList');
    if (!kpi || !pl || !rc) return;
    /* .led3 空着会留一个 0 高度空边框：先藏起来，拿到数据再显示 */
    kpi.innerHTML = '';
    kpi.style.display = 'none';
    pl.innerHTML = agLoading('正在读取本店发布台账…');
    agGrpShow('monitor', true);
    rc.innerHTML = '';

    AppApi.aiMonitor().then(function (r) {
      if (!r || !r.success) {
        pl.innerHTML = '';
        agErr(pl, agMsg(r, '发布台账没拉到'), 'monitor');
        return;
      }

      /* ---------- 台账总量 ---------- */
      var s = r.summary || {};
      kpi.style.display = '';
      kpi.innerHTML = monRow('台账总数', '发布器回写', s.total)
        + monRow('已发布', '平台确认成功', s.published)
        + monRow('未完成', '待执行/待确认', s.pending)
        + monRow('失败', '发布器报错', s.failed);

      /* ---------- 按平台 ---------- */
      var ps = r.byPlatform || [];
      var pn = el('monitorPlatN');
      if (pn) pn.textContent = ps.length ? ps.length + ' 个平台' : '';
      pl.innerHTML = ps.length
        ? '<div class="led3">' + ps.map(function (p) {
            return monRow(p.platformZh || p.platform,
              '已发 ' + (p.published == null ? 0 : p.published) + ' · 失败 ' + (p.failed == null ? 0 : p.failed),
              p.total);
          }).join('') + '</div>'
        : monEmpty('本店还没有发布记录');

      /* ---------- 最近发布（后端已按 id 倒序取 20 条） ---------- */
      var rs = r.recent || [];
      var rn = el('monitorRecentN');
      if (rn) rn.textContent = rs.length ? rs.length + ' 条' : '';
      rc.innerHTML = rs.length
        ? '<div class="block">' + rs.map(function (t) {
            var sub = esc(t.platformZh || t.platform || '') + ' · ' + esc(t.createdAt || '');
            /* 失败行的 result 是发布器原始报错，可能很长：截 60 字，别把整块撑爆 */
            var why = (t.status === 'FAILED' && t.result)
              ? '<br><span style="font-size:11px;color:var(--seal)">'
                + esc(String(t.result).slice(0, 60)) + '</span>'
              : '';
            return '<div class="gdrow"><span style="flex:1;min-width:0;color:var(--ink)">' +
              esc(t.title || '（无标题）') +
              '<br><span style="font-size:11px;color:var(--sub)">' + sub + '</span>' + why +
              '</span><span>' + monStatusTag(t.status) + '</span></div>';
          }).join('') + '</div>'
        : monEmpty('本店还没有发布记录');

      var note = el('monitorNote');
      if (note) {
        note.textContent = '口径：' + (r.caliber || '发布记录') +
          '。数据由发布器执行后回写，正在执行的发布可能还没落到台账里。';
      }
    }).catch(function () {
      pl.innerHTML = '';
      agErr(pl, '网络异常，发布台账没拉到', 'monitor');
    });
  }

  /* ==================== 数字员工屏：成员管理（s-aimember） ====================
   * 数据源 GET /merchant/api/app/ai/members（后端 MerchantAppAiMemberController）。
   * ★ 只读：新增成员 / 改角色 / 重置密码 / 解绑都在电脑端「门店与员工」。
   * ★ 与 s-staff（门店与员工）的分工：那屏回答「谁在本店」，这屏回答
   *   「谁把微信绑上了、谁没绑」—— 没绑的人，微信里跟 Agent 下单这条路是断的。
   */

  function renderMember() {
    var kpi = el('memberKpi'), lst = el('memberList'),
        bnd = el('memberBindList');
    if (!kpi || !lst || !bnd) return;
    kpi.innerHTML = '';
    kpi.style.display = 'none';
    lst.innerHTML = agLoading('正在读取本店成员…');
    agGrpShow('aimember', true);
    bnd.innerHTML = '';

    AppApi.aiMembers().then(function (r) {
      if (!r || !r.success) {
        lst.innerHTML = '';
        agErr(lst, agMsg(r, '成员列表没拉到'), 'aimember');
        return;
      }

      var s = r.stats || {};
      kpi.style.display = '';
      kpi.innerHTML = monRow('员工总数', '含已停用', s.total)
        + monRow('在职', '正常在职', s.active)
        + monRow('已绑微信', '公众号绑定生效', s.bound)
        + monRow('未绑', '在职未绑', s.unbound);

      /* ---------- 成员 ---------- */
      var ms = r.members || [];
      var mn = el('memberN');
      if (mn) mn.textContent = ms.length ? ms.length + ' 人' : '';
      lst.innerHTML = ms.length
        ? '<div class="block">' + ms.map(function (m) {
            var sub = esc(m.roleZh || '角色未设置') + ' · ' + esc(m.statusZh || '');
            if (m.phone) sub += ' · ' + esc(m.phone);
            /* 停用的人不该因为「没绑微信」被当成待办：状态本身已经说明他不在岗 */
            var tag = m.wxBound
              ? '<span class="tag jade">已绑</span>'
              : (m.active ? '<span class="tag ghost">未绑</span>' : '<span class="tag ghost">停用</span>');
            return '<div class="gdrow"><span style="flex:1;min-width:0;color:var(--ink)">' +
              esc(m.name || m.username || '（未命名）') +
              '<br><span style="font-size:11px;color:var(--sub)">' + sub + '</span></span><span>' +
              tag + '</span></div>';
          }).join('') + '</div>'
        : monEmpty('本店还没有员工记录');

      /* ---------- 绑定变更（最近 10 条，含已解绑） ---------- */
      var bs = r.binds || [];
      var bn = el('memberBindN');
      if (bn) bn.textContent = bs.length ? bs.length + ' 条' : '';
      bnd.innerHTML = bs.length
        ? '<div class="block">' + bs.map(function (b) {
            var sub = esc(b.at || '时间未记录');
            if (b.openidTail) sub += ' · openid …' + esc(b.openidTail);
            return '<div class="gdrow"><span style="flex:1;min-width:0;color:var(--ink)">' +
              esc(b.name || '') +
              '<br><span style="font-size:11px;color:var(--sub)">' + sub + '</span></span><span>' +
              (b.bound ? '<span class="tag jade">已绑定</span>' : '<span class="tag seal">已解绑</span>') +
              '</span></div>';
          }).join('') + '</div>'
        : monEmpty('还没有绑定记录');

      var note = el('memberNote');
      if (note) note.textContent = r.note || '数据取自本店员工档案与微信绑定记录。';
    }).catch(function () {
      lst.innerHTML = '';
      agErr(lst, '网络异常，成员列表没拉到', 'aimember');
    });
  }

  /* ==================== 数字员工屏：GEO 巡检（s-ai） ====================
   * 数据源 GET /merchant/api/app/ai/geo（后端 MerchantAppAiGeoController）。
   * ★ 口径：API 口径采样值（模型回答里提到/推荐本店的比例），不是搜索排名，
   *   也不承诺必被推荐 —— 页面底部原文照抄后端 caliber，不改写。
   * ★ 只读：触发巡检要调模型、扣 token、并发池只有 1，App 不做（PC 端操作）。
   * ★ 比率分母为 0 时后端返回 null，这里必须显示「—」，绝不用 0% 冒充「没被提到」。
   */

  function geoPct(v) {
    return (v === null || v === undefined || v === '') ? '—' : (v + '%');
  }

  function renderGeo() {
    var kpi = el('geoKpi'), pl = el('geoProjList'), rl = el('geoRunList');
    if (!kpi || !pl || !rl) return;
    kpi.innerHTML = '';
    kpi.style.display = 'none';
    pl.innerHTML = agLoading('正在读取本店 GEO 巡检结果…');
    agGrpShow('ai', true);
    rl.innerHTML = '';

    AppApi.aiGeo().then(function (r) {
      if (!r || !r.success) {
        pl.innerHTML = '';
        agErr(pl, agMsg(r, 'GEO 巡检结果没拉到'), 'ai');
        return;
      }

      var k = r.kpi || {};
      kpi.style.display = '';
      kpi.innerHTML = monRow('项目数', '本店 GEO 项目', k.projectCount)
        + monRow('累计采样', '全历史', k.sampleTotal)
        + monRow('提及率', 'API 口径', geoPct(k.mentionRate))
        + monRow('推荐率', 'API 口径', geoPct(k.recommendRate));

      /* ---------- 项目 ---------- */
      var ps = r.projects || [];
      var pn = el('geoProjN');
      if (pn) pn.textContent = ps.length ? ps.length + ' 个' : '';
      pl.innerHTML = ps.length
        ? '<div class="block">' + ps.map(function (p) {
            var sub = esc(p.platforms || '未设采样模型');
            if (p.lastRunAt) sub += ' · 上次 ' + esc(p.lastRunAt);
            return '<div class="gdrow"><span style="flex:1;min-width:0;color:var(--ink)">' +
              esc(p.name || ('项目#' + p.id)) +
              '<br><span style="font-size:11px;color:var(--sub)">' + sub + '</span></span>' +
              '<span>' + esc(geoPct(p.mentionRate)) + '<br>' +
              '<span style="font-size:10.5px;color:var(--sub)">采样 ' + esc(p.sampleTotal == null ? 0 : p.sampleTotal) +
              '</span></span></div>';
          }).join('') + '</div>'
        : monEmpty('本店还没有 GEO 巡检项目（在电脑端「经营 › 数字员工 › GEO 巡检」建项目）');

      /* ---------- 最近巡检 ---------- */
      var rs = r.recent || [];
      var rn = el('geoRunN');
      if (rn) rn.textContent = rs.length ? rs.length + ' 轮' : '';
      rl.innerHTML = rs.length
        ? '<div class="block">' + rs.map(function (x) {
            var line = '采样 ' + esc(x.sampled == null ? 0 : x.sampled) +
              ' · 提及 ' + esc(x.mentioned == null ? 0 : x.mentioned);
            return '<div class="gdrow"><span style="flex:1;min-width:0;color:var(--ink)">' +
              esc(x.projectName || '') +
              '<br><span style="font-size:11px;color:var(--sub)">' + esc(x.at || '时间未记录') +
              ' · ' + line + '</span></span><span>' +
              '<span class="tag ' + (x.statusZh === '已完成' ? 'jade' : (x.statusZh === '失败' ? 'seal' : 'ghost')) + '">' +
              esc(x.statusZh || '—') + '</span></span></div>';
          }).join('') + '</div>'
        : monEmpty('还没有巡检记录');

      var note = el('geoNote');
      if (note) {
        note.textContent = (r.caliber || '') + (k.running ? ' 最近一轮仍在巡检中，结果可能还没跑完。' : '');
      }
    }).catch(function () {
      pl.innerHTML = '';
      agErr(pl, '网络异常，GEO 巡检结果没拉到', 'ai');
    });
  }

  /* ==================== 数字员工屏：名册（s-airoster） ====================
   * 数据源 GET /merchant/api/app/ai/roster（后端 MerchantAppAiEmployeeController，
   * 逻辑来自 DigitalEmployeeRosterService —— 与 PC 名册同一份取数代码，不是抄一遍）。
   * ★ 口径：realized（是否上线）由「这张卡查不查得到自己的产出」决定，
   *   不是靠标签写的。所以这里直接渲染后端给的 statusText / tone，
   *   前端**不自己**拼「运作中 / 已上线」这类话。
   * ★ 只读：下达任务会跑 4 轮模型、扣 token、耗时 20~48s，只保留在电脑端。
   */

  function rosterTag(tone, text) {
    var cls = tone === 'green' ? 'jade' : (tone === 'red' ? 'seal' : 'ghost');
    return '<span class="tag ' + cls + '">' + esc(text || '—') + '</span>';
  }

  function renderRoster() {
    var kpi = el('rosterKpi'), lst = el('rosterList'), bad = el('rosterBadList');
    if (!kpi || !lst || !bad) return;
    kpi.innerHTML = '';
    kpi.style.display = 'none';
    lst.innerHTML = agLoading('正在核对每个岗位有没有真在干活…');
    agGrpShow('airoster', true);
    bad.innerHTML = '';

    AppApi.aiRoster().then(function (r) {
      if (!r || !r.success) {
        lst.innerHTML = '';
        agErr(lst, agMsg(r, '名册没拉到'), 'airoster');
        return;
      }

      kpi.style.display = '';
      kpi.innerHTML = monRow('已上线', '查得到产出', r.realizedCount)
        + monRow('未上线', '查不到产出', r.pendingCount)
        + monRow('失败', '任务失败记录', r.failedCount)
        + monRow('卡住', '跑到一半没动', r.stuckCount);

      var as = r.agents || [];
      var an = el('rosterN');
      if (an) an.textContent = as.length ? as.length + ' 个岗位' : '';
      lst.innerHTML = as.length
        ? '<div class="block">' + as.map(function (a) {
            /* metrics 是 [{label,value}]，取前 3 条拼一行；多了手机上会挤成两行 */
            var ms = (a.metrics || []).slice(0, 3).map(function (m) {
              return esc(m.label) + ' ' + esc(m.value);
            }).join(' · ');
            var sub = esc(a.statusText || '');
            if (ms) sub += '<br>' + ms;
            if (a.busy && a.busyCount) sub += ' · 此刻在跑 ' + esc(a.busyCount);
            return '<div class="gdrow"><span style="flex:1;min-width:0;color:var(--ink)">' +
              esc(a.label || a.code) +
              '<br><span style="font-size:11px;color:var(--sub)">' + sub + '</span></span>' +
              '<span>' + rosterTag(a.tone, a.realized ? '已上线' : '未上线') + '</span></div>';
          }).join('') + '</div>'
        : monEmpty('名册为空（后端没返回任何岗位）');

      /* ---------- 失败与卡住：这两类过去在 PC 上是隐形的，App 直接摊开 ---------- */
      var items = [];
      as.forEach(function (a) {
        (a.failures || []).forEach(function (f) {
          items.push({ kind: '失败', who: a.label || a.code, at: f.at, msg: f.error });
        });
        /* stuck 的字段是 {title, stuckText, reason}，没有 at/msg —— 别按失败行套 */
        (a.stuck || []).forEach(function (s) {
          items.push({
            kind: '卡住', who: a.label || a.code,
            at: s.stuckText, msg: (s.title ? s.title + '：' : '') + (s.reason || '')
          });
        });
      });
      var bn = el('rosterBadN');
      if (bn) bn.textContent = items.length ? items.length + ' 条' : '';
      bad.innerHTML = items.length
        ? '<div class="block">' + items.slice(0, 15).map(function (x) {
            return '<div class="gdrow"><span style="flex:1;min-width:0;color:var(--ink)">' +
              esc(x.who) +
              '<br><span style="font-size:11px;color:var(--sub)">' + esc(x.at || '') +
              (x.msg ? ' · ' + esc(String(x.msg).slice(0, 60)) : '') + '</span></span><span>' +
              (x.kind === '失败' ? '<span class="tag seal">失败</span>' : '<span class="tag amber">卡住</span>') +
              '</span></div>';
          }).join('') + '</div>'
            + (items.length > 15 ? '<div class="menote">仅显示最近 15 条，共 ' + items.length + ' 条</div>' : '')
        : monEmpty('没有失败或卡住的任务');

      var note = el('rosterNote');
      if (note) {
        note.textContent = '「已上线」的判据是这张卡能查到自己的实际产出（任务记录 / 草稿 / 通道账号），'
          + '查不到就一律未上线，不按标签算。下达任务、配置提示词请在电脑端「经营 › 数字员工」。';
      }
    }).catch(function () {
      lst.innerHTML = '';
      agErr(lst, '网络异常，名册没拉到', 'airoster');
    });
  }

  /* ==================== 数字员工屏：Agent 营销（s-wxagent） ====================
   * 数据源 GET /merchant/api/app/ai/wx（后端 MerchantAppAiWxController）。
   * ★ 只读：下发群发是真发给顾客（每轮上限 100、去重），应急停止是 kill 微信进程，
   *   两件事都不上 App —— 所以这屏没有「新建群发」按钮，也不假装有。
   * ★ 号掉线 = 一条也发不出去：在线判据由后端给（未解绑 + 3 分钟内有活跃），前端不重算。
   */

  /* 状态码与 PC 写入值对齐：WAIT_SCAN/PENDING/CREATED=待出码待扫码、SCANNED=已扫码待确认、
     ONLINE=在线、OFFLINE=离线、UNBOUND=已解绑。只认 PENDING 会把真实待扫码的号显示成红灯离线。 */
  function wxStatusTag(a) {
    if (a.online) return '<span class="tag jade">在线</span>';
    var st = String(a.status || '').toUpperCase();
    if (st === 'UNBOUND') return '<span class="tag ghost">已解绑</span>';
    if (st === 'SCANNED') return '<span class="tag amber">待确认</span>';
    if (st === 'WAIT_SCAN' || st === 'PENDING' || st === 'CREATED') {
      return '<span class="tag amber">待扫码</span>';
    }
    return '<span class="tag seal">离线</span>';
  }

  /* RUNNING（PC 实际写入）与 PROCESSING（名册统计口径）都算发送中 */
  function wxTaskTag(st) {
    if (st === 'DONE') return '<span class="tag jade">已完成</span>';
    if (st === 'PROCESSING' || st === 'RUNNING') return '<span class="tag amber">发送中</span>';
    if (st === 'FAILED') return '<span class="tag seal">失败</span>';
    if (st === 'CANCELED') return '<span class="tag ghost">已取消</span>';
    return '<span class="tag ghost">待执行</span>';
  }

  function renderWx() {
    var kpi = el('wxKpi'), acct = el('wxAcctList'), tsk = el('wxTaskList');
    if (!kpi || !acct || !tsk) return;
    kpi.innerHTML = '';
    kpi.style.display = 'none';
    acct.innerHTML = agLoading('正在读取本店营销账号…');
    agGrpShow('wxagent', true);
    tsk.innerHTML = '';

    AppApi.aiWx().then(function (r) {
      if (!r || !r.success) {
        acct.innerHTML = '';
        agErr(acct, agMsg(r, '营销账号没拉到'), 'wxagent');
        return;
      }

      var s = r.stats || {};
      kpi.style.display = '';
      kpi.innerHTML = monRow('营销账号', '绑定总数', s.accountTotal)
        + monRow('在线', '3 分钟内有活跃', s.online)
        + monRow('发送中', '群发单进行中', s.running)
        + monRow('已发送', '群发单已完成', s.done);

      /* ---------- 账号 ---------- */
      var as = r.accounts || [];
      var an = el('wxAcctN');
      if (an) an.textContent = as.length ? as.length + ' 个' : '';
      acct.innerHTML = as.length
        ? '<div class="block">' + as.map(function (a) {
            var sub = (a.platformZh ? esc(a.platformZh) + ' · ' : '') +
              '好友 ' + esc(a.contactTotal == null ? 0 : a.contactTotal) +
              ' · 群 ' + esc(a.groupTotal == null ? 0 : a.groupTotal);
            if (a.autoReply) sub += ' · 已接管自动回复';
            if (a.lastActiveAt) sub += '<br>最近活跃 ' + esc(a.lastActiveAt);
            return '<div class="gdrow"><span style="flex:1;min-width:0;color:var(--ink)">' +
              esc(a.name) +
              '<br><span style="font-size:11px;color:var(--sub)">' + sub + '</span></span>' +
              '<span>' + wxStatusTag(a) + '</span></div>';
          }).join('') + '</div>'
        : monEmpty('本店还没有绑定营销账号（在电脑端扫码绑定）');

      /* ---------- 群发单 ---------- */
      var ts = r.tasks || [];
      var tn = el('wxTaskN');
      if (tn) tn.textContent = ts.length ? ts.length + ' 单' : '';
      tsk.innerHTML = ts.length
        ? '<div class="block">' + ts.map(function (t) {
            var line = esc(t.accountName || '') + ' · ' + esc(t.at || '');
            if (t.roundLimit) line += ' · 进度 ' + esc(t.progress == null ? 0 : t.progress) + '/' + esc(t.roundLimit);
            return '<div class="gdrow"><span style="flex:1;min-width:0;color:var(--ink)">' +
              esc(t.brief || '（无正文）') +
              '<br><span style="font-size:11px;color:var(--sub)">' + line + '</span></span>' +
              '<span>' + wxTaskTag(t.status) + '</span></div>';
          }).join('') + '</div>'
        : monEmpty('还没有群发单');

      var note = el('wxNote');
      if (note) note.textContent = r.note || '';
    }).catch(function () {
      acct.innerHTML = '';
      agErr(acct, '网络异常，营销账号没拉到', 'wxagent');
    });
  }

  /* 只登记真正接了数据的屏 */
  var AG_RENDER = {
    agenttask: renderAgentTask, monitor: renderMonitor,
    aimember: renderMember, ai: renderGeo, airoster: renderRoster,
    wxagent: renderWx
  };

  /* 数字员工各屏内的点击：重新加载 / 新建提示。
     必须按 data-ag 指定的屏分发 —— ai.html 有 11 个屏，别把事件串到别的屏。 */
  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var rl = t.closest('[data-agact="reload"]');
    if (rl) {
      e.preventDefault();
      var sid = rl.getAttribute('data-ag');
      var fn = AG_RENDER[sid];
      if (fn) fn();
      return;
    }
    var nw = t.closest('[data-agentnew]');
    if (nw && nw.closest('#s-agenttask')) {
      e.preventDefault();
      toastMsg('新建任务请在电脑端「经营 › 数字员工 › 自动化任务」完成');
      return;
    }
    var am = t.closest('[data-amact="new"]');
    if (am && am.closest('#s-aimember')) {
      e.preventDefault();
      /* 新增成员=建登录账号（默认密码 123456、首登强制改密、不发短信邀请）：
         这类账号开通不该在手机上完成，如实说去哪做 */
      toastMsg('新增成员请在电脑端「系统设置 › 门店与员工 › 新增成员」完成（默认密码 123456，首登强制改密）');
    }
    var sh = t.closest('[data-shelvexec]');
    if (sh) {
      e.preventDefault();
      execShelfPending(sh.getAttribute('data-shelvexec'), sh);
    }
  });

  /* 「确认上架」按钮：执行 Agent 登记的 shelf_goods 待确认动作。
     S.shelfBusy 防连点 —— 上架是不可逆写操作，连点会重复发请求。 */
  function execShelfPending(spec, btn) {
    if (S.shelfBusy) return;
    var parts = String(spec || '').split(':');
    var taskId = parts[0];
    var index = parseInt(parts[1], 10);
    if (!taskId || isNaN(index)) return;
    S.shelfBusy = true;
    if (btn) { btn.disabled = true; btn.textContent = '上架中…'; }
    AppApi.agentPendingExecute(taskId, index).then(function (r) {
      S.shelfBusy = false;
      if (btn) { btn.disabled = false; btn.textContent = '确认上架'; }
      if (r && r.success) {
        sayAi(r.message || '已上架，顾客端立即可见');
        if (r.scopeNotice) sayAi(r.scopeNotice);
        if (btn && btn.parentNode) btn.parentNode.parentNode.removeChild(btn.parentNode);
      } else {
        sayAi((r && r.message) || '上架失败，请稍后重试');
      }
    }).catch(function () {
      S.shelfBusy = false;
      if (btn) { btn.disabled = false; btn.textContent = '确认上架'; }
      sayAi('网络异常，上架没执行');
    });
  }

  /* ==================== 启动 ==================== */

  window.aiRecalc = recalc;
  window.aiClosePreview = closePreview;
  window.aiFinalConfirm = finalConfirm;
  window.aiClosePayQr = closePayQr;

  bindComposer();
  readTryonFrame();
  wirePick();

  /* 草稿卡上的两个按钮：委托在 aiBody 上，卡片是动态插的 */
  var body = scrollBox();
  if (body) {
    body.addEventListener('click', function (e) {
      var t = e.target;
      var okBtn = null, fixBtn = null, card = null;
      while (t && t !== body) {
        if (t.getAttribute && t.getAttribute('data-draft-ok')) okBtn = t;
        if (t.getAttribute && t.getAttribute('data-draft-fix')) fixBtn = t;
        if (t.getAttribute && t.getAttribute('data-draft-card')) card = t;
        t = t.parentNode;
      }
      if (fixBtn) {
        toastMsg('直接说改哪个字段，比如「手机号 13800001111」「镜架换成 F-2081」');
        var inp = el('aiInput');
        if (inp && inp.focus) inp.focus();
        return;
      }
      if (!okBtn || okBtn.disabled) return;
      var cid = card ? card.getAttribute('data-draft-card') : '';
      var target = cid ? (S.drafts[cid] || (S.draft && String(S.draft.id) === cid ? S.draft : null)) : S.draft;
      if (!target || target.id == null) { toastMsg('没有可确认的草稿'); return; }
      S.draft = target;
      if (S.busy) return;
      S.busy = true;
      var old = okBtn.textContent;
      okBtn.textContent = '核对中…';
      AppApi.aiConfirm(target.id).then(function (r) {
        S.busy = false;
        okBtn.textContent = old;
        if (r && r.needConfirm) { showPreview(r); return; }
        if (r && r.success) { onCreated(r); return; }
        toastMsg((r && r.message) || '确认失败');
      }).catch(function () {
        S.busy = false;
        okBtn.textContent = old;
        toastMsg('网络异常，没确认成功');
      });
    });
  }

  /* 进屏钩子：页内切换由 screens.js 广播；跨页深链读 __screenId 兜底 */
  document.addEventListener('screen:enter', function (e) {
    var d = (e && e.detail) || {};
    if (d.id === 'chat') { enterChat(d.params || {}); return; }
    var fn = AG_RENDER[d.id];
    if (fn) fn(d.params || {});
  });
  if (window.__screenId === 'chat') {
    enterChat(window.__screenParams || {});
  } else if (window.__screenId && AG_RENDER[window.__screenId]) {
    AG_RENDER[window.__screenId](window.__screenParams || {});
  }
})();
