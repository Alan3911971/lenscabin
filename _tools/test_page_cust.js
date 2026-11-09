/**
 * page-cust.js（顾客消费明细 s-revcust + 消费凭证 s-recdetail）零依赖运行时单测
 *
 * 范式照 _tools/test_page_cash.js：node 内置 fs/path/vm + 手写迷你 DOM + 桩全局，
 * 不引入 jsdom / 不装 npm 包。用法：
 *     node _tools/test_page_cust.js                 （exit 1 = 有断言失败）
 *     PAGE_SRC=<副本绝对路径> node _tools/test_page_cust.js   （规矩 323 变异自检用）
 *
 * 锁的回归点（第 2 批第 10/11 屏；坑 #250/#251/#252、规矩 309/312/316/321/323）：
 *   C1 归因键是手机号 cid（不是 member_id）：空手机号聚到 `NOPHONE` 一条，不丢弃；
 *      cid 只作下钻跳转参数，页面展示一律用脱敏 phone（data-cid 原文 ≠ 文本）。
 *   C2 金额口径：消费额取门店开单 total_amount + PAID/COMPLETED/SHIPPED，
 *      不用 actual_pay_amount；renderNote 必须写明「全部状态的申请金额」；
 *      源码不出现 actual_pay_amount / actualPayAmount。
 *   C3 退款按全部状态求和（申请口径），净额 = 消费 − 退款，取服务端 summary.net，
 *      前端不自算、不写死；head 渲染退款笔数 / 退款额 / 净额。
 *   C4 `/customers/receipt` 必须带 id（p.rid → R.id），服务端强校验 store_id；
 *      缺 kind 或缺 rid 一律不发请求，显示「没有指定凭证」空态。
 *   C5 空态：列表「本店还没有成交过的顾客」、明细「这个顾客还没有成交记录」、
 *      凭证「没有指定凭证」；各自提示语独立成 span。
 *   C6 下钻 data-go / data-kind / data-rid / data-cid 交给壳 activate：
 *      脚本自身只拦 [data-rcact] / [data-rdact]，不拦 [data-go]（否则壳收不到）；
 *      flowRow 的 data-rid 来自 x.id、data-kind 来自 x.kind、data-cid 来自 C.cid。
 *   C7 限 MANAGER 的 403：三个接口各自「服务端 success 裁决 + toast 回显 message
 *      原文 + 失败信息留在卡片（限店长/管理员）」，不按 role 字符串预判。
 *
 * 中间证据（规矩 321）：AppApi 桩记录 (method, key, args)；三个 GET 的 query 参数
 *   （q/page/size/cid/kind/id）逐项断言；403 的 message 原文逐字断言；渲染后 DOM 文本逐项断言。
 *   所有 mock 第一行带 success（坑 #259）。数字不写死：同一屏换一组服务端数值，断言渲染跟着变。
 *
 * 迷你 DOM 自检（坑 #261）：class 同时落到 attrs.class 与 cls；场景 -1 有解析器对照用例。
 *
 * 无法覆盖（见文件尾 NOT COVERED）：IIFE 私有状态 C.mode/C.cid/R.kind/R.id、原生事件与
 *   真实壳 activate 广播链路、CSS grid 实际渲染、后端 SQL 口径（只能验前端口径声明与展示值）。
 */
const fs = require('fs');
const vm = require('vm');
const path = require('path');

const DEFAULT_SRC = path.join(__dirname, '..', '_app_v2', 'split-src', 'page-cust.js');
// 规矩 323：变异自检把「被测脚本副本」放系统 tmp，用 PAGE_SRC 指向它；源文件全程只读。
const SRC = process.env.PAGE_SRC || DEFAULT_SRC;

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
    if (n.attrs.class !== undefined) {
      n.cls = String(n.attrs.class).split(/\s+/).filter(Boolean);
    }
    if (n.attrs.value !== undefined) n.value = n.attrs.value;
    stack[stack.length - 1].appendChild(n);
    if (!VOID[tag] && !selfClose) stack.push(n);
  }
  if (last < html.length) pushText(html.slice(last));
}

/* ==================== 静态 DOM（照 biz.html 的 s-revcust / s-recdetail） ==================== */
function buildPage(onRevcust, onRecdetail) {
  const docRoot = el('#document');

  const rc = el('div', 'screen' + (onRevcust ? ' on' : '')); rc.id = 's-revcust';
  docRoot.appendChild(rc);
  function boxC(p, id, tag) { const n = el(tag || 'div'); n.id = id; p.appendChild(n); return n; }
  const rcCrumb = boxC(rc, 'rcCrumb');
  const rcHead = boxC(rc, 'rcHead');
  const rcPayGrp = boxC(rc, 'rcPayGrp', 'div'); rcPayGrp.cls = ['grp'];
  const rcPayEm = boxC(rcPayGrp, 'rcPayEm', 'em');
  const rcPay = boxC(rc, 'rcPay');
  const grp = el('div', 'grp'); rc.appendChild(grp);
  const rcListT = boxC(grp, 'rcListT', 'b');
  const rcN = boxC(grp, 'rcN', 'em');
  const rcList = boxC(rc, 'rcList');
  const rcNote = boxC(rc, 'rcNote');

  const rd = el('div', 'screen' + (onRecdetail ? ' on' : '')); rd.id = 's-recdetail';
  docRoot.appendChild(rd);
  const rdHead = boxC(rd, 'rdHead');
  const rdBody = boxC(rd, 'rdBody');
  const rdActs = boxC(rd, 'rdActs');

  return { docRoot, rc, rd, rcCrumb, rcHead, rcPayGrp, rcPayEm, rcPay,
           rcListT, rcN, rcList, rcNote, rdHead, rdBody, rdActs };
}

/* ==================== mock 响应工厂（每个第一行都是 success，坑 #259） ==================== */
function custRowX(cid, name, phone, amount, refundCount, refund, net, orders, lastAt, level) {
  return { cid: cid, name: name, phone: phone, orders: orders,
    amount: amount, refundCount: refundCount, refund: refund, net: net,
    lastAt: lastAt, memberLevel: level };
}
function normalList() {
  return {
    success: true,
    summary: { customers: 4, orders: 35, amount: 9509.11,
               refundCount: 4, refund: 1034.00, net: 8475.11 },
    total: 4, page: 1, size: 20,
    list: [
      custRowX('13851918986', 'Alan&苏', '138****8986', 9509.03, 1, 300.00, 9209.03, 28, '2026-11-02 20:05:00.0', 'GOLD'),
      custRowX('13800138001', '张三', '138****8001', 784.00, 0, 0, 784.00, 2, '2026-10-28 11:20:00.0', null),
      custRowX('13200132010', '吴十一', '132****2010', 656.00, 0, 0, 656.00, 1, '2026-09-15 15:46:00.0', null),
      custRowX('NOPHONE', null, null, 1.15, 3, 734.00, -732.85, 4, '2026-08-01 09:00:00.0', null)
    ]
  };
}
function normalDetail() {
  return {
    success: true,
    head: { cid: '13851918986', name: 'Alan&苏', phone: '138****8986',
            orders: 28, amount: 9509.03, refundCount: 1, refund: 300.00,
            net: 9209.03, firstAt: '2026-03-02 10:00:00.0',
            lastAt: '2026-11-02 20:05:00.0', memberLevel: 'GOLD' },
    byPay: { WECHAT: { count: 18, amount: 6820.03 },
             ALIPAY: { count: 6, amount: 2100.00 },
             CASH: { count: 3, amount: 480.00 },
             CARD: { count: 1, amount: 109.00 } },
    list: [
      { kind: 'ORDER', id: 88, orderNo: 'LC17894583288671005', amount: 386.00,
        status: 'PAID', platform: 'WECHAT', at: '2026-11-02 20:05:00.0',
        item: '精工 H 钛架 · 蔡司 1.60 防蓝光', staff: '刘敏' },
      { kind: 'ORDER', id: 87, orderNo: 'LC17894580748941004', amount: 2680.00,
        status: 'COMPLETED', platform: 'ALIPAY', at: '2026-10-28 14:18:00.0',
        item: '陌森 3021 · 依视路 1.67', staff: '王强' },
      { kind: 'REFUND', id: 16, orderNo: 'LC17891018281151001', amount: 300.00,
        status: 'SUBMITTED', platform: 'WECHAT', at: '2026-10-20 09:31:00.0',
        item: '退货退款 · 常规售后', staff: null },
      { kind: 'ORDER', id: 86, orderNo: 'LC17889399990001001', amount: 50.00,
        status: 'SHIPPED', platform: 'CASH', at: '2026-09-03 10:01:00.0',
        item: null, staff: '刘敏' }
    ]
  };
}
function receiptOrder() {
  return {
    success: true, kind: 'ORDER',
    head: { orderNo: 'LC17894583288671005', amount: 386.00, status: 'PAID',
            at: '2026-11-02 20:05:00.0', customer: 'Alan&苏', phone: '138****8986',
            platform: 'WECHAT', staff: '刘敏', channel: null },
    items: [
      { label: '镜架', name: '精工 H 钛架', price: 168.00 },
      { label: '镜片', name: '蔡司 1.60 防蓝光', price: 198.00 },
      { label: '加工费', name: null, price: 20.00 }
    ],
    discount: 0, total: 386.00, cid: '13851918986'
  };
}
function receiptRefund() {
  return {
    success: true, kind: 'REFUND',
    head: { orderNo: 'LC17891018281151001', amount: 300.00, status: 'SUBMITTED',
            at: '2026-10-20 09:31:00.0', customer: 'Alan&苏', phone: '138****8986',
            platform: 'WECHAT', staff: null, reason: '镜架褪色，要求退货',
            refundType: 'RETURN', afterSaleType: '常规售后',
            orderAmount: 516.00, orderPay: 'WECHAT', orderStaff: '刘强' },
    cid: '13851918986'
  };
}
function mkSpec(kw) {
  return Object.assign({
    list: normalList(),
    detail: normalDetail(),
    receipt: receiptOrder()
  }, kw || {});
}

/* ==================== 上下文桩 ==================== */
function makeCtx(page, spec, opts) {
  opts = opts || {};
  const calls = [], toasts = [], handlers = [], roleCalls = [];
  const byId = {};
  descendants(page.docRoot, []).forEach(n => { if (n.id) byId[n.id] = n; });

  const money = v => (v === null || v === undefined || v === '') ? null
    : (isNaN(Number(v)) ? null : '¥' + Number(v).toFixed(2));

  const ctx = {
    console: console,
    window: { __screenParams: opts.params || {} },
    location: { pathname: '/biz.html', search: '', hash: '#s-revcust' },
    encodeURIComponent: encodeURIComponent,
    AppToken: { get: () => (opts.loggedOut ? null : 'preview-token') },
    AppGo: u => { calls.push({ method: 'NAV', key: 'go', url: String(u) }); },
    AppToast: m => { toasts.push(String(m)); },
    AppFmt: {
      esc: s => String(s == null ? '' : s).replace(/[&<>"']/g, c =>
        ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c])),
      money: money,
      money0: v => { const m = money(v); return m === null ? '¥0.00' : m; },
      dash: v => (v === null || v === undefined || v === '') ? '—' : String(v),
      phone: v => v ? String(v) : '—'
    },
    AppRoleGuard: {
      has: a => { roleCalls.push(['has', a]); return false; },
      allow: a => { roleCalls.push(['allow', a]); return false; },
      can: a => { roleCalls.push(['can', a]); return false; }
    },
    AppApi: {
      // GET /customers?q=&page=&size= —— 记录 (method,key,args)
      customerList: (q, pg, sz) => {
        calls.push({ method: 'GET', key: 'customerList', args: { q: q, page: pg, size: sz } });
        return Promise.resolve(spec.list);
      },
      // GET /customers/detail?cid=
      customerDetail: cid => {
        calls.push({ method: 'GET', key: 'customerDetail', args: { cid: cid } });
        return Promise.resolve(spec.detail);
      },
      // GET /customers/receipt?kind=&id= —— id 必带，服务端强校验 store_id
      customerReceipt: (kind, id) => {
        calls.push({ method: 'GET', key: 'customerReceipt', args: { kind: kind, id: id } });
        return Promise.resolve(spec.receipt);
      }
    },
    document: {
      getElementById: id => byId[id] || (queryAll(page.docRoot, '#' + id)[0] || null),
      createElement: t => el(t),
      querySelector: s => queryAll(page.docRoot, s)[0] || null,
      querySelectorAll: s => queryAll(page.docRoot, s),
      addEventListener: (t, fn, capture) => {
        handlers.push({ type: t, fn: fn, capture: !!capture });
      }
    }
  };
  ctx._click = target => {
    let stopped = false;
    const ev = {
      target: target, defaultPrevented: false,
      preventDefault() { this.defaultPrevented = true; },
      stopPropagation() { stopped = true; }
    };
    handlers.filter(h => h.type === 'click' && h.capture).forEach(h => h.fn(ev));
    if (!stopped) handlers.filter(h => h.type === 'click' && !h.capture).forEach(h => h.fn(ev));
    return { stopped, defaultPrevented: ev.defaultPrevented };
  };
  ctx._screenEnter = (id, params) => {
    handlers.filter(h => h.type === 'screen:enter')
      .forEach(h => h.fn({ detail: { id: id, params: params || {} } }));
  };
  return { ctx: ctx, calls: calls, toasts: toasts, roleCalls: roleCalls, handlers: handlers };
}

function run(ctx, src) {
  vm.runInNewContext(src, ctx, { filename: 'page-cust.js' });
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
function lastCall(calls, method, key) {
  for (let i = calls.length - 1; i >= 0; i--) {
    if (calls[i].method === method && calls[i].key === key) return calls[i];
  }
  return null;
}

/* ==================== 用例 ==================== */
(async function main() {
  const src = fs.readFileSync(SRC, 'utf8');

  console.log('== 场景 -1：迷你 DOM 解析器对照用例（坑 #261 自检） ==');
  {
    const probe = el('div');
    probe.innerHTML = '<div class="revrow" data-cid="NOPHONE"><span class="who">未留联系方式</span>' +
      '<span class="meta mono">无手机号</span></div>';
    check('解析器：.revrow 能被类选择器查到', probe.querySelectorAll('.revrow').length === 1);
    check('解析器：attrs.class 与 cls 同步',
      probe.querySelector('.revrow').attrs.class === 'revrow' &&
      probe.querySelector('.revrow').cls.includes('revrow'));
    check('解析器：[data-cid="NOPHONE"] 复合属性选择器命中',
      !!probe.querySelector('[data-cid="NOPHONE"]'));
    check('解析器：后代 .revrow .who 命中',
      probe.querySelectorAll('.revrow .who').length === 1);
  }

  console.log('== 场景 0：未登录守卫（两个 IIFE 都拦住） ==');
  {
    const page = buildPage(true, false);
    const { ctx, calls } = makeCtx(page, mkSpec(), { loggedOut: true });
    run(ctx, src);
    await flush();
    check('未登录跳登录页带 ret', countCall(calls, 'NAV', 'go') === 1 &&
      lastCall(calls, 'NAV', 'go').url.indexOf('login.html?ret=') === 0,
      JSON.stringify(calls));
    check('未登录不发 customerList', countCall(calls, 'GET', 'customerList') === 0);
    check('未登录不发 customerDetail', countCall(calls, 'GET', 'customerDetail') === 0);
    check('未登录不发 customerReceipt', countCall(calls, 'GET', 'customerReceipt') === 0);
  }

  console.log('== 场景 1：默认屏 on 自己拉列表 + 请求参数中间证据 ==');
  {
    const page = buildPage(true, false);
    const spec = mkSpec();
    const { ctx, calls } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    check('脚本尾部自行发起 customerList（不等 screen:enter）',
      countCall(calls, 'GET', 'customerList') === 1, JSON.stringify(calls));
    const c = lastCall(calls, 'GET', 'customerList');
    check('customerList method=GET / key=customerList（中间证据）',
      !!c && c.method === 'GET' && c.key === 'customerList');
    check('customerList 参数 q="" / page=1 / size=20',
      !!c && c.args.q === '' && c.args.page === 1 && c.args.size === 20,
      c ? JSON.stringify(c.args) : 'no-call');
    check('mock 响应全部带 success（坑 #259 自检）',
      Object.keys(spec).every(k => spec[k] && Object.prototype.hasOwnProperty.call(spec[k], 'success')),
      Object.keys(spec).filter(k => !spec[k] || !Object.prototype.hasOwnProperty.call(spec[k], 'success')).join(','));
    check('rcListT 标题为「顾客」（列表态）', page.rcListT.textContent === '顾客',
      page.rcListT.textContent);
    check('rcN 显示服务端 total=4 人', page.rcN.textContent === '4 人', page.rcN.textContent);
    check('renderNote 已渲染口径说明', page.rcNote.innerHTML.includes('按人归因，不按账号'));
  }

  console.log('== 场景 2：归因键 cid / NOPHONE 不丢弃 / 展示脱敏 phone（C1） ==');
  {
    const page = buildPage(true, false);
    const { ctx } = makeCtx(page, mkSpec());
    run(ctx, src);
    await flush();
    const rows = page.rcList.querySelectorAll('.revrow');
    check('列表渲染 4 行（NOPHONE 那条不丢弃）', rows.length === 4, String(rows.length));
    check('首行 data-go="revcust" 交给壳下钻',
      rows[0].getAttribute('data-go') === 'revcust');
    check('首行 data-cid 是手机号原文 13851918986（不是 member_id）',
      rows[0].getAttribute('data-cid') === '13851918986',
      String(rows[0].getAttribute('data-cid')));
    check('NOPHONE 行 data-cid="NOPHONE" 存在',
      rows.some(r => r.getAttribute('data-cid') === 'NOPHONE'),
      JSON.stringify(rows.map(r => r.getAttribute('data-cid'))));
    const noPhone = rows.filter(r => r.getAttribute('data-cid') === 'NOPHONE')[0];
    check('NOPHONE 行显示「未留联系方式」',
      !!noPhone && noPhone.textContent.includes('未留联系方式'));
    check('NOPHONE 行显示「无手机号」',
      !!noPhone && noPhone.textContent.includes('无手机号'));
    check('首行展示脱敏 phone 138****8986',
      rows[0].textContent.includes('138****8986'), rows[0].textContent.slice(0, 160));
    check('首行文本不含手机号原文（cid 只作跳转参数，不展示）',
      !rows[0].textContent.includes('13851918986'), rows[0].textContent.slice(0, 160));
    check('每行都带 data-cid（4/4）',
      rows.filter(r => r.getAttribute('data-cid') !== null).length === 4);
    check('会员等级标签 GOLD→金卡 渲染', page.rcList.innerHTML.includes('金卡'));
    check('renderNote 写明「按手机号把人合成一个」',
      page.rcNote.innerHTML.includes('按手机号把人合成一个'));
  }

  console.log('== 场景 3：金额口径 total_amount / 净额=消费−退款（C2/C3） ==');
  {
    const page = buildPage(true, false);
    const spec = mkSpec();
    const { ctx } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    const head = page.rcHead.innerHTML;
    check('head 显示服务端 customers=4 人 / orders=35 单',
      head.includes('本店顾客 · 4 人 · 35 单'), head.slice(0, 240));
    check('head 消费合计取服务端 summary.amount=9509.11（不写死）',
      head.includes('¥9509.11'), head.slice(0, 300));
    check('head 显示退款 4 笔 1034.00（全部状态申请口径）',
      head.includes('退款 4 笔 1034.00'), head.slice(0, 340));
    check('head 净额取服务端 summary.net=8475.11（消费−退款）',
      head.includes('净额 8475.11'), head.slice(0, 340));
    check('head 净额不是退款额也不是消费额（三者都不同，坑 #252）',
      head.includes('¥9509.11') && head.includes('1034.00') && head.includes('8475.11'));
    check('renderNote 写明「订单金额（含已付/已完成/已发货）」',
      page.rcNote.innerHTML.includes('订单金额') &&
      page.rcNote.innerHTML.includes('含已付/已完成/已发货'));
    check('renderNote 写明退款「全部状态的申请金额」「未审核的也在里面」',
      page.rcNote.innerHTML.includes('全部状态的申请金额') &&
      page.rcNote.innerHTML.includes('未审核的也在里面'));
    check('renderNote 写明「不隐藏，否则顾客合计和收款合计对不上」',
      page.rcNote.innerHTML.includes('不隐藏'));
    // 注意：src 顶部有合规的口径警示注释「不用 actual_pay_amount —— 它在 PENDING_PROCESS
    // 单上只有 200 而 total 是 3,575」，全文禁字串会误伤。只精确禁「属性访问」。
    check('源码静态补证：渲染不访问 .actualPayAmount / .actual_pay_amount（C2）',
      !/[.](actualPayAmount|actual_pay_amount)\b/.test(src));
    check('源码静态补证：净额直接取 s.net，不前端自算 amount-refund（C3）',
      /F\.money0\(s\.net\)/.test(src) && !/money0\([^)]*-[^)]*refund/.test(src));

    // 动态中间证据：故意给行塞一个不同的 actualPayAmount 干扰值，渲染必须仍用 amount 口径
    const pX = buildPage(true, false);
    const lX = normalList();
    lX.list[0].actualPayAmount = 99999.99;
    const cX = makeCtx(pX, mkSpec({ list: lX }));
    run(cX.ctx, src);
    await flush();
    check('行带 actualPayAmount=99999.99 干扰值，渲染仍取 amount=9509.03（C2 动态证据）',
      pX.rcList.innerHTML.includes('9509.03') &&
      !pX.rcList.innerHTML.includes('99999.99'),
      pX.rcList.innerHTML.slice(0, 220));

    // 换一组服务端数值，断言渲染跟着变（数字不写死，规矩 318 的动态证据）
    const p2 = buildPage(true, false);
    const s2 = mkSpec({ list: Object.assign(normalList(), {
      summary: { customers: 9, orders: 77, amount: 1234.56, refundCount: 2, refund: 34.56, net: 1200.00 }
    }) });
    const c2 = makeCtx(p2, s2);
    run(c2.ctx, src);
    await flush();
    check('换 summary 后 head 消费合计变 ¥1234.56（不写死）',
      p2.rcHead.innerHTML.includes('¥1234.56'), p2.rcHead.innerHTML.slice(0, 260));
    check('换 summary 后 head 净额变 1200.00',
      p2.rcHead.innerHTML.includes('净额 1200.00'));
    check('换 summary 后 head 人数/单数变 9 人 / 77 单',
      p2.rcHead.innerHTML.includes('本店顾客 · 9 人 · 77 单'));
    check('换 summary 后 rcN 仍是服务端 total（与 summary.customers 无关）',
      p2.rcN.textContent === '4 人', p2.rcN.textContent);
  }

  console.log('== 场景 4：分页「加载更多」页码与累加 ==');
  {
    const page = buildPage(true, false);
    const spec = mkSpec({ list: Object.assign(normalList(), { total: 7 }) });
    const { ctx, calls } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    const more = page.rcList.querySelector('[data-rcact="more"]');
    check('total>rows 时渲染「加载更多（已 4 / 7）」',
      !!more && more.textContent.includes('加载更多（已 4 / 7）'),
      more ? more.textContent : 'no-btn');
    spec.list = Object.assign(normalList(), { total: 7, page: 2,
      list: [custRowX('13900139000', '李四', '139****9000', 20.00, 0, 0, 20.00, 1, null, null)] });
    ctx._click(more);
    await flush();
    const c = lastCall(calls, 'GET', 'customerList');
    check('点 more 后 customerList 再发一次', countCall(calls, 'GET', 'customerList') === 2,
      String(countCall(calls, 'GET', 'customerList')));
    check('点 more 后参数 page=2 / size=20 / q=""',
      !!c && c.args.page === 2 && c.args.size === 20 && c.args.q === '',
      c ? JSON.stringify(c.args) : 'no-call');
    check('点 more 后行累加为 5（4 + 1），不是覆盖',
      page.rcList.querySelectorAll('.revrow').length === 5,
      String(page.rcList.querySelectorAll('.revrow').length));
  }

  console.log('== 场景 5：明细态（带 cid 进屏）+ 支付方式 + 下钻属性（C6） ==');
  {
    const page = buildPage(false, false);
    const spec = mkSpec();
    const { ctx, calls } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    ctx._screenEnter('revcust', { cid: '13851918986' });
    await flush();
    const c = lastCall(calls, 'GET', 'customerDetail');
    check('带 cid 进屏走明细态：customerDetail 确实发出',
      countCall(calls, 'GET', 'customerDetail') === 1, JSON.stringify(calls));
    check('customerDetail 参数 cid 是手机号原文（C1 中间证据）',
      !!c && c.args.cid === '13851918986', c ? JSON.stringify(c.args) : 'no-call');
    check('明细态不再发 customerList（不是列表态）',
      countCall(calls, 'GET', 'customerList') === 0);
    check('rcListT 标题为「消费明细」', page.rcListT.textContent === '消费明细',
      page.rcListT.textContent);
    check('crumb 渲染「‹ 全部顾客」返回入口',
      page.rcCrumb.innerHTML.includes('‹ 全部顾客') &&
      page.rcCrumb.innerHTML.includes('data-go="revcust"'));
    // 姓名含 & ，经 F.esc 后 innerHTML 是 Alan&amp;苏；textContent 会 unesc 还原，用文本查
    check('明细 head 显示姓名 + 脱敏 phone',
      page.rcHead.textContent.includes('Alan&苏') &&
      page.rcHead.textContent.includes('138****8986'),
      page.rcHead.textContent.slice(0, 160));
    check('明细 head 显示 28 单消费 + 退款 1 笔 300.00 + 净 9209.03',
      page.rcHead.innerHTML.includes('28 单消费') &&
      page.rcHead.innerHTML.includes('退款 1 笔 300.00') &&
      page.rcHead.innerHTML.includes('净 9209.03'));

    // 支付方式网格：坑 #251 minmax(0,1fr)
    check('rcPay 渲染支付方式网格 className=ledger', page.rcPay.className === 'ledger',
      page.rcPay.className);
    check('4 类支付方式用 2 列（>=4 用 2×2）',
      page.rcPay.style.gridTemplateColumns === 'repeat(2, minmax(0, 1fr))',
      String(page.rcPay.style.gridTemplateColumns));
    check('支付方式网格用 minmax(0, 1fr) 而非裸 1fr（坑 #251）',
      String(page.rcPay.style.gridTemplateColumns).includes('minmax(0, 1fr)'));
    check('rcPayEm 标注「按笔数」', page.rcPayEm.textContent === '按笔数',
      page.rcPayEm.textContent);
    check('支付方式按金额降序，微信 6820.03 在首位',
      page.rcPay.innerHTML.indexOf('6820.03') < page.rcPay.innerHTML.indexOf('2100.00'));

    // 下钻属性：data-go / data-cid / data-kind / data-rid
    const rows = page.rcList.querySelectorAll('.revrow');
    check('明细渲染 4 条流水 .revrow', rows.length === 4, String(rows.length));
    check('每条流水 data-go="recdetail"（C6）',
      rows.every(r => r.getAttribute('data-go') === 'recdetail'));
    check('每条流水 data-cid = C.cid（手机号原文，只作跳转参数）',
      rows.every(r => r.getAttribute('data-cid') === '13851918986'),
      JSON.stringify(rows.map(r => r.getAttribute('data-cid'))));
    check('data-kind 来自 x.kind（ORDER/ORDER/REFUND/ORDER）',
      JSON.stringify(rows.map(r => r.getAttribute('data-kind'))) ===
      JSON.stringify(['ORDER', 'ORDER', 'REFUND', 'ORDER']),
      JSON.stringify(rows.map(r => r.getAttribute('data-kind'))));
    check('data-rid 来自 x.id（88/87/16/86，不是 orderNo）',
      JSON.stringify(rows.map(r => r.getAttribute('data-rid'))) ===
      JSON.stringify(['88', '87', '16', '86']),
      JSON.stringify(rows.map(r => r.getAttribute('data-rid'))));
    check('data-rid 不是订单号',
      rows.every(r => !String(r.getAttribute('data-rid')).startsWith('LC')));
    check('退款行金额带负号 −300.00', page.rcList.innerHTML.includes('−300.00'));
    check('退款行显示「退款」标签 + 状态「已提交」',
      rows[2].textContent.includes('退款') && rows[2].textContent.includes('已提交'));
    check('rcN 显示 4 笔', page.rcN.textContent === '4 笔', page.rcN.textContent);
  }

  console.log('== 场景 6：下钻不拦截 [data-go]，交给壳 activate（C6 动态证据） ==');
  {
    const page = buildPage(true, false);
    const { ctx } = makeCtx(page, mkSpec());
    run(ctx, src);
    await flush();
    const row = page.rcList.querySelector('.revrow');
    const r = ctx._click(row);
    check('点击列表行：脚本不 preventDefault（留给壳处理 data-go）',
      r.defaultPrevented === false, JSON.stringify(r));
    check('点击列表行：脚本不 stopPropagation',
      r.stopped === false);
    check('源码静态补证：click 只认 data-rcact / data-rdact，不 closest([data-go])',
      /data-rcact/.test(src) && /data-rdact/.test(src) &&
      !/closest\(['"]\[data-go\]/.test(src));
    check('源码静态补证：custRow / flowRow 都渲染 data-go',
      /data-go="revcust"/.test(src) && /data-go="recdetail"/.test(src));
  }

  console.log('== 场景 7：customerReceipt 必须带 id（C4） ==');
  {
    // 7a 正常：kind + rid 齐全
    const page = buildPage(false, false);
    const spec = mkSpec({ receipt: receiptOrder() });
    const { ctx, calls } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    ctx._screenEnter('recdetail', { kind: 'ORDER', rid: '88' });
    await flush();
    const c = lastCall(calls, 'GET', 'customerReceipt');
    check('kind+rid 齐全：customerReceipt 确实发出',
      countCall(calls, 'GET', 'customerReceipt') === 1, JSON.stringify(calls));
    check('customerReceipt 参数 kind=ORDER（中间证据）',
      !!c && c.args.kind === 'ORDER', c ? JSON.stringify(c.args) : 'no-call');
    check('customerReceipt 参数 id=88 必带（C4，服务端据此强校验 store_id）',
      !!c && c.args.id === '88' && c.args.id !== null && c.args.id !== undefined,
      c ? JSON.stringify(c.args) : 'no-call');
    check('源码静态补证：receipt 调用带 R.id',
      /AppApi\.customerReceipt\(R\.kind,\s*R\.id\)/.test(src));
    check('源码静态补证：进屏读 p.rid（壳 data-rid 转 params.rid）',
      /p\.rid\s*\|\|\s*null/.test(src));
    check('凭证 head 渲染「消费凭证」+ 金额 386.00',
      page.rdHead.innerHTML.includes('消费凭证') && page.rdHead.innerHTML.includes('386.00'));
    check('订单凭证「单号」= orderNo 原文',
      page.rdBody.innerHTML.includes('LC17894583288671005'));
    check('rdActs 渲染「看这位顾客」且 data-cid 是 cid 原文',
      page.rdActs.innerHTML.includes('看这位顾客') &&
      page.rdActs.innerHTML.includes('data-cid="13851918986"'));

    // 7b 缺 rid / 缺 kind：不发请求，显示「没有指定凭证」
    const p2 = buildPage(false, false);
    const c2 = makeCtx(p2, mkSpec());
    run(c2.ctx, src);
    await flush();
    c2.ctx._screenEnter('recdetail', { kind: 'ORDER' });
    await flush();
    check('缺 rid：不发 customerReceipt 请求',
      countCall(c2.calls, 'GET', 'customerReceipt') === 0, JSON.stringify(c2.calls));
    check('缺 rid：显示「没有指定凭证」空态（C4/C5）',
      p2.rdHead.innerHTML.includes('没有指定凭证'), p2.rdHead.innerHTML.slice(0, 220));
    check('缺 rid：提示「从「顾客消费明细」点一笔进来」独立成 span',
      p2.rdHead.querySelectorAll('span').some(s => s.textContent.includes('从「顾客消费明细」点一笔进来')),
      String(p2.rdHead.innerHTML.slice(0, 240)));
    c2.ctx._screenEnter('recdetail', { rid: '88' });
    await flush();
    check('缺 kind：同样不发请求',
      countCall(c2.calls, 'GET', 'customerReceipt') === 0);
    check('缺 kind：仍显示「没有指定凭证」',
      p2.rdHead.innerHTML.includes('没有指定凭证'));
    check('源码静态补证：!kind || !id 分支存在（C4）',
      /if \(!kind \|\| !id\)/.test(src));
  }

  console.log('== 场景 8：退款凭证「退款单 #id」≠ 原单号（坑 #252） ==');
  {
    const page = buildPage(false, false);
    const { ctx, calls } = makeCtx(page, mkSpec({ receipt: receiptRefund() }));
    run(ctx, src);
    await flush();
    ctx._screenEnter('recdetail', { kind: 'REFUND', rid: '16' });
    await flush();
    const c = lastCall(calls, 'GET', 'customerReceipt');
    check('退款凭证 receipt 参数 kind=REFUND / id=16',
      !!c && c.args.kind === 'REFUND' && c.args.id === '16',
      c ? JSON.stringify(c.args) : 'no-call');
    check('退款凭证显示「退款单 #16」（主键，坑 #252）',
      page.rdBody.innerHTML.includes('退款单') && page.rdBody.innerHTML.includes('#16'));
    check('退款凭证「原单号」与「退款单」两个值确实不同',
      page.rdBody.innerHTML.includes('LC17891018281151001') &&
      !page.rdBody.innerHTML.includes('#LC17891018281151001'));
    // 注意：rdBody 末尾的「口径」说明段落固定含「金额、抵扣、收款方式都从这笔交易…」，
    // 全文禁「收款方式」会误伤。精确匹配 kv 的 <span class="k">…</span> 标签。
    check('退款凭证 kv 键改叫「退款渠道」而非「收款方式」（坑 #252）',
      page.rdBody.innerHTML.includes('>退款渠道<') &&
      !page.rdBody.innerHTML.includes('>收款方式<'),
      page.rdBody.innerHTML.slice(0, 420));
    check('退款凭证显示退款原因原文',
      page.rdBody.innerHTML.includes('镜架褪色，要求退货'));
    check('退款凭证 head 金额带负号 −300.00',
      page.rdHead.innerHTML.includes('−300.00'));
  }

  console.log('== 场景 9：限 MANAGER 的 403 三接口服务端裁决（C7） ==');
  {
    const msg = '需要店长权限（MANAGER）才能查看顾客消费';
    // 9a customerList 403
    const p1 = buildPage(true, false);
    const s1 = mkSpec({ list: { success: false, message: msg } });
    const c1 = makeCtx(p1, s1);
    run(c1.ctx, src);
    await flush();
    check('list 403：请求确实发出（不按 role 预判）',
      countCall(c1.calls, 'GET', 'customerList') === 1, JSON.stringify(c1.calls));
    check('list 403：没有调用前端角色守卫', c1.roleCalls.length === 0,
      JSON.stringify(c1.roleCalls));
    check('list 403：源码里没有 role 字符串预判分支（静态补证）',
      !/\.role\s*[!=]==?|profile\.role|AppRoleGuard\s*\.|role\s*===\s*['"]/.test(src));
    check('list 403：toast 回显服务端 message 原文（中间证据）',
      c1.toasts.length > 0 && c1.toasts[c1.toasts.length - 1] === msg,
      JSON.stringify(c1.toasts));
    check('list 403：失败信息留在卡片「顾客列表没拉到」',
      p1.rcList.innerHTML.includes('顾客列表没拉到'), p1.rcList.innerHTML.slice(0, 220));
    check('list 403：卡片写明「限店长/管理员」',
      p1.rcList.innerHTML.includes('限店长/管理员'));
    check('list 403：卡片给「重试」按钮',
      !!p1.rcList.querySelector('[data-rcact="reload"]'));

    // 9b customerDetail 403
    const p2 = buildPage(false, false);
    const s2 = mkSpec({ detail: { success: false, message: msg } });
    const c2 = makeCtx(p2, s2);
    run(c2.ctx, src);
    await flush();
    c2.ctx._screenEnter('revcust', { cid: '13851918986' });
    await flush();
    check('detail 403：请求确实发出',
      countCall(c2.calls, 'GET', 'customerDetail') === 1);
    check('detail 403：toast 回显服务端 message 原文',
      c2.toasts.length > 0 && c2.toasts[c2.toasts.length - 1] === msg,
      JSON.stringify(c2.toasts));
    check('detail 403：失败信息留在卡片「这位顾客的明细没拉到」',
      p2.rcList.innerHTML.includes('这位顾客的明细没拉到'));
    check('detail 403：卡片写明「限店长/管理员」',
      p2.rcList.innerHTML.includes('限店长/管理员'));
    check('detail 403：给 dreload 重试按钮',
      !!p2.rcList.querySelector('[data-rcact="dreload"]'));

    // 9c customerReceipt 403
    const p3 = buildPage(false, false);
    const s3 = mkSpec({ receipt: { success: false, message: msg } });
    const c3 = makeCtx(p3, s3);
    run(c3.ctx, src);
    await flush();
    c3.ctx._screenEnter('recdetail', { kind: 'ORDER', rid: '88' });
    await flush();
    check('receipt 403：请求确实发出',
      countCall(c3.calls, 'GET', 'customerReceipt') === 1);
    check('receipt 403：toast 回显服务端 message 原文',
      c3.toasts.length > 0 && c3.toasts[c3.toasts.length - 1] === msg,
      JSON.stringify(c3.toasts));
    check('receipt 403：失败信息留在卡片「凭证没拉到」',
      p3.rdHead.innerHTML.includes('凭证没拉到'));
    check('receipt 403：卡片写明「这笔不属于当前门店」（store_id 强校验口径）',
      p3.rdHead.innerHTML.includes('这笔不属于当前门店'));
    check('receipt 403：给 rdact=reload 重试按钮',
      !!p3.rdHead.querySelector('[data-rdact="reload"]'));
  }

  console.log('== 场景 10：空态各分支（C5） ==');
  {
    // 10a 列表空
    const p1 = buildPage(true, false);
    const c1 = makeCtx(p1, mkSpec({ list: Object.assign(normalList(), {
      list: [], total: 0, summary: { customers: 0, orders: 0, amount: 0, refundCount: 0, refund: 0, net: 0 }
    }) }));
    run(c1.ctx, src);
    await flush();
    check('列表空：显示「本店还没有成交过的顾客」',
      p1.rcList.innerHTML.includes('本店还没有成交过的顾客'));
    check('列表空：提示语独立成 span',
      p1.rcList.querySelectorAll('span').some(s => s.textContent.includes('开单时填了手机号')));
    check('列表空：不渲染任何 .revrow',
      p1.rcList.querySelectorAll('.revrow').length === 0);
    // 10b 明细空
    const p2 = buildPage(false, false);
    const c2 = makeCtx(p2, mkSpec({ detail: Object.assign(normalDetail(), { list: [] }) }));
    run(c2.ctx, src);
    await flush();
    c2.ctx._screenEnter('revcust', { cid: '13851918986' });
    await flush();
    check('明细空：显示「这个顾客还没有成交记录」',
      p2.rcList.innerHTML.includes('这个顾客还没有成交记录'));
    // 10c 凭证「没有指定凭证」
    const p3 = buildPage(false, false);
    const c3 = makeCtx(p3, mkSpec());
    run(c3.ctx, src);
    await flush();
    c3.ctx._screenEnter('recdetail', {});
    await flush();
    check('凭证空：显示「没有指定凭证」',
      p3.rdHead.innerHTML.includes('没有指定凭证'));
    check('凭证空：rdBody 清空', p3.rdBody.innerHTML === '',
      JSON.stringify(p3.rdBody.innerHTML));
  }

  console.log('== 场景 11：深链 __screenParams（cid / kind+rid） ==');
  {
    const p1 = buildPage(true, false);
    const c1 = makeCtx(p1, mkSpec(), { params: { cid: '13851918986' } });
    run(c1.ctx, src);
    await flush();
    check('深链 cid：默认屏直接落明细态并发 customerDetail',
      countCall(c1.calls, 'GET', 'customerDetail') === 1 &&
      countCall(c1.calls, 'GET', 'customerList') === 0,
      JSON.stringify(c1.calls));
    const p2 = buildPage(false, true);
    const c2 = makeCtx(p2, mkSpec({ receipt: receiptOrder() }),
      { params: { kind: 'ORDER', rid: '88' } });
    run(c2.ctx, src);
    await flush();
    check('深链 kind+rid：默认屏直接发 customerReceipt',
      countCall(c2.calls, 'GET', 'customerReceipt') === 1, JSON.stringify(c2.calls));
    const cc = lastCall(c2.calls, 'GET', 'customerReceipt');
    check('深链 kind+rid：id 仍是 88（必带）',
      !!cc && cc.args.id === '88', cc ? JSON.stringify(cc.args) : 'no-call');
    check('深链 kind+rid：rdBody 渲染出凭证',
      p2.rdBody.innerHTML.includes('LC17894583288671005'));
  }

  console.log('== 场景 12：重载按钮重拉（失败留痕可恢复） ==');
  {
    const p1 = buildPage(true, false);
    const s1 = mkSpec({ list: { success: false, message: 'x' } });
    const c1 = makeCtx(p1, s1);
    run(c1.ctx, src);
    await flush();
    s1.list = normalList();
    c1.ctx._click(p1.rcList.querySelector('[data-rcact="reload"]'));
    await flush();
    check('点 reload 后 customerList 由 1 变 2',
      countCall(c1.calls, 'GET', 'customerList') === 2,
      String(countCall(c1.calls, 'GET', 'customerList')));
    check('点 reload 后列表恢复 4 行',
      p1.rcList.querySelectorAll('.revrow').length === 4,
      String(p1.rcList.querySelectorAll('.revrow').length));

    const p2 = buildPage(false, false);
    const s2 = mkSpec({ receipt: { success: false, message: 'x' } });
    const c2 = makeCtx(p2, s2);
    run(c2.ctx, src);
    await flush();
    c2.ctx._screenEnter('recdetail', { kind: 'ORDER', rid: '88' });
    await flush();
    s2.receipt = receiptOrder();
    c2.ctx._click(p2.rdHead.querySelector('[data-rdact="reload"]'));
    await flush();
    check('凭证点重试后 customerReceipt 由 1 变 2',
      countCall(c2.calls, 'GET', 'customerReceipt') === 2,
      String(countCall(c2.calls, 'GET', 'customerReceipt')));
    check('凭证点重试后 rdBody 渲染出凭证',
      p2.rdBody.innerHTML.includes('LC17894583288671005'));
  }

  console.log('== 场景 13：esc 转义（服务端姓名/文案不当 HTML 执行） ==');
  {
    const page = buildPage(true, false);
    const l = normalList();
    l.list[0].name = '<script>alert(1)</script>';
    const { ctx } = makeCtx(page, mkSpec({ list: l }));
    run(ctx, src);
    await flush();
    check('姓名里的 <script> 被转义',
      page.rcList.innerHTML.includes('&lt;script&gt;') &&
      !page.rcList.innerHTML.includes('<script>alert(1)</script>'));
  }

  console.log('\n===== 结果：' + pass + ' 通过 / ' + fail + ' 失败，共 ' + (pass + fail) + ' 条断言 =====');
  console.log('ASSERTIONS=' + (pass + fail) + ' PASS=' + pass + ' FAIL=' + fail);
  console.log('RESULT: ' + (fail > 0 ? 'FAIL' : 'PASS'));
  if (fail > 0) process.exit(1);
  console.log('OK 全部 ' + pass + ' 条断言通过');

  /* NOT COVERED（vm + 迷你 DOM 的能力边界，如实列出，不假装全覆盖）：
   *  - IIFE 私有状态 C.mode / C.cid / C.rows / R.kind / R.id 不能直接读，只从渲染与请求参数推断；
   *  - 真实壳 activate → CustomEvent('screen:enter') → dispatchEvent 广播链路不跑，
   *    只手工调用已注册 handler；data-go / data-cid / data-kind / data-rid 的壳内参数转换不测；
   *  - CSS grid 实际渲染（minmax(0,1fr) 是否真的不撑破屏）vm 里只能验 style 字符串；
   *  - 后端 SQL 口径（total_amount、status IN (PAID,COMPLETED,SHIPPED)、退款全部状态、
   *    store_id 强校验）不在前端被测范围，只验前端口径声明文案与展示的服务端数值；
   *  - 原生 click / input 事件、真实网络与 setTimeout 不覆盖。
   */
})().catch(e => { console.error(e && e.stack || e); process.exit(1); });
