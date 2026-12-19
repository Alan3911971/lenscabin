// page-members.js 执行测试：node vm + 迷你 DOM（按 home.html s-members/s-member 真实结构搭）+ 桩 AppApi。
// 验证点：列表绑定（最多 20 条的真实口径）/ 搜索防抖与传参 / 快速输入的过期响应丢弃 /
//         演示件隐藏（段条/AI 条/排序/新建）/ 详情三格与处方历史 / 开单按钮同步真实会员 /
//         空处方与空订单空态 / 未登录守卫。
// 用法：node _tools/test_page_members.js   （exit 1 = 有失败）
const fs = require('fs');
const vm = require('vm');
const path = require('path');

/* ---------- 迷你 DOM ---------- */
function el(tag, cls, text) {
  const e = {
    tag: (tag || 'div').toLowerCase(),
    cls: (cls || '').split(/\s+/).filter(Boolean),
    _text: text || '', _html: '',
    children: [], attrs: {}, style: {}, _listeners: {},
    classList: null, parentNode: null, hidden: false, value: '',
    get textContent() { return this._text; },
    set textContent(v) { this._text = String(v); },
    get innerHTML() { return this._html; },
    set innerHTML(v) { this._html = String(v); },
    setAttribute(k, v) { this.attrs[k] = String(v); },
    getAttribute(k) { return this.attrs[k] === undefined ? null : this.attrs[k]; },
    get id() { return this.attrs.id === undefined ? '' : String(this.attrs.id); },
    set id(v) { this.attrs.id = String(v); },
    get className() { return this.cls.join(' '); },
    set className(v) { this.cls = String(v).split(/\s+/).filter(Boolean); },
    appendChild(c) { c.parentNode = this; this.children.push(c); return c; },
    addEventListener(t, fn) { (this._listeners[t] = this._listeners[t] || []).push(fn); },
    removeEventListener() {},
    closest(sel) {
      const m = /^([a-z]+)?\[([\w-]+)(?:="([^"]*)")?\]$/.exec(sel);
      let node = e;
      while (node) {
        if (m) {
          const has = node.attrs[m[2]] !== undefined;
          const valOk = m[3] === undefined || node.attrs[m[2]] === m[3];
          if (has && valOk && (!m[1] || node.tag === m[1])) return node;
        } else if (sel[0] === '.' ? node.cls.includes(sel.slice(1)) : node.tag === sel.toLowerCase()) {
          return node;
        }
        node = node.parentNode;
      }
      return null;
    },
    querySelector() { return null; },
    querySelectorAll() { return []; }
  };
  e.classList = {
    contains: c => e.cls.includes(c),
    add: c => { if (!e.cls.includes(c)) e.cls.push(c); },
    remove: c => { e.cls = e.cls.filter(x => x !== c); },
    toggle: () => {}
  };
  return e;
}
function dispatch(node, type, ev) {
  ev = ev || {};
  ev.target = ev.target || node;
  if (!ev.preventDefault) ev.preventDefault = () => {};
  if (!ev.closest) ev.closest = s => node.closest(s);
  (node._listeners[type] || []).forEach(fn => fn.call(node, ev));
}

/* ---------- 搭页面骨架 ---------- */
function buildPage() {
  const page = {};

  // s-members
  const members = el('div', 'screen');
  const top = el('div', 'topbar'); members.appendChild(top);
  const memNew = el('button', 'act'); memNew.id = 'memNew'; top.appendChild(memNew);
  const scroll = el('div', 'scroll'); members.appendChild(scroll);
  const srch = el('div', 'srch'); scroll.appendChild(srch);
  const memSearch = el('input'); memSearch.id = 'memSearch'; memSearch.value = ''; srch.appendChild(memSearch);
  const memSeg = el('div', 'segbar'); memSeg.id = 'memSeg'; scroll.appendChild(memSeg);
  const memAi = el('div', ''); memAi.id = 'memAi'; scroll.appendChild(memAi);
  const grp = el('div', 'grp'); scroll.appendChild(grp);
  const memGrp = el('b', '', '最近到店'); memGrp.id = 'memGrp'; grp.appendChild(memGrp);
  const memSum = el('em', '', '0'); memSum.id = 'memSum'; grp.appendChild(memSum);
  const memSort = el('a', ''); memSort.id = 'memSort'; grp.appendChild(memSort);
  const memList = el('div', ''); memList.id = 'memList'; scroll.appendChild(memList);
  const memMore = el('div', ''); memMore.id = 'memMore'; scroll.appendChild(memMore);

  // s-member
  const member = el('div', 'screen'); member.id = 's-member';
  const mtop = el('div', 'topbar'); member.appendChild(mtop);
  const mAct = el('button', 'act'); mAct.setAttribute('data-go', 'order');
  mAct.setAttribute('data-cust', '王女士'); mAct.setAttribute('data-lv', '金卡'); mtop.appendChild(mAct);
  const mscroll = el('div', 'scroll'); member.appendChild(mscroll);
  const head = el('div', 'member-head'); mscroll.appendChild(head);
  const memName = el('div', 'nm'); memName.id = 'memName'; head.appendChild(memName);
  const memMt = el('div', 'mt'); memMt.id = 'memMt'; head.appendChild(memMt);
  const memKv = el('div', 'block'); memKv.id = 'memKv'; mscroll.appendChild(memKv);
  // 会员储值卡（2026-11-15 新增）
  const g0 = el('div', 'grp'); mscroll.appendChild(g0);
  const memWalletN = el('em', '', ''); memWalletN.id = 'memWalletN'; g0.appendChild(memWalletN);
  const memWallet = el('div', 'block'); memWallet.id = 'memWallet'; mscroll.appendChild(memWallet);
  const g1 = el('div', 'grp'); mscroll.appendChild(g1);
  const memRxN = el('em', '', '0'); memRxN.id = 'memRxN'; g1.appendChild(memRxN);
  const memRxHist = el('div', 'block'); memRxHist.id = 'memRxHist'; mscroll.appendChild(memRxHist);
  const g2 = el('div', 'grp'); mscroll.appendChild(g2);
  const memRecN = el('em', '', '0'); memRecN.id = 'memRecN'; g2.appendChild(memRecN);
  const memRec = el('div', ''); memRec.id = 'memRec'; mscroll.appendChild(memRec);
  const acts = el('div', 't-acts'); mscroll.appendChild(acts);
  const b1 = el('button', 'btn ghost'); b1.setAttribute('data-go', 'chat');
  const b2 = el('button', 'btn'); b2.setAttribute('data-go', 'order');
  b2.setAttribute('data-cust', '王女士'); b2.setAttribute('data-lv', '金卡');
  acts.appendChild(b1); acts.appendChild(b2);

  const orderBtns = [mAct, b2];
  member.querySelectorAll = sel => (sel === '[data-go="order"]' ? orderBtns : []);

  page.dom = { members, member, memSearch, memSeg, memAi, memSort, memNew, memGrp, memSum, memList, memMore,
               memName, memMt, memKv, memWallet, memWalletN, memRxN, memRxHist, memRecN, memRec, orderBtns };
  return page;
}

/* ---------- 桩全局 ---------- */
function makeCtx(page, opts) {
  opts = opts || {};
  const calls = { search: [], customer: [], go: [], wallet: [], recharge: [] };
  const pending = [];    // 未决 then 回调（模拟网络迟到的响应）
  const timers = [];
  const byId = {
    memSearch: page.dom.memSearch, memSeg: page.dom.memSeg, memAi: page.dom.memAi,
    memGrp: page.dom.memGrp, memSum: page.dom.memSum, memSort: page.dom.memSort,
    memList: page.dom.memList, memMore: page.dom.memMore, memNew: page.dom.memNew,
    memName: page.dom.memName, memMt: page.dom.memMt, memKv: page.dom.memKv,
    memRxN: page.dom.memRxN, memRxHist: page.dom.memRxHist, memRecN: page.dom.memRecN,
    memRec: page.dom.memRec, 's-member': page.dom.member,
    memWallet: page.dom.memWallet, memWalletN: page.dom.memWalletN
  };
  const AppFmt = {
    esc: s => String(s === null || s === undefined ? '' : s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c])),
    money: v => (v === null || v === undefined || v === '') ? null : '¥' + Number(v).toFixed(2),
    orderStatus: s => ({ PENDING: '待支付', PAID: '已支付', PENDING_PROCESS: '待加工', PROCESSING: '加工中', PENDING_DELIVERY: '待交付', COMPLETED: '已完成', REFUNDED: '已退款', CANCELLED: '已取消' }[s]) || s || '—'
  };
  const MEMBERS = [
    { id: 1, name: '王女士', phone: '13800000001', memberLevel: 'GOLD', points: 8420,
      lastOrderAt: '2026-11-09T14:22:00', lastVisitAt: '2026-11-06T10:00:00', bonusBalance: 0, totalBalance: 2180 },
    { id: 2, name: '李先生', phone: '13900000002', memberLevel: 'NORMAL', points: 0,
      lastOrderAt: null, lastVisitAt: '2026-11-08T09:00:00' }
  ];
  const DETAIL = {
    id: 1, name: '王女士', phone: '13800000001', memberLevel: 'GOLD', points: 8420,
    tags: '高散光 · 学生家长', channel: 'WECHAT', lastVisitAt: '2026-11-06T10:00:00',
    wechatNickname: 'W_amy', tryonCount: 3, orderCount: 2, totalSales: 1900,
    orders: [
      { id: 11, orderNo: 'SP20261109001', status: 'COMPLETED', actualPayAmount: 1280,
        frameName: 'F-2081 钛框', createdAt: '2026-11-09T14:22:00' },
      { id: 12, orderNo: 'SP20261001002', status: 'REFUNDED', actualPayAmount: 620,
        createdAt: '2026-10-01T10:00:00' }
    ],
    prescriptions: [
      { orderId: 11, orderNo: 'SP20261109001', createdAt: '2026-11-09T14:22:00',
        rightSph: -3.25, rightCyl: -0.75, rightAxis: 180, rightPd: 62,
        leftSph: -3.0, leftCyl: -0.5, leftAxis: 175, leftPd: 62 }
    ]
  };
  const AppApi = {
    searchMember: kw => {
      calls.search.push(kw);
      const resp = opts.manual
        ? null
        : { success: true, isRecent: !kw, total: kw ? 1 : MEMBERS.length,
            list: kw ? MEMBERS.filter(m => m.name.indexOf(kw) >= 0 || m.phone.indexOf(kw) >= 0) : MEMBERS };
      return {
        then(fn) { if (opts.manual) { pending.push({ kw, fn }); } else { fn(resp); } return { catch() {} }; },
        catch() {}
      };
    },
    customer: id => {
      calls.customer.push(String(id));
      if (opts.detailEmpty) {
        return { then(fn) { fn({ success: true, member: Object.assign({}, DETAIL, { prescriptions: [], orders: [], orderCount: 0, totalSales: 0 }) }); return { catch() {} }; }, catch() {} };
      }
      if (opts.detailFail) {
        return { then(fn) { fn({ success: false, message: '该顾客不属于本店' }); return { catch() {} }; }, catch() {} };
      }
      return { then(fn) { fn({ success: true, member: DETAIL }); return { catch() {} }; }, catch() {} };
    },
    // 会员储值（2026-11-15 新增）：默认「没充过值」—— 生产 lc_member_wallet 就是 0 行
    memberWallet: id => {
      calls.wallet.push(String(id));
      const r = opts.wallet || {
        success: true, hasWallet: false,
        cashBalance: 0, bonusBalance: 0, frozenBalance: 0, totalBalance: 0, transactions: []
      };
      if (r === 'fail') {
        return { then(fn) { fn({ success: false, message: '顾客不存在或不属于本店' }); return { catch() {} }; }, catch() {} };
      }
      return { then(fn) { fn(r); return { catch() {} }; }, catch() {} };
    },
    rechargeMember: (id, body) => {
      calls.recharge.push({ id: String(id), body: body });
      const resp = opts.rechargeFail
        ? { success: false, message: '不能用会员余额给余额充值' }
        : { success: true, duplicated: !!opts.rechargeDup,
            cashBalance: Number(body.amount), outTradeNo: 'RCG-' + body.reqNo,
            message: opts.rechargeDup ? '这笔充值已经入账，未重复记账' : '充值成功' };
      return { then(fn) { fn(resp); return { catch() {} }; }, catch() {} };
    }
  };
  const docHandlers = [];
  // 弹层里动态创建的控件（innerHTML 里的 id 迷你 DOM 解析不到，按需给占位节点）
  const dyn = {};
  const DYN_IDS = ['rcAmt', 'rcPay', 'rcGo'];
  function dynEl(id) {
    if (!dyn[id]) { dyn[id] = el(id === 'rcAmt' || id === 'rcPay' ? 'input' : 'button'); dyn[id].id = id; }
    return dyn[id];
  }
  const toasts = [];
  const bodyNode = {
    children: [],
    appendChild(c) { c.parentNode = bodyNode; bodyNode.children.push(c); if (c.id) byId[c.id] = c; return c; },
    removeChild(c) {
      const i = bodyNode.children.indexOf(c);
      if (i >= 0) bodyNode.children.splice(i, 1);
      if (c.id && byId[c.id] === c) delete byId[c.id];
    }
  };
  const ctx = {
    window: { __screenId: 'members', __screenParams: {}, AppToast: m => toasts.push(String(m)) },
    AppFmt, AppApi,
    AppToken: { get: () => (opts.loggedOut ? null : 'tok') },
    AppGo: u => { calls.go.push(String(u)); },
    location: { pathname: '/home.html', hash: '', search: '', href: '' },
    setTimeout: (fn, ms) => { timers.push({ fn, ms }); return timers.length; },
    clearTimeout: id => { if (timers[id - 1]) timers[id - 1].fn = null; },
    document: {
      getElementById: id => byId[id] || (DYN_IDS.indexOf(id) >= 0 ? dynEl(id) : null),
      createElement: t => el(t),
      body: bodyNode,
      addEventListener: (t, fn) => docHandlers.push(fn)
    },
    console
  };
  ctx._toasts = toasts;
  ctx._body = bodyNode;
  ctx._pending = pending;
  ctx._timers = timers;
  ctx._docHandlers = docHandlers;
  ctx._flushTimers = () => timers.forEach(t => { if (t.fn) { const f = t.fn; t.fn = null; f(); } });
  ctx._docClick = target => {
    const ev = { target, preventDefault() {} };
    ev.closest = s => target.closest(s);
    docHandlers.forEach(fn => fn(ev));
  };
  return { ctx, calls };
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ok  ' + name); }
  else { fail++; console.log('  FAIL ' + name + (detail ? ' :: ' + detail : '')); }
}
function run(ctx) {
  const js = fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split-src', 'page-members.js'), 'utf8');
  vm.runInNewContext(js, ctx, { filename: 'page-members.js' });
}

/* ================= 用例 ================= */
console.log('== 场景 A：进会员列表（空关键词 = 最近到店）==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page);
  run(ctx);

  check('初始拉一次 /members（keyword 空）', calls.search.length === 1 && calls.search[0] === '', JSON.stringify(calls.search));
  const html = page.dom.memList.innerHTML;
  check('列表渲染两行会员', (html.match(/class="mrow"/g) || []).length === 2, html.slice(0, 160));
  check('等级英文转中文（金卡，不显示 GOLD）', html.includes('金卡') && !html.includes('GOLD'), html.slice(0, 200));
  check('副标题含手机号与最近下单', html.includes('13800000001') && html.includes('最近下单'), html.slice(0, 220));
  check('标题 = 最近到店', page.dom.memGrp.textContent === '最近到店', page.dom.memGrp.textContent);
  check('计数 = 2', page.dom.memSum.textContent === '2', page.dom.memSum.textContent);
  check('底部如实写「单次最多 20 位」（不造假总数）',
    page.dom.memMore.textContent.includes('单次最多 20 位'), page.dom.memMore.textContent);
  check('无接口演示件全部隐藏（段条/AI 条/排序/新建）',
    page.dom.memSeg.style.display === 'none' && page.dom.memAi.style.display === 'none' &&
    page.dom.memSort.style.display === 'none' && page.dom.memNew.style.display === 'none',
    JSON.stringify([page.dom.memSeg.style.display, page.dom.memAi.style.display]));

  // 点第一行会员 → 详情
  const row = el('button', 'tx');
  row.setAttribute('data-go', 'member');
  row.setAttribute('data-mid', '1');
  ctx._docClick(row);
  check('详情请求 /customers/1', calls.customer.length === 1 && calls.customer[0] === '1', JSON.stringify(calls.customer));

  check('详情姓名含等级中文', page.dom.memName.innerHTML.includes('王女士') && page.dom.memName.innerHTML.includes('金卡'), page.dom.memName.innerHTML);
  check('三格 = 累计消费/订单/积分（¥1900.00 · 2 · 8420）',
    page.dom.memMt.innerHTML.includes('¥1900.00') && page.dom.memMt.innerHTML.includes('>2<') &&
    page.dom.memMt.innerHTML.includes('8420'), page.dom.memMt.innerHTML);
  check('kv 含手机号/标签/渠道/试戴次数',
    page.dom.memKv.innerHTML.includes('13800000001') && page.dom.memKv.innerHTML.includes('高散光') &&
    page.dom.memKv.innerHTML.includes('3 次'), page.dom.memKv.innerHTML.slice(0, 240));
  /* 2026-11-15 真机走查：渠道原来直接把 MANUAL/WECHAT 这类枚举印给商家 */
  check('渠道枚举转中文（WECHAT → 微信，不出现原始值）',
    page.dom.memKv.innerHTML.includes('微信') && !page.dom.memKv.innerHTML.includes('WECHAT'),
    page.dom.memKv.innerHTML.slice(0, 240));
  check('验光历史 1 条（右/左/PD 格式化）',
    page.dom.memRxN.textContent === '1' && page.dom.memRxHist.innerHTML.includes('右 -3.25/-0.75×180') &&
    page.dom.memRxHist.innerHTML.includes('PD 62'), page.dom.memRxHist.innerHTML.slice(0, 200));
  check('消费记录 2 单（状态中文/金额）',
    page.dom.memRecN.textContent === '2' && page.dom.memRec.innerHTML.includes('已完成') &&
    page.dom.memRec.innerHTML.includes('已退款') && page.dom.memRec.innerHTML.includes('¥1280.00'),
    page.dom.memRec.innerHTML.slice(0, 240));
  check('开单按钮同步真实会员（不再是写死的王女士/金卡）',
    page.dom.orderBtns.every(b => b.getAttribute('data-cust') === '王女士' && b.getAttribute('data-mid') === '1'),
    JSON.stringify(page.dom.orderBtns.map(b => b.getAttribute('data-cust'))));
}

console.log('== 场景 B：搜索防抖 + 传参 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page);
  run(ctx);

  page.dom.memSearch.value = '王';
  dispatch(page.dom.memSearch, 'input');
  check('输入后不立即请求（300ms 防抖）', calls.search.length === 1, JSON.stringify(calls.search));
  check('已登记一个防抖定时器', ctx._timers.length === 1);
  ctx._flushTimers();
  check('防抖到期后按关键词查询', calls.search.length === 2 && calls.search[1] === '王', JSON.stringify(calls.search));
  check('标题带搜索词', page.dom.memGrp.textContent.includes('搜索') && page.dom.memGrp.textContent.includes('王'), page.dom.memGrp.textContent);
  check('搜索命中 1 位', page.dom.memSum.textContent === '1', page.dom.memSum.textContent);

  // 搜不到 → 空态
  page.dom.memSearch.value = '不存在';
  dispatch(page.dom.memSearch, 'input');
  ctx._flushTimers();
  check('搜不到给空态与人话引导', page.dom.memList.innerHTML.includes('没搜到这个顾客'), page.dom.memList.innerHTML.slice(0, 120));
}

console.log('== 场景 C：快速输入时过期响应必须丢弃 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { manual: true });
  run(ctx);
  // 现在 pending[0] = 初始空关键词请求
  page.dom.memSearch.value = '王';
  dispatch(page.dom.memSearch, 'input');
  ctx._flushTimers();               // 发第二次请求 → pending[1]
  check('两次请求都在途', ctx._pending.length === 2, 'pending=' + ctx._pending.length);
  // 先回旧的（空关键词，2 位），再回新的（王，1 位）
  ctx._pending[1].fn({ success: true, isRecent: false, list: [{ id: 1, name: '王女士', phone: '138', memberLevel: 'GOLD' }] });
  check('新响应先到 → 列表 1 位', (page.dom.memList.innerHTML.match(/class="mrow"/g) || []).length === 1);
  ctx._pending[0].fn({ success: true, isRecent: true, list: [{ id: 1, name: '王女士' }, { id: 2, name: '李先生' }] });
  check('旧响应迟到不覆盖新结果（仍 1 位）',
    (page.dom.memList.innerHTML.match(/class="mrow"/g) || []).length === 1,
    page.dom.memList.innerHTML.slice(0, 160));
}

console.log('== 场景 D：空处方 / 空订单 / 详情失败 ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page, { detailEmpty: true });
  run(ctx);
  const row = el('button');
  row.setAttribute('data-go', 'member'); row.setAttribute('data-mid', '1');
  ctx._docClick(row);
  check('空处方给「暂无验光处置单」', page.dom.memRxHist.innerHTML.includes('暂无验光处置单'), page.dom.memRxHist.innerHTML.slice(0, 120));
  check('空订单给「还没有消费记录」', page.dom.memRec.innerHTML.includes('还没有消费记录'), page.dom.memRec.innerHTML.slice(0, 120));
  check('验光计数 0', page.dom.memRxN.textContent === '0');

  const p2 = buildPage();
  const r2 = makeCtx(p2, { detailFail: true });
  run(r2.ctx);
  const row2 = el('button');
  row2.setAttribute('data-go', 'member'); row2.setAttribute('data-mid', '99');
  r2.ctx._docClick(row2);
  check('详情失败如实显示后端消息', p2.dom.memKv.innerHTML.includes('该顾客不属于本店'), p2.dom.memKv.innerHTML.slice(0, 120));
}

console.log('== 场景 E：未登录守卫 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { loggedOut: true });
  run(ctx);
  check('未登录跳 login 带 ret', calls.go.length === 1 && /login\.html\?ret=home\.html/.test(calls.go[0]), JSON.stringify(calls.go));
  check('未登录不发数据请求', calls.search.length === 0, JSON.stringify(calls.search));
}

/* ================= 会员储值（2026-11-15 新增 P1-3） ================= */
console.log('== 场景 F：储值卡（没充过值） ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page);
  run(ctx);
  const row = el('button');
  row.setAttribute('data-go', 'member'); row.setAttribute('data-mid', '1');
  ctx._docClick(row);

  check('进详情就拉一次钱包 /members/1/wallet',
    calls.wallet.length === 1 && calls.wallet[0] === '1', JSON.stringify(calls.wallet));
  check('余额显示 ¥0.00（不是空白也不是 —）',
    page.dom.memWallet.innerHTML.includes('¥0.00'), page.dom.memWallet.innerHTML.slice(0, 160));
  check('无流水时如实写「还没有充值 / 消费记录」',
    page.dom.memWallet.innerHTML.includes('还没有充值'), page.dom.memWallet.innerHTML.slice(0, 200));
  check('储值卡有「充值」入口',
    page.dom.memWallet.innerHTML.includes('data-rchg="1"'), page.dom.memWallet.innerHTML.slice(0, 240));
}

console.log('== 场景 G：充值弹层（金额必填 / 幂等键 / 成功后重拉余额） ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page);
  run(ctx);
  const row = el('button');
  row.setAttribute('data-go', 'member'); row.setAttribute('data-mid', '1');
  ctx._docClick(row);

  const btn = el('button');
  btn.setAttribute('data-rchg', '1');
  ctx._docClick(btn);
  check('点「充值」弹出弹层', ctx._body.children.length === 1 &&
    ctx._body.children[0].className.indexOf('memask') >= 0, String(ctx._body.children.length));
  check('弹层文案点明只充现金余额（不出现赠送金额输入框）',
    ctx._body.children[0].innerHTML.includes('现金余额') &&
    !ctx._body.children[0].innerHTML.includes('赠送金额'),
    ctx._body.children[0].innerHTML.slice(0, 200));

  // 金额空 → 不提交
  ctx.document.getElementById('rcAmt').value = '';
  ctx.document.getElementById('rcGo')._listeners.click.forEach(fn => fn());
  check('金额为空不提交（不白打一次接口）', calls.recharge.length === 0, JSON.stringify(calls.recharge));
  check('金额为空给出提示', ctx._toasts.length === 1 && ctx._toasts[0].includes('充值金额'), JSON.stringify(ctx._toasts));

  // 正常提交
  ctx.document.getElementById('rcAmt').value = '500';
  ctx.document.getElementById('rcPay').value = 'WECHAT';
  ctx.document.getElementById('rcGo')._listeners.click.forEach(fn => fn());
  check('提交带 amount / paymentMethod / reqNo',
    calls.recharge.length === 1 && calls.recharge[0].id === '1' &&
    calls.recharge[0].body.amount === 500 && calls.recharge[0].body.paymentMethod === 'WECHAT' &&
    /^T\d{13}\d{1,3}$/.test(String(calls.recharge[0].body.reqNo)),
    JSON.stringify(calls.recharge));
  check('成功后关弹层', ctx._body.children.length === 0, String(ctx._body.children.length));
  check('成功后重拉钱包（余额以服务端为准，不就地加一遍）',
    calls.wallet.length === 2, JSON.stringify(calls.wallet));

  // 幂等：后端返回 duplicated 也要当成功处理，且不能再拉一次充值
  const page2 = buildPage();
  const r2 = makeCtx(page2, { rechargeDup: true });
  run(r2.ctx);
  const row2 = el('button');
  row2.setAttribute('data-go', 'member'); row2.setAttribute('data-mid', '1');
  r2.ctx._docClick(row2);
  const b2 = el('button'); b2.setAttribute('data-rchg', '1');
  r2.ctx._docClick(b2);
  r2.ctx.document.getElementById('rcAmt').value = '500';
  r2.ctx.document.getElementById('rcGo')._listeners.click.forEach(fn => fn());
  check('重复提交只发一次请求，提示「已入账」不改写成失败',
    r2.calls.recharge.length === 1 && r2.ctx._toasts.join('|').includes('已经入账'),
    r2.ctx._toasts.join('|'));
}

console.log('== 场景 H：钱包接口失败 / 充值被服务端拒绝 ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page, { wallet: 'fail', rechargeFail: true });
  run(ctx);
  const row = el('button');
  row.setAttribute('data-go', 'member'); row.setAttribute('data-mid', '9');
  ctx._docClick(row);
  check('钱包拉不到时如实显示后端消息，不显示 ¥0.00 冒充零余额',
    page.dom.memWallet.innerHTML.includes('顾客不存在或不属于本店') &&
    !page.dom.memWallet.innerHTML.includes('¥0.00'),
    page.dom.memWallet.innerHTML.slice(0, 160));

  const b = el('button'); b.setAttribute('data-rchg', '1');
  ctx._docClick(b);
  ctx.document.getElementById('rcAmt').value = '100';
  ctx.document.getElementById('rcGo')._listeners.click.forEach(fn => fn());
  check('服务端拒绝时弹层不关、原文回显',
    ctx._body.children.length === 1 && ctx._toasts.join('|').includes('不能用会员余额给余额充值'),
    ctx._toasts.join('|'));
}

console.log('');
console.log(`${pass}/${pass + fail} 通过`);
if (fail) { process.exit(1); }
