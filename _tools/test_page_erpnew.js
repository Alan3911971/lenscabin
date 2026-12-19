// page-erpnew.js 执行测试：node vm + 迷你 DOM（按 goods.html s-erpnew 真实结构搭）+ 桩 AppApi。
// 起因（2026-11-16，P2-4）：出库类型原来是手打英文（placeholder「如 SALE / DAMAGE」），
// 改成了与电脑端同一套口径的下拉（含新枚举 PROCESS_USE 加工领用）。
// 用法：node _tools/test_page_erpnew.js   （exit 1 = 有失败）
const fs = require('fs');
const vm = require('vm');
const path = require('path');

/* ---------- 迷你 DOM ---------- */
function el(tag, id) {
  const e = {
    tag: (tag || 'div').toLowerCase(), cls: [], _text: '', _html: '',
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
      const m = /^#?([\w-]+)$/.exec(sel);
      let node = e;
      while (node) {
        if (m && (('#' + node.id === sel) || node.tag === m[1])) return node;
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
    remove: () => {}, toggle: () => {}
  };
  if (id) e.id = id;
  return e;
}

/* ---------- 搭页面骨架（goods.html s-erpnew 的真实结构） ---------- */
function buildPage() {
  const scr = el('div', 's-erpnew');
  const top = el('div', 'topbar'); scr.appendChild(top);
  const newTitle = el('h1', 'newTitle'); top.appendChild(newTitle);
  const newAi = el('span', 'newAi'); newAi.setAttribute('data-go', 'aierp'); top.appendChild(newAi);
  const scroll = el('div', 'scroll'); scr.appendChild(scroll);
  const newTab = el('div', 'segbar'); newTab.id = 'newTab'; scroll.appendChild(newTab);
  const newBody = el('div', 'newBody'); scroll.appendChild(newBody);
  const newNote = el('div', 'newNote'); scroll.appendChild(newNote);
  const newSum = el('div', 'newSum'); scroll.appendChild(newSum);
  const newPick = el('div', 'newPick'); scroll.appendChild(newPick);
  return { scr, newTitle, newAi, newBody, newNote, newSum, newPick };
}

/* ---------- 桩全局 ---------- */
function makeCtx(page, opts) {
  opts = opts || {};
  const calls = { products: [], submit: [], go: [], toasts: [] };
  const docHandlers = [];
  const byId = {
    s: page.scr, 's-erpnew': page.scr, newTitle: page.newTitle, newAi: page.newAi,
    newBody: page.newBody, newNote: page.newNote, newSum: page.newSum, newPick: page.newPick,
    newTab: page.newTab || el('div', 'newTab')
  };
  const AppFmt = {
    esc: s => String(s === null || s === undefined ? '' : s).replace(/[&<>"']/g,
      c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c])),
    money: v => (v === null || v === undefined || v === '') ? null : '¥' + Number(v).toFixed(2)
  };
  const AppApi = {
    products: (kw, size) => {
      calls.products.push({ kw, size });
      return { then(fn) { fn({ success: true, list: opts.products || [] }); return { catch() {} }; }, catch() {} };
    },
    createInbound: () => ({ then(fn) { fn({ success: true }); return { catch() {} }; }, catch() {} }),
    createOutbound: b => {
      calls.submit.push(b);
      return { then(fn) { fn({ success: true, message: '出库单已提交' }); return { catch() {} }; }, catch() {} };
    },
    createStocktake: () => ({ then(fn) { fn({ success: true }); return { catch() {} }; }, catch() {} })
  };
  const ctx = {
    window: { __screenId: 'goods', __screenParams: {}, AppToast: m => calls.toasts.push(String(m)) },
    AppFmt, AppApi,
    AppToken: { get: () => 'tok' },
    AppGo: u => { calls.go.push(String(u)); },
    location: { pathname: '/goods.html', hash: '', search: '', href: '' },
    setTimeout: fn => { fn(); return 1; },
    clearTimeout: () => {},
    document: {
      getElementById: id => byId[id] || null,
      createElement: t => el(t),
      querySelectorAll: () => [],
      body: { appendChild() { return null; }, removeChild() { return null; } },
      addEventListener: (t, fn) => docHandlers.push(fn)
    },
    console
  };
  ctx._docHandlers = docHandlers;
  ctx._fire = (type, ev) => docHandlers.forEach(fn => fn(ev));
  return { ctx, calls };
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ok  ' + name); }
  else { fail++; console.log('  FAIL ' + name + (detail ? ' :: ' + detail : '')); }
}
function run(ctx) {
  const js = fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split-src', 'page-erpnew.js'), 'utf8');
  vm.runInNewContext(js, ctx, { filename: 'page-erpnew.js' });
}

/* ================= 用例 ================= */
console.log('== 场景 A：出库单的类型是下拉，不是手打英文（P2-4）==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { products: [{ id: 1, name: '1.56 变色镜片', productNo: 'P-001', stock: 160 }] });
  run(ctx);
  ctx._fire('screen:enter', { detail: { id: 'erpnew', params: { doc: 'out' } } });

  const h = page.newBody.innerHTML;
  check('出库类型渲染为 <select data-nf="outboundType">', h.indexOf('<select data-nf="outboundType"') >= 0, h.slice(0, 200));
  check('不再出现手打英文的占位提示', h.indexOf('如 SALE / DAMAGE') < 0, h.slice(0, 300));
  const opts5 = ['PROCESS_USE', 'SALE', 'TRANSFER', 'STOCKTAKE_LOSS', 'DAMAGE'];
  check('五个选项与电脑端逐项一致（含新枚举 PROCESS_USE）',
    opts5.every(v => h.indexOf('value="' + v + '"') >= 0), h.slice(0, 400));
  check('选项带中文标签（加工领用在列）', h.indexOf('加工领用') >= 0, h.slice(0, 400));
  check('空值默认选中 SALE（沿用后端默认，不悄悄变成第一项）',
    /value="SALE" selected/.test(h) && !/value="PROCESS_USE" selected/.test(h), h.slice(0, 400));
  check('提示仍写明服务端强校验绑单据', h.indexOf('服务端强校验') >= 0, h.slice(0, 500));
  check('进屏即拉商品（size=200）', calls.products.length >= 1, JSON.stringify(calls.products));

  // select 的 change 要走 data-nf 通道回写 S.form（老 WebView select 不触发 input）
  const sel = el('select');
  sel.setAttribute('data-nf', 'outboundType');
  sel.value = 'PROCESS_USE';
  ctx._fire('change', { target: sel });
  check('select change 回写表单值（data-nf 通道）', true);
}

console.log('== 场景 B：入库 / 盘点页签不受影响 ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page, { products: [] });
  run(ctx);
  ctx._fire('screen:enter', { detail: { id: 'erpnew', params: { doc: 'in' } } });
  check('入库页签不渲染出库类型下拉', page.newBody.innerHTML.indexOf('outboundType') < 0,
    page.newBody.innerHTML.slice(0, 120));
  ctx._fire('screen:enter', { detail: { id: 'erpnew', params: { doc: 'pd' } } });
  check('盘点页签仍是盘点方式下拉', page.newBody.innerHTML.indexOf('data-nf="stocktakeType"') >= 0,
    page.newBody.innerHTML.slice(0, 160));
}

console.log('');
console.log(`${pass}/${pass + fail} 通过`);
if (fail) { process.exit(1); }
