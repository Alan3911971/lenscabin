/**
 * page-bizhome.js（经营首页 / biz 页默认屏）零依赖运行时单测
 *
 * 范式照 _tools/test_page_biz.js：node 内置 fs/path/vm + 手写迷你 DOM + 桩全局，
 * 不引入 jsdom / 不装任何 npm 包。用法：
 *     node _tools/test_page_bizhome.js      （exit 1 = 有失败）
 *
 * 锁的行为（坑 #256 / #257 / #259 与规矩 316 / 317 / 321）：
 *   B1 分组徽标计数 == #bzDecide .entry 条数，严格 1:1，空态块不计入（坑 #256）。
 *      覆盖「全空」与「只剩一类待办（内容待审）」两个边界 —— 旧口径会写 0 却列一条。
 *   B2 board/stats 返回 success !== true 时静默降级「— / 店长可见」，不弹 toast、
 *      不按 role 字符串预判，由服务端裁决（规矩 316）；其余三块独立不受影响。
 *   B3 默认屏 class="screen on" 时脚本自己直接 load，不等 screen:enter（坑 #257）。
 *
 * 中间证据（规矩 321）：四个请求全部记录 (method, key)，断言「请求确实发出」；
 * 所有 mock 响应第一行就带 success（坑 #259），并有自检断言防测试自身假绿。
 */
const fs = require('fs');
const vm = require('vm');
const path = require('path');

const SRC = path.join(__dirname, '..', '_app_v2', 'split-src', 'page-bizhome.js');

/* ==================== 迷你 DOM ==================== */
function unesc(s) {
  return String(s).replace(/&lt;/g, '<').replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"').replace(/&#39;/g, "'")
    .replace(/&amp;/g, '&');
}

function el(tag, cls) {
  const e = {
    tag: (tag || 'div').toLowerCase(),
    cls: (cls || '').split(/\s+/).filter(Boolean),
    _text: '', _html: '',
    children: [], attrs: {}, style: {}, _listeners: {},
    parentNode: null, value: '', hidden: false,
    get textContent() {
      if (this._html) return unesc(this._html.replace(/<[^>]*>/g, ''));
      return this._text + this.children.map(c => c.textContent).join('');
    },
    set textContent(v) { this._text = String(v); this._html = ''; this.children = []; },
    get innerHTML() { return this._html; },
    set innerHTML(v) { parseHTML(this, v); },
    get firstChild() { return this.children[0] || null; },
    get id() { return this.attrs.id === undefined ? '' : String(this.attrs.id); },
    set id(v) { this.attrs.id = String(v); },
    get className() { return this.cls.join(' '); },
    set className(v) { this.cls = String(v).split(/\s+/).filter(Boolean); },
    get disabled() { return this.attrs.disabled !== undefined; },
    setAttribute(k, v) { this.attrs[k] = String(v); },
    getAttribute(k) { return this.attrs[k] === undefined ? null : this.attrs[k]; },
    removeAttribute(k) { delete this.attrs[k]; },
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
    querySelector(s) { return queryAll(this, s)[0] || null; },
    querySelectorAll(s) { return queryAll(this, s); },
    closest(sel) {
      const groups = String(sel).split(',').map(x => x.trim()).filter(Boolean);
      let node = e;
      while (node) {
        for (let gi = 0; gi < groups.length; gi++) {
          const parts = groups[gi].split(/\s+/);
          if (!matchCompound(node, parts[parts.length - 1])) continue;
          let k = parts.length - 2, p = node.parentNode, ok = true;
          while (k >= 0 && p) {
            if (matchCompound(p, parts[k])) k--;
            p = p.parentNode;
          }
          if (k >= 0) ok = false;
          if (ok) return node;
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

function descendants(n, out) {
  (n.children || []).forEach(c => { out.push(c); descendants(c, out); });
  return out;
}

function matchCompound(n, comp) {
  let i = 0;
  while (i < comp.length) {
    const c = comp[i];
    if (c === '#') {
      let j = i + 1; while (j < comp.length && /[\w-]/.test(comp[j])) j++;
      if (n.id !== comp.slice(i + 1, j)) return false;
      i = j;
    } else if (c === '.') {
      let j = i + 1; while (j < comp.length && /[\w-]/.test(comp[j])) j++;
      if (!n.cls.includes(comp.slice(i + 1, j))) return false;
      i = j;
    } else if (c === '[') {
      const j = comp.indexOf(']', i);
      if (j < 0) return false;
      const am = /^([\w-]+)(?:\s*=\s*"([^"]*)")?$/.exec(comp.slice(i + 1, j));
      if (!am) return false;
      if (n.attrs[am[1]] === undefined) return false;
      if (am[2] !== undefined && n.attrs[am[1]] !== am[2]) return false;
      i = j + 1;
    } else if (/[a-zA-Z]/.test(c)) {
      let j = i; while (j < comp.length && /[\w-]/.test(comp[j])) j++;
      if (n.tag !== comp.slice(i, j).toLowerCase()) return false;
      i = j;
    } else {
      i++;
    }
  }
  return true;
}

function queryAll(root, sel) {
  const groups = String(sel).split(',').map(x => x.trim()).filter(Boolean);
  const all = descendants(root, []);
  const set = new Set();
  groups.forEach(g => {
    const parts = g.split(/\s+/);
    const last = parts[parts.length - 1];
    all.forEach(n => {
      if (!matchCompound(n, last)) return;
      let k = parts.length - 2, p = n.parentNode, ok = true;
      while (k >= 0 && p) {
        if (matchCompound(p, parts[k])) k--;
        p = p.parentNode;
      }
      if (k >= 0) ok = false;
      if (ok) set.add(n);
    });
  });
  return all.filter(n => set.has(n));
}

function parseHTML(parent, html) {
  html = String(html == null ? '' : html);
  parent._html = html;
  parent._text = '';
  parent.children = [];
  const stack = [parent];
  const VOID = { input: 1, br: 1, img: 1, hr: 1, meta: 1, link: 1,
                 source: 1, area: 1, base: 1, col: 1, embed: 1, param: 1, track: 1, wbr: 1 };
  const tagRe = /<(\/)?([a-zA-Z][\w-]*)((?:\s[^<>]*?)?)\s*(\/)?>/g;
  let last = 0, m;
  function pushText(s) {
    if (!s) return;
    const n = el('#text');
    n._text = unesc(s);
    stack[stack.length - 1].appendChild(n);
  }
  while ((m = tagRe.exec(html)) !== null) {
    if (m.index > last) pushText(html.slice(last, m.index));
    last = tagRe.lastIndex;
    const closing = m[1] === '/';
    const tag = m[2].toLowerCase();
    const attrStr = m[3] || '';
    const selfClose = m[4] === '/';
    if (closing) {
      for (let i = stack.length - 1; i > 0; i--) {
        if (stack[i].tag === tag) { stack.length = i; break; }
      }
      continue;
    }
    const n = el(tag);
    const attrRe = /([\w:-]+)(?:\s*=\s*"([^"]*)")?/g;
    let am;
    while ((am = attrRe.exec(attrStr)) !== null) {
      n.setAttribute(am[1], am[2] === undefined ? '' : unesc(am[2]));
    }
    // class 属性必须同步到 cls 数组，否则 .entry / .g 这类类选择器匹配不到
    if (n.attrs.class !== undefined) {
      n.cls = String(n.attrs.class).split(/\s+/).filter(Boolean);
    }
    stack[stack.length - 1].appendChild(n);
    if (!VOID[tag] && !selfClose) stack.push(n);
  }
  if (last < html.length) pushText(html.slice(last));
}

/* ==================== 静态 DOM（照 s-biz 真值容器） ==================== */
function buildPage(on) {
  const docRoot = el('#document');
  const scr = el('div', 'screen' + (on === false ? '' : ' on'));
  scr.id = 's-biz';
  docRoot.appendChild(scr);
  function box(id) { const n = el('div'); n.id = id; scr.appendChild(n); return n; }
  return {
    docRoot: docRoot, scr: scr,
    amt: box('bzAmt'), ord: box('bzOrd'), zySub: box('bzZySub'),
    mem: box('bzMem'), inn: box('bzIn'), div: box('bzDiv'),
    fis: box('bzFis'), wd: box('bzWd'),
    aibar: box('aibar'), todoN: box('bzTodoN'),
    decide: box('bzDecide'), note: box('bzNote')
  };
}

/* ==================== mock 响应工厂（每个第一行都是 success） ==================== */
function todo(p, pk, pr, rf) {
  return { success: true, counts: {
    pendingDelivery: p, readyPickup: pk, pendingProcess: pr, refundReview: rf
  } };
}
function fis(n) {
  return { success: true, list: [], total: n, pendingCount: n,
    pendingAmount: n ? 120 : 0 };
}
function board(ok, audit) {
  if (!ok) return { success: false, error: '无权查看经营数据（需要店长权限）' };
  return { success: true, kpi: {
    '今日交易额': ['¥3,575.00', '累计 ¥18,240.00'],
    '今日订单数': ['2', '累计 88 笔'],
    '297分红待结': ['¥0.00', '297 结算单待分金额'],
    '裂变新增': ['3', '本月新增，累计 5 人'],
    '待审核内容': [String(audit === undefined ? 2 : audit), '待审 + 审核中'],
    '提现处理中': ['1', '待审核提现申请'],
    '在岗导购': ['3', '人均订单 29.3 笔']
  } };
}
function my(role) { return { success: true, profile: { role: role || 'MANAGER' } }; }

function mkSpec(kw) {
  return Object.assign({
    todo: todo(2, 1, 3, 1),
    fis: fis(1),
    board: board(true, 2),
    my: my('MANAGER')
  }, kw || {});
}

/* ==================== 上下文桩 ==================== */
function makeCtx(page, spec, opts) {
  opts = opts || {};
  const calls = [], toasts = [], handlers = {}, roleCalls = [];
  const byId = {};
  descendants(page.docRoot, []).forEach(n => { if (n.id) byId[n.id] = n; });

  const ctx = {
    console: console,
    window: {},
    location: { pathname: '/biz.html', search: '', hash: '' },
    AppToken: { get: () => (opts.loggedOut ? null : 'preview-token') },
    AppGo: u => { calls.push({ method: 'NAV', key: 'go', url: String(u) }); },
    AppToast: m => { toasts.push(String(m)); },
    AppFmt: {
      esc: s => String(s == null ? '' : s)
        .replace(/&/g, '&amp;').replace(/</g, '&lt;')
        .replace(/>/g, '&gt;').replace(/"/g, '&quot;'),
      money: v => (v === null || v === undefined || v === '') ? null
        : (isNaN(Number(v)) ? null : '¥' + Number(v).toFixed(2)),
      dash: v => (v === null || v === undefined || v === '') ? '—' : String(v)
    },
    // 若将来加了「前端解析 role 再决定发不发 boardStats」，这个桩会被调用
    AppRoleGuard: {
      has: a => { roleCalls.push(['has', a]); return false; },
      allow: a => { roleCalls.push(['allow', a]); return false; },
      can: a => { roleCalls.push(['can', a]); return false; }
    },
    AppApi: {
      todo: () => { calls.push({ method: 'GET', key: 'todo' }); return Promise.resolve(spec.todo); },
      fissionWithdraws: q => { calls.push({ method: 'GET', key: 'fis', q: q }); return Promise.resolve(spec.fis); },
      my: () => { calls.push({ method: 'GET', key: 'my' }); return Promise.resolve(spec.my); },
      boardStats: () => { calls.push({ method: 'GET', key: 'board' }); return Promise.resolve(spec.board); }
    },
    document: {
      getElementById: id => byId[id] || null,
      createElement: t => el(t),
      querySelector: s => queryAll(page.docRoot, s)[0] || null,
      querySelectorAll: s => queryAll(page.docRoot, s),
      addEventListener: (t, fn, capture) => {
        (handlers[t] = handlers[t] || []).push({ fn: fn, capture: !!capture });
      }
    }
  };
  ctx._click = target => {
    const ev = {
      target: target, defaultPrevented: false, stopped: false,
      preventDefault() { this.defaultPrevented = true; },
      stopPropagation() { this.stopped = true; }
    };
    (handlers.click || []).forEach(h => h.fn(ev));
    return ev;
  };
  ctx._screenEnter = id => {
    (handlers['screen:enter'] || []).forEach(h => h.fn({ detail: { id: id, params: {} } }));
  };
  return { ctx: ctx, calls: calls, toasts: toasts, roleCalls: roleCalls, handlers: handlers };
}

function run(ctx, src) {
  vm.runInNewContext(src, ctx, { filename: 'page-bizhome.js' });
}

/* ==================== 断言工具 ==================== */
let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ok  ' + name); }
  else { fail++; console.log('  FAIL ' + name + (detail !== undefined ? ' :: ' + detail : '')); }
}
const flush = async () => {
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
};
const countCall = (calls, method, key) =>
  calls.filter(c => c.method === method && c.key === key).length;
const lastCall = (calls, method, key) => {
  for (let i = calls.length - 1; i >= 0; i--) {
    if (calls[i].method === method && calls[i].key === key) return calls[i];
  }
  return null;
};
const entryCount = page => page.decide.querySelectorAll('.entry').length;

/* ==================== 用例 ==================== */
(async function main() {
  const src = fs.readFileSync(SRC, 'utf8');

  console.log('== 场景 0：未登录守卫 ==');
  {
    const page = buildPage(true);
    const { ctx, calls } = makeCtx(page, mkSpec(), { loggedOut: true });
    run(ctx, src);
    await flush();
    check('未登录跳登录页', countCall(calls, 'NAV', 'go') === 1, JSON.stringify(calls));
    check('未登录不发四个接口', calls.filter(c => c.method !== 'NAV').length === 0,
      JSON.stringify(calls));
  }

  console.log('== 场景 1：默认屏 class="screen on" 自己直接 load（坑 #257） ==');
  {
    const page = buildPage(true);
    const spec = mkSpec();
    const { ctx, calls } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    check('未派发 screen:enter 也发了 todo 请求', countCall(calls, 'GET', 'todo') === 1,
      JSON.stringify(calls));
    check('未派发 screen:enter 也发了提现请求', countCall(calls, 'GET', 'fis') === 1);
    check('未派发 screen:enter 也发了 board/stats 请求', countCall(calls, 'GET', 'board') === 1);
    check('未派发 screen:enter 也发了 my 请求', countCall(calls, 'GET', 'my') === 1);
    check('四个请求各发一次（一次 load）',
      countCall(calls, 'GET', 'todo') === 1 && countCall(calls, 'GET', 'fis') === 1 &&
      countCall(calls, 'GET', 'board') === 1 && countCall(calls, 'GET', 'my') === 1,
      JSON.stringify(calls));
    check('提现列表请求带 status:PENDING',
      !!lastCall(calls, 'GET', 'fis') && lastCall(calls, 'GET', 'fis').q.status === 'PENDING',
      JSON.stringify(lastCall(calls, 'GET', 'fis')));
    check('mock 响应全部带 success 字段（坑 #259 自检）',
      Object.keys(spec).every(k => spec[k] && Object.prototype.hasOwnProperty.call(spec[k], 'success')),
      Object.keys(spec).filter(k => !spec[k] || !Object.prototype.hasOwnProperty.call(spec[k], 'success')).join(','));
    check('默认屏渲染完成（aibar 四格）', page.aibar.querySelectorAll('.g').length === 4,
      String(page.aibar.querySelectorAll('.g').length));
  }

  console.log('== 场景 1b：非默认屏不主动 load，靠 screen:enter；再进屏不重复发请求 ==');
  {
    const page = buildPage(false);
    const { ctx, calls } = makeCtx(page, mkSpec());
    run(ctx, src);
    await flush();
    check('无 on 时脚本尾部不主动发请求', calls.filter(c => c.method !== 'NAV').length === 0,
      JSON.stringify(calls));
    ctx._screenEnter('biz');
    await flush();
    check('screen:enter(biz) 后四个接口都发', 
      countCall(calls, 'GET', 'todo') === 1 && countCall(calls, 'GET', 'fis') === 1 &&
      countCall(calls, 'GET', 'board') === 1 && countCall(calls, 'GET', 'my') === 1,
      JSON.stringify(calls));
    ctx._screenEnter('cash');
    await flush();
    check('screen:enter(cash) 不触发本屏取数',
      countCall(calls, 'GET', 'todo') === 1, JSON.stringify(calls));
    ctx._screenEnter('biz');
    await flush();
    check('再次进入 biz 只重渲染，不重复打四个接口',
      countCall(calls, 'GET', 'todo') === 1 && countCall(calls, 'GET', 'board') === 1,
      JSON.stringify(calls));
  }

  console.log('== 场景 2：board/stats 可用（店长）时真值落位，不造数 ==');
  {
    const page = buildPage(true);
    const { ctx } = makeCtx(page, mkSpec());
    run(ctx, src);
    await flush();
    check('今日交易额取 board kpi[0]', page.amt.textContent === '¥3,575.00', page.amt.textContent);
    check('今日订单数取 board kpi[0]', page.ord.textContent === '今日 2 单', page.ord.textContent);
    check('裂变新增按「本月」口径，不冒充今日',
      page.fis.textContent === '本月 3 人', page.fis.textContent);
    check('提现待审取 fission 的 pendingCount', page.wd.textContent === '1 笔待审',
      page.wd.textContent);
    check('会员档案没有总数接口，显示「—」不造数', page.mem.textContent === '—',
      page.mem.textContent);
    check('入会会员显示「—」不造数', page.inn.textContent === '—', page.inn.textContent);
    check('297 分红待结取 board kpi', page.div.textContent === '¥0.00', page.div.textContent);
    check('知遇会员副标题不残留「297 入会」写死数',
      page.zySub.textContent === '6 项后台管理', page.zySub.textContent);
    check('AI 常驻带渲染四格', page.aibar.querySelectorAll('.g').length === 4);
    check('页脚口径说明已渲染', page.note.innerHTML.includes('数据口径'));
  }

  console.log('== 场景 3：board/stats success !== true 静默降级（规矩 316） ==');
  {
    const cases = [
      { tag: 'success:false', board: board(false), role: 'GUIDE' },
      { tag: '缺 success 字段', board: { kpi: { '今日交易额': ['¥3,575.00'] } }, role: 'GUIDE' },
      { tag: 'success:true 但无 kpi', board: { success: true }, role: 'GUIDE' },
      { tag: 'role 是店长但服务端仍失败', board: board(false), role: 'MANAGER' }
    ];
    for (const c of cases) {
      const page = buildPage(true);
      const spec = mkSpec({ board: c.board, my: my(c.role) });
      const { ctx, calls, toasts, roleCalls } = makeCtx(page, spec);
      run(ctx, src);
      await flush();
      const t = '[' + c.tag + '] ';
      check(t + '门头金额静默降级为「—」', page.amt.textContent === '—', page.amt.textContent);
      check(t + '门头订单显示「店长可见」', page.ord.textContent === '店长可见',
        page.ord.textContent);
      check(t + '不弹任何 toast', toasts.length === 0, JSON.stringify(toasts));
      check(t + 'board/stats 请求确实发出（服务端裁决，不预判）',
        countCall(calls, 'GET', 'board') === 1, JSON.stringify(calls));
      check(t + 'my 请求也发出（身份只用于说明，不参与权限预判）',
        countCall(calls, 'GET', 'my') === 1);
      check(t + '没有调用前端角色守卫', roleCalls.length === 0, JSON.stringify(roleCalls));
      check(t + '页脚写明「经营大屏指标当前不可读」',
        page.note.innerHTML.includes('经营大屏指标当前不可读'));
      check(t + '分红待结降级为「—」', page.div.textContent === '—', page.div.textContent);
      check(t + '裂变新增降级为「—」', page.fis.textContent === '—', page.fis.textContent);
      check(t + '其余块独立：aibar 仍是四格',
        page.aibar.querySelectorAll('.g').length === 4);
      check(t + '其余块独立：待办列表仍按 todo 渲染',
        entryCount(page) > 0, String(entryCount(page)));
      check(t + '其余块独立：提现待审仍显示真值', page.wd.textContent === '1 笔待审',
        page.wd.textContent);
    }
    check('源码里没有 role 字符串预判分支（静态补证，闭包内无法运行时穷举）',
      !/\.role\s*[!=]==?|profile\.role|AppRoleGuard\s*\.|role\s*===\s*['"]/.test(src));
    check('源码按 r.success === true && r.kpi 裁决 board 状态',
      /r\.success\s*===\s*true\s*&&\s*r\.kpi/.test(src));
  }

  console.log('== 场景 4：分组徽标计数 == #bzDecide .entry 条数（坑 #256） ==');
  {
    const cases = [
      { tag: '正常：四组待办 4 + 提现 1 + 内容 1 = 6', spec: mkSpec(), n: 6 },
      { tag: '全空：0 条 + 空态块', spec: mkSpec({
        todo: todo(0, 0, 0, 0), fis: fis(0), board: board(true, 0) }), n: 0 },
      { tag: '只剩内容待审 1 条（旧口径会写 0）', spec: mkSpec({
        todo: todo(0, 0, 0, 0), fis: fis(0), board: board(true, 2) }), n: 1 },
      { tag: '只剩一组待办 1 条', spec: mkSpec({
        todo: todo(2, 0, 0, 0), fis: fis(0), board: board(true, 0) }), n: 1 },
      { tag: 'board 不可用时只剩提现 1 条', spec: mkSpec({
        todo: todo(0, 0, 0, 0), fis: fis(2), board: board(false) }), n: 1 }
    ];
    for (const c of cases) {
      const page = buildPage(true);
      const { ctx } = makeCtx(page, c.spec);
      run(ctx, src);
      await flush();
      const n = entryCount(page);
      const t = '[' + c.tag + '] ';
      check(t + '.entry 实际条数 == 期望 ' + c.n, n === c.n, String(n));
      check(t + '分组徽标严格 1:1 等于 .entry 条数',
        page.todoN.textContent === String(n),
        '徽标=' + page.todoN.textContent + ' entry=' + n);
      check(t + '徽标是纯条数（不带「单/笔」单位，规矩 317）',
        /^\d+$/.test(page.todoN.textContent),
        '徽标=' + page.todoN.textContent);
    }
    // 空态块不计入：数 .entry 而不是 children.length
    const emptyPage = buildPage(true);
    const emptySpec = mkSpec({ todo: todo(0, 0, 0, 0), fis: fis(0), board: board(true, 0) });
    const { ctx } = makeCtx(emptyPage, emptySpec);
    run(ctx, src);
    await flush();
    check('全空时 #bzDecide 有 1 个空态块（children.length===1）',
      emptyPage.decide.children.length === 1, String(emptyPage.decide.children.length));
    check('全空时 .entry 数为 0（空态块不计入）', entryCount(emptyPage) === 0,
      String(entryCount(emptyPage)));
    check('全空时徽标为 0 而不是把空态块算成 1',
      emptyPage.todoN.textContent === '0', emptyPage.todoN.textContent);
    check('全空时显示「现在没有需要你决定」空态文案',
      emptyPage.decide.innerHTML.includes('现在没有需要你决定'));
  }

  console.log('== 场景 5：页脚「重新读取」再打一遍四个接口 ==');
  {
    const page = buildPage(true);
    const { ctx, calls } = makeCtx(page, mkSpec());
    run(ctx, src);
    await flush();
    const before = calls.length;
    const btn = page.note.querySelector('[data-bzact="reload"]');
    check('页脚渲染「重新读取」按钮', !!btn);
    if (btn) ctx._click(btn);
    await flush();
    check('点重读后四个接口各再打一遍',
      countCall(calls, 'GET', 'todo') === 2 && countCall(calls, 'GET', 'fis') === 2 &&
      countCall(calls, 'GET', 'board') === 2 && countCall(calls, 'GET', 'my') === 2,
      before + ' -> ' + calls.length);
  }

  console.log('\n===== 结果：' + pass + ' 通过 / ' + fail + ' 失败 =====');
  if (fail > 0) process.exit(1);
  console.log('OK 全部 ' + pass + ' 条断言通过');
})().catch(e => { console.error(e && e.stack || e); process.exit(1); });
