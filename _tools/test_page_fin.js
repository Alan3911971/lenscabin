/**
 * page-fin.js 第 5 个 IIFE（营收明细 s-revdetail）零依赖运行时单测
 *
 * 范式照 _tools/test_page_cash.js：node 内置 fs/path/vm + 手写迷你 DOM + 桩全局，
 * 不引入 jsdom / 不装 npm 包。用法：
 *     node _tools/test_page_fin.js                 （exit 1 = 有断言失败）
 *     PAGE_SRC=<副本绝对路径> node _tools/test_page_fin.js   （规矩 323 变异自检用）
 *
 * ★ 范围：page-fin.js 共 5 个 IIFE，前 4 个（s-paylist / s-bills / s-fin / s-rec）
 *   不在本次范围。测试用「锚点注释 → 文件末尾」切出第 5 个 IIFE 的片段单独跑，
 *   这样前 4 个 IIFE 的 click / screen:enter 监听不会干扰，也避免给它们补桩。
 *   切片同时包含第 5 屏的块注释，以便规矩 318 扫描「注释里的写死数字」。
 *
 * 锁的回归点（第 2 批第 7 屏；规矩 309/318/321/323）：
 *   F1 营收明细整行 data-go="revcust" data-cid="..." 可下钻；cid 来自 revenue 接口
 *      增量字段（x.cid || 'NOPHONE'），cid 只作跳转参数，展示用 customer 姓名 + 脱敏 phone。
 *   F2 来源 ALL / PAY / REFUND 切换：各自带对 (source,page,size) 请求参数，
 *      今日口径分别取 todayNetTotal / todayPaidTotal / todayRefundTotal，
 *      revLabel 三套文案各自不同，切页后 segbar on class 落到对应按钮。
 *   F3 退款金额为 NULL 显示「—」（不是 0.00 / ¥0.00 / −0.00）；
 *      正常退款行带负号前缀 −。
 *   F4 分页（加载更多 page+1、rows 累加）、空态（按 src 分支文案）、
 *      加载态 / 错误态（限店长/管理员 + reload）、revN 取服务端 total。
 *   F5 数字不写死（规矩 318）：换一组服务端数值，revTotal / revCnt / revN 跟着变；
 *      扫描第 5 片段的**注释 + 正文**，禁止预览稿假数字与「沿用全稿口径」；
 *      断言头部数值一律经 F.money / F.money0(服务端字段)，不写字面量。
 *
 * 中间证据（规矩 321）：AppApi 桩记录 (method, key, args)；financeRevenue 的
 *  (source, page, size) 逐项断言；403 的 message 原文逐字断言；渲染后 DOM 文本逐项断言。
 *  所有 mock 第一行带 success（坑 #259）。
 *
 * 迷你 DOM 自检（坑 #261）：class 同时落到 attrs.class 与 cls；场景 -1 有解析器对照用例。
 *
 * 无法覆盖（见文件尾 NOT COVERED）：IIFE 私有状态 RV.src/RV.page/RV.rows、原生事件与
 *  真实壳 activate 广播链路、CSS 渲染、后端 SQL 口径（只能验前端展示的服务端数值）。
 */
const fs = require('fs');
const vm = require('vm');
const path = require('path');

const DEFAULT_SRC = path.join(__dirname, '..', '_app_v2', 'split-src', 'page-fin.js');
// 规矩 323：变异自检把「被测脚本副本」放系统 tmp，用 PAGE_SRC 指向它；源文件全程只读。
const SRC = process.env.PAGE_SRC || DEFAULT_SRC;

/** 切出第 5 个 IIFE：从「营收明细（s-revdetail）」所在块注释的 /* 起，到文件末尾 */
function sliceFifth(full) {
  const mark = full.indexOf('营收明细（s-revdetail）');
  if (mark < 0) throw new Error('page-fin.js 找不到第 5 个 IIFE 的锚点注释');
  const blockStart = full.lastIndexOf('/*', mark);
  return full.slice(blockStart < 0 ? 0 : blockStart);
}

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

/* ==================== 静态 DOM（照 biz.html 的 s-revdetail） ==================== */
function buildPage(on) {
  const docRoot = el('#document');
  const scr = el('div', 'screen' + (on === false ? '' : ' on'));
  scr.id = 's-revdetail';
  docRoot.appendChild(scr);

  function box(id, tag, cls) {
    const n = el(tag || 'div', cls || ''); n.id = id; scr.appendChild(n); return n;
  }
  const revLabel = box('revLabel');
  const revTotal = box('revTotal');
  const revCnt = box('revCnt');

  const revSrc = box('revSrc', 'div', 'segbar');
  const bAll = el('button', 'on'); bAll.setAttribute('data-src', 'ALL'); revSrc.appendChild(bAll);
  const bPay = el('button'); bPay.setAttribute('data-src', 'PAY'); revSrc.appendChild(bPay);
  const bRefund = el('button'); bRefund.setAttribute('data-src', 'REFUND'); revSrc.appendChild(bRefund);

  const revN = box('revN', 'em');
  const revList = box('revList');
  const revNote = box('revNote', 'div', 'gap');

  return { docRoot, scr, revLabel, revTotal, revCnt, revSrc, bAll, bPay, bRefund, revN, revList, revNote };
}

/* ==================== mock 响应工厂（每个第一行都是 success，坑 #259） ==================== */
function xrow(kind, id, amount, status, platform, cid, kw) {
  return Object.assign({
    kind: kind, id: id, amount: amount, status: status,
    platform: platform, desc: null, at: '2026-11-09 10:00:00.0',
    orderNo: 'LC17894583288671005', customer: 'Alan&苏',
    phone: '138****8986', cid: cid
  }, kw || {});
}
function summary(kw) {
  return Object.assign({
    paidTotal: 8420.00, paidCount: 12,
    todayPaidTotal: 3200.00, todayPaidCount: 5,
    refundTotal: 1980.00, refundCount: 6,
    todayRefundTotal: 700.00, todayRefundCount: 2,
    todayNetTotal: 2500.00,
    todayByPlatform: {
      WECHAT: { amount: 2000.00, count: 3 },
      ALIPAY: { amount: 1200.00, count: 2 }
    }
  }, kw || {});
}
function normalRevenue() {
  return {
    success: true, source: 'ALL', summary: summary(), total: 4, page: 1, size: 30,
    list: [
      xrow('PAY', 31, 386.00, 'PAID', 'WECHAT', '13851918986'),
      xrow('REFUND', 16, 300.00, 'SUBMITTED', 'WECHAT', '13800138001'),
      xrow('REFUND', 17, null, 'SUBMITTED', 'CASH', 'NOPHONE', { customer: null, phone: null, orderNo: null }),
      xrow('PAY', 30, 120.00, 'CREATED', 'CARD', '13200132010', { customer: '吴十一', phone: '132****2010' })
    ]
  };
}
function mkSpec(kw) {
  return Object.assign({ revenue: normalRevenue() }, kw || {});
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
    location: { pathname: '/biz.html', search: '', hash: '#s-revdetail' },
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
      ago: v => (v ? String(v) : '—')
    },
    AppRoleGuard: {
      has: a => { roleCalls.push(['has', a]); return false; },
      allow: a => { roleCalls.push(['allow', a]); return false; },
      can: a => { roleCalls.push(['can', a]); return false; }
    },
    AppApi: {
      // GET /finance/revenue?source=&page=&size= —— 记录 (method,key,args)
      financeRevenue: (src, pg, sz) => {
        calls.push({ method: 'GET', key: 'financeRevenue', args: { source: src, page: pg, size: sz } });
        return Promise.resolve(spec.revenue);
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

function run(ctx, seg) {
  vm.runInNewContext(seg, ctx, { filename: 'page-fin.js#iife5' });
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
  const full = fs.readFileSync(SRC, 'utf8');
  const seg = sliceFifth(full);

  console.log('== 场景 -1：切片范围 + 迷你 DOM 解析器对照用例（坑 #261 自检） ==');
  {
    const probe = el('div');
    probe.innerHTML = '<div class="revrow" data-go="revcust" data-cid="NOPHONE">' +
      '<span class="amt mono">—</span></div>';
    check('解析器：.revrow 能被类选择器查到', probe.querySelectorAll('.revrow').length === 1);
    check('解析器：attrs.class 与 cls 同步',
      probe.querySelector('.revrow').attrs.class === 'revrow' &&
      probe.querySelector('.revrow').cls.includes('revrow'));
    check('解析器：[data-cid="NOPHONE"] 命中',
      !!probe.querySelector('[data-cid="NOPHONE"]'));
    check('解析器：button[data-src] 复合选择器命中',
      (function () { const p = el('div'); p.innerHTML = '<button data-src="PAY">收款</button>';
        return p.querySelectorAll('button[data-src]').length === 1; })());
    check('第 5 片段恰好含 1 个顶层 IIFE（前 4 个已排除）',
      (seg.match(/^\(function \(\) \{/gm) || []).length === 1,
      String((seg.match(/^\(function \(\) \{/gm) || []).length));
    check('第 5 片段不含前 4 屏的取数方法（payments/settlements/overview/recon）',
      !/AppApi\.(payments|settlements|financeOverview|financeRecon)\(/.test(seg));
    check('第 5 片段含 s-revdetail 与 financeRevenue（确认切对屏）',
      seg.includes("'s-revdetail'") && seg.includes('AppApi.financeRevenue'));
  }

  console.log('== 场景 0：未登录守卫 ==');
  {
    const page = buildPage(true);
    const { ctx, calls } = makeCtx(page, mkSpec(), { loggedOut: true });
    run(ctx, seg);
    await flush();
    check('未登录跳登录页带 ret', countCall(calls, 'NAV', 'go') === 1 &&
      lastCall(calls, 'NAV', 'go').url.indexOf('login.html?ret=') === 0,
      JSON.stringify(calls));
    check('未登录不发 financeRevenue', countCall(calls, 'GET', 'financeRevenue') === 0);
  }

  console.log('== 场景 1：默认屏 on 自己拉数 + 请求参数中间证据 ==');
  {
    const page = buildPage(true);
    const spec = mkSpec();
    const { ctx, calls } = makeCtx(page, spec);
    run(ctx, seg);
    await flush();
    check('脚本尾部自行发起 financeRevenue（不等 screen:enter）',
      countCall(calls, 'GET', 'financeRevenue') === 1, JSON.stringify(calls));
    const c = lastCall(calls, 'GET', 'financeRevenue');
    check('financeRevenue method=GET / key=financeRevenue（中间证据）',
      !!c && c.method === 'GET' && c.key === 'financeRevenue');
    check('初始请求参数 source=ALL / page=1 / size=30',
      !!c && c.args.source === 'ALL' && c.args.page === 1 && c.args.size === 30,
      c ? JSON.stringify(c.args) : 'no-call');
    check('mock 响应全部带 success（坑 #259 自检）',
      Object.keys(spec).every(k => spec[k] && Object.prototype.hasOwnProperty.call(spec[k], 'success')));
    check('renderNote 已渲染口径说明',
      page.revNote.innerHTML.includes('退费的真实链路'));
    check('renderNote 写明 lc_payment_record / lc_store_refund 同源口径',
      page.revNote.innerHTML.includes('lc_payment_record') &&
      page.revNote.innerHTML.includes('lc_store_refund'));
    check('renderNote 写明「点任意一行」可看顾客',
      page.revNote.innerHTML.includes('点任意一行'));
  }

  console.log('== 场景 2：ALL 今日口径（收款 − 退款申请） ==');
  {
    const page = buildPage(true);
    const { ctx } = makeCtx(page, mkSpec());
    run(ctx, seg);
    await flush();
    check('revLabel 文案「今日净收 = 收款 − 退款申请」',
      page.revLabel.textContent === '今日净收 = 收款 − 退款申请',
      page.revLabel.textContent);
    check('revTotal 取服务端 todayNetTotal=2500.00（不写死）',
      page.revTotal.textContent === '¥2500.00', page.revTotal.textContent);
    check('revCnt 今日笔数 = todayPaidCount(5) + todayRefundCount(2) = 7',
      page.revCnt.textContent.includes('今日 7 笔'), page.revCnt.textContent);
    check('revCnt 含 todayByPlatform 拆分「微信 / 支付宝」',
      page.revCnt.textContent.includes('微信') && page.revCnt.textContent.includes('支付宝'),
      page.revCnt.textContent);
    check('revCnt 累计已收取服务端 paidTotal=8420.00 / paidCount=12',
      page.revCnt.textContent.includes('累计已收 ¥8420.00') &&
      page.revCnt.textContent.includes('（12 笔）'), page.revCnt.textContent);
    check('revN 取服务端 total=4 笔', page.revN.textContent === '4 笔',
      page.revN.textContent);
  }

  console.log('== 场景 3：来源切换 ALL / PAY / REFUND 各自请求参数与今日口径（F2） ==');
  {
    const page = buildPage(true);
    const { ctx, calls } = makeCtx(page, mkSpec());
    run(ctx, seg);
    await flush();

    // PAY
    ctx._click(page.bPay);
    await flush();
    let c = lastCall(calls, 'GET', 'financeRevenue');
    check('点 PAY：financeRevenue 再发一次',
      countCall(calls, 'GET', 'financeRevenue') === 2,
      String(countCall(calls, 'GET', 'financeRevenue')));
    check('点 PAY：参数 source=PAY / page=1 / size=30',
      !!c && c.args.source === 'PAY' && c.args.page === 1 && c.args.size === 30,
      c ? JSON.stringify(c.args) : 'no-call');
    check('点 PAY：revLabel「今日收款 · 已收款口径」',
      page.revLabel.textContent === '今日收款 · 已收款口径', page.revLabel.textContent);
    check('点 PAY：revTotal 取 todayPaidTotal=3200.00',
      page.revTotal.textContent === '¥3200.00', page.revTotal.textContent);
    check('点 PAY：revCnt 笔数取 todayPaidCount=5（不把退款算进来）',
      page.revCnt.textContent.includes('今日 5 笔'), page.revCnt.textContent);
    check('点 PAY：segbar on 落到 PAY 按钮',
      page.bPay.classList.contains('on') && !page.bAll.classList.contains('on') &&
      !page.bRefund.classList.contains('on'));

    // REFUND
    ctx._click(page.bRefund);
    await flush();
    c = lastCall(calls, 'GET', 'financeRevenue');
    check('点 REFUND：参数 source=REFUND / page=1 / size=30',
      !!c && c.args.source === 'REFUND' && c.args.page === 1 && c.args.size === 30,
      c ? JSON.stringify(c.args) : 'no-call');
    check('点 REFUND：revLabel「今日退款申请 · 申请口径」',
      page.revLabel.textContent === '今日退款申请 · 申请口径', page.revLabel.textContent);
    check('点 REFUND：revTotal 取 todayRefundTotal=700.00',
      page.revTotal.textContent === '¥700.00', page.revTotal.textContent);
    check('点 REFUND：revCnt 笔数取 todayRefundCount=2',
      page.revCnt.textContent.includes('今日 2 笔'), page.revCnt.textContent);
    check('点 REFUND：segbar on 落到 REFUND 按钮',
      page.bRefund.classList.contains('on') && !page.bPay.classList.contains('on'));

    // 回到 ALL
    ctx._click(page.bAll);
    await flush();
    c = lastCall(calls, 'GET', 'financeRevenue');
    check('点回 ALL：参数 source=ALL', !!c && c.args.source === 'ALL',
      c ? JSON.stringify(c.args) : 'no-call');
    check('点回 ALL：revTotal 回到 todayNetTotal=2500.00',
      page.revTotal.textContent === '¥2500.00', page.revTotal.textContent);
    check('点回 ALL：segbar on 落回 ALL 按钮',
      page.bAll.classList.contains('on') && !page.bRefund.classList.contains('on'));
    // 点当前已选中的按钮不应重复发请求
    const before = countCall(calls, 'GET', 'financeRevenue');
    ctx._click(page.bAll);
    await flush();
    check('重复点同一来源不重复发请求（v !== RV.src 守卫）',
      countCall(calls, 'GET', 'financeRevenue') === before,
      before + ' -> ' + countCall(calls, 'GET', 'financeRevenue'));
  }

  console.log('== 场景 4：整行 data-go / data-cid 下钻（F1） ==');
  {
    const page = buildPage(true);
    const { ctx } = makeCtx(page, mkSpec());
    run(ctx, seg);
    await flush();
    const rows = page.revList.querySelectorAll('.revrow');
    check('渲染 4 条明细 .revrow', rows.length === 4, String(rows.length));
    check('每条整行 data-go="revcust"（F1）',
      rows.every(r => r.getAttribute('data-go') === 'revcust'),
      JSON.stringify(rows.map(r => r.getAttribute('data-go'))));
    check('data-cid 来自 revenue 增量字段 x.cid',
      JSON.stringify(rows.map(r => r.getAttribute('data-cid'))) ===
      JSON.stringify(['13851918986', '13800138001', 'NOPHONE', '13200132010']),
      JSON.stringify(rows.map(r => r.getAttribute('data-cid'))));
    check('首行展示 customer 姓名 + 脱敏 phone（cid 只作跳转参数）',
      rows[0].textContent.includes('Alan') && rows[0].textContent.includes('138****8986'),
      rows[0].textContent.slice(0, 160));
    check('首行文本不含手机号原文 13851918986',
      !rows[0].textContent.includes('13851918986'), rows[0].textContent.slice(0, 160));
    check('无 cid 的行兜底 data-cid="NOPHONE"（后端哨兵）',
      rows[2].getAttribute('data-cid') === 'NOPHONE');
    check('NOPHONE 行顾客显示「未留姓名」不造数',
      rows[2].textContent.includes('未留姓名'), rows[2].textContent.slice(0, 160));
    check('源码静态补证：cid = x.cid || NOPHONE（F1）',
      /var cid = x\.cid \|\| 'NOPHONE';/.test(seg));
    check('源码静态补证：整行 data-go="revcust"',
      /class="revrow" data-go="revcust" data-cid="/.test(seg));
    check('kind 标签：PAY→收款 / REFUND→退款',
      rows[0].textContent.includes('收款') && rows[1].textContent.includes('退款'));
    check('状态中文：CREATED→待支付 / SUBMITTED→已提交',
      rows[3].textContent.includes('待支付') && rows[1].textContent.includes('已提交'));
    check('平台中文：WECHAT→微信 / CARD→刷卡',
      rows[0].textContent.includes('微信') && rows[3].textContent.includes('刷卡'));
  }

  console.log('== 场景 5：退款金额 NULL 显示「—」（F3） ==');
  {
    const page = buildPage(true);
    const { ctx } = makeCtx(page, mkSpec());
    run(ctx, seg);
    await flush();
    const rows = page.revList.querySelectorAll('.revrow');
    const nullAmt = rows[2].querySelector('.amt');
    check('NULL 退款行 .amt 文本恰为「—」',
      !!nullAmt && nullAmt.textContent.trim() === '—',
      nullAmt ? nullAmt.textContent : 'no-amt');
    check('NULL 行不显示 0.00 / ¥0.00 / −0.00',
      !rows[2].textContent.includes('0.00') && !rows[2].textContent.includes('−0'),
      rows[2].textContent.slice(0, 160));
    check('NULL 行仍带退款标签（金额空不代表不是退款）',
      rows[2].textContent.includes('退款'));
    check('正常退款行金额带负号 −300.00',
      rows[1].textContent.includes('−300.00'), rows[1].textContent.slice(0, 160));
    check('收款行金额不带负号 386.00',
      rows[0].textContent.includes('386.00') && !rows[0].textContent.includes('−386.00'));
    check('源码静态补证：amt === null ? 走「—」分支',
      /amt === null \? '—'/.test(seg));
  }

  console.log('== 场景 6：分页（page+1 / rows 累加）与空态（F4） ==');
  {
    // 6a 分页
    const page = buildPage(true);
    const spec = mkSpec({ revenue: Object.assign(normalRevenue(), { total: 7 }) });
    const { ctx, calls } = makeCtx(page, spec);
    run(ctx, seg);
    await flush();
    const more = page.revList.querySelector('[data-rvact="more"]');
    check('total>rows 时渲染「加载更多（已 4 / 7）」',
      !!more && more.textContent.includes('加载更多（已 4 / 7）'),
      more ? more.textContent : 'no-btn');
    spec.revenue = Object.assign(normalRevenue(), { total: 7, page: 2,
      list: [xrow('PAY', 29, 66.00, 'PAID', 'CASH', '13700137000')] });
    ctx._click(more);
    await flush();
    const c = lastCall(calls, 'GET', 'financeRevenue');
    check('点 more 后 financeRevenue 再发一次',
      countCall(calls, 'GET', 'financeRevenue') === 2,
      String(countCall(calls, 'GET', 'financeRevenue')));
    check('点 more 后参数 page=2 / source=ALL / size=30',
      !!c && c.args.page === 2 && c.args.source === 'ALL' && c.args.size === 30,
      c ? JSON.stringify(c.args) : 'no-call');
    check('点 more 后行累加为 5（4 + 1），不是覆盖',
      page.revList.querySelectorAll('.revrow').length === 5,
      String(page.revList.querySelectorAll('.revrow').length));

    // 6b 空态三分支
    const cases = [
      { tag: 'ALL', src: null, want: '这段时间没有营收记录' },
      { tag: 'PAY', src: 'PAY', want: '这段时间没有收款记录' },
      { tag: 'REFUND', src: 'REFUND', want: '这段时间没有退款申请' }
    ];
    for (const cc of cases) {
      const p = buildPage(true);
      const cx = makeCtx(p, mkSpec({ revenue: Object.assign(normalRevenue(), { list: [], total: 0 }) }));
      run(cx.ctx, seg);
      await flush();
      if (cc.src) { cx.ctx._click(cc.src === 'PAY' ? p.bPay : p.bRefund); await flush(); }
      check('[' + cc.tag + '] 空态文案「' + cc.want + '」',
        p.revList.innerHTML.includes(cc.want), p.revList.innerHTML.slice(0, 200));
      check('[' + cc.tag + '] 空态提示独立成 span「换一个来源看看」',
        p.revList.querySelectorAll('span').some(s => s.textContent.includes('换一个来源看看')));
      check('[' + cc.tag + '] 空态不渲染 .revrow',
        p.revList.querySelectorAll('.revrow').length === 0);
    }
  }

  console.log('== 场景 7：加载态 / 403 错误态（message 原文 + 失败留卡片） ==');
  {
    const msg = '营收明细仅店长/管理员可见（MANAGER）';
    const p1 = buildPage(true);
    const c1 = makeCtx(p1, mkSpec({ revenue: { success: false, message: msg } }));
    run(c1.ctx, seg);
    await flush();
    check('403：financeRevenue 请求确实发出（服务端裁决，不预判 role）',
      countCall(c1.calls, 'GET', 'financeRevenue') === 1, JSON.stringify(c1.calls));
    check('403：没有调用前端角色守卫', c1.roleCalls.length === 0,
      JSON.stringify(c1.roleCalls));
    check('403：源码里没有 role 字符串预判分支（静态补证）',
      !/\.role\s*[!=]==?|profile\.role|AppRoleGuard\s*\.|role\s*===\s*['"]/.test(seg));
    check('403：toast 回显服务端 message 原文（中间证据）',
      c1.toasts.length > 0 && c1.toasts[c1.toasts.length - 1] === msg,
      JSON.stringify(c1.toasts));
    check('403：失败信息留在卡片「明细没拉到」',
      p1.revList.innerHTML.includes('明细没拉到'), p1.revList.innerHTML.slice(0, 220));
    check('403：卡片写明「限店长/管理员」',
      p1.revList.innerHTML.includes('限店长/管理员'));
    check('403：卡片给 data-rvact="reload" 重试按钮',
      !!p1.revList.querySelector('[data-rvact="reload"]'));
    check('403：失败不造数（revTotal 不写金额）',
      !p1.revTotal.textContent.includes('¥'), p1.revTotal.textContent);

    // 点 reload 恢复：另起一屏，先把 mock 换成正常数据再点重试
    const p2 = buildPage(true);
    const s2 = mkSpec({ revenue: { success: false, message: msg } });
    const c2 = makeCtx(p2, s2);
    run(c2.ctx, seg);
    await flush();
    s2.revenue = normalRevenue();
    c2.ctx._click(p2.revList.querySelector('[data-rvact="reload"]'));
    await flush();
    check('点 reload 后 financeRevenue 由 1 变 2',
      countCall(c2.calls, 'GET', 'financeRevenue') === 2,
      String(countCall(c2.calls, 'GET', 'financeRevenue')));
    check('点 reload 后恢复 4 行明细',
      p2.revList.querySelectorAll('.revrow').length === 4,
      String(p2.revList.querySelectorAll('.revrow').length));
    // 非本屏 id 不触发
    const before = countCall(c2.calls, 'GET', 'financeRevenue');
    c2.ctx._screenEnter('paylist', {});
    await flush();
    check('screen:enter(paylist) 不触发本屏重拉',
      countCall(c2.calls, 'GET', 'financeRevenue') === before);
  }

  console.log('== 场景 8：数字不写死（F5 / 规矩 318：注释里的假数字也要清） ==');
  {
    // 8a 动态证据：换一组服务端数值，头部跟着变
    const p1 = buildPage(true);
    const s1 = mkSpec({ revenue: Object.assign(normalRevenue(), {
      summary: summary({ todayNetTotal: 7777.77, todayPaidTotal: 8888.88,
                         todayRefundTotal: 1111.11, todayPaidCount: 9,
                         todayRefundCount: 4, paidTotal: 12345.67, paidCount: 33,
                         todayByPlatform: {} }),
      total: 9
    }) });
    const c1 = makeCtx(p1, s1);
    run(c1.ctx, seg);
    await flush();
    check('换 summary 后 revTotal=¥7777.77（不写死 2500.00）',
      p1.revTotal.textContent === '¥7777.77', p1.revTotal.textContent);
    check('换 summary 后 revCnt 笔数=9+4=13',
      p1.revCnt.textContent.includes('今日 13 笔'), p1.revCnt.textContent);
    check('换 summary 后 revCnt 累计=¥12345.67（33 笔）',
      p1.revCnt.textContent.includes('累计已收 ¥12345.67') &&
      p1.revCnt.textContent.includes('（33 笔）'), p1.revCnt.textContent);
    check('换 total 后 revN=9 笔', p1.revN.textContent === '9 笔', p1.revN.textContent);
    c1.ctx._click(p1.bPay);
    await flush();
    check('PAY 分支 revTotal=¥8888.88（跟随新 todayPaidTotal）',
      p1.revTotal.textContent === '¥8888.88', p1.revTotal.textContent);
    check('PAY 分支 revLabel 仍是「今日收款 · 已收款口径」',
      p1.revLabel.textContent === '今日收款 · 已收款口径', p1.revLabel.textContent);
    c1.ctx._click(p1.bRefund);
    await flush();
    check('REFUND 分支 revTotal=¥1111.11（跟随新 todayRefundTotal）',
      p1.revTotal.textContent === '¥1111.11', p1.revTotal.textContent);
    check('REFUND 分支 revCnt 笔数跟随新 todayRefundCount=4',
      p1.revCnt.textContent.includes('今日 4 笔'), p1.revCnt.textContent);

    // 8b 静态补证：头部数值一律经 F.money / F.money0(服务端字段)
    check('源码静态补证：revTotal 用 F.money(total)，无字面量金额',
      /t\.textContent = F\.money\(total\)/.test(seg) &&
      !/revTotal[^\n]*¥\d/.test(seg));
    check('源码静态补证：revCnt 累计用 F.money0(s.paidTotal)',
      /F\.money0\(s\.paidTotal\)/.test(seg));
    check('源码静态补证：今日三口径取服务端 summary 字段',
      /s\.todayPaidTotal/.test(seg) && /s\.todayRefundTotal/.test(seg) &&
      /s\.todayNetTotal/.test(seg));

    // 8c 规矩 318：同时扫描第 5 片段的**注释 + 正文**，禁预览稿假数字
    //    历史坑：预览稿注释写「沿用全稿口径（1,286 位会员 / 待结 ¥880 / 今日 41 人 / 2 笔待审）」，
    //    DOM 清了注释没清，下一个人会当真实口径抄回去。
    const banned = /1,286|1286 位会员|待结 ¥?880|今日 41 人|2 笔待审|沿用全稿口径|3,575\.00|8,420\.00/;
    check('规矩 318：第 5 片段（含注释）无预览稿假数字',
      !banned.test(seg),
      (seg.match(banned) || [''])[0]);
    // 明确验证「扫描范围覆盖注释」：把注释单独抽出来也过一遍
    const comments = (seg.match(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g) || []).join('\n');
    check('规矩 318：注释区单独扫描也无假数字（不是只扫正文）',
      comments.length > 0 && !banned.test(comments),
      (comments.match(banned) || [''])[0]);
  }

  console.log('== 场景 9：进屏重拉 + 下钻不拦截 [data-go] ==');
  {
    const page = buildPage(false);
    const { ctx, calls } = makeCtx(page, mkSpec());
    run(ctx, seg);
    await flush();
    check('非默认屏（无 on）脚本尾部不主动发请求',
      countCall(calls, 'GET', 'financeRevenue') === 0, JSON.stringify(calls));
    ctx._screenEnter('revdetail', {});
    await flush();
    check('screen:enter(revdetail) 后发起 financeRevenue',
      countCall(calls, 'GET', 'financeRevenue') === 1,
      String(countCall(calls, 'GET', 'financeRevenue')));
    check('screen:enter 后 renderNote 也渲染',
      page.revNote.innerHTML.includes('退费的真实链路'));
    const row = page.revList.querySelector('.revrow');
    const r = ctx._click(row);
    check('点击明细行：脚本不 preventDefault（下钻交给壳 activate）',
      r.defaultPrevented === false, JSON.stringify(r));
    check('源码静态补证：click 只认 data-src / data-rvact，不 closest([data-go])',
      /data-src\]/.test(seg) && /data-rvact/.test(seg) &&
      !/closest\(['"]\[data-go\]/.test(seg));
  }

  console.log('== 场景 10：esc 转义（服务端顾客名不当 HTML 执行） ==');
  {
    const page = buildPage(true);
    const rev = normalRevenue();
    rev.list[0].customer = '<script>alert(1)</script>';
    const { ctx } = makeCtx(page, mkSpec({ revenue: rev }));
    run(ctx, seg);
    await flush();
    check('顾客名里的 <script> 被转义',
      page.revList.innerHTML.includes('&lt;script&gt;') &&
      !page.revList.innerHTML.includes('<script>alert(1)</script>'));
  }

  console.log('\n===== 结果：' + pass + ' 通过 / ' + fail + ' 失败，共 ' + (pass + fail) + ' 条断言 =====');
  console.log('ASSERTIONS=' + (pass + fail) + ' PASS=' + pass + ' FAIL=' + fail);
  console.log('RESULT: ' + (fail > 0 ? 'FAIL' : 'PASS'));
  if (fail > 0) process.exit(1);
  console.log('OK 全部 ' + pass + ' 条断言通过');

  /* NOT COVERED（vm + 迷你 DOM 的能力边界，如实列出，不假装全覆盖）：
   *  - IIFE 私有状态 RV.src / RV.page / RV.rows / RV.data 不能直接读，只从请求参数与渲染推断；
   *  - 真实壳 activate → CustomEvent('screen:enter') → dispatchEvent 广播链路不跑，
   *    只手工调用已注册 handler；data-go / data-cid 在壳内转成 params 的过程不测；
   *  - CSS 渲染（segbar 高亮、.revrow 排版）vm 里只能验 class 字符串与 style；
   *  - 后端 SQL 口径（lc_payment_record PAID、lc_store_refund 全部状态、按 paid_at 归期）
   *    不在前端被测范围，只验前端展示的服务端数值与口径声明文案；
   *  - 原生 click / input 事件、真实网络与 setTimeout 不覆盖；
   *  - 前 4 个 IIFE（s-paylist / s-bills / s-fin / s-rec）明确不在本次范围，未执行、未断言。
   */
})().catch(e => { console.error(e && e.stack || e); process.exit(1); });
