/* split-src/page-members.js —— 会员列表 + 会员详情接真数据（P0 第 3 屏）
 *
 * 数据源（生产现成接口）：
 *   - 列表  GET /merchant/api/app/members?keyword=
 *           ★ 接口实况：一次最多返回 20 条、无分页参数、total 就是「返回条数」。
 *             所以这里不显示「全店共 N 位会员」这种假总数，只如实写「显示 N 位 · 单次最多 20 位」。
 *   - 详情  GET /merchant/api/app/customers/{id}
 *           含 member{...} + orders[]（历史订单）+ prescriptions[]（验光处置单平铺）
 *
 * 铁律：无接口不造数据。
 *   - 预览稿的「待跟进 / 本月生日 / 高价值」筛选：接口不返生日、不返累计消费
 *     （members 只有 lastVisitAt/lastOrderAt/points/balance）→ 整条 segbar 隐藏，不做客户端假筛选。
 *   - 会员列表顶的 AI 关怀条、右侧「按到店/按消费」排序、右上「新建」：无接口或排序字段不在返回里 → 隐藏。
 *   - 电话打码由后端决定（返回原值），前端不二次加工。
 */
(function () {
  'use strict';
  if (!AppToken.get()) {
    var here = location.pathname.split('/').pop() + location.search + location.hash;
    AppGo('login.html?ret=' + encodeURIComponent(here));
    return;
  }
  var F = AppFmt;

  var LEVEL_CN = {
    NORMAL: '普通', SILVER: '银卡', GOLD: '金卡', PLATINUM: '白金', DIAMOND: '钻石'
  };
  var LEVEL_CLS = {
    NORMAL: 'ghost', SILVER: 'steel', GOLD: 'amber', PLATINUM: 'seal', DIAMOND: 'seal'
  };
  /* 会员来源渠道：库里是 MANUAL / ONLINE 这类枚举，界面要说人话。
     未知值原样显示，不猜。 */
  var CH_CN = {
    MANUAL: '手工建档', ONLINE: '线上下单', WECHAT: '微信', MINIAPP: '小程序', STORE: '门店'
  };

  var state = { kw: '', seq: 0, timer: null, list: [], cache: {}, curId: null, curName: '', wallet: null, reqNo: '' };

  function el(id) { return document.getElementById(id); }
  function esc(s) { return F.esc(String(s == null ? '' : s)); }
  function levelCn(v) { return LEVEL_CN[v] || (v ? v : ''); }

  function fmtDate(iso) {
    if (!iso) return '—';
    var d = new Date(iso);
    if (isNaN(d.getTime())) return String(iso).replace('T', ' ').slice(0, 16);
    var now = new Date();
    var md = (d.getMonth() + 1) + '-' + ('0' + d.getDate()).slice(-2);
    if (now.getFullYear() !== d.getFullYear()) return d.getFullYear() + '-' + md;
    var days = Math.floor((now - d) / 86400000);
    if (days <= 0) return '今天';
    if (days === 1) return '昨天';
    if (days < 30) return days + ' 天前';
    return md;
  }

  function moneyOr0(v) {
    var m = F.money(v);
    return m == null ? '¥0.00' : m;
  }

  function num0(v) {
    var n = Number(v);
    return isNaN(n) ? '0' : String(Math.round(n));
  }

  /* ---------- 列表 ---------- */

  function memRow(m) {
    var lv = m.memberLevel ? '<span class="lv">' + esc(levelCn(m.memberLevel)) + '</span>' : '';
    var when = m.lastOrderAt ? '最近下单 ' + fmtDate(m.lastOrderAt)
             : (m.lastVisitAt ? '最近到店 ' + fmtDate(m.lastVisitAt) : '无到店记录');
    var sub = esc(m.phone || '无手机号') + ' · ' + when +
      (m.points != null && Number(m.points) > 0 ? ' · 积分 ' + num0(m.points) : '');
    return '<div class="mrow">' +
      '<div class="av">' + esc((m.name || '?').slice(0, 1)) + '</div>' +
      '<button class="tx" data-go="member" data-mid="' + m.id + '">' +
        '<div class="h"><b>' + esc(m.name || '未命名顾客') + '</b>' + lv + '</div>' +
        '<div class="mt">' + sub + '</div>' +
      '</button>' +
      '<button class="mini" data-go="order" data-mid="' + m.id + '" data-cust="' + esc(m.name || '') + '">开单</button>' +
      '</div>';
  }

  function renderList(r) {
    var box = el('memList');
    if (!box) return;
    var list = (r && r.list) || [];
    state.list = list;
    list.forEach(function (m) { state.cache[m.id] = m; });

    box.innerHTML = list.length ? list.map(memRow).join('')
      : '<div class="mempty">' + (state.kw ? '没搜到这个顾客' : '本店还没有顾客记录') +
        '<br><span>' + (state.kw ? '换手机号 / 姓名 / 尾号再试' : '顾客建档后会出现在这里') + '</span></div>';

    var grp = el('memGrp');
    // isRecent=true 表示「空关键词 = 最近到店列表」，不是搜索
    var recent = !r || r.isRecent !== false;
    if (grp) grp.textContent = state.kw ? '搜索 · 「' + state.kw + '」' : (recent ? '最近到店' : '搜索结果');
    var sum = el('memSum');
    if (sum) sum.textContent = String(list.length);
    var more = el('memMore');
    if (more) {
      more.textContent = list.length
        ? '显示 ' + list.length + ' 位 · 接口单次最多 20 位' + (state.kw ? '（搜索中）' : '') + ' · 搜手机号可精确缩小'
        : '';
    }
  }

  function loadList() {
    var seq = ++state.seq;
    var box = el('memList');
    if (box && !state.list.length) box.innerHTML = '<div class="mempty">加载中…</div>';
    AppApi.searchMember(state.kw).then(function (r) {
      if (seq !== state.seq) return;          // 快速输入：丢弃过期响应，防覆盖新结果
      if (!r || !r.success) {
        if (box) box.innerHTML = '<div class="mempty">' + esc((r && r.message) || '加载失败') + '<br><span>稍后重试</span></div>';
        return;
      }
      renderList(r);
    }).catch(function () {
      if (seq !== state.seq) return;
      if (box) box.innerHTML = '<div class="mempty">网络异常<br><span>稍后重试</span></div>';
    });
  }

  /* ---------- 详情 ---------- */

  function rxLine(rx) {
    var right = [rx.rightSph, rx.rightCyl, rx.rightAxis];
    var left = [rx.leftSph, rx.leftCyl, rx.leftAxis];
    function fmt(parts) {
      if (parts[0] == null && parts[1] == null && parts[2] == null) return '—';
      var s = parts[0] == null ? '—' : Number(parts[0]).toFixed(2);
      if (parts[1] != null) s += '/' + Number(parts[1]).toFixed(2);
      if (parts[2] != null) s += '×' + parts[2];
      return s;
    }
    var pd = (rx.rightPd || rx.leftPd) ? ' · PD ' + (rx.rightPd || rx.leftPd) : '';
    return '右 ' + fmt(right) + ' · 左 ' + fmt(left) + pd;
  }

  function syncOrderButtons(info) {
    // s-member 屏的「开单」按钮在预览稿里写死 data-cust="王女士" data-lv="金卡"；
    // 不改成真实值，店员从张阿姨详情点开会带着"王女士"进开单页 —— 假数据顺着操作流走。
    var scope = document.getElementById('s-member');
    if (!scope) return;
    var btns = scope.querySelectorAll('[data-go="order"]');
    for (var i = 0; i < btns.length; i++) {
      btns[i].setAttribute('data-cust', info.name || '');
      btns[i].setAttribute('data-lv', levelCn(info.memberLevel));
      btns[i].setAttribute('data-mid', info.id == null ? '' : String(info.id));
    }
  }

  function renderMember(info) {
    syncOrderButtons(info);
    var nameEl = el('memName');
    if (nameEl) {
      nameEl.innerHTML = esc(info.name || '未命名顾客') +
        (info.memberLevel ? ' <span class="lv" id="memLv">' + esc(levelCn(info.memberLevel)) + '</span>' : '');
    }
    var mt = el('memMt');
    if (mt) {
      // 三格口径：累计消费（后端累加 actualPayAmount）/ 订单数 / 积分
      mt.innerHTML =
        '<span><b>' + moneyOr0(info.totalSales) + '</b>累计消费</span>' +
        '<span><b>' + (info.orderCount || 0) + '</b>订单</span>' +
        '<span><b>' + num0(info.points) + '</b>积分</span>';
    }

    var kv = el('memKv');
    if (kv) {
      var rows = '';
      function row(k, v, mono) {
        rows += '<div class="kv"><span class="k">' + k + '</span><span class="v' + (mono ? ' mono' : '') + '">' +
          (v == null || v === '' ? '—' : v) + '</span></div>';
      }
      row('手机号', esc(info.phone), true);
      row('标签', info.tags ? esc(info.tags) : null);
      row('渠道', info.channel ? esc(CH_CN[info.channel] || info.channel) : null);
      row('最近到店', info.lastVisitAt ? fmtDate(info.lastVisitAt) : null);
      if (info.wechatNickname) row('微信昵称', esc(info.wechatNickname));
      row('试戴次数', info.tryonCount != null ? info.tryonCount + ' 次' : null);
      kv.innerHTML = rows;
    }

    // 验光处置单历史（后端只给「真有值」的单，生产 90 单里仅 2 单有）
    var rxList = info.prescriptions || [];
    var rxN = el('memRxN'); if (rxN) rxN.textContent = String(rxList.length);
    var rxBox = el('memRxHist');
    if (rxBox) {
      rxBox.innerHTML = rxList.length ? rxList.map(function (rx) {
        return '<div class="kv"><span class="k">' + fmtDate(rx.createdAt) + '</span>' +
          '<span class="v mono" style="text-align:left">' + esc(rxLine(rx)) +
          '<br><span style="color:var(--sub-2);font-size:11px">' + esc(rx.orderNo || '') + '</span></span></div>';
      }).join('') : '<div class="mempty" style="padding:14px 0">暂无验光处置单<br><span>开单时录入处方后会出现</span></div>';
    }

    // 消费记录（历史订单）
    var orders = info.orders || [];
    var recN = el('memRecN'); if (recN) recN.textContent = String(orders.length);
    var recBox = el('memRec');
    if (recBox) {
      var show = orders.slice(0, 20);   // 单人多单的场景，详情页首版只列近 20 单
      recBox.innerHTML = show.length ? show.map(function (o) {
        var lvCls = o.status === 'COMPLETED' ? 'steel'
          : (o.status === 'REFUNDED' || o.status === 'CANCELLED' ? 'seal' : 'amber');
        return '<div class="ticket">' +
          '<div class="t-top"><div class="t-who">' +
          '<div class="t-name">' + esc(o.orderNo || '无单号') +
          ' <span class="tag ' + lvCls + '"><i></i>' + F.orderStatus(o.status) + '</span></div>' +
          '<div class="t-sub">' + fmtDate(o.createdAt) +
          (o.frameName ? ' · ' + esc(o.frameName) : '') + '</div></div>' +
          '<div class="t-amt">' + moneyOr0(o.actualPayAmount != null ? o.actualPayAmount : o.totalAmount) + '</div></div>' +
          '</div>';
      }).join('') + (orders.length > show.length
        ? '<div style="font-size:11.5px;color:var(--sub-2);text-align:center;padding:8px 0">仅列最近 20 单 · 共 ' + orders.length + ' 单</div>'
        : '')
      : '<div class="mempty">还没有消费记录<br><span>开单收款后会出现在这里</span></div>';
    }
  }

  function renderMemberEmpty(msg) {
    var kv = el('memKv');
    if (kv) kv.innerHTML = '<div class="mempty">' + esc(msg || '顾客不存在或不属于本店') + '</div>';
    var nameEl = el('memName');
    if (nameEl) nameEl.textContent = '会员详情';
  }

  function openMember(id) {
    if (!id) return;
    state.curId = id;
    state.wallet = null;
    // 先用列表缓存预填姓名（点进去不闪空白），随后以详情接口为准
    var cached = state.cache[id];
    if (cached) {
      state.curName = cached.name || '';
      var nameEl = el('memName');
      if (nameEl) nameEl.textContent = cached.name || '会员详情';
    }
    // 余额与消费记录是两条独立请求：任何一条失败都不该拖垮另一条
    loadWallet(id);
    AppApi.customer(id).then(function (r) {
      if (!r || !r.success) { renderMemberEmpty(r && r.message); return; }
      var info = r.member || {};
      state.curName = info.name || state.curName;
      renderMember(info);
    }).catch(function () {
      renderMemberEmpty('网络异常，稍后重试');
    });
  }

  /* ---------- 会员储值（2026-11-15 新增，P1-3） ----------
   *
   * 为什么这块必须补：MemberWalletService#recharge 全仓零调用方，而 pay（余额支付）
   * 与 refund（退款回钱包）都已接 —— 结果「余额能花、能退，就是充不进来」，
   * 会员储值在真机上是一条死路（原来那屏还是「功能开发中」占位）。
   *
   * 三条口径（与后端一致，改一处必须改两处）：
   *   ① 只充现金余额。赠送金（bonus_balance）走营销规则发放，不给店员手工充 —— 两本账混了，
   *      退款按原路退回时就分不清退哪种。这里刻意没有「赠送金额」输入框。
   *   ② 收到钱就要进「今日实收」：后端同事务写 lc_payment_record（out_trade_no=RCG-<reqNo>）。
   *   ③ reqNo 是幂等键：开弹层时生成一次，提交期间重试带同一个值。
   *      4G 抖动下双击提交，后端只会认第一笔 —— 多充出去的钱是要不回来的。
   */

  var TX_CN = {
    RECHARGE: '充值', CONSUME: '消费', REFUND: '退款',
    BONUS_GRANT: '赠送', BONUS_EXPIRE: '赠送过期', FREEZE: '冻结', UNFREEZE: '解冻'
  };

  /** select 没有 .mecard input 的样式，内联一套，不为这个弹层去改 CSS（样式表带版本戳，多改一个文件就多一处发布风险） */
  var SEL_STYLE = 'width:100%;box-sizing:border-box;height:42px;border:1px solid var(--line);'
    + 'border-radius:9px;background:var(--card);color:var(--ink);font-size:14px;padding:0 10px;';

  function closeMask() {
    var m = el('memMask');
    if (m && m.parentNode) m.parentNode.removeChild(m);
  }

  function openMask(html) {
    closeMask();
    var d = document.createElement('div');
    d.className = 'memask';
    d.id = 'memMask';
    d.innerHTML = '<div class="mecard">' + html + '</div>';
    document.body.appendChild(d);
    d.addEventListener('click', function (e) {
      if (e.target === d || (e.target.closest && e.target.closest('[data-omclose]'))) closeMask();
    });
    return d;
  }

  function v(id) { var n = el(id); return n ? String(n.value || '').trim() : ''; }

  function txLine(t) {
    var cn = TX_CN[t.type] || t.type || '';
    var acc = t.accountType === 'BONUS' ? '消费金' : (t.accountType === 'CASH' ? '现金' : '');
    var sign = (t.type === 'CONSUME' || t.type === 'BONUS_EXPIRE' || t.type === 'FREEZE') ? '-' : '+';
    return '<div class="kv"><span class="k">' + fmtDate(t.createdAt) + ' · ' + esc(cn) +
      (acc ? '（' + esc(acc) + '）' : '') + '</span>' +
      '<span class="v mono">' + sign + moneyOr0(t.amount) + '</span></div>';
  }

  /** 渲染「会员储值」卡：余额 + 近 3 笔流水 + 充值入口 */
  function renderWallet(w) {
    var box = el('memWallet');
    if (!box) return;
    var has = w && w.success;
    var cash = has ? Number(w.cashBalance || 0) : 0;
    var bonus = has ? Number(w.bonusBalance || 0) : 0;
    var total = has ? Number(w.totalBalance != null ? w.totalBalance : cash + bonus) : 0;
    var txs = (has && w.transactions) || [];

    var nEl = el('memWalletN');
    if (nEl) nEl.textContent = txs.length ? String(txs.length) : '';

    var rows = '<div class="kv"><span class="k">可用余额</span><span class="v mono">' + moneyOr0(total) + '</span></div>';
    if (bonus > 0) {
      rows += '<div class="kv"><span class="k">其中消费金</span><span class="v mono">' + moneyOr0(bonus) + '</span></div>';
    }
    if (txs.length) {
      rows += txs.slice(0, 3).map(txLine).join('');
    } else {
      rows += '<div class="kv"><span class="k">流水</span><span class="v">还没有充值 / 消费记录</span></div>';
    }
    rows += '<button class="btn" data-rchg="1" style="margin-top:10px;width:100%">充值</button>';
    box.innerHTML = rows;
  }

  function loadWallet(id) {
    AppApi.memberWallet(id).then(function (r) {
      if (!r || !r.success) {
        // 拿不到就照实说拿不到，不显示 0 让店员以为顾客余额是零
        var box = el('memWallet');
        if (box) box.innerHTML = '<div class="mempty" style="padding:12px 0">' +
          esc((r && r.message) || '余额加载失败') + '<br><span>下拉刷新再试</span></div>';
        return;
      }
      state.wallet = r;
      renderWallet(r);
    }).catch(function () {
      var box = el('memWallet');
      if (box) box.innerHTML = '<div class="mempty" style="padding:12px 0">网络异常<br><span>稍后重试</span></div>';
    });
  }

  function openRecharge() {
    var w = state.wallet || {};
    var cur = Number(w.totalBalance != null ? w.totalBalance : 0);
    // 幂等键：这一次弹层 = 一笔充值。重复提交带同一个值，后端只会认第一笔
    state.reqNo = 'T' + Date.now() + String(Math.floor(Math.random() * 1000));
    openMask('<h3>会员储值充值</h3>' +
      '<p>' + esc(state.curName || '顾客') + ' · 当前余额 ' + moneyOr0(cur) + '</p>' +
      '<label>充值金额（元）</label>' +
      '<input id="rcAmt" type="number" inputmode="decimal" placeholder="如 500">' +
      '<label>收款方式</label>' +
      '<select id="rcPay" style="' + SEL_STYLE + '">' +
        '<option value="CASH">现金</option>' +
        '<option value="WECHAT">微信</option>' +
        '<option value="ALIPAY">支付宝</option>' +
        '<option value="CARD">刷卡</option>' +
      '</select>' +
      '<p style="color:var(--sub-2);font-size:11.5px;margin:8px 0 0">' +
        '充进的是现金余额，可用于后续开单的余额支付；赠送金按营销规则发放，这里不充。</p>' +
      '<div class="mebtn"><button class="btn ghost" data-omclose="1">取消</button>' +
      '<button class="btn" id="rcGo">确认入账</button></div>');

    el('rcGo').addEventListener('click', function () {
      var amt = Number(v('rcAmt'));
      // 前端先拦一遍只为省一次往返；金额上限、小数位由服务端判，它才是权威
      if (!amt || amt <= 0) { window.AppToast('请填写充值金额'); return; }
      var btn = el('rcGo');
      btn.disabled = true; btn.textContent = '提交中…';
      AppApi.rechargeMember(state.curId, {
        amount: amt,
        paymentMethod: v('rcPay') || 'CASH',
        reqNo: state.reqNo
      }).then(function (r) {
        if (!r || !r.success) {
          btn.disabled = false; btn.textContent = '确认入账';
          window.AppToast((r && r.message) || '充值失败');
          return;
        }
        closeMask();
        window.AppToast(r.message || '充值成功');
        loadWallet(state.curId);      // 余额以服务端为准，不就地加一遍
      }).catch(function () {
        btn.disabled = false; btn.textContent = '确认入账';
        window.AppToast('网络异常，未提交（重试不会重复扣款）');
      });
    });
  }

  /* ---------- 事件 ---------- */


  var searchEl = el('memSearch');
  if (searchEl) {
    searchEl.addEventListener('input', function () {
      var v = this.value.trim();
      if (state.timer) clearTimeout(state.timer);
      // 300ms 防抖：店员按手机号连打十几个数字，不必每个字符打一次接口
      state.timer = setTimeout(function () { state.kw = v; loadList(); }, 300);
    });
    searchEl.addEventListener('keydown', function (e) {
      if (e.key === 'Enter') {
        if (state.timer) clearTimeout(state.timer);
        state.kw = this.value.trim();
        loadList();
      }
    });
  }

  document.addEventListener('click', function (e) {
    // 充值按钮先判：它在详情卡里，没有 data-mid，不能被下面的会员跳转分支吃掉
    var rc = e.target.closest ? e.target.closest('[data-rchg]') : null;
    if (rc) {
      e.preventDefault();
      if (!state.curId) return;
      openRecharge();
      return;
    }
    var hit = e.target.closest ? e.target.closest('[data-mid]') : null;
    if (!hit) return;
    if (hit.getAttribute('data-go') === 'member') openMember(hit.getAttribute('data-mid'));
  });

  /* ---------- 启动 ---------- */

  // 无接口支撑的演示件全部隐藏（见文件头「铁律」）
  ['memSeg', 'memAi', 'memSort', 'memNew'].forEach(function (id) {
    var n = el(id);
    if (n) n.style.display = 'none';
  });

  loadList();
})();
