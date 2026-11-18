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
    busy: false,      // 确认中，防连点
    seq: 0,           // 请求序号，丢弃过期响应
    chatInited: false,
    currentAgent: 'ORDER', // 当前会话的 Agent；默认走原开单链路
    chatHist: {},          // 非开单 Agent 的会话记忆 { code: [{role,text}] }
    pollTimer: null,       // 通用 Agent 任务轮询句柄
    shelfBusy: false       // 上架确认中，防连点（不可逆写操作）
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
    var d = document.createElement('div');
    d.className = 'msg ' + role;
    d.innerHTML = html;
    c.appendChild(d);
    toBottom();
    return d;
  }

  function sayAi(text) { return push('ai', esc(text)); }
  function sayMe(text) { return push('me', esc(text)); }
  function thinking() { return push('ai', '<span class="typing"><i></i><i></i><i></i></span>'); }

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
    if (pay === null || pay === undefined) miss.push('实收金额');
    return miss;
  }

  function draftView(d) {
    var rx = d.prescription || {};
    var od = rxLine(rx.rightSph, rx.rightCyl, rx.rightAxis);
    var os = rxLine(rx.leftSph, rx.leftCyl, rx.leftAxis);
    var pd = (rx.rightPd !== null && rx.rightPd !== undefined && rx.rightPd !== '')
      ? rx.rightPd : rx.leftPd;
    var pay = d.actualPayAmount;
    var miss = draftMissing(d);

    function row(k, v, isMiss) {
      return '<div class="row"><div class="k">' + k + '</div>'
        + '<div class="v' + (isMiss ? ' warn' : '') + '">' + esc(v) + '</div></div>';
    }

    var h = '<div class="extract" data-draft-card="' + (d.id == null ? '' : d.id) + '">'
      + '<div class="h"><b>识别结果</b>'
      + '<span class="st">草稿 #' + esc(d.id == null ? '—' : d.id) + '</span></div>'
      + row('姓名', d.consumerName || '未提供', !d.consumerName)
      + row('手机号', d.consumerPhone ? F.phone(d.consumerPhone) : '未提供', !d.consumerPhone)
      + row('右眼', od || '未提供', !od)
      + row('左眼', os || '未提供', !os)
      + row('PD', (pd === null || pd === undefined || pd === '') ? '未提供' : pd + ' mm',
        pd === null || pd === undefined || pd === '')
      + row('镜架', d.frameName || '未指定', !d.frameName)
      + row('镜片', d.lensName || '未指定', !d.lensName);
    if (d.processingFee !== null && d.processingFee !== undefined && Number(d.processingFee) > 0) {
      h += row('加工费', money(d.processingFee), false);
    }
    h += row('实收', (pay === null || pay === undefined) ? '待导购确认' : money(pay),
      pay === null || pay === undefined);

    if (miss.length) {
      h += '<div class="extract-miss">还缺 ' + miss.length + ' 项：' + esc(miss.join(' · '))
        + '。直接说一句补上（如「手机号 138…」）</div>';
    } else {
      h += '<div class="extract-ok">信息齐了，核对无误就能开单</div>';
    }

    h += '<div style="display:flex; gap:8px; margin-top:10px">'
      + '<button type="button" class="btn ghost" data-draft-fix="1" style="flex:1">改一下</button>'
      + '<button type="button" class="btn" data-draft-ok="1" style="flex:1.6"'
      + (miss.length ? ' disabled' : '') + '>'
      + (miss.length ? '还缺 ' + miss.length + ' 项' : '确认开单') + '</button>'
      + '</div></div>';
    return h;
  }

  /* 新卡追加，旧卡按钮隐藏 —— 两处都能点会导致重复建单 */
  function showDraft(d) {
    if (!d) return;
    S.draft = d;
    var c = chatBody();
    if (!c) return;
    var olds = c.querySelectorAll('[data-draft-card]');
    for (var i = 0; i < olds.length; i++) {
      var btns = olds[i].querySelectorAll('button');
      for (var j = 0; j < btns.length; j++) {
        btns[j].disabled = true;
        btns[j].style.display = 'none';
      }
      olds[i].setAttribute('data-stale', '1');
    }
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
          + ' ×' + (it.qty || 1) + '</span>'
          + '<span style="white-space:nowrap">' + money(it.price)
          + (it.discountable === false ? ' 不打折' : '') + '</span></div>';
      });
    }

    if (r.unmatchedCodes && r.unmatchedCodes.length) {
      h += '<div style="font-size:12px;color:#b45309;background:#fffbeb;border-radius:6px;padding:6px 8px;margin-top:6px">'
        + '库里没找到的编码：' + esc(r.unmatchedCodes.join('、'))
        + '（不阻塞开单，但这些商品不会进订单）</div>';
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
    sayMe(text);
    remember(agent, 'me', text);
    var inp2 = el('aiInput');
    if (inp2) inp2.value = '';
    var tip2 = thinking();
    var seq2 = ++S.seq;
    AppApi.agentChat(agent, text).then(function (r) {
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
    else {
      inp.accept = 'image/*';
      if (kind === 'cam') inp.capture = 'environment';
    }
    document.body.appendChild(inp);
    inp.addEventListener('change', function () {
      var f = inp.files && inp.files[0];
      try { document.body.removeChild(inp); } catch (e) { /* 已移除 */ }
      if (!f) return;
      closePlusMenu();
      sayMe(kind === 'video' ? '（视频）' + f.name : '（照片）' + f.name);
      var tip = thinking();
      var seq = ++S.seq;
      var task = (kind === 'video')
        ? (AppApi.aiRecognizeVideo
            ? AppApi.aiRecognizeVideo(f)
            : Promise.resolve({ success: false, message: '当前版本不支持视频识别' }))
        : AppApi.aiRecognize(f);
      task.then(function (r) {
        if (seq !== S.seq) return;
        drop(tip);
        if (r && r.success) {
          sayAi(r.summary || '已识别，核对下面这张卡');
          showDraft(r.draft);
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
  }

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
      menu.addEventListener('click', function (e) {
        var t = e.target;
        while (t && t !== menu && !(t.getAttribute && t.getAttribute('data-pick'))) t = t.parentNode;
        if (!t || t === menu) return;
        var kind = t.getAttribute('data-pick');
        if (kind === 'cam' || kind === 'file' || kind === 'video') pickFile(kind);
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

  /* ==================== 进入会话 ==================== */

  function enterChat(params) {
    var p = params || {};
    var prev = S.currentAgent;
    /* screens.js 的 EXTRA 没登记 data-agent-chat（不能改那个公共文件），
       所以 jumper 上的编码在这里直接读；params.agent 供深链/其它入口使用。 */
    var code = p.agent || (jumper && jumper.getAttribute('data-agent-chat')) || S.currentAgent || 'ORDER';
    if (!APP_AGENTS[code]) code = 'ORDER';
    S.currentAgent = code;
    var switched = code !== prev;
    var h = el('aiTitle');
    if (h) h.textContent = AGENT_CN[code] || APP_AGENTS[code] || code;
    if (switched) {
      var body = chatBody();
      if (body) body.innerHTML = '';
      if (S.pollTimer) { clearTimeout(S.pollTimer); S.pollTimer = null; }
    }

    if (code === 'ORDER') {
      if (!S.chatInited) {
        S.chatInited = true;
        sayAi('把验光处置单拍给我，或者直接说：谁、配什么镜架镜片、多少钱。'
          + '我识别完给你一张卡，核对没问题就能开单。');
        loadLatestDraft();
      }
    } else if (code === 'GOODS') {
      /* 2026-11-18：进销存新增了上下架能力，开场白如实说明两段式（出卡→你确认才生效） */
      if (!S.chatInited) {
        S.chatInited = true;
        sayAi('你好，我是进销存。直接说出你要做的事：查库存、补货建议、新货建档，'
          + '或者把某款商品上架/下架到商城——上下架我会先生成待确认卡片，'
          + '你点了「确认上架」才会真正生效。');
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
    if (p.msg) {
      /* 从选 Agent 屏带过来的那句话，直接当用户输入发出去 */
      setTimeout(function () { sendText(p.msg); }, 0);
    }
  }

  function loadLatestDraft() {
    var seq = ++S.seq;
    AppApi.aiDrafts(3).then(function (r) {
      if (seq !== S.seq) return;
      if (r && r.success && r.list && r.list.length) {
        sayAi('还有一张没开单的草稿，给你调出来核对一下：');
        showDraft(r.list[0]);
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

  function wirePick() {
    var screen = el('s-aipick');
    if (!screen) return;

    /* 1) 预览稿写「12 · 需授权 1」，两处都不是真实数据 → 换成真实口径 */
    var em = screen.querySelector('.grp em');
    if (em) em.textContent = 'App 内可对话 7 个 · 可查询 4 个';

    /* 2) 网格按能力分流：ENGINE/ORDER 进会话，REDIRECT 跳只读屏，UNAVAILABLE 置灰 */
    var cards = screen.querySelectorAll('.ag[data-agent]');
    for (var i = 0; i < cards.length; i++) {
      (function (card) {
        var key = card.getAttribute('data-agent');
        var spec = APP_AGENTS[key];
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
          if (spec.kind === 'REDIRECT') {
            /* 只给实话 + 跳只读屏，不建任务、不进会话，杜绝「已帮你分析」式假对话 */
            toastMsg(spec.notice);
            goReadonly(spec.go);
            return;
          }
          S.currentAgent = key;
          goChat('', key);
        });
      })(cards[i]);
    }

    /* 3) 快捷语：开单相关的仍进开单链路，其余要先选 Agent */
    var chips = screen.querySelectorAll('.ask .chips span');
    for (var j = 0; j < chips.length; j++) {
      (function (chip) {
        var text = (chip.textContent || '').trim();
        var orderish = text.indexOf('验光') >= 0 || text.indexOf('开单') >= 0;
        if (!orderish) chip.style.opacity = '.6';
        chip.addEventListener('click', function () {
          if (orderish) { S.currentAgent = 'ORDER'; goChat('', 'ORDER'); pickFile('cam'); return; }
          toastMsg('先选一个 Agent 再发这句话');
        });
      })(chips[j]);
    }

    /* 4) 输入框：说的话带进会话直接发 */
    var inp = screen.querySelector('.ask .in input');
    var go = screen.querySelector('.ask .in .go');
    function submitAsk() {
      var v = inp ? String(inp.value || '').trim() : '';
      if (inp) inp.value = '';
      var cur = APP_AGENTS[S.currentAgent];
      var chatCode = cur && (cur.kind === 'ENGINE' || cur.kind === 'ORDER') ? S.currentAgent : 'ORDER';
      goChat(v, chatCode);
    }
    if (go) go.addEventListener('click', submitAsk);
    if (inp) {
      inp.addEventListener('keydown', function (e) {
        if (e && e.keyCode === 13) { e.preventDefault(); submitAsk(); }
      });
    }

    /* 5) 顶部「历史」：/ai/drafts 只能给最近草稿，按钮文案改成真实含义 */
    var hist = screen.querySelector('[data-act="aipick-hist"]');
    if (hist) {
      hist.textContent = '最近草稿';
      hist.addEventListener('click', function (e) {
        if (e) e.stopPropagation();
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
  wirePick();

  /* 草稿卡上的两个按钮：委托在 aiBody 上，卡片是动态插的 */
  var body = scrollBox();
  if (body) {
    body.addEventListener('click', function (e) {
      var t = e.target;
      var okBtn = null, fixBtn = null;
      while (t && t !== body) {
        if (t.getAttribute && t.getAttribute('data-draft-ok')) okBtn = t;
        if (t.getAttribute && t.getAttribute('data-draft-fix')) fixBtn = t;
        t = t.parentNode;
      }
      if (fixBtn) {
        toastMsg('直接说改哪个字段，比如「手机号 13800001111」「镜架换成 F-2081」');
        var inp = el('aiInput');
        if (inp && inp.focus) inp.focus();
        return;
      }
      if (!okBtn || okBtn.disabled) return;
      if (!S.draft || S.draft.id == null) { toastMsg('没有可确认的草稿'); return; }
      if (S.busy) return;
      S.busy = true;
      var old = okBtn.textContent;
      okBtn.textContent = '核对中…';
      AppApi.aiConfirm(S.draft.id).then(function (r) {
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
