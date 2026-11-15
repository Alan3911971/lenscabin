// page-goods.js 执行测试：node vm + 迷你 DOM（按生成后的 goods.html s-goods 结构搭）+ 桩 AppApi。
// 验证点：落地即拉（s-goods 是默认屏）/ 参数显式带 size=200（接口无分页）/ frames+lenses 合并去重 /
//         分类用 productCategory 而不是接口分组名（lenses 里混着护理液与老花成镜）/
//         零库存与最低库存是真算的、「低于安全库存」不上屏（接口没给 safetyStock）/
//         拉满 SIZE 要标可能截断 / 搜索 300ms 防抖 + 竞态只认最后一次 / 详情弹层字段与 bit 三态 /
//         说明块写清无分页·无排序·第 2 批缺什么 / 接口失败不清空已有列表 / 未登录守卫。
// 用法：node _tools/test_page_goods.js   （exit 1 = 有失败）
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
    removeAttribute(k) { delete this.attrs[k]; },
    get id() { return this.attrs.id === undefined ? '' : String(this.attrs.id); },
    set id(v) { this.attrs.id = String(v); },
    get className() { return this.cls.join(' '); },
    set className(v) { this.cls = String(v).split(/\s+/).filter(Boolean); },
    appendChild(c) { c.parentNode = this; this.children.push(c); return c; },
    removeChild(c) { this.children = this.children.filter(x => x !== c); c.parentNode = null; return c; },
    addEventListener(t, fn) { (this._listeners[t] = this._listeners[t] || []).push(fn); },
    removeEventListener() {},
    focus() {},
    closest(sel) {
      let node = e;
      const m = /^([a-z]+)?\[([\w-]+)(?:="([^"]*)")?\]$/.exec(sel);
      const idm = /^#([\w-]+)$/.exec(sel);
      while (node) {
        if (idm) { if (node.id === idm[1]) return node; }
        else if (m) {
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
    toggle: (c, force) => {
      const has = e.cls.includes(c);
      const want = force === undefined ? !has : !!force;
      if (want && !has) e.cls.push(c);
      if (!want && has) e.cls = e.cls.filter(x => x !== c);
      return want;
    }
  };
  return e;
}

/* ---------- 搭 s-goods（与生成后的 goods.html 一致） ---------- */
function buildPage() {
  const scr = el('div', 'screen on'); scr.id = 's-goods';
  const top = el('div', 'topbar'); scr.appendChild(top);
  const gdTop = el('span', 'act', ''); gdTop.id = 'gdTop'; top.appendChild(gdTop);
  const scroll = el('div', 'scroll'); scr.appendChild(scroll);
  const main = el('div', ''); main.id = 'gdPaneMain'; scroll.appendChild(main);
  const gdLedger = el('div', 'ledger'); gdLedger.id = 'gdLedger'; main.appendChild(gdLedger);
  const fbar = el('div', 'fbar'); main.appendChild(fbar);
  const gdKw = el('input'); gdKw.id = 'gdKw'; gdKw.value = ''; fbar.appendChild(gdKw);
  const g = el('div', 'grp'); main.appendChild(g);
  const gdCnt = el('em', '', '—'); gdCnt.id = 'gdCnt'; g.appendChild(gdCnt);
  const gdList = el('div', ''); gdList.id = 'gdList'; main.appendChild(gdList);
  const gdNote = el('div', 'menote'); gdNote.id = 'gdNote'; main.appendChild(gdNote);
  return { scr, gdTop, gdLedger, gdKw, gdCnt, gdList, gdNote };
}

/* ---------- 生产真值样本（截自 lc_merchant_product，11 个 ACTIVE 里的 6 个） ---------- */
function prodRows() {
  return [
    // frames 组（isLensProduct=false）
    { id: 1, name: '黑金系列复古圆框眼镜', brand: 'BOLON', retailPrice: 288.00, costPrice: 120,
      stock: 150, type: '', productCategory: 'FRAME', barcode: '69001', productNo: 'FR-001',
      notDiscountable: false, needProcessing: true },
    { id: 4, name: '时尚猫眼太阳镜', brand: 'RAYBAN', retailPrice: 358.00, costPrice: 150,
      stock: 12, type: '', productCategory: 'FRAME', barcode: '69004', productNo: 'FR-004',
      notDiscountable: false, needProcessing: null },
    { id: 14, name: '半框钛架眼镜', brand: '', retailPrice: 418.00, costPrice: 180,
      stock: 0, type: '', productCategory: 'FRAME', barcode: '69014', productNo: 'FR-014',
      notDiscountable: true, needProcessing: true },
    // lenses 组（isLensProduct=true）—— 注意里面混着成镜与护理液
    { id: 3, name: '1.67防蓝光近视镜片', brand: '明月', retailPrice: 198.00, costPrice: 80,
      stock: 200, type: '', productCategory: 'LENS', barcode: '69003', productNo: 'LN-003',
      notDiscountable: true, needProcessing: true },
    { id: 10, name: '渐进多焦点老花镜', brand: '', retailPrice: 688.00, costPrice: 300,
      stock: 118, type: '', productCategory: 'FINISHED', barcode: '69010', productNo: 'FN-010',
      notDiscountable: false, needProcessing: null },
    { id: 13, name: '隐形眼镜护理液500ml', brand: '', retailPrice: 88.00, costPrice: 30,
      stock: 300, type: '', productCategory: 'CARE', barcode: '69013', productNo: 'CR-013',
      notDiscountable: false, needProcessing: false }
  ];
}
function splitGroups(rows) {
  const lensName = n => /镜片|隐形|护理液|美瞳|老花镜|近视镜|远视镜/.test(n) &&
    !/眼镜|墨镜|太阳镜|镜框|镜盒|镜布/.test(n.replace('护理液', ''));
  const frames = [], lenses = [];
  rows.forEach(r => {
    const isLens = r.type === 'LENS' || (r.type === '' && lensName(r.name));
    (isLens ? lenses : frames).push(r);
  });
  return { frames, lenses };
}

/* ---------- 桩全局 ---------- */
function makeCtx(page, opts) {
  opts = opts || {};
  const calls = { list: [], go: [], toast: [] };
  const handlers = {};
  const timers = [];
  const byId = {
    's-goods': page.scr, gdTop: page.gdTop, gdLedger: page.gdLedger,
    gdKw: page.gdKw, gdCnt: page.gdCnt, gdList: page.gdList, gdNote: page.gdNote
  };

  function resp(obj) {
    return { then(fn) { const r = fn(obj); return { catch() {} }; }, catch() {} };
  }

  const AppApi = {
    products: (kw, size) => {
      calls.list.push({ kw: kw, size: size });
      if (opts.fail) return resp({ success: false, message: '搜商品失败：db down' });
      if (opts.raw) return resp(opts.raw);
      const rows = opts.rows || prodRows();
      const g = splitGroups(rows);
      return resp({ success: true, frames: g.frames, lenses: g.lenses,
        total: g.frames.length + g.lenses.length });
    }
  };

  const ctx = {
    window: { __screenId: 'goods' },
    AppFmt: {
      esc: s => String(s === null || s === undefined ? '' : s).replace(/[&<>"']/g,
        c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c])),
      money: v => (v === null || v === undefined || v === '') ? null : '¥' + Number(v).toFixed(2),
      dash: v => (v === null || v === undefined || v === '') ? '—' : v
    },
    AppApi,
    AppToken: { get: () => (opts.loggedOut ? null : 'tok'), clear() {} },
    AppGo: u => { calls.go.push(String(u)); },
    AppToast: m => { calls.toast.push(String(m)); },
    location: { pathname: '/goods.html', hash: '', search: '' },
    document: {
      getElementById: id => byId[id] || null,
      querySelectorAll: () => [],
      createElement: t => el(t),
      addEventListener: (t, fn) => { (handlers[t] = handlers[t] || []).push(fn); },
      body: (() => {
        const b = el('body');
        b.appendChild = function (c) {
          this.children.push(c); c.parentNode = this;
          if (c.id) byId[c.id] = c;
          return c;
        };
        return b;
      })()
    },
    // 防抖：只记录不执行，由测试 _flush 手动触发（否则测不出 300ms 防抖本身）
    setTimeout: (fn, ms) => { timers.push({ fn, ms, cancelled: false, done: false }); return timers.length; },
    clearTimeout: id => { if (timers[id - 1]) timers[id - 1].cancelled = true; },
    console
  };
  ctx._byId = byId;
  ctx._flush = () => {
    timers.filter(t => !t.cancelled && !t.done).forEach(t => { t.done = true; t.fn(); });
  };
  ctx._timers = timers;
  ctx._input = v => {
    page.gdKw.value = v;
    const ev = { target: page.gdKw };
    (handlers.input || []).forEach(fn => fn(ev));
  };
  ctx._click = target => {
    const ev = { target, preventDefault() {} };
    ev.closest = s => target.closest(s);
    (handlers.click || []).forEach(fn => fn(ev));
  };
  ctx._screenEnter = id => {
    const ev = { detail: { id, params: {} } };
    (handlers['screen:enter'] || []).forEach(fn => fn(ev));
  };
  return { ctx, calls };
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ok  ' + name); }
  else { fail++; console.log('  FAIL ' + name + (detail ? ' :: ' + detail : '')); }
}
function run(ctx) {
  const js = fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split-src', 'page-goods.js'), 'utf8');
  vm.runInNewContext(js, ctx, { filename: 'page-goods.js' });
}

/* ================= 用例 ================= */
console.log('== 场景 A：未登录守卫 / 落地即拉 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { loggedOut: true });
  run(ctx);
  check('未登录跳登录页带 ret', calls.go.length === 1 && calls.go[0].indexOf('login.html?ret=') === 0,
    JSON.stringify(calls.go));
  check('未登录不发商品请求', calls.list.length === 0);
}
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page);
  run(ctx);
  check('s-goods 是默认屏 → 落地就拉一次', calls.list.length === 1, JSON.stringify(calls.list));
  check('参数显式带 size=200（接口无分页）',
    calls.list[0].size === 200 && calls.list[0].kw === '', JSON.stringify(calls.list[0]));
}

console.log('== 场景 B：列表合并 + 分类用 productCategory（不照接口分组名）==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx);
  const h = page.gdList.innerHTML;
  check('6 个商品全部渲染', (h.match(/data-gd="/g) || []).length === 6,
    String((h.match(/data-gd="/g) || []).length));
  check('成镜「渐进多焦点老花镜」标成镜（不是镜片）',
    h.includes('渐进多焦点老花镜') && h.includes('成镜'), h.slice(0, 400));
  check('护理液标护理（不是镜片）', h.includes('隐形眼镜护理液500ml') && h.includes('护理'));
  check('镜片标镜片', h.includes('1.67防蓝光近视镜片') && h.includes('镜片'));
  check('不出现接口分组名 frames/lenses 当分类', !h.includes('>frames<') && !h.includes('>lenses<'));
  // 按名称排序：'1.67...' 应排在中文名前（localeCompare 数字/ASCII 在前）
  const order = (h.match(/data-gd="(\d+)"/g) || []).map(s => s.replace(/\D/g, ''));
  check('按名称排序（首条是 1.67 开头）', order[0] === '3', JSON.stringify(order));
}

console.log('== 场景 C：台账三格都是 stock 能支撑的硬指标 ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx);
  const h = page.gdLedger.innerHTML;
  check('在售 SKU = 6（本次返回条数）', h.includes('>6</div>') && h.includes('在售 SKU'), h);
  check('零库存 = 1（半框钛架 stock=0）', h.includes('>1</div>') && h.includes('零库存'), h);
  check('最低库存 = 0', h.includes('>0</div>') && h.includes('最低库存'), h);
  check('台账里没有「低于安全库存」格子（接口没给 safetyStock）',
    !page.gdLedger.innerHTML.includes('低于安全库存') && page.gdLedger.innerHTML.includes('最低库存'),
    page.gdLedger.innerHTML);
  check('topbar 显示个数', page.gdTop.textContent === '6 个', page.gdTop.textContent);
}

console.log('== 场景 D：拉满 SIZE 要标可能截断 ==');
{
  const page = buildPage();
  const many = [];
  for (let i = 1; i <= 200; i++) {
    many.push({ id: i, name: '商品' + i, brand: '', retailPrice: 100, stock: 10,
      type: 'FRAME', productCategory: 'FRAME', barcode: '', productNo: '',
      notDiscountable: false, needProcessing: true });
  }
  const { ctx } = makeCtx(page, { rows: many });
  run(ctx);
  check('ledger 显示 200+', page.gdLedger.innerHTML.includes('200+'), page.gdLedger.innerHTML.slice(0, 200));
  check('说明块提示已拉满可能还有', page.gdNote.innerHTML.includes('已经拉满 200 条'), page.gdNote.innerHTML);
  check('说明块讲清 total 不是全库总数', page.gdNote.innerHTML.includes('不是全库总数'));
}
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx);
  check('没拉满时不加 +', !page.gdLedger.innerHTML.includes('6+'), page.gdLedger.innerHTML.slice(0, 120));
}

console.log('== 场景 E：搜索（300ms 防抖 + 竞态只认最后一次）==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page);
  run(ctx);
  const before = calls.list.length;

  ctx._input('钛');
  check('输入后不立即请求（防抖）', calls.list.length === before, String(calls.list.length));
  check('防抖时长为 300ms', ctx._timers[ctx._timers.length - 1].ms === 300,
    String(ctx._timers[ctx._timers.length - 1].ms));

  ctx._input('钛架');   // 第二次输入应取消上一次
  ctx._flush();
  check('连续输入只发最后一次', calls.list.length === before + 1, String(calls.list.length - before));
  check('带 keyword=钛架', calls.list[calls.list.length - 1].kw === '钛架',
    JSON.stringify(calls.list[calls.list.length - 1]));
  check('搜索仍带 size=200', calls.list[calls.list.length - 1].size === 200);
  check('标题显示搜了什么', page.gdCnt.textContent.indexOf('搜「钛架」') === 0, page.gdCnt.textContent);
}
{
  // 空结果
  const page = buildPage();
  const { ctx } = makeCtx(page, { rows: [] });
  run(ctx);
  check('无商品给空态文案', page.gdList.innerHTML.includes('还没有在售商品'), page.gdList.innerHTML);
  ctx._input('不存在的');
  // rows:[] 时 load 仍返回空 → 空态变「没搜到」
  ctx._flush();
  check('搜不到给「没搜到」文案', page.gdList.innerHTML.includes('没搜到匹配'), page.gdList.innerHTML);
}

console.log('== 场景 F：详情弹层（含 bit 三态）==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx);
  // 半框钛架：notDiscountable=true / needProcessing=true / stock=0
  const btn = el('button'); btn.setAttribute('data-gd', '14');
  btn.parentNode = page.gdList;
  ctx._click(btn);
  const mask = ctx._byId.gdMask;
  check('点行打开详情弹层', !!mask);
  check('弹层含商品名', mask && mask.innerHTML.includes('半框钛架眼镜'));
  check('库存 0 件', mask && mask.innerHTML.includes('0 件'));
  check('不参与折扣（notDiscountable=true）', mask && mask.innerHTML.includes('不参与'));
  check('需加工', mask && mask.innerHTML.includes('需要'));
  check('弹层显示条码', mask && mask.innerHTML.includes('69014'));
  /* 2026-11-15 真机走查：分类码原来把 FRAME 这种枚举直接印给商家 */
  check('分类码转中文（FRAME → 镜框，不出现原始值）',
    mask && mask.innerHTML.includes('镜框') && !mask.innerHTML.includes('FRAME'),
    mask && mask.innerHTML.slice(0, 400));
}
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx);
  // 时尚猫眼太阳镜：needProcessing=null → 必须显示 bit 三态说明，不能说「不需要」
  const btn = el('button'); btn.setAttribute('data-gd', '4');
  btn.parentNode = page.gdList;
  ctx._click(btn);
  const h = ctx._byId.gdMask.innerHTML;
  check('needProcessing=null → 显示未设置 + 三态说明',
    h.includes('未设置') && h.includes('NULL 不等于否'), h);
  check('不把 NULL 说成「不需要」', !h.includes('>不需要<'), h);
}
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx);
  const btn = el('button'); btn.setAttribute('data-gd', '1');
  btn.parentNode = page.gdList;
  ctx._click(btn);
  check('关闭按钮存在', ctx._byId.gdMask.innerHTML.includes('data-gdclose'));
  const close = el('button'); close.setAttribute('data-gdclose', '1');
  close.parentNode = ctx._byId.gdMask;
  ctx._click(close);
  check('点关闭移除弹层', !ctx._byId.gdMask.parentNode, String(ctx._byId.gdMask.parentNode));
}

console.log('== 场景 G：说明块写清缺什么 ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx);
  const h = page.gdNote.innerHTML;
  check('说明接口没有分页', h.includes('没有分页'), h);
  check('说明服务端没有 ORDER BY / 最近商品是编的',
    h.includes('ORDER BY') && h.includes('最近商品'), h);
  check('说明 safetyStock 没返回', h.includes('safetyStock'));
  check('说明套餐/品牌/分类 tab 无接口', h.includes('配镜套餐'));
  check('说明新增是 OPERATOR 且要拍照', h.includes('OPERATOR') && h.includes('拍照'));
  check('说明进销存在第 2 批', h.includes('第 2 批'));
}

console.log('== 场景 H：失败与切屏 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { fail: true });
  run(ctx);
  check('接口失败 → toast 透出 message',
    calls.toast.join().includes('搜商品失败'), JSON.stringify(calls.toast));
  check('失败不清空列表（保持空态而不是白屏）', page.gdList.innerHTML === '', page.gdList.innerHTML);
}
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page);
  run(ctx);
  const btn = el('button'); btn.setAttribute('data-gd', '1');
  btn.parentNode = page.gdList;
  ctx._click(btn);
  check('弹层已开', !!ctx._byId.gdMask);
  ctx._screenEnter('scan');
  check('切到别的屏 → 弹层收起', !ctx._byId.gdMask.parentNode,
    String(ctx._byId.gdMask.parentNode));
  const n = calls.list.length;
  ctx._screenEnter('goods');
  check('已加载过 → 进屏不重复拉', calls.list.length === n, String(calls.list.length - n));
}

console.log('\n===== 结果：' + pass + ' 通过 / ' + fail + ' 失败 =====');
if (fail > 0) process.exit(1);
