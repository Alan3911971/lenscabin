// page-order.js 执行测试：node vm + 迷你 DOM（按 home.html s-order 真实容器搭）+ 桩 AppApi。
// 验证点：会员带出（姓名/等级/手机/历史单/上次验光处置单）/ 选品与改价改量 /
//         整体折扣与不打折商品的口径 / 提交校验（手机号、折扣、空单、余额无会员）/
//         提交体字段完整性（items.itemType、prescription 只送有值项、shippingAddress、挂单空串）/
//         成功页与失败提示 / 再来一副 / 会员切换竞态丢弃 / screen:enter 重进屏。
// 用法：node _tools/test_page_order.js   （exit 1 = 有失败）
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
    appendChild(c) { c.parentNode = this; this.children.push(c); return c; },
    addEventListener(t, fn) { (this._listeners[t] = this._listeners[t] || []).push(fn); },
    insertAdjacentHTML(pos, v) { if (pos === 'beforeend') this._html += String(v); },
    querySelector() { return null; },
    querySelectorAll() { return []; }
  };
  e.classList = {
    contains: c => e.cls.includes(c),
    add: c => { if (!e.cls.includes(c)) e.cls.push(c); },
    remove: c => { e.cls = e.cls.filter(x => x !== c); },
    toggle: () => {}
  };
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

/* ---------- 搭 s-order 骨架（与 home.html 生成的容器一致） ---------- */
function buildScreen() {
  const sc = el('div', 'screen');
  // 真实 DOM 里 ordCats/ordAdd/ordAddN/ordKw 是 ordItems.innerHTML 解析出来的子节点；
  // 迷你 DOM 不解析 innerHTML，所以单独建同名桩节点（脚本用 getElementById 找它们）
  const ids = ['ordHead', 'ordRx', 'ordPack', 'ordItems', 'ordOpt', 'ordSum', 'ordPick', 'ordQ', 'ordHist',
               'ordCats', 'ordAdd', 'ordAddN', 'ordKw'];
  const map = {};
  const scroll = el('div', 'scroll'); sc.appendChild(scroll);
  ids.forEach(id => {
    const d = el('div'); d.setAttribute('id', id); scroll.appendChild(d); map[id] = d;
  });
  return { sc, map };
}

/* ---------- 桩 ---------- */
const MEMBER = {
  id: 7, name: '张阿姨', rawName: '张阿姨', phone: '13800000001',
  memberLevel: 'GOLD', points: 320, orderCount: 2, totalSales: 2260,
  prescriptions: [
    { orderId: 41, orderNo: 'SP20261101001', createdAt: '2026-11-01T10:00:00',
      rightSph: 1.50, rightCyl: -0.50, rightAxis: 180, rightPd: 32.5,
      leftSph: 1.25, leftCyl: null, leftAxis: null, leftPd: 32.0 }
  ],
  orders: [
    { id: 41, orderNo: 'SP20261101001', actualPayAmount: 900, createdAt: '2026-11-01T10:00:00',
      frameId: 5, frameName: '旧框 TR90', framePrice: 600, lensId: 15, lensName: '旧片 1.60', lensPrice: 300 },
    { id: 40, orderNo: 'SP20261020002', actualPayAmount: 1360, createdAt: '2026-10-20T15:30:00',
      frameId: null, frameName: null, framePrice: null, lensName: null, lensPrice: null }
  ]
};
const PRODUCTS = {
  frames: [
    { id: 1, name: 'F-2081 钛框', brand: '钛极', retailPrice: 880, stock: 3, notDiscountable: false },
    { id: 2, name: '限量联名款', brand: 'LC', retailPrice: 500, stock: 1, notDiscountable: true }
  ],
  lenses: [
    { id: 11, name: '1.60 防蓝光', brand: '明月', retailPrice: 420, stock: 10, notDiscountable: false }
  ]
};

function makeCtx(opts) {
  opts = opts || {};
  const calls = { customer: [], products: [], create: [], go: [] };
  const window = { __screenId: opts.screenId || 'order', __screenParams: opts.params || {}, scrollTo() {} };
  const AppFmt = {
    esc: s => String(s === null || s === undefined ? '' : s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c])),
    money: v => (v === null || v === undefined || v === '') ? null : '¥' + Number(v).toFixed(2)
  };
  let hold = false;
  const held = [];
  const P = resp => ({
    then(fn) { fn(resp); return { catch() {} }; },
    catch() {}
  });
  const AppApi = {
    customer: id => {
      calls.customer.push(id);
      const resp = opts.customerFail
        ? { success: false, message: opts.customerFail }
        : { success: true, member: JSON.parse(JSON.stringify(MEMBER)) };
      return {
        then(fn) {
          if (hold) { held.push({ id, fn }); return { catch() {} }; }
          fn(resp); return { catch() {} };
        },
        catch() {}
      };
    },
    products: kw => { calls.products.push(kw || ''); return P({ success: true, frames: PRODUCTS.frames, lenses: PRODUCTS.lenses, total: 3 }); },
    createOrder: body => {
      calls.create.push(body);
      if (opts.createFail) return P({ success: false, message: opts.createFail });
      return P({ success: true, orderId: 99, orderNo: 'SP202611090099', actualPayAmount: opts.payAmount != null ? opts.payAmount : 1540, status: opts.status || 'PAID', message: opts.message || '开单成功并已收款', firstOrderDiscount: 0 });
    }
  };
  const handlers = {};
  const page = buildScreen();
  const ctx = {
    window, AppFmt, AppApi,
    AppToken: { get: () => 'tok', set() {}, clear() {} },
    AppGo: u => { calls.go.push(String(u)); },
    location: { pathname: '/home.html', hash: '', search: '', href: '' },
    document: {
      getElementById: id => page.map[id] || null,
      createElement: t => el(t),
      addEventListener: (t, fn) => (handlers[t] = handlers[t] || []).push(fn)
    },
    console,
    scrollTo() {},
    setTimeout: fn => { fn(); return 1; },
    clearTimeout: () => {}
  };
  ctx._handlers = handlers;
  ctx._page = page.map;
  ctx._hold = on => { hold = on; };
  ctx._held = held;
  return { ctx, calls };
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ok  ' + name); }
  else { fail++; console.log('  FAIL ' + name + (detail ? ' :: ' + detail : '')); }
}
function run(ctx) {
  const js = fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split-src', 'page-order.js'), 'utf8');
  vm.runInNewContext(js, ctx, { filename: 'page-order.js' });
}
/** 造一个带属性的可点元素（模拟屏内某按钮/商品行） */
function node(attrs, tag) {
  const e = el(tag || 'button');
  Object.keys(attrs || {}).forEach(k => e.setAttribute(k, attrs[k]));
  return e;
}
function click(ctx, target) {
  const ev = { target, preventDefault() {}, closest: s => target.closest(s) };
  (ctx._handlers.click || []).forEach(fn => fn(ev));
}
function input(ctx, target, value) {
  target.value = value;
  (ctx._handlers.input || []).forEach(fn => fn({ target }));
}
function enter(ctx, id, params) {
  (ctx._handlers['screen:enter'] || []).forEach(fn => fn({ detail: { id, params: params || {} } }));
}
const html = (ctx, id) => ctx._page[id].innerHTML;

/* ================= 用例 A：带会员进屏 ================= */
console.log('== A. 从会员点开单进屏（mid=7） ==');
{
  const { ctx, calls } = makeCtx({ params: { mid: '7', cust: '张阿姨' } });
  run(ctx);

  check('进屏就按 mid 拉会员详情', calls.customer.length === 1 && String(calls.customer[0]) === '7', JSON.stringify(calls.customer));
  check('商品接口只拉一次', calls.products.length === 1, JSON.stringify(calls.products));
  check('顾客条渲染姓名/等级中文/手机/历史单数',
    html(ctx, 'ordHead').includes('张阿姨') && html(ctx, 'ordHead').includes('金卡') &&
    html(ctx, 'ordHead').includes('13800000001') && html(ctx, 'ordHead').includes('历史 2 单'),
    html(ctx, 'ordHead').slice(0, 200));
  check('顾客条带换人出口', html(ctx, 'ordHead').includes('data-go="members"'));
  check('上次验光处置单预填到输入框',
    html(ctx, 'ordRx').includes('data-ordrx="rightSph"') && /data-ordrx="rightSph"[^>]*value="1\.5"/.test(html(ctx, 'ordRx')),
    html(ctx, 'ordRx').slice(0, 260));
  check('无值字段留空不造数（leftCyl 空）', /data-ordrx="leftCyl"[^>]*value=""/.test(html(ctx, 'ordRx')));
  check('8 个验光字段都在', ['rightSph', 'rightCyl', 'rightAxis', 'leftSph', 'leftCyl', 'leftAxis', 'rightPd', 'leftPd']
    .every(k => html(ctx, 'ordRx').includes('data-ordrx="' + k + '"')));
  check('历史单渲染（订单号 + 再来一副）',
    html(ctx, 'ordHist').includes('SP20261101001') && html(ctx, 'ordHist').includes('data-ordagain="0"'));
  check('空单提示', html(ctx, 'ordItems').includes('还没加货品'), html(ctx, 'ordItems').slice(-200));
  check('商品可选计数 = 3 件（frames 2 + lenses 1）',
    ctx._page.ordAddN.textContent.indexOf('3 件') >= 0, ctx._page.ordAddN.textContent);
  check('分类 chip 计数（镜架 2 / 镜片 1）',
    ctx._page.ordCats.innerHTML.includes('镜架<em>2</em>') && ctx._page.ordCats.innerHTML.includes('镜片<em>1</em>'),
    ctx._page.ordCats.innerHTML);
  check('商品列表渲染真实品名与价格',
    ctx._page.ordAdd.innerHTML.includes('F-2081 钛框') && ctx._page.ordAdd.innerHTML.includes('¥880.00'),
    ctx._page.ordAdd.innerHTML.slice(0, 160));
  check('不打折商品在列表里有标注', ctx._page.ordAdd.innerHTML.includes('不打折'));

  /* 选品：镜架 880 + 镜片 420 + 不打折 500 */
  click(ctx, node({ 'data-ordadd': '1', 'data-t': 'FRAME' }));
  check('点选镜架 → 1 行 / 小计 ¥880', html(ctx, 'ordItems').includes('1 行') && html(ctx, 'ordSum').includes('¥880.00'),
    html(ctx, 'ordSum').slice(0, 200));
  click(ctx, node({ 'data-ordadd': '11', 'data-t': 'LENS' }));
  click(ctx, node({ 'data-ordadd': '2', 'data-t': 'FRAME' }));
  check('三行小计 ¥1800（880+420+500）', html(ctx, 'ordSum').includes('¥1800.00'), html(ctx, 'ordSum').slice(0, 260));
  check('同品再点 = 加量不加行', (function () {
    click(ctx, node({ 'data-ordadd': '11', 'data-t': 'LENS' }));
    return html(ctx, 'ordSum').includes('¥2220.00');
  })(), html(ctx, 'ordSum').slice(0, 260));

  /* 折扣 80：不打折的 500 不参与 → (880+420*2)*0.8+500 = 1376+500? 计算：(880+840)=1720*0.8=1376 +500=1876 */
  input(ctx, node({ 'data-orddiscount': '1' }), '80');
  check('折扣 80% 后应收 ¥1876（不打折商品不吃折扣）',
    html(ctx, 'ordSum').includes('¥1876.00') && html(ctx, 'ordSum').includes('-¥344.00'),
    html(ctx, 'ordSum').slice(0, 320));

  /* 非法折扣：5 → 拦在前端，不发请求 */
  input(ctx, node({ 'data-orddiscount': '1' }), '5');
  click(ctx, node({ 'data-ordsubmit': '1' }));
  check('折扣 5% 被前端拦住并提示', html(ctx, 'ordSum').includes('0 或 10~100'), html(ctx, 'ordSum').slice(-260));
  check('拦住时不发 createOrder', calls.create.length === 0, JSON.stringify(calls.create.length));

  /* 手机号非法：清空 → 拦 */
  input(ctx, node({ 'data-orddiscount': '1' }), '80');
  input(ctx, node({ 'data-ordphone': '1' }), '123');
  click(ctx, node({ 'data-ordsubmit': '1' }));
  check('手机号 123 被拦（11 位校验）', html(ctx, 'ordSum').includes('11 位'), html(ctx, 'ordSum').slice(-200));
  check('仍是 0 次下单', calls.create.length === 0);

  /* 恢复手机号，勾首单，正常提交 */
  input(ctx, node({ 'data-ordphone': '1' }), '13800000001');
  click(ctx, node({ 'data-ordfirst': '1' }));
  click(ctx, node({ 'data-ordsubmit': '1' }));
  check('提交一次', calls.create.length === 1, JSON.stringify(calls.create.length));
  const b = calls.create[0] || {};
  check('body 带姓名/手机', b.consumerName === '张阿姨' && b.consumerPhone === '13800000001', JSON.stringify(b).slice(0, 200));
  // 「同品再点 = 加量」已验证在上一条，所以这里是 3 行、镜片那行 qty=2
  check('items 3 行且 itemType 正确（FRAME/LENS×2/FRAME）',
    (b.items || []).length === 3 && b.items[0].itemType === 'FRAME' && b.items[1].itemType === 'LENS' &&
    b.items[1].qty === 2 && b.items[2].itemType === 'FRAME', JSON.stringify(b.items));
  check('notDiscountable 透传', b.items[2].notDiscountable === true);
  check('顶层带镜架/镜片给加工台配对',
    b.frameName === 'F-2081 钛框' && b.framePrice === 880 && b.lensName === '1.60 防蓝光' && b.lensPrice === 420,
    JSON.stringify({ f: b.frameName, fp: b.framePrice, l: b.lensName, lp: b.lensPrice }));
  check('discount 传 80（百分比）', b.discount === 80, String(b.discount));
  check('applyFirstOrder 透传', b.applyFirstOrder === true);
  check('prescription 只送有值字段（6 个，leftCyl/leftAxis 不送）',
    b.prescription && Object.keys(b.prescription).length === 6 &&
    b.prescription.rightSph === '1.5' && !('leftCyl' in b.prescription) && !('leftAxis' in b.prescription),
    JSON.stringify(b.prescription));
  check('成功页显示订单号与实收',
    html(ctx, 'ordSum').includes('SP202611090099') && html(ctx, 'ordSum').includes('¥1540.00'),
    html(ctx, 'ordSum').slice(0, 260));
  check('成功页有「去单据看这单」并带订单段参数',
    html(ctx, 'ordSum').includes('data-go="orders"') && html(ctx, 'ordSum').includes('data-seg="order"'));
}

/* ================= 用例 B：散客（无会员） ================= */
console.log('== B. 散客开单 ==');
{
  const { ctx, calls } = makeCtx({ params: {} });
  run(ctx);
  check('无会员时不拉 customer', calls.customer.length === 0);
  check('散客表单有姓名/手机号输入 + 选会员出口',
    html(ctx, 'ordHead').includes('data-ordname') && html(ctx, 'ordHead').includes('data-ordphone') &&
    html(ctx, 'ordHead').includes('data-go="members"'));
  check('散客没有历史单段', html(ctx, 'ordHist') === '');

  click(ctx, node({ 'data-ordadd': '1', 'data-t': 'FRAME' }));
  click(ctx, node({ 'data-ordsubmit': '1' }));
  check('空姓名/手机被拦', calls.create.length === 0 && html(ctx, 'ordSum').includes('姓名'), html(ctx, 'ordSum').slice(-160));

  /* 余额支付：散客不允许（后端要求本店会员） */
  click(ctx, node({ 'data-ordpay': 'BALANCE' }));
  check('选余额支付有说明', html(ctx, 'ordPick').includes('余额不足'), html(ctx, 'ordPick').slice(-200));
  input(ctx, node({ 'data-ordname': '1' }), '路过顾客');
  input(ctx, node({ 'data-ordphone': '1' }), '13900000002');
  click(ctx, node({ 'data-ordsubmit': '1' }));
  check('散客 + 余额被拦（需建档会员）', calls.create.length === 0 && html(ctx, 'ordSum').includes('已建档会员'),
    html(ctx, 'ordSum').slice(-200));

  /* 挂单：paymentMethod 空串 */
  click(ctx, node({ 'data-ordpay': '' }));
  click(ctx, node({ 'data-ordsubmit': '1' }));
  check('挂单能提交且 paymentMethod 为空串', calls.create.length === 1 && calls.create[0].paymentMethod === '',
    JSON.stringify(calls.create[0] || {}).slice(0, 160));
}

/* ================= 用例 C：失败提示 + 快递地址 + 再来一副 ================= */
console.log('== C. 失败提示 / 快递 / 再来一副 ==');
{
  const { ctx, calls } = makeCtx({ params: { mid: '7' }, createFail: '会员余额不足（本单需 1876.00 元），本单未收成、未扣款' });
  run(ctx);
  click(ctx, node({ 'data-ordadd': '1', 'data-t': 'FRAME' }));
  click(ctx, node({ 'data-ordsubmit': '1' }));
  check('后端失败原样展示给店员', html(ctx, 'ordSum').includes('余额不足'), html(ctx, 'ordSum').slice(-240));
  check('失败后不显示成功页（还能再提交）', html(ctx, 'ordSum').includes('data-ordsubmit'));

  /* 快递配送 */
  click(ctx, node({ 'data-ordpick': 'EXPRESS' }));
  check('切快递出现收货信息三输入',
    html(ctx, 'ordPick').includes('data-ordaddr="to"') && html(ctx, 'ordPick').includes('data-ordaddr="ph"') &&
    html(ctx, 'ordPick').includes('data-ordaddr="detail"'));
  input(ctx, node({ 'data-ordaddr': 'to' }), '张阿姨');
  input(ctx, node({ 'data-ordaddr': 'ph' }), '13800000001');
  input(ctx, node({ 'data-ordaddr': 'detail' }), '杭州市文三路 100 号');
  click(ctx, node({ 'data-ordsubmit': '1' }));
  const last = calls.create[calls.create.length - 1] || {};
  check('shippingAddress 拼接收件人+手机+地址',
    last.shippingAddress === '张阿姨 13800000001 杭州市文三路 100 号', String(last.shippingAddress));
  check('pickupMethod=EXPRESS', last.pickupMethod === 'EXPRESS', String(last.pickupMethod));

  /* 再来一副：历史单 41 有镜架+镜片 */
  click(ctx, node({ 'data-ordagain': '0' }));
  check('再来一副带出两行（镜架+镜片）',
    html(ctx, 'ordItems').includes('2 行') && html(ctx, 'ordItems').includes('旧框 TR90') &&
    html(ctx, 'ordItems').includes('旧片 1.60'), html(ctx, 'ordItems').slice(0, 240));
  check('再来一副金额 ¥900', html(ctx, 'ordSum').includes('¥900.00'), html(ctx, 'ordSum').slice(0, 200));
  check('历史单来源标注', html(ctx, 'ordItems').includes('来自历史单'));
}

/* ================= 用例 D：竞态 + 重进屏 ================= */
console.log('== D. 会员切换竞态 / screen:enter 重进屏 ==');
{
  const { ctx, calls } = makeCtx({ params: { mid: '7' } });
  ctx._hold(true);
  run(ctx);                                  // mid=7 被挂起
  enter(ctx, 'order', { mid: '8', cust: '新顾客' });  // 又切到 8
  check('两次会员请求都发出', calls.customer.length === 2, JSON.stringify(calls.customer));
  // 旧请求(7) 迟到 → 必须被丢弃
  ctx._held[0].fn({ success: true, member: Object.assign({}, MEMBER, { id: 7, name: '张阿姨' }) });
  // 新请求(8) 到达
  ctx._held[1].fn({ success: true, member: Object.assign({}, MEMBER, { id: 8, name: '李叔叔', phone: '13700000009' }) });
  check('迟到响应不覆盖新会员（显示李叔叔）',
    html(ctx, 'ordHead').includes('李叔叔') && !html(ctx, 'ordHead').includes('张阿姨'),
    html(ctx, 'ordHead').slice(0, 200));

  // screen:enter 到别的屏不该重渲染下单页
  const before = html(ctx, 'ordSum');
  enter(ctx, 'home', {});
  check('非 order 屏事件不影响开单页', html(ctx, 'ordSum') === before);
}

/* ================= 用例 E：会员取不到 ================= */
console.log('== E. 会员接口失败 ==');
{
  const { ctx } = makeCtx({ params: { mid: '7' }, customerFail: '该顾客不属于本店' });
  run(ctx);
  check('会员取不到给出提示不白屏', html(ctx, 'ordSum').includes('该顾客不属于本店'), html(ctx, 'ordSum').slice(-200));
  check('提示里没有假姓名', !html(ctx, 'ordHead').includes('张阿姨'));
}

console.log('\n结果：' + pass + ' 通过 / ' + fail + ' 失败');
process.exit(fail ? 1 : 0);
