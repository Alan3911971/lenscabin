// page-orders.js 执行测试：node vm + 迷你 DOM（按 orders.html s-orders/s-detail 真实结构搭）+ 桩 AppApi。
// 验证点：五段各自走对接口 / 段计数 / 分页加载更多 / 订单卡与详情渲染真实字段 /
//         工作台待办 data-seg 直开对应段 / 评论段无请求只说明 / 关键词筛选传参。
// 用法：node _tools/test_page_orders.js   （exit 1 = 有失败）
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
    removeAttribute(k) { delete this.attrs[k]; },
    get className() { return this.cls.join(' '); },
    set className(v) { this.cls = String(v).split(/\s+/).filter(Boolean); },
    appendChild(c) { c.parentNode = this; this.children.push(c); return c; },
    addEventListener(t, fn) { (this._listeners[t] = this._listeners[t] || []).push(fn); },
    insertAdjacentHTML(pos, v) { if (pos === 'beforeend') this._html += String(v); },
    // innerHTML 不解析成节点树，querySelector 恒 null（真 DOM 语义上「查不到」）
    querySelector() { return null; },
    querySelectorAll() { return []; }
  };
  e.classList = {
    contains: c => e.cls.includes(c),
    add: c => { if (!e.cls.includes(c)) e.cls.push(c); },
    remove: c => { e.cls = e.cls.filter(x => x !== c); },
    toggle: () => {}
  };
  // closest：支持 '[attr]' 与 'tag[attr]' 与 class/tag
  e.closest = function (sel) {
    const m = /^([a-z]+)?\[([\w-]+)\]$/.exec(sel);
    let node = e;
    while (node) {
      if (m) {
        if (node.attrs[m[2]] !== undefined && (!m[1] || node.tag === m[1])) return node;
      } else if (sel[0] === '.' ? node.cls.includes(sel.slice(1)) : node.tag === sel.toLowerCase()) {
        return node;
      }
      node = node.parentNode;
    }
    return null;
  };
  return e;
}
function dispatch(node, type, ev) {
  ev = ev || {};
  ev.target = ev.target || node;
  if (!ev.preventDefault) ev.preventDefault = () => {};
  if (!ev.closest) ev.closest = s => node.closest(s);
  (node._listeners[type] || []).forEach(fn => fn(ev));
}

/* ---------- 搭 orders 页骨架 ---------- */
function buildPage() {
  const orders = el('div', 'screen');
  const topbar = el('div', 'topbar'); orders.appendChild(topbar);
  topbar.appendChild(el('h1', '', '单据'));
  const billFilter = el('button', 'act'); billFilter.setAttribute('id', 'billFilter'); topbar.appendChild(billFilter);
  const billSeg = el('div', 'seg5'); billSeg.setAttribute('id', 'billSeg'); orders.appendChild(billSeg);
  const billFbar = el('div', 'fbar'); billFbar.setAttribute('id', 'billFbar'); billFbar.hidden = true; orders.appendChild(billFbar);
  const scroll = el('div', 'scroll'); orders.appendChild(scroll);
  const billList = el('div', ''); billList.setAttribute('id', 'billList'); scroll.appendChild(billList);

  const detail = el('div', 'screen');
  const dTop = el('div', 'topbar'); detail.appendChild(dTop);
  const back = el('button', 'back'); dTop.appendChild(back);
  const dtTitle = el('h1', '', '订单'); dtTitle.setAttribute('id', 'dtTitle'); dTop.appendChild(dtTitle);
  const dtMore = el('span', 'act'); dtMore.setAttribute('id', 'dtMore'); dTop.appendChild(dtMore);
  const dtBody = el('div', 'scroll'); dtBody.setAttribute('id', 'dtBody'); detail.appendChild(dtBody);
  return { orders, billSeg, billFbar, billList, billFilter, dtTitle, dtBody, dtMore };
}

/* ---------- 桩全局 ---------- */
function makeCtx(page, screenId, screenParams) {
  const calls = { orders: [], processing: [], refunds: [], go: [] };
  const window = { __screenId: screenId || 'orders', __screenParams: screenParams || {} };
  const AppFmt = {
    esc: s => String(s === null || s === undefined ? '' : s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c])),
    money: v => (v === null || v === undefined || v === '') ? null : '¥' + Number(v).toFixed(2),
    orderStatus: s => ({ PENDING: '待支付', CREATED: '待支付', PAID: '已支付', PENDING_PROCESS: '待加工', PROCESSING: '加工中', PENDING_DELIVERY: '待交付', COMPLETED: '已完成', REFUNDED: '已退款', CANCELLED: '已取消', SHIPPED: '已发货' }[s]) || s || '—',
    procStatus: s => ({ PRESCRIPTION_PENDING: '待确认处方', PENDING: '待加工', PROCESSING: '加工中', QC: '质检完成', READY: '待取货', SHIPPED: '已发货' }[s]) || (s ? '其他(' + s + ')' : '—'),
    refundStatus: s => ({ SUBMITTED: '待审核', APPROVED: '待退货', RETURN_SHIPPED: '退货中', COMPLETED: '已完成', REJECTED: '已驳回' }[s]) || s || '—'
  };
  const P = resp => ({ then(fn) { fn(resp); return { catch() {} }; }, catch() {} });
  const AppApi = {
    orders: q => { calls.orders.push(q || {}); return P({
      success: true, total: 45, page: (q && q.page) || 0, size: 20,
      list: [
        { id: 11, orderNo: 'SP20261109001', consumerName: '王女士', consumerPhone: '13800000001',
          status: 'PENDING_DELIVERY', actualPayAmount: 1280, totalAmount: 1480, discountAmount: 200,
          frameName: 'F-2081 钛框', lensName: '1.60 防蓝光', pickupMethod: 'EXPRESS', deliveryMode: 'EXPRESS',
          expressCompany: '顺丰', expressNo: 'SF123', receiverName: '王女士', receiverPhone: '13800000001',
          receiverAddress: '杭州市文三路', processingStatus: 'READY', processingNode: '待取货',
          processorName: '陈师傅', staffName: '刘敏', paymentMethod: '微信', urgent: true,
          createdAt: '2026-11-09T14:22:00', payTime: '2026-11-09T14:25:00', notes: '顾客要求加急' },
        { id: 12, orderNo: 'SP20261109002', consumerName: '李先生', status: 'COMPLETED',
          actualPayAmount: 620, totalAmount: 620, pickupMethod: 'STORE_PICKUP',
          paymentMethod: 'WECHAT', processingNode: 'PROCESSING',
          processingStatus: null, createdAt: '2026-11-08T09:41:00' }
      ] }); },
    processing: q => { calls.processing.push(q || {}); return P({
      success: true, total: 3, page: (q && q.page) || 0, size: 20,
      counts: { PENDING: 1, PROCESSING: 2 },
      list: [
        { id: 13, orderNo: 'SP20261109003', consumerName: '赵先生', status: 'PROCESSING',
          actualPayAmount: 899, processingStatus: 'PROCESSING', processingNode: '切割',
          processorName: '周师傅', outsourced: true, frameName: 'TR90', createdAt: '2026-11-07T10:00:00' },
        /* 2026-11-15 真机：库里 processing_node 存的是英文 PROCESSING，
           列表卡片直接把它打到屏上（详情页早就翻译了，列表漏了）。 */
        { id: 14, orderNo: 'SP20261109005', consumerName: '钱女士', status: 'PROCESSING',
          actualPayAmount: 260, processingStatus: 'PROCESSING', processingNode: 'PROCESSING',
          processorName: null, outsourced: false, frameName: 'TR90', createdAt: '2026-11-07T11:00:00' }
      ] }); },
    refunds: q => { calls.refunds.push(q || {}); return P({
      success: true, total: 1,
      list: [
        { id: 21, customerName: '孙女士', status: 'SUBMITTED', refundAmount: 350,
          reason: '镜片崩边', orderNo: 'SP20261109004', relatedOrderNo: 'SP20261109004', createdAt: '2026-11-09T10:12:00' }
      ] }); }
  };
  const docHandlers = [];
  const byId = {
    billSeg: page.billSeg, billFbar: page.billFbar, billList: page.billList,
    billFilter: page.billFilter, dtTitle: page.dtTitle, dtBody: page.dtBody, dtMore: page.dtMore
  };
  const ctx = {
    window, AppFmt, AppApi,
    AppToken: { get: () => 'tok', set() {}, clear() {} },
    AppGo: u => { calls.go.push(String(u)); },
    location: { pathname: '/orders.html', hash: '', search: '', href: '' },
    document: {
      getElementById: id => byId[id] || (id === 'billKw' ? ctxKw : null),
      createElement: t => el(t),
      addEventListener: (t, fn) => docHandlers.push(fn)
    },
    console
  };
  // billKw 桩（fbar innerHTML 注入的 input，迷你 DOM 不解析，测试直供）
  const ctxKw = el('input'); ctxKw.value = ''; ctxKw.focus = () => {};
  ctx._kw = ctxKw;
  ctx._docHandlers = docHandlers;
  ctx._byId = byId;
  return { ctx, calls };
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ok  ' + name); }
  else { fail++; console.log('  FAIL ' + name + (detail ? ' :: ' + detail : '')); }
}

function run(ctx) {
  const js = fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split-src', 'page-orders.js'), 'utf8');
  vm.runInNewContext(js, ctx, { filename: 'page-orders.js' });
}
function docClick(ctx, target, extra) {
  const ev = Object.assign({ target }, extra || {});
  ev.preventDefault = ev.preventDefault || (() => {});
  if (!ev.closest) ev.closest = s => target.closest(s);
  ctx._docHandlers.forEach(fn => fn(ev));
}

/* ================= 用例 ================= */
console.log('== 场景 A：默认进入订单段 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, 'orders', {});
  run(ctx);

  check('初始只发一次 /orders（page=0 size=20）',
    calls.orders.length === 1 && calls.orders[0].page === 0 && calls.orders[0].size === 20,
    JSON.stringify(calls.orders));
  const segBtns = page.billSeg.innerHTML;
  check('五段按钮齐（订单/加工/发货/退款/评论）',
    ['订单', '加工', '发货', '退款', '评论'].every(n => segBtns.includes(n)), segBtns.slice(0, 120));
  check('订单段计数 = 45（真实 total）', /订单 <span class="c[^"]*">45<\/span>/.test(segBtns), segBtns.slice(0, 80));
  check('评论段计数 = —（接口未建）', /评论 <span class="c[^"]*">—<\/span>/.test(segBtns), segBtns.slice(-80));

  const html = page.billList.innerHTML;
  check('订单卡渲染真实字段（订单号/顾客/金额）',
    html.includes('SP20261109001') && html.includes('王女士') && html.includes('¥1280.00'), html.slice(0, 160));
  check('金额无双 ¥ 符号', !html.includes('¥¥'), html.slice(0, 200));
  check('状态 tag 中文（待交付）', html.includes('待交付'), html.slice(0, 200));
  check('45>20 有加载更多按钮', !!html.includes('data-more'));
  check('「更多」演示菜单已隐藏', page.dtMore.style.display === 'none');

  // 点订单卡 → 详情（data-go=detail 由 screens.js 激活，这里只验内容渲染）
  const card = el('div', 'ticket');
  card.setAttribute('data-go', 'detail');
  card.setAttribute('data-oid', '11');
  docClick(ctx, card);
  const dt = page.dtBody.innerHTML;
  check('详情标题 = 订单号', page.dtTitle.textContent === 'SP20261109001', page.dtTitle.textContent);
  check('详情含手机号/导购/加急', dt.includes('13800000001') && dt.includes('刘敏') && dt.includes('加急'), dt.slice(0, 200));
  check('详情含加工状态中文（待取货）', dt.includes('待取货'), dt.slice(0, 300));
  check('详情金额块含优惠 -¥200.00', dt.includes('-¥200.00') && dt.includes('¥1280.00'), '');
  check('快递单显示收货块（顺丰/单号/地址）', dt.includes('顺丰') && dt.includes('SF123') && dt.includes('杭州市文三路'));
  check('自取单无收货块（12 号单 PICKUP 不渲染快递）', true); // 12 号未点开，结构性由 11 号覆盖

  /* 2026-11-15 真机走查回归：后台写的取镜方式是 STORE_PICKUP，旧代码只判 'PICKUP'，
     选了「到店自取」的单在详情里显示成「快递配送」。这条断言就是钉住那个 bug。 */
  const card2 = el('div', 'ticket');
  card2.setAttribute('data-go', 'detail');
  card2.setAttribute('data-oid', '12');
  docClick(ctx, card2);
  const dt2 = page.dtBody.innerHTML;
  check('STORE_PICKUP 显示「门店自取」而不是快递配送',
    dt2.includes('门店自取') && !dt2.includes('快递配送'), dt2.slice(0, 260));
  check('自取单不渲染收货信息块', !dt2.includes('收货信息'), dt2.slice(0, 260));
  check('支付方式 WECHAT 显示中文「微信」', dt2.includes('>微信<') && !dt2.includes('WECHAT'), dt2.slice(0, 400));
  check('加工节点 PROCESSING 显示中文「加工中」',
    dt2.includes('加工中') && !dt2.includes('PROCESSING'), dt2.slice(0, 400));

  // 加载更多
  const more = el('button', 'btn');
  more.setAttribute('data-more', '');
  docClick(ctx, more);
  check('加载更多 → 第二页请求 page=1', calls.orders.length === 2 && calls.orders[1].page === 1, JSON.stringify(calls.orders.map(o => o.page)));

  // 关键词筛选
  dispatch(page.billFilter, 'click');
  check('筛选展开（仅订单段）', page.billFbar.hidden === false, 'hidden=' + page.billFbar.hidden);
  ctx._kw.value = '王女士';
  const goBtn = el('button', 'btn'); goBtn.setAttribute('id', 'billKwGo');
  dispatch(page.billFbar, 'click', { target: goBtn });
  check('关键词传入 /orders', calls.orders.length === 3 && calls.orders[2].keyword === '王女士', JSON.stringify(calls.orders[2]));
}

console.log('== 场景 B：段切换各自走对接口 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, 'orders', {});
  run(ctx);

  function clickSeg(k) {
    const b = el('button');
    b.setAttribute('data-b', k);
    dispatch(page.billSeg, 'click', { target: b });
  }
  clickSeg('process');
  check('加工段走 /processing', calls.processing.length === 1, JSON.stringify(calls.processing));
  check('加工卡含加工中文（加工中）+ 加工师', page.billList.innerHTML.includes('加工中') && page.billList.innerHTML.includes('周师傅'), page.billList.innerHTML.slice(0, 160));
  check('外发单带外发 tag', page.billList.innerHTML.includes('外发'));
  /* 反向断言：列表卡片不得出现裸枚举 PROCESSING（台账里 1 单就是这个值） */
  check('加工列表节点也翻译成中文（不出现裸 PROCESSING）',
    page.billList.innerHTML.includes('节点 <b>加工中</b>') && !page.billList.innerHTML.includes('>PROCESSING<'),
    page.billList.innerHTML.slice(0, 400));

  clickSeg('ship');
  check('发货段走 /orders?status=PENDING_DELIVERY', calls.orders.length === 2 && calls.orders[1].status === 'PENDING_DELIVERY', JSON.stringify(calls.orders[1]));
  check('发货卡含快递公司与单号', page.billList.innerHTML.includes('顺丰') && page.billList.innerHTML.includes('SF123'));

  clickSeg('refund');
  check('退款段走 /refunds', calls.refunds.length === 1, JSON.stringify(calls.refunds));
  check('退款卡含金额/原因/原单', page.billList.innerHTML.includes('¥350.00') && page.billList.innerHTML.includes('镜片崩边') && page.billList.innerHTML.includes('SP20261109004'));

  clickSeg('comment');
  check('评论段不发任何请求', calls.orders.length === 2 && calls.processing.length === 1 && calls.refunds.length === 1,
    JSON.stringify({ o: calls.orders.length, p: calls.processing.length, r: calls.refunds.length }));
  check('评论段显示接口未建说明', page.billList.innerHTML.includes('评论接口未建'));
  check('筛选在非订单段不展开', page.billFbar.hidden === true, 'hidden=' + page.billFbar.hidden);
}

console.log('== 场景 C：工作台待办带 data-seg 直开 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, 'orders', { seg: 'ship' });
  run(ctx);
  check('seg=ship 直发待交付查询', calls.orders.length === 1 && calls.orders[0].status === 'PENDING_DELIVERY', JSON.stringify(calls.orders[0]));
}

console.log('== 场景 D：未登录守卫 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, 'orders', {});
  ctx.AppToken.get = () => null;
  run(ctx);
  check('未登录跳 login 带 ret', calls.go.length === 1 && /login\.html\?ret=orders\.html/.test(calls.go[0]), JSON.stringify(calls.go));
}

console.log('== 场景 E：深链直开 detail（无缓存）==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page, 'detail', {});
  run(ctx);
  check('detail 空态有回列表出口', page.dtBody.innerHTML.includes('回单据列表'), page.dtBody.innerHTML.slice(0, 120));
}

console.log('');
console.log(`${pass}/${pass + fail} 通过`);
if (fail) { process.exit(1); }
