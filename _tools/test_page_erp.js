// page-erp.js 执行测试：node vm + 迷你 DOM + 桩 AppApi。
// 覆盖 2026-11-15 新增的两个落地动作：
//   入库 PENDING →「确认上架」（/inventory/inbound/{id}/confirm）
//   盘点 DRAFT  →「完成盘点」（/inventory/stocktake/{id}/complete）
// 这两个动作会直接改账面库存，所以额外验证「必须先过确认弹层」「取消就不发请求」。
// 用法：node _tools/test_page_erp.js   （exit 1 = 有失败）
const fs = require('fs');
const vm = require('vm');
const path = require('path');

/* ---------- 迷你 DOM（只做这屏需要的那点语义） ---------- */
function el(tag, cls) {
  const e = {
    tag: (tag || 'div').toLowerCase(),
    cls: (cls || '').split(/\s+/).filter(Boolean),
    _text: '', _html: '',
    children: [], attrs: {}, style: {}, _listeners: {},
    parentNode: null, hidden: false, value: '', disabled: false,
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
    removeChild(c) { this.children = this.children.filter(x => x !== c); return c; },
    addEventListener(t, fn) { (this._listeners[t] = this._listeners[t] || []).push(fn); },
    insertAdjacentHTML(pos, v) { if (pos === 'beforeend') this._html += String(v); },
    querySelector() { return null; },
    querySelectorAll() { return []; }
  };
  e.classList = {
    contains: c => e.cls.includes(c),
    add: c => { if (!e.cls.includes(c)) e.cls.push(c); },
    remove: c => { e.cls = e.cls.filter(x => x !== c); },
    toggle: (c, on) => {
      const has = e.cls.includes(c);
      const want = on === undefined ? !has : !!on;
      if (want && !has) e.cls.push(c);
      if (!want && has) e.cls = e.cls.filter(x => x !== c);
    }
  };
  /* 选择器解析：本屏用的是 '#s-erp [data-inbconf]' / '#erTab button[data-ert]' /
     '#s-erp [data-eract="all"]' 这几种复合写法，精确实现太脆，
     这里只取「属性条件」（含可选值）来匹配最近祖先 —— 对测试够用，
     真正的前缀关系由 page 骨架保证（按钮都挂在对应容器里）。 */
  function parseSel(sel) {
    const attrs = [];
    const re = /\[([\w-]+)(?:="([^"]*)")?\]/g;
    let mm;
    while ((mm = re.exec(sel))) attrs.push({ k: mm[1], v: mm[2] });
    if (attrs.length) return { attrs };
    const mCls = /\.([\w-]+)\s*$/.exec(sel);
    if (mCls) return { cls: mCls[1] };
    return { tag: String(sel).trim().toLowerCase() };
  }
  e.closest = function (sel) {
    const q = parseSel(sel);
    let node = e;
    while (node) {
      if (q.attrs) {
        const hit = q.attrs.every(a => node.attrs[a.k] !== undefined &&
          (a.v === undefined || String(node.attrs[a.k]) === a.v));
        if (hit) return node;
      } else if (q.cls) {
        if (node.cls.includes(q.cls)) return node;
      } else if (node.tag === q.tag) {
        return node;
      }
      node = node.parentNode;
    }
    return null;
  };
  return e;
}

/* ---------- 搭 s-erp 骨架 ---------- */
function buildPage() {
  const scr = el('div', 'screen on');
  scr.setAttribute('id', 's-erp');
  const erTab = el('div'); erTab.setAttribute('id', 'erTab');
  const erPane = el('div'); erPane.setAttribute('id', 'erPane');
  const erCnt = el('span'); erCnt.setAttribute('id', 'erCnt');
  const erNote = el('div'); erNote.setAttribute('id', 'erNote');
  return { scr, erTab, erPane, erCnt, erNote };
}

/* ---------- 桩全局 ---------- */
function makeCtx(page, opts) {
  opts = opts || {};
  const calls = { inv: [], inb: [], pd: [], confirm: [], go: [] };
  const toasts = [];
  const P = resp => ({ then(fn) { fn(resp); return { catch() {} }; }, catch() {} });

  const lists = {
    IN: [
      { id: 31, no: 'RK202611151351095731', status: 'PENDING', kind: 'PURCHASE',
        party: '杭州眼镜批发', itemCount: 2, itemsText: 'TR90 镜架 ×10、1.60 镜片 ×5',
        qty: 15, amount: 0, by: '店长张', at: '2026-11-15T13:51:00' },
      { id: 32, no: 'RK202611100001', status: 'APPROVED', kind: 'PURCHASE',
        party: '老供应商', itemCount: 1, itemsText: '镜布 ×100', qty: 100, amount: 200,
        by: '刘敏', at: '2026-11-10T10:00:00' }
    ],
    OUT: [],
    PD: [
      { id: 41, no: 'STK202611151347190130', status: 'DRAFT', kind: 'FULL',
        party: '全盘', itemCount: 1, itemsText: 'TR90 镜架 账面 160 / 实盘 160', diff: 0,
        qty: null, amount: null, by: '店长张', at: '2026-11-15T13:47:00' },
      { id: 42, no: 'STK202611010001', status: 'COMPLETED', kind: 'RANDOM',
        party: '抽盘', itemCount: 2, itemsText: '1.60 镜片 账面 8 / 实盘 6', diff: -2,
        qty: null, amount: null, by: '刘敏', at: '2026-11-01T09:00:00' }
    ]
  };

  const AppApi = {
    inventoryOrders: (type, size) => {
      calls.inv.push({ type, size });
      const k = type === 'PD' ? 'PD' : (type === 'OUT' ? 'OUT' : 'IN');
      return P({ success: true, total: (lists[k] || []).length, pending: 0, list: lists[k] || [] });
    },
    products: () => P({ success: true, frames: [], lenses: [] }),
    confirmInbound: id => { calls.inb.push(id); return P({ success: true, message: '已上架，库存 +15 件' }); },
    completeStocktake: (id, b) => { calls.pd.push({ id, body: b }); return P({ success: true, message: '盘点已完成' }); }
  };

  const byId = {
    's-erp': page.scr, erTab: page.erTab, erPane: page.erPane,
    erCnt: page.erCnt, erNote: page.erNote
  };
  const docHandlers = [];
  const window = {
    AppConfirm: opts.noConfirm ? undefined : (o) => {
      calls.confirm.push(o);
      // 直接给 thenable，别用 P 包 —— P 的 then 会把「带 then 的对象」当结果回传，
      // 于是 if (ok) 恒为真，取消也会被执行。
      return {
        then(fn) { fn(opts.confirmOk !== false); return { catch() {} }; },
        catch() {}
      };
    },
    AppToast: m => toasts.push(m)
  };
  const ctx = {
    window,
    AppToken: { get: () => 'tok' },
    AppGo: u => calls.go.push(String(u)),
    AppFmt: {
      esc: s => String(s === null || s === undefined ? '' : s)
        .replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c])),
      money: v => (v === null || v === undefined ? null : '¥' + Number(v).toFixed(2)),
      dash: v => (v === null || v === undefined || v === '' ? '—' : String(v)),
      ago: v => (v ? '刚刚' : '—')
    },
    AppApi,
    AppToast: window.AppToast,
    location: { pathname: '/erp.html', search: '', hash: '', href: '' },
    document: {
      getElementById: id => byId[id] || null,
      createElement: t => el(t),
      querySelector: () => null,
      querySelectorAll: () => [],
      addEventListener: (t, fn) => docHandlers.push(fn)
    },
    console, Promise
  };
  return { ctx, calls, toasts, docHandlers };
}

function run(ctx) {
  const js = fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split-src', 'page-erp.js'), 'utf8');
  vm.runInNewContext(js, ctx, { filename: 'page-erp.js' });
}

function docClick(docHandlers, target) {
  const ev = { target };
  ev.preventDefault = () => {};
  docHandlers.forEach(fn => fn(ev));
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ok  ' + name); }
  else { fail++; console.log('  FAIL ' + name + (detail ? ' :: ' + detail : '')); }
}

/* ================= 用例 ================= */
console.log('== 场景 A：入库段渲染（待确认 → 有按钮；已入库 → 没按钮）==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page);
  run(ctx);
  check('进销存按 IN 拉一次', calls.inv.length === 1 && calls.inv[0].type === 'IN',
    JSON.stringify(calls.inv));
  const html = page.erPane.innerHTML;
  check('PENDING 单有「确认上架」', html.includes('data-inbconf="31"'), html.slice(0, 240));
  check('APPROVED 单没有确认按钮', !html.includes('data-inbconf="32"'), html.slice(0, 240));
  check('说明文案已改成「手机也能收尾」（不再写「只读/不放按钮」）',
    page.erNote.innerHTML.includes('确认上架') && !page.erNote.innerHTML.includes('这屏是只读的'),
    page.erNote.innerHTML.slice(0, 160));
}

console.log('== 场景 B：确认上架先过确认弹层，点确认才发请求 ==');
{
  const page = buildPage();
  const { ctx, calls, docHandlers } = makeCtx(page);
  run(ctx);
  const b = el('button'); b.setAttribute('data-inbconf', '31'); page.scr.appendChild(b);
  docClick(docHandlers, b);
  check('弹层被调用且说明会加库存',
    calls.confirm.length === 1 && /库存/.test(calls.confirm[0].message),
    JSON.stringify(calls.confirm));
  check('调 confirmInbound(31)', calls.inb.length === 1 && String(calls.inb[0]) === '31', JSON.stringify(calls.inb));
  check('成功后重拉入库列表', calls.inv.length === 2, 'inv=' + calls.inv.length);
}

console.log('== 场景 C：弹层点取消 → 不发请求 ==');
{
  const page = buildPage();
  const { ctx, calls, docHandlers } = makeCtx(page, { confirmOk: false });
  run(ctx);
  const b = el('button'); b.setAttribute('data-inbconf', '31'); page.scr.appendChild(b);
  docClick(docHandlers, b);
  check('取消后没有调上架接口', calls.inb.length === 0, JSON.stringify(calls.inb));
  check('取消后也没重拉列表', calls.inv.length === 1, 'inv=' + calls.inv.length);
}

console.log('== 场景 D：没装 AppConfirm 时也要能用（旧壳兜底）==');
{
  const page = buildPage();
  const { ctx, calls, docHandlers } = makeCtx(page, { noConfirm: true });
  run(ctx);
  const b = el('button'); b.setAttribute('data-inbconf', '31'); page.scr.appendChild(b);
  docClick(docHandlers, b);
  check('AppConfirm 缺失时直接执行（不静默什么都不做）',
    calls.inb.length === 1 && String(calls.inb[0]) === '31', JSON.stringify(calls.inb));
}

console.log('== 场景 E：盘点段「完成盘点」==');
{
  const page = buildPage();
  const { ctx, calls, docHandlers } = makeCtx(page);
  run(ctx);
  // 切到盘点页签
  const tb = el('button'); tb.setAttribute('data-ert', 'pd'); page.erTab.appendChild(tb);
  docClick(docHandlers, tb);
  check('切页签按 PD 拉数', calls.inv.length === 2 && calls.inv[1].type === 'PD',
    JSON.stringify(calls.inv));

  const html = page.erPane.innerHTML;
  check('DRAFT 单有「完成盘点」', html.includes('data-pdconf="41"'), html.slice(0, 240));
  check('COMPLETED 单没有完成按钮', !html.includes('data-pdconf="42"'), html.slice(0, 240));

  const b = el('button'); b.setAttribute('data-pdconf', '41'); page.scr.appendChild(b);
  docClick(docHandlers, b);
  check('弹出的是「完成盘点」确认（danger=true 因为会盖库存）',
    calls.confirm.length === 1 && calls.confirm[0].title === '完成盘点' && calls.confirm[0].danger === true,
    JSON.stringify(calls.confirm));
  check('调 completeStocktake(41)', calls.pd.length === 1 && String(calls.pd[0].id) === '41',
    JSON.stringify(calls.pd));
  check('成功后重拉盘点列表', calls.inv.length === 3, 'inv=' + calls.inv.length);
}

console.log('');
console.log(`${pass}/${pass + fail} 通过`);
if (fail) { process.exit(1); }
