// page-biz.js 执行测试：node vm + 迷你 DOM（照 biz.html s-all 结构搭）+ 桩 AppToast。
// 验证点：未登录守卫并 return（不再往下跑）/ 已接真数据的条目不动 /
//         未实现条目标 data-pending 且副标题补「第 N 批」/ 批次归属（mkt→3、未登记→2）/
//         已接真数据的屏（aierp/pricezone/erpnew）一律不标不拦 /
//         顶部说明只插一次且计数正确 / 点击未实现项拦在捕获阶段 + toast 说明批次 /
//         点击已实现项不拦（交给 screens.js）/ 目录搜索按条目文字过滤并隐藏空分组 / 徽标显示命中数。
// 用法：node _tools/test_page_biz.js   （exit 1 = 有失败）
const fs = require('fs');
const vm = require('vm');
const path = require('path');

/* ---------- 迷你 DOM ---------- */
function descendants(n, out) {
  (n.children || []).forEach(c => { out.push(c); descendants(c, out); });
  return out;
}
function matchSimple(n, part) {
  if (part[0] === '.') return n.cls.includes(part.slice(1));
  if (part[0] === '#') return n.id === part.slice(1);
  if (part.indexOf('[') === 0) {
    const m = /^\[([\w-]+)(?:="([^"]*)")?\]$/.exec(part);
    if (!m) return false;
    if (n.attrs[m[1]] === undefined) return false;
    return m[2] === undefined ? true : n.attrs[m[1]] === m[2];
  }
  return n.tag === part.toLowerCase();
}
function findFirst(root, sel) {
  let cur = [root];
  sel.trim().split(/\s+/).forEach(part => {
    const next = [];
    cur.forEach(n => {
      descendants(n, []).forEach(d => { if (matchSimple(d, part)) next.push(d); });
    });
    cur = next;
  });
  return cur[0] || null;
}
function findAll(root, sel) {
  const all = descendants(root, []);
  const set = new Set();
  sel.split(',').map(x => x.trim()).forEach(part => {
    if (part === '.scroll > .grp' || part === '.scroll > .entry') {
      const cls = part.split('>')[1].trim().slice(1);
      all.forEach(n => {
        if (n.cls.includes(cls) && n.parentNode && n.parentNode.cls.includes('scroll')) set.add(n);
      });
      return;
    }
    if (part.indexOf('[data-go]') === 0) {
      all.forEach(n => { if (n.attrs['data-go'] !== undefined) set.add(n); });
      return;
    }
    all.forEach(n => { if (matchSimple(n, part)) set.add(n); });
  });
  return all.filter(n => set.has(n));   // 保持 DOM 顺序
}

function el(tag, cls, text) {
  const e = {
    tag: (tag || 'div').toLowerCase(),
    cls: (cls || '').split(/\s+/).filter(Boolean),
    _text: text === undefined ? '' : String(text), _html: '',
    children: [], attrs: {}, style: {}, _listeners: {},
    classList: null, parentNode: null, hidden: false, value: '',
    get textContent() {
      if (this.children.length) return this.children.map(c => c.textContent).join('');
      return this._text;
    },
    set textContent(v) { this._text = String(v); this.children = []; },
    get innerHTML() { return this._html; },
    set innerHTML(v) { this._html = String(v); },
    get firstChild() { return this.children[0] || null; },
    setAttribute(k, v) { this.attrs[k] = String(v); },
    getAttribute(k) { return this.attrs[k] === undefined ? null : this.attrs[k]; },
    removeAttribute(k) { delete this.attrs[k]; },
    get id() { return this.attrs.id === undefined ? '' : String(this.attrs.id); },
    set id(v) { this.attrs.id = String(v); },
    get className() { return this.cls.join(' '); },
    set className(v) { this.cls = String(v).split(/\s+/).filter(Boolean); },
    appendChild(c) { c.parentNode = this; this.children.push(c); return c; },
    insertBefore(c, ref) {
      c.parentNode = this;
      const i = ref ? this.children.indexOf(ref) : -1;
      if (i < 0) this.children.push(c); else this.children.splice(i, 0, c);
      return c;
    },
    removeChild(c) { this.children = this.children.filter(x => x !== c); c.parentNode = null; return c; },
    addEventListener(t, fn) { (this._listeners[t] = this._listeners[t] || []).push(fn); },
    removeEventListener() {},
    querySelector(s) { return findFirst(this, s); },
    querySelectorAll(s) { return findAll(this, s); },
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
    }
  };
  e.classList = {
    contains: c => e.cls.includes(c),
    add: c => { if (!e.cls.includes(c)) e.cls.push(c); },
    remove: c => { e.cls = e.cls.filter(x => x !== c); }
  };
  return e;
}

/* ---------- 搭 s-all（照 biz.html 的目录结构） ---------- */
function mkEntry(parent, go, title, sub) {
  const b = el('button', 'entry');
  if (go) b.setAttribute('data-go', go);
  parent.appendChild(b);
  const ic = el('span', 'ic'); b.appendChild(ic);
  const tx = el('div', 'tx'); b.appendChild(tx);
  const t = el('b', '', title); tx.appendChild(t);
  const s = el('small', '', sub || ''); tx.appendChild(s);
  return b;
}

/* 分组头：生成后是 <div class="grp"><b>标题</b><em></em></div>（计数由 JS 填） */
function mkGrp(parent, title) {
  const g = el('div', 'grp'); parent.appendChild(g);
  g.appendChild(el('b', '', title));
  g.appendChild(el('em', ''));
  return g;
}

function buildPage() {
  const scr = el('div', 'screen on'); scr.id = 's-all';
  const top = el('div', 'topbar'); scr.appendChild(top);
  const h1 = el('h1', '', '全部功能'); top.appendChild(h1);
  const cnt = el('span', 'act'); cnt.id = 'allCnt'; top.appendChild(cnt);
  const scroll = el('div', 'scroll'); scr.appendChild(scroll);
  const search = el('div', 'search'); scroll.appendChild(search);
  const badge = el('span', 'n', ''); search.appendChild(badge);
  const input = el('input'); search.appendChild(input);

  const g1 = mkGrp(scroll, '运营与交易');
  const e1 = mkEntry(scroll, 'orders', '订单管理', '11 单今日');
  const e2 = mkEntry(scroll, 'aierp', '入库单', '扫码入库');
  const e3 = mkEntry(scroll, 'tryon', '试戴顾客', '待跟进');
  const e4 = mkEntry(scroll, 'mkt', '营销活动', '券 / 秒杀');

  const g2 = mkGrp(scroll, '系统');
  const e5 = mkEntry(scroll, 'sys', '系统参数', '字典');
  const e6 = mkEntry(scroll, 'noSuchScreen', '未登记功能', '谁也没登记');

  // AI 组：aipick/chat 是已接的真链路（智能开单）；ai/airoster/aiconf 没有任何脚本渲染，
  // 是预览稿硬编码（s-ai 那屏写着 GEO 提及率 41%、扣费 ¥0.86）—— 必须变灰。
  const g3 = mkGrp(scroll, 'AI');
  const e7 = mkEntry(scroll, 'aipick', 'AI 助手', '今天想做什么');
  const e8 = mkEntry(scroll, 'chat', '智能开单', '拍验光单');
  const e9 = mkEntry(scroll, 'ai', '数字员工', '流水线');
  const e10 = mkEntry(scroll, 'airoster', '员工名册', '真实产出');
  const e11 = mkEntry(scroll, 'aiconf', '员工配置', '品牌信息');
  // 没有副标题的条目：markAll 要给它补一个，否则置灰了说不出原因
  const e12 = mkEntry(scroll, 'pricezone', '价格专区', '');
  e12.querySelector('.tx').removeChild(e12.querySelector('.tx small'));

  return { scr, scroll, search, badge, input, cnt, g1, g2, g3,
           entries: { orders: e1, aierp: e2, tryon: e3, mkt: e4, sys: e5, unknown: e6,
                      aipick: e7, chat: e8, ai: e9, airoster: e10, aiconf: e11,
                      pricezone: e12 } };
}

/* ---------- 桩 ---------- */
function makeCtx(page, opts) {
  opts = opts || {};
  const calls = { toast: [], go: [] };
  const handlers = {};

  const ctx = {
    window: {},
    AppFmt: { esc: s => String(s == null ? '' : s), money: () => null, dash: v => v },
    AppToken: { get: () => (opts.loggedOut ? null : 'tok') },
    AppGo: u => { calls.go.push(String(u)); },
    AppToast: m => { calls.toast.push(String(m)); },
    location: { pathname: '/biz.html', hash: '', search: '' },
    document: {
      getElementById: id => (id === 's-all' ? page.scr : (id === 'allCnt' ? page.cnt : null)),
      createElement: t => el(t),
      addEventListener: (t, fn, capture) => {
        (handlers[t] = handlers[t] || []).push({ fn, capture: !!capture });
      }
    },
    console
  };
  ctx._input = v => {
    page.input.value = v;
    const ev = { target: page.input };
    (handlers.input || []).forEach(h => h.fn(ev));
  };
  // 回放点击：先跑捕获阶段的处理器，若被阻止则不跑冒泡（模拟真浏览器 + screens.js 的冒泡委托）
  ctx._click = target => {
    let stopped = false;
    const ev = {
      target, defaultPrevented: false,
      preventDefault() { this.defaultPrevented = true; },
      stopPropagation() { stopped = true; }
    };
    ev.closest = s => target.closest(s);
    (handlers.click || []).filter(h => h.capture).forEach(h => h.fn(ev));
    if (!stopped) {
      (handlers.click || []).filter(h => !h.capture).forEach(h => h.fn(ev));
    }
    return { stopped, defaultPrevented: ev.defaultPrevented };
  };
  return { ctx, calls };
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ok  ' + name); }
  else { fail++; console.log('  FAIL ' + name + (detail ? ' :: ' + detail : '')); }
}
function run(ctx) {
  const js = fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split-src', 'page-biz.js'), 'utf8');
  vm.runInNewContext(js, ctx, { filename: 'page-biz.js' });
}

/* ================= 用例 ================= */
console.log('== 场景 A：未登录守卫 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { loggedOut: true });
  run(ctx);
  check('未登录跳登录页带 ret', calls.go.length === 1 && calls.go[0].indexOf('login.html?ret=') === 0,
    JSON.stringify(calls.go));
  check('未登录时不执行 markAll（用未登记条目验证，它现在才会被标批次）',
    page.entries.unknown.getAttribute('data-pending') === null,
    String(page.entries.unknown.getAttribute('data-pending')));
}

console.log('== 场景 B：已接真数据的条目不标 · 未实现的标批次 ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx);
  check('orders 已接（不标 data-pending）', page.entries.orders.getAttribute('data-pending') === null);
  check('tryon 已接（不标）', page.entries.tryon.getAttribute('data-pending') === null);
  check('aierp 已接真数据（不标 data-pending）',
    page.entries.aierp.getAttribute('data-pending') === null,
    String(page.entries.aierp.getAttribute('data-pending')));
  check('pricezone 已接真数据（不标 data-pending）',
    page.entries.pricezone.getAttribute('data-pending') === null,
    String(page.entries.pricezone.getAttribute('data-pending')));
  check('mkt 标第 3 批', page.entries.mkt.getAttribute('data-pending') === '3',
    String(page.entries.mkt.getAttribute('data-pending')));
  check('sys 标第 3 批', page.entries.sys.getAttribute('data-pending') === '3');
  check('未登记的屏按第 2 批兜底', page.entries.unknown.getAttribute('data-pending') === '2',
    String(page.entries.unknown.getAttribute('data-pending')));

  check('aierp 已接，副标题不被补批次',
    page.entries.aierp.querySelector('.tx small').textContent === '扫码入库',
    page.entries.aierp.querySelector('.tx small').textContent);
  check('已接项的副标题不被改',
    page.entries.orders.querySelector('.tx small').textContent === '11 单今日',
    page.entries.orders.querySelector('.tx small').textContent);

  // ---- AI 组：aipick/chat 已接真链路，ai/airoster/aiconf 是硬编码假数据 ----
  check('aipick 已接（智能开单入口，不标）',
    page.entries.aipick.getAttribute('data-pending') === null,
    String(page.entries.aipick.getAttribute('data-pending')));
  check('chat 已接（智能开单，不标）',
    page.entries.chat.getAttribute('data-pending') === null,
    String(page.entries.chat.getAttribute('data-pending')));
  // 2026-11-13：ai（GEO）/ airoster（名册）已接 App 真数据 → 不再标批次（2026-11-15 修正本断言）
  check('ai 已接真数据（不标 data-pending）',
    page.entries.ai.getAttribute('data-pending') === null,
    String(page.entries.ai.getAttribute('data-pending')));
  check('airoster 已接真数据（不标）',
    page.entries.airoster.getAttribute('data-pending') === null,
    String(page.entries.airoster.getAttribute('data-pending')));
  check('aiconf 配置仍标第 3 批',
    page.entries.aiconf.getAttribute('data-pending') === '3',
    String(page.entries.aiconf.getAttribute('data-pending')));

  const note = page.scr.querySelector('.allnote');
  check('顶部插入说明块', !!note);
  // 计数不许写死：按 DOM 里真正带 data-pending 的条目算，加了/接了屏都能自证
  const pendingCnt = Array.prototype.filter.call(
    page.scr.querySelectorAll('[data-go]'), e => e.getAttribute('data-pending')).length;
  check('说明块计数 = DOM 实际未实现数（' + pendingCnt + ' 个）',
    note && note.innerHTML.indexOf(pendingCnt + ' 个入口') >= 0, note && note.innerHTML);
  check('说明块列出已接的模块', note && note.innerHTML.includes('工作台') && note.innerHTML.includes('商品'));
  check('pricezone 已接真数据，不再被补「第 2 批」副标题',
    !page.entries.pricezone.querySelector('.tx small'),
    page.entries.pricezone.querySelector('.tx small')
    && page.entries.pricezone.querySelector('.tx small').textContent);
}

console.log('== 场景 C：点击拦截 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page);
  run(ctx);
  // aierp / pricezone 已进 READY，不能再拿它们当「未实现项」样例；
  // 未登记的 unknown 走 batchOf 兜底仍属第 2 批，点击拦截语义不变。
  const r = ctx._click(page.entries.unknown);
  check('未实现项：阻止默认 + 阻止冒泡（screens.js 拿不到）',
    r.stopped === true && r.defaultPrevented === true, JSON.stringify(r));
  check('未实现项：toast 说明批次与电脑端',
    calls.toast.length === 1 && calls.toast[0].indexOf('第 2 批') > 0
    && calls.toast[0].indexOf('电脑端') > 0, JSON.stringify(calls.toast));
  check('toast 里带功能名', (calls.toast[0] || '').indexOf('未登记功能') > 0,
    JSON.stringify(calls.toast));

  // 顺带钉住本次需求：已接真数据的两屏点进去不该再被拦
  const rA = ctx._click(page.entries.aierp);
  const rP = ctx._click(page.entries.pricezone);
  check('aierp 已接：点击不拦、不弹批次 toast',
    rA.stopped === false && rP.stopped === false && calls.toast.length === 1,
    JSON.stringify({ rA, rP, toast: calls.toast }));

  const r2 = ctx._click(page.entries.orders);
  check('已实现项：不拦（交给 screens.js 跳转）',
    r2.stopped === false && calls.toast.length === 1, JSON.stringify(r2));
}

console.log('== 场景 D：目录搜索 ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx);

  ctx._input('入库');
  check('搜「入库」→ aierp 可见', page.entries.aierp.style.display !== 'none',
    String(page.entries.aierp.style.display));
  check('搜「入库」→ orders 隐藏', page.entries.orders.style.display === 'none',
    String(page.entries.orders.style.display));
  check('徽标显示命中数', page.badge.textContent === '找到 1', page.badge.textContent);

  ctx._input('系统');
  check('搜「系统」→ sys 可见', page.entries.sys.style.display !== 'none');
  check('搜「系统」→ 第一个分组标题被隐藏（组内无命中）',
    page.g1.style.display === 'none', String(page.g1.style.display));
  check('搜「系统」→ 第二个分组标题保留', page.g2.style.display !== 'none');

  ctx._input('');
  check('清空 → 全部恢复', page.entries.orders.style.display !== 'none'
    && page.g1.style.display !== 'none' && page.badge.textContent === '3 组',
    page.badge.textContent);
}

console.log('== 场景 E：目录计数由 DOM 算，不写死 ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx);
  check('topbar 总数 = 实际条目数（12 条，不是预览稿的 61）',
    page.cnt.textContent === '12', page.cnt.textContent);
  check('分组计数按组算：运营与交易 4',
    page.g1.querySelector('em').textContent === '4', page.g1.querySelector('em').textContent);
  check('分组计数按组算：系统 2',
    page.g2.querySelector('em').textContent === '2', page.g2.querySelector('em').textContent);
  check('分组计数按组算：AI 6',
    page.g3.querySelector('em').textContent === '6', page.g3.querySelector('em').textContent);

  // 搜索后再清空，badge 回到真实组数（旧代码写死 '9 组'，与真实 3 组不符）
  ctx._input('入库');
  check('搜索结果徽标优先显示命中数', page.badge.textContent === '找到 1', page.badge.textContent);
  ctx._input('');
  check('清空后回到真实组数 3 组', page.badge.textContent === '3 组', page.badge.textContent);
}

console.log('== 场景 F：生成的 biz.html 里目录副标题不许有数字 ==');
{
  const html = fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split', 'biz.html'), 'utf8');
  const i = html.indexOf('<div class="screen" id="s-all">');
  const j = html.indexOf('<div class="screen"', i + 10);
  const blk = html.slice(i, j > 0 ? j : html.length);

  const entries = blk.match(/<button class="entry"[\s\S]*?<\/button>/g) || [];
  /* 2026-11-09 更正：实际 64 条（此前断言写 63，是更早一轮的口径，未随目录更新）。
   * 2026-11-09 二次更正：接 s-revcust 时在「财务」组补了一条入口 → 65 条。
   * 这条数字每加一个目录入口就要改，别让它变成「反正红了就改大一点」的橡皮数字。
     设计文档的覆盖承诺就是「9 组 64 项」，这里断言 == 64 才与承诺一致。 */
  check('目录条目 65 条', entries.length === 65, String(entries.length));
  check('9 个分组头（分组不能丢）',
    (blk.match(/<div class="grp"/g) || []).length === 9,
    String((blk.match(/<div class="grp"/g) || []).length));
  check('每条都还带 data-go（重写副标题不许弄丢跳转参数）',
    entries.filter(s => s.indexOf('data-go="') < 0).length === 0);
  const noSub = entries.filter(s => s.indexOf('<small>') < 0);
  check('每条都有副标题（说明这功能做什么）', noSub.length === 0,
    noSub.map(s => (/<b>([^<]+)<\/b>/.exec(s) || [])[1]).join(','));
  const withNum = entries.filter(s => /<small>[^<]*[0-9¥%][^<]*<\/small>/.test(s));
  check('副标题里没有数字 / 金额 / 百分比（不许写死「11 单今日」「提及率 41%」）',
    withNum.length === 0, withNum.map(s => (/<small>([^<]*)<\/small>/.exec(s) || [])[1]).join(' | '));
  check('分组计数已清空（交给 page-biz.js 现算）',
    !/<div class="grp"[^>]*><b>[^<]+<\/b><em>\d+<\/em>/.test(blk));
  check('topbar 总数是空容器 #allCnt', blk.indexOf('<span class="act" id="allCnt"></span>') > 0);
  check('搜索框徽标是空容器', /<span class="n"><\/span>/.test(blk));
}

console.log('\n===== 结果：' + pass + ' 通过 / ' + fail + ' 失败 =====');
if (fail > 0) process.exit(1);
