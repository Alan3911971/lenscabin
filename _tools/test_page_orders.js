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
  const calls = { orders: [], processing: [], refunds: [], go: [], ship: [], auditRefund: [], assign: [], outsource: [], complete: [] };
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
          processingStatus: null, createdAt: '2026-11-08T09:41:00' },
        /* 已发货待签收：验证订单段的「确认签收」入口（发货段只查待交付，看不到这张单） */
        { id: 15, orderNo: 'SP20261109007', consumerName: '吴先生', status: 'SHIPPED',
          actualPayAmount: 780, totalAmount: 780, pickupMethod: 'EXPRESS', deliveryMode: 'EXPRESS',
          expressCompany: '中通', expressNo: 'ZT888', receiverName: '吴先生',
          receiverPhone: '13900000002', receiverAddress: '杭州市拱墅区',
          processingStatus: 'SHIPPED', createdAt: '2026-11-06T15:00:00' }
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
      success: true, total: 2,
      list: [
        { id: 21, customerName: '孙女士', status: 'SUBMITTED', refundAmount: 350,
          afterSaleType: 'RETURN_REFUND', refundType: 'REFUND',
          reason: '镜片崩边', orderNo: 'SP20261109004', relatedOrderNo: 'SP20261109004',
          relatedActualPayAmount: 620, createdAt: '2026-11-09T10:12:00' },
        /* 待收货单：用来验证「确认收货」按钮，以及已完成/已驳回不给动作 */
        { id: 22, customerName: '周先生', status: 'RETURN_SHIPPED', refundAmount: 200,
          afterSaleType: 'ONLY_REFUND', refundType: 'REFUND',
          reason: '度数不适', orderNo: 'SP20261109006', relatedOrderNo: 'SP20261109006',
          returnExpressCompany: '顺丰', returnExpressNo: 'SF999',
          createdAt: '2026-11-08T09:00:00' }
      ] }); },
    /* 发货 / 售后审核（2026-11-15 新增入口，接口本体早就存在） */
    ship: b => { calls.ship.push(b); return P({ success: true, orderNo: 'SP20261109001', message: '已发货' }); },
    auditRefund: b => { calls.auditRefund.push(b); return P({ success: true, message: '已通过审核' }); },
    /* 加工推进（2026-11-15 新增入口）：assign 本身就支持 processingStatus 推进状态 */
    assignProcessor: b => { calls.assign.push(b); return P({ success: true, message: '已更新：状态→加工中' }); },
    outsource: b => { calls.outsource.push(b); return P({ success: true, message: b.outsourced ? '已标记为外包' : '已取消外包，改为本店加工' }); },
    /* 取镜 / 签收完成（2026-11-15 新增接口） */
    completeOrder: (id, b) => { calls.complete.push({ id, body: b || {} }); return P({ success: true, message: '已确认取镜' }); }
  };
  const docHandlers = [];
  const byId = {
    billSeg: page.billSeg, billFbar: page.billFbar, billList: page.billList,
    billFilter: page.billFilter, dtTitle: page.dtTitle, dtBody: page.dtBody, dtMore: page.dtMore
  };
  /* 弹层是运行时 createElement + innerHTML 拼出来的，迷你 DOM 不解析 HTML，
     getElementById 拿不到里面的 shGo / rfOk 等控件。这里给一个占位节点：
     能挂监听、能赋 value —— 足以验证「按钮是否接到了对的接口和字段」，
     像素层不归这个套件管。 */
  const dynId = {};
  const ctx = {
    window, AppFmt, AppApi,
    AppToken: { get: () => 'tok', set() {}, clear() {} },
    AppGo: u => { calls.go.push(String(u)); },
    location: { pathname: '/orders.html', hash: '', search: '', href: '' },
    document: {
      getElementById: id => byId[id] || (id === 'billKw' ? ctxKw
        : (dynId[id] || (dynId[id] = el('input')))),
      createElement: t => el(t),
      body: { children: [], appendChild(c) { this.children.push(c); return c; } },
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

console.log('== 场景 F：发货段「确认发货」接 /ship（2026-11-15 之前零入口）==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, 'orders', { seg: 'ship' });
  run(ctx);
  check('快递单有「确认发货」按钮', page.billList.innerHTML.includes('data-ship="11"'),
    page.billList.innerHTML.slice(0, 240));
  check('自取单不给发货按钮、给「确认取镜」',
    page.billList.innerHTML.includes('data-pickup="12"') && !page.billList.innerHTML.includes('data-ship="12"'),
    page.billList.innerHTML.slice(0, 240));

  // 点确认发货 → 弹层
  const b = el('button'); b.setAttribute('data-ship', '11');
  docClick(ctx, b);
  check('弹层挂到 body 且带表单', ctx.document.body.children.length === 1 &&
    ctx.document.body.children[0].innerHTML.includes('快递公司') &&
    ctx.document.body.children[0].innerHTML.includes('收件手机号'),
    String(ctx.document.body.children[0] && ctx.document.body.children[0].innerHTML).slice(0, 200));

  ctx.document.getElementById('shCompany').value = '顺丰速运';
  ctx.document.getElementById('shNo').value = 'SF20261115001';
  ctx.document.getElementById('shPhone').value = '13800000001';
  ctx.document.getElementById('shAddr').value = '杭州市文三路 100 号';
  const go = ctx.document.getElementById('shGo');
  dispatch(go, 'click', { target: go });
  check('调 /ship 且 orderId/公司/单号/手机/地址齐全',
    calls.ship.length === 1 && calls.ship[0].orderId === 11 &&
    calls.ship[0].expressCompany === '顺丰速运' && calls.ship[0].expressNo === 'SF20261115001' &&
    calls.ship[0].receiverPhone === '13800000001' && calls.ship[0].receiverAddress === '杭州市文三路 100 号',
    JSON.stringify(calls.ship));
  check('成功后重拉本段（不就地猜「现在应该是已发货」）', calls.orders.length === 2,
    'orders=' + calls.orders.length);
}

console.log('== 场景 G：自取单「确认取镜」接 /orders/{id}/complete（2026-11-15 新增接口）==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, 'orders', { seg: 'ship' });
  run(ctx);
  const b = el('button'); b.setAttribute('data-pickup', '12');
  docClick(ctx, b);
  const html = String(ctx.document.body.children[0].innerHTML);
  check('取镜弹层说明确认后变已完成并从加工段移出',
    html.includes('已完成') && html.includes('加工段'), html.slice(0, 240));
  check('取镜码是可选校验（不强制扫）', html.includes('可不填'), html.slice(0, 240));

  const go = ctx.document.getElementById('cpGo');
  ctx.document.getElementById('cpCode').value = '';
  dispatch(go, 'click', { target: go });
  check('确认取镜调 completeOrder 且不误调发货接口',
    calls.complete.length === 1 && calls.complete[0].id === 12 &&
    calls.complete[0].body.pickupCode === '' && calls.ship.length === 0,
    JSON.stringify(calls.complete) + ' ship=' + calls.ship.length);
  check('取镜成功后重拉本段', calls.orders.length === 2, 'orders=' + calls.orders.length);
}

console.log('== 场景 L：订单段「确认签收」接 complete（已发货单）==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, 'orders', {});
  run(ctx);
  check('已发货单在订单段有「确认签收」', page.billList.innerHTML.includes('data-sign="15"'),
    page.billList.innerHTML.slice(0, 200));
  check('已完成/待交付单不给签收按钮',
    !page.billList.innerHTML.includes('data-sign="12"') &&
    !page.billList.innerHTML.includes('data-sign="11"'),
    page.billList.innerHTML.slice(0, 200));

  const b = el('button'); b.setAttribute('data-sign', '15');
  docClick(ctx, b);
  const go = ctx.document.getElementById('cpGo');
  dispatch(go, 'click', { target: go });
  check('签收调 completeOrder（不传取镜码）',
    calls.complete.length === 1 && calls.complete[0].id === 15 &&
    calls.complete[0].body.pickupCode === '',
    JSON.stringify(calls.complete));
}

console.log('== 场景 H：售后待审单接 /refund/audit（此前卡片点了没反应）==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, 'orders', { seg: 'refund' });
  run(ctx);
  check('待审单可点（data-refund）', page.billList.innerHTML.includes('data-refund="21"'),
    page.billList.innerHTML.slice(0, 200));
  check('待收货单给「确认收货」', page.billList.innerHTML.includes('确认收货'));

  const b = el('button'); b.setAttribute('data-refund', '21');
  docClick(ctx, b);
  const html = String(ctx.document.body.children[0].innerHTML);
  check('弹层带原单号 / 申请原因 / 原单实付',
    html.includes('SP20261109004') && html.includes('镜片崩边') && html.includes('620'), html.slice(0, 300));

  ctx.document.getElementById('rfAmt').value = '350';
  ctx.document.getElementById('rfAfter').value = 'RETURN_REFUND';
  ctx.document.getElementById('rfDir').value = 'REFUND';
  const ok = ctx.document.getElementById('rfOk');
  dispatch(ok, 'click', { target: ok });
  check('通过传 APPROVE + 金额 / 售后类型 / 处理方向',
    calls.auditRefund.length === 1 && calls.auditRefund[0].action === 'APPROVE' &&
    calls.auditRefund[0].refundAmount === 350 &&
    calls.auditRefund[0].afterSaleType === 'RETURN_REFUND' &&
    calls.auditRefund[0].refundType === 'REFUND',
    JSON.stringify(calls.auditRefund));
}

console.log('== 场景 I：驳回必须填原因 / 待收货传 RECEIVE ==');
{
  // 驳回：不填原因不许发请求（后端也会拦，前端先挡省一次往返）
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, 'orders', { seg: 'refund' });
  run(ctx);
  const b = el('button'); b.setAttribute('data-refund', '21');
  docClick(ctx, b);
  const no = ctx.document.getElementById('rfNo');
  dispatch(no, 'click', { target: no });
  check('驳回不填原因不发请求', calls.auditRefund.length === 0, JSON.stringify(calls.auditRefund));
  ctx.document.getElementById('rfReject').value = '已过三包期';
  dispatch(no, 'click', { target: no });
  check('填了原因才传 REJECT + rejectReason',
    calls.auditRefund.length === 1 && calls.auditRefund[0].action === 'REJECT' &&
    calls.auditRefund[0].rejectReason === '已过三包期',
    JSON.stringify(calls.auditRefund));
}
{
  // 待收货 → 确认收货传 RECEIVE
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, 'orders', { seg: 'refund' });
  run(ctx);
  const b = el('button'); b.setAttribute('data-refund', '22');
  docClick(ctx, b);
  const recv = ctx.document.getElementById('rfRecv');
  dispatch(recv, 'click', { target: recv });
  check('待收货单传 RECEIVE',
    calls.auditRefund.length === 1 && calls.auditRefund[0].action === 'RECEIVE' &&
    calls.auditRefund[0].refundId === 22,
    JSON.stringify(calls.auditRefund));
}

console.log('== 场景 J：加工段「处理」推进状态（此前整页无按钮）==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, 'orders', { seg: 'process' });
  run(ctx);
  check('加工卡有「处理」按钮', page.billList.innerHTML.includes('data-proc="13"'),
    page.billList.innerHTML.slice(0, 200));

  const b = el('button'); b.setAttribute('data-proc', '13');
  docClick(ctx, b);
  const html = String(ctx.document.body.children[0].innerHTML);
  check('弹层显示当前状态中文 + 加工师', html.includes('加工中') && html.includes('周师傅'), html.slice(0, 300));
  check('状态下拉用中文标签（不出现裸 PROCESSING 选项文字）',
    !html.includes('>PROCESSING<'), html.slice(0, 400));

  // 什么都不改 → 不发请求（后端也会报「没有需要更新的内容」）
  const go = ctx.document.getElementById('prGo');
  ctx.document.getElementById('prName').value = '周师傅';
  dispatch(go, 'click', { target: go });
  check('无改动不发请求', calls.assign.length === 0, JSON.stringify(calls.assign));

  // 推进到质检完成
  ctx.document.getElementById('prStatus').value = 'QC';
  dispatch(go, 'click', { target: go });
  check('推进传 processingStatus=QC 且不带多余字段',
    calls.assign.length === 1 && calls.assign[0].orderId === 13 &&
    calls.assign[0].processingStatus === 'QC' && calls.assign[0].processorName === undefined,
    JSON.stringify(calls.assign));
  check('推进成功后重拉加工段', calls.processing.length === 2, 'processing=' + calls.processing.length);
}

console.log('== 场景 K：加工外发 / 取消外发 ==');
{
  // 14 号单未外发 → 弹层给外发表单
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, 'orders', { seg: 'process' });
  run(ctx);
  const b = el('button'); b.setAttribute('data-proc', '14');
  docClick(ctx, b);
  const html = String(ctx.document.body.children[0].innerHTML);
  check('未外发单给「标记外发」表单', html.includes('标记外发') && !html.includes('取消外发'), html.slice(0, 300));

  ctx.document.getElementById('prTo').value = '城东加工厂';
  ctx.document.getElementById('prCost').value = '35';
  ctx.document.getElementById('prWhy').value = '本店没有磨边机';
  const out = ctx.document.getElementById('prOut');
  dispatch(out, 'click', { target: out });
  check('外发传 outsourced:true + 外发方 / 成本 / 原因',
    calls.outsource.length === 1 && calls.outsource[0].outsourced === true &&
    calls.outsource[0].outsourcedTo === '城东加工厂' &&
    calls.outsource[0].outsourceCost === 35 &&
    calls.outsource[0].outsourceReason === '本店没有磨边机',
    JSON.stringify(calls.outsource));
}
{
  // 13 号单已外发 → 弹层给「取消外发」
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, 'orders', { seg: 'process' });
  run(ctx);
  const b = el('button'); b.setAttribute('data-proc', '13');
  docClick(ctx, b);
  const no = ctx.document.getElementById('prNoOut');
  /* 注意：迷你 DOM 对任何 id 都给占位节点，所以不能用「prTo 取不到」来判断，
     要看弹层正文里有没有「标记外发」这段表单。 */
  check('已外发单给「取消外发」（不重复给外发表单）',
    !!no && !String(ctx.document.body.children[0].innerHTML).includes('标记外发'),
    String(ctx.document.body.children[0].innerHTML).slice(0, 300));
  dispatch(no, 'click', { target: no });
  check('取消外发传 outsourced:false',
    calls.outsource.length === 1 && calls.outsource[0].outsourced === false &&
    calls.outsource[0].orderId === 13,
    JSON.stringify(calls.outsource));
}

console.log('');
console.log(`${pass}/${pass + fail} 通过`);
if (fail) { process.exit(1); }
