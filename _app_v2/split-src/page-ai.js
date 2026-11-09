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
 *   - 预览稿 Agent 网格有 14 个，App 端**只有「智能开单」有会话接口**
 *     （/ai/text 固定 agentType=ORDER_ASSIST；其余在 PC 后台 /merchant/api/ai/**，
 *      那条前缀是 Session 鉴权，App 带 token 会 401）。所以其余 13 个显式置灰 +
 *      点击给「去电脑端」的出口，不做假对话。
 *   - 预览稿写「12 · 需授权 1」，两个数都是编的 → 换成真实口径。
 *   - 处方缺字段就是 null，显「未提供」，绝不拿相邻数字推算。
 *   - ADD 在草稿表里没有对应列，恒「未提供」并标注原因，不让店员以为是漏识别。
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
  /* 只有 ORDER 在 App 端有会话接口；其余是 PC 后台链路 */
  var APP_AGENTS = { ORDER: '智能开单' };
  var AGENT_CN = {
    ORDER: '智能开单', CHIEF: '总管家', MARKETING: '营销推广', OPERATIONS: '智能运营官',
    CONCIERGE: '会员关怀', CONTENT: '内容创作', GOODS: '进销存', SERVICE: '服务质检',
    DATA: '经营分析', GEO: 'GEO 优化', WECHAT: '微信营销', WXWORK: '企业微信',
    FINANCE: '财务助手', HR: '人事助手'
  };

  var S = {
    draft: null,      // 当前草稿（AiSalesAgentOrderDraft 的 JSON）
    busy: false,      // 确认中，防连点
    seq: 0,           // 请求序号，丢弃过期响应
    chatInited: false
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
    /* ADD 在 lc_ai_sales_agent_order_draft 里没有对应列 —— 恒无，标出来免得当成漏识别 */
    h += '<div class="row"><div class="k">ADD</div>'
      + '<div class="v warn">未提供（草稿表无此列）</div></div>';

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
    var h = el('aiTitle');
    if (h) h.textContent = '智能开单';
    if (!S.chatInited) {
      S.chatInited = true;
      sayAi('把验光处置单拍给我，或者直接说：谁、配什么镜架镜片、多少钱。'
        + '我识别完给你一张卡，核对没问题就能开单。');
      loadLatestDraft();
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
  function goChat(msg) {
    var screen = el('s-aipick');
    if (!screen) return;
    if (!jumper) {
      jumper = document.createElement('button');
      jumper.setAttribute('data-go', 'chat');
      jumper.style.display = 'none';
      screen.appendChild(jumper);
    }
    if (msg) jumper.setAttribute('data-msg', msg);
    else jumper.removeAttribute('data-msg');
    jumper.click();
  }

  function wirePick() {
    var screen = el('s-aipick');
    if (!screen) return;

    /* 1) 预览稿写「12 · 需授权 1」，两处都不是真实数据 → 换成真实口径 */
    var em = screen.querySelector('.grp em');
    if (em) em.textContent = 'App 内可用 1 个';

    /* 2) 网格：只有 ORDER 在 App 端有会话接口，其余置灰并给出口 */
    var cards = screen.querySelectorAll('.ag[data-agent]');
    for (var i = 0; i < cards.length; i++) {
      (function (card) {
        var key = card.getAttribute('data-agent');
        var usable = !!APP_AGENTS[key];
        if (!usable) card.classList.add('off');
        card.addEventListener('click', function () {
          if (!usable) {
            toastMsg('「' + (AGENT_CN[key] || key) + '」的 App 端会话接口未建，请到电脑端使用');
            return;
          }
          goChat('');
        });
      })(cards[i]);
    }

    /* 3) 快捷语：只有「拍验光单开单」落在开单助手能力内，其余是 PC 后台 Agent 的事 */
    var chips = screen.querySelectorAll('.ask .chips span');
    for (var j = 0; j < chips.length; j++) {
      (function (chip) {
        var text = (chip.textContent || '').trim();
        var orderish = text.indexOf('验光') >= 0 || text.indexOf('开单') >= 0;
        if (!orderish) chip.style.opacity = '.55';
        chip.addEventListener('click', function () {
          if (orderish) { goChat(''); pickFile('cam'); return; }
          toastMsg('「' + text + '」要走 PC 后台的 Agent，App 端接口未建');
        });
      })(chips[j]);
    }

    /* 4) 输入框：说的话带进会话直接发 */
    var inp = screen.querySelector('.ask .in input');
    var go = screen.querySelector('.ask .in .go');
    function submitAsk() {
      var v = inp ? String(inp.value || '').trim() : '';
      if (inp) inp.value = '';
      goChat(v);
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
        goChat('');
      });
    }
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
    if (d.id === 'chat') enterChat(d.params || {});
  });
  if (window.__screenId === 'chat') {
    enterChat(window.__screenParams || {});
  }
})();
