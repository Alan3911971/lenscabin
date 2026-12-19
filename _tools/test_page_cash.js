/**
 * page-cash.js（提现审核 / 真打款屏）零依赖运行时单测
 *
 * 范式照 _tools/test_page_biz.js：node 内置 fs/path/vm + 手写迷你 DOM + 桩全局，
 * 不引入 jsdom / 不装任何 npm 包。用法：
 *     node _tools/test_page_cash.js      （exit 1 = 有失败）
 *
 * 本屏 POST /{id}/pay 会真发起微信商家转账，因此断言重点不是「截图好不好看」，
 * 而是把坑 #258/#259/#260 与规矩 319/320/321 锁成机械回归：
 *   A1 blockReason 与 payable 分离：硬阻断只认 payable===false；≥2,000 缺实名是软阻断，
 *      必须渲染姓名输入框且确认按钮可用（坑 #260）。
 *   A2 结果只回显服务端 message 原文：WAIT_USER_CONFIRM / ACCEPTED / PROCESSING
 *      不得渲染成「已打款成功」；失败态脚注不得出现「以微信回调为准」。
 *   A3 进屏无条件重拉列表（不缓存待审列表）；403 不按 role 字符串预判、由服务端裁决。
 *   A4 驳回原因为空不发请求；成功后重拉列表。
 *   A5 页头笔数与合计金额同源（不能笔数变了合计没变）。
 *
 * 中间证据（规矩 321）：所有 AppApi 桩记录 (method, key)，断言「请求确实发出」、
 * 「body 带了补齐字段」、「结果文案用了服务端原文」，不只验 disabled 这类终态。
 * 所有 mock 响应第一行就带 success（坑 #259）。
 */
const fs = require('fs');
const vm = require('vm');
const path = require('path');

const SRC = path.join(__dirname, '..', '_app_v2', 'split-src', 'page-cash.js');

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

/** 匹配复合选择器：tag / .cls / #id / [attr] / [attr="v"]，可连续拼接 */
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

/** querySelectorAll：支持逗号分组 + 空格后代序列（含 #s-cash [data-cact] 这类） */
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
  return all.filter(n => set.has(n));   // 保持 DOM 顺序
}

/** 把脚本拼出的 innerHTML 解析成真实节点树，才能数出 .entry / [data-cact] / 输入框 */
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
    // class 属性必须同步到 cls 数组，否则 .mcard / .entry 这类类选择器匹配不到
    if (n.attrs.class !== undefined) {
      n.cls = String(n.attrs.class).split(/\s+/).filter(Boolean);
    }
    stack[stack.length - 1].appendChild(n);
    if (!VOID[tag] && !selfClose) stack.push(n);
  }
  if (last < html.length) pushText(html.slice(last));
}

/* ==================== 静态 DOM（照 s-cash 真值容器） ==================== */
function buildPage(on) {
  const docRoot = el('#document');
  const scr = el('div', 'screen' + (on === false ? '' : ' on'));
  scr.id = 's-cash';
  docRoot.appendChild(scr);
  const head = el('div'); head.id = 'cashHead'; scr.appendChild(head);
  const pendN = el('span'); pendN.id = 'cashPendN'; scr.appendChild(pendN);
  const pend = el('div'); pend.id = 'cashPend'; scr.appendChild(pend);
  const doneN = el('span'); doneN.id = 'cashDoneN'; scr.appendChild(doneN);
  const done = el('div'); done.id = 'cashDone'; scr.appendChild(done);
  const rule = el('div'); rule.id = 'cashRule'; scr.appendChild(rule);
  const badge = el('span', 'wdpend');
  badge.setAttribute('data-suf', ' · 会员提现'); scr.appendChild(badge);
  const ruleBtn = el('button'); ruleBtn.setAttribute('data-act', 'cash-rule'); scr.appendChild(ruleBtn);
  return { docRoot, scr, head, pendN, pend, doneN, done, rule, badge, ruleBtn };
}

/* ==================== mock 响应工厂（每个第一行都是 success） ==================== */
function wrow(id, amount, status, name, remark) {
  return { id: id, userId: 6 + id, amount: amount, status: status,
    statusCn: status === 'PENDING' ? '待审核' : (status === 'PAID' ? '已打款' :
      (status === 'REJECTED' ? '已驳回' : '处理中')),
    payMethod: 'WECHAT', realName: name, auditRemark: remark || null,
    createdText: '11-09 10:12' };
}

function normalList() {
  return { success: true, list: [
    wrow(21, 120.00, 'PENDING', '赵女士'),
    wrow(22, 200.00, 'PENDING', '钱先生'),
    wrow(19, 88.00, 'PAID', '孙女士'),
    wrow(18, 300.00, 'REJECTED', '周先生', '银行卡信息不符'),
    wrow(17, 50.00, 'PAID', '吴女士')
  ], total: 5, pendingCount: 2, pendingAmount: 320.00 };
}

/** 打款成功后服务端重拉的结果：笔数与合计必须一起变（同源） */
function afterList() {
  return { success: true, list: [
    wrow(22, 200.00, 'PENDING', '钱先生'),
    wrow(21, 120.00, 'PROCESSING', '赵女士'),
    wrow(19, 88.00, 'PAID', '孙女士'),
    wrow(18, 300.00, 'REJECTED', '周先生', '银行卡信息不符'),
    wrow(17, 50.00, 'PAID', '吴女士')
  ], total: 5, pendingCount: 1, pendingAmount: 200.00 };
}

function detail(kw) {
  return Object.assign({
    success: true, id: 21, amount: 120.00,
    hasOpenid: true, payable: true, needRealName: false, realName: null,
    blockReason: '', planTitle: '297 知遇会员',
    memberBalance: 480, memberTotalEarned: 1200, directCount: 3, teamCount: 8
  }, kw || {});
}

function mkSpec(kw) {
  return Object.assign({
    list: normalList(),
    detail: detail(),
    pay: { success: true, message: '已打款成功', state: 'SUCCESS' },
    reject: { success: true, message: '已驳回，金额已退回对方余额' },
    my: { success: true, profile: { role: 'GUIDE' } },
    todo: { success: true, counts: {} },
    board: { success: true, kpi: {} }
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
    location: { pathname: '/biz.html', search: '', hash: '#s-cash' },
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
    // 若业务脚本将来加了「前端按 role 预判权限」，这个桩会被调用（且恒返回 false）
    AppRoleGuard: {
      has: a => { roleCalls.push(['has', a]); return false; },
      allow: a => { roleCalls.push(['allow', a]); return false; },
      can: a => { roleCalls.push(['can', a]); return false; }
    },
    AppApi: {
      fissionWithdraws: q => { calls.push({ method: 'GET', key: 'list', q: q }); return Promise.resolve(spec.list); },
      fissionWithdraw: id => { calls.push({ method: 'GET', key: 'detail', id: id }); return Promise.resolve(spec.detail); },
      fissionPay: (id, body) => { calls.push({ method: 'POST', key: 'pay', id: id, body: body }); return Promise.resolve(spec.pay); },
      fissionReject: (id, remark) => { calls.push({ method: 'POST', key: 'reject', id: id, remark: remark }); return Promise.resolve(spec.reject); },
      my: () => { calls.push({ method: 'GET', key: 'my' }); return Promise.resolve(spec.my); },
      todo: () => { calls.push({ method: 'GET', key: 'todo' }); return Promise.resolve(spec.todo); },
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
  ctx._input = (node, value) => {
    node.value = value;
    (handlers.input || []).forEach(h => h.fn({ target: node }));
  };
  ctx._screenEnter = id => {
    (handlers['screen:enter'] || []).forEach(h => h.fn({ detail: { id: id, params: {} } }));
  };
  return { ctx: ctx, calls: calls, toasts: toasts, roleCalls: roleCalls, handlers: handlers };
}

function run(ctx, src) {
  vm.runInNewContext(src, ctx, { filename: 'page-cash.js' });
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
function findBtn(page, act, cid) {
  let sel = '[data-cact="' + act + '"]';
  if (cid !== undefined) sel += '[data-cid="' + cid + '"]';
  return page.pend.querySelector(sel) || page.docRoot.querySelector(sel);
}
/** 从 #cashPend 的渲染结果里找输入控件（真实解析出来的节点） */
function findField(page, field, cid) {
  let sel = '[data-cfield="' + field + '"]';
  if (cid !== undefined) sel += '[data-cid="' + cid + '"]';
  return page.pend.querySelector(sel);
}
/** 一次「点通过并打款 → 拿自检」的标准前置 */
async function openPay(page, ctx) {
  const b = findBtn(page, 'pay-open', '21');
  check('渲染出「通过并打款」入口', !!b);
  if (b) ctx._click(b);
  await flush();
}

/* ==================== 用例 ==================== */
(async function main() {
  const src = fs.readFileSync(SRC, 'utf8');

  console.log('== 场景 0：未登录守卫 ==');
  {
    const page = buildPage(true);
    const { ctx, calls } = makeCtx(page, mkSpec(), { loggedOut: true });
    run(ctx, src);
    await flush();
    check('未登录跳登录页带 ret', countCall(calls, 'NAV', 'go') === 1,
      JSON.stringify(calls));
    check('未登录不发任何接口请求',
      calls.filter(c => c.method !== 'NAV').length === 0, JSON.stringify(calls));
  }

  console.log('== 场景 1：默认屏 class="screen on" 自己直接 load（不派发 screen:enter） ==');
  {
    const page = buildPage(true);
    const spec = mkSpec();
    const { ctx, calls } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    check('脚本尾部自行发起列表请求', countCall(calls, 'GET', 'list') === 1,
      JSON.stringify(calls));
    check('进屏请求带 status:ALL（全量，不隐藏历史）',
      !!lastCall(calls, 'GET', 'list') &&
      lastCall(calls, 'GET', 'list').q.status === 'ALL',
      JSON.stringify(lastCall(calls, 'GET', 'list')));
    check('mock 响应全部带 success 字段（坑 #259 自检）',
      Object.keys(spec).every(k => spec[k] && Object.prototype.hasOwnProperty.call(spec[k], 'success')),
      Object.keys(spec).filter(k => !spec[k] || !Object.prototype.hasOwnProperty.call(spec[k], 'success')).join(','));
  }

  console.log('== 场景 2：初始列表 / 页头笔数与合计同源 / 目录徽标联动 ==');
  {
    const page = buildPage(true);
    const { ctx } = makeCtx(page, mkSpec());
    run(ctx, src);
    await flush();
    const headHTML = page.head.innerHTML;
    check('页头笔数取服务端 pendingCount=2（大字位置 >2<span）',
      headHTML.includes('>2<span'), headHTML.slice(0, 220));
    check('页头合计取同一响应的 pendingAmount=¥320.00', headHTML.includes('合计 ¥320.00'),
      headHTML.slice(0, 260));
    check('待审分组计数 2 笔（与列表条数同源）', page.pendN.textContent === '2 笔',
      page.pendN.textContent);
    check('已处理分组显示「全部 3 笔」', page.doneN.textContent === '全部 3 笔',
      page.doneN.textContent);
    check('待审卡片渲染 2 张', page.pend.querySelectorAll('.mcard').length === 2,
      String(page.pend.querySelectorAll('.mcard').length));
    check('已处理行渲染 3 条', page.done.querySelectorAll('.lr').length === 3,
      String(page.done.querySelectorAll('.lr').length));
    check('目录徽标联动为「2 笔待审 · 会员提现」',
      page.badge.textContent === '2 笔待审 · 会员提现', page.badge.textContent);
  }

  console.log('== 场景 3：硬阻断 payable===false（blockReason 有值） ==');
  {
    const page = buildPage(true);
    const spec = mkSpec({
      detail: detail({ hasOpenid: false, payable: false,
        blockReason: '该用户没有小程序 openid，无法发起商家转账（让顾客重新授权登录）' })
    });
    const { ctx, calls, toasts } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    await openPay(page, ctx);
    const payDo = findBtn(page, 'pay-do', '21');
    check('硬阻断渲染出确认按钮', !!payDo);
    check('硬阻断：确认按钮被禁用', !!payDo && payDo.disabled === true,
      payDo ? String(payDo.disabled) : 'no-btn');
    check('硬阻断：自检行标题写清判据「基础条件（openid / 状态）」',
      page.pend.innerHTML.includes('基础条件（openid / 状态）'));
    check('硬阻断：#cashPend 里出现 openid 字样（中间证据，坑 #259）',
      page.pend.innerHTML.includes('openid'));
    check('硬阻断：不渲染真实姓名输入框', !findField(page, 'realName'));
    // 直接派发到 handler（绕开真实 DOM 的 disabled 语义），验业务层守卫也拦住
    if (payDo) ctx._click(payDo);
    await flush();
    check('硬阻断：控制流认 payable===false，pay 请求没发出',
      countCall(calls, 'POST', 'pay') === 0, JSON.stringify(calls.filter(c => c.method === 'POST')));
    check('硬阻断：toast 回显服务端 blockReason 原文',
      toasts.length === 1 && toasts[0].indexOf('openid') > 0, JSON.stringify(toasts));
  }

  console.log('== 场景 4：软阻断 ≥2,000 缺实名（payable 仍 true，坑 #260） ==');
  {
    const page = buildPage(true);
    const spec = mkSpec({
      list: (function () { const l = normalList(); l.list[0] = wrow(21, 2500.00, 'PENDING', '赵女士'); l.pendingAmount = 2700.00; return l; })(),
      detail: detail({ amount: 2500.00, needRealName: true, realName: null,
        blockReason: '金额 ≥ 2000 元，微信要求收款人真实姓名，这单没填' })
    });
    const { ctx, calls, toasts } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    await openPay(page, ctx);
    const payDo = findBtn(page, 'pay-do', '21');
    check('软阻断：渲染真实姓名输入框', !!findField(page, 'realName', '21'));
    check('软阻断：输入框提示「填收款人真实姓名」',
      page.pend.innerHTML.includes('填收款人真实姓名'));
    check('软阻断：确认按钮可用（disabled===false）', !!payDo && payDo.disabled === false,
      payDo ? String(payDo.disabled) : 'no-btn');
    check('软阻断：blockReason 有值也不禁用按钮（控制流不认文案）',
      !!spec.detail.blockReason && !!payDo && payDo.disabled === false);
    check('软阻断：自检行标题仍是「基础条件（openid / 状态）」',
      page.pend.innerHTML.includes('基础条件（openid / 状态）'));

    // 4a 不填姓名直接点：不发请求，提示必填
    if (payDo) ctx._click(payDo);
    await flush();
    check('软阻断未填姓名：pay 请求没发出',
      countCall(calls, 'POST', 'pay') === 0, JSON.stringify(calls.filter(c => c.method === 'POST')));
    check('软阻断未填姓名：toast 要求填写真实姓名',
      toasts.some(t => t.indexOf('真实姓名') > 0), JSON.stringify(toasts));

    // 4b 填了姓名再点：请求真发出，且补齐字段进入 body
    const f = findField(page, 'realName', '21');
    if (f) ctx._input(f, '赵六');
    await flush();
    const payDo2 = findBtn(page, 'pay-do', '21');
    if (payDo2) ctx._click(payDo2);
    await flush();
    check('软阻断补齐姓名后：pay 请求确实发出（中间证据）',
      countCall(calls, 'POST', 'pay') === 1, JSON.stringify(calls.filter(c => c.key === 'pay')));
    const pc = lastCall(calls, 'POST', 'pay');
    check('软阻断补齐姓名后：body.realName 带上填的值',
      !!pc && pc.body && pc.body.realName === '赵六', pc ? JSON.stringify(pc.body) : 'no-call');
  }

  console.log('== 场景 5：blockReason 有值但 payable=true 且非实名类，按钮仍可用 ==');
  {
    const page = buildPage(true);
    const spec = mkSpec({
      detail: detail({ blockReason: '会员昨日改过收款账户，请核对后打款' })
    });
    const { ctx } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    await openPay(page, ctx);
    const payDo = findBtn(page, 'pay-do', '21');
    check('仅文案有 blockReason 不禁用确认按钮', !!payDo && payDo.disabled === false,
      payDo ? String(payDo.disabled) : 'no-btn');
    check('非实名类软提示不渲染姓名输入框', !findField(page, 'realName'));
  }

  console.log('== 场景 6：打款结果只回显服务端 message 原文（规矩 319③） ==');
  {
    const cases = [
      { tag: 'SUCCESS', pay: { success: true, message: '已打款成功', state: 'SUCCESS' },
        must: ['已打款成功'], mustnot: ['已提交，等对方', '已受理'] },
      { tag: 'WAIT_USER_CONFIRM', pay: { success: true, message: '已提交，等对方在微信里确认收款', state: 'WAIT_USER_CONFIRM' },
        must: ['已提交，等对方在微信里确认收款'], mustnot: ['已打款成功', '打款已提交'] },
      { tag: 'ACCEPTED', pay: { success: true, message: '已受理，以回调为准', state: 'ACCEPTED' },
        must: ['已受理，以回调为准'], mustnot: ['已打款成功', '打款已提交'] },
      { tag: 'PROCESSING', pay: { success: true, message: '转账处理中，请稍后查看', state: 'PROCESSING' },
        must: ['转账处理中，请稍后查看'], mustnot: ['已打款成功', '打款已提交'] }
    ];
    for (const c of cases) {
      const page = buildPage(true);
      const spec = mkSpec({ pay: c.pay });
      const { ctx, calls, toasts } = makeCtx(page, spec);
      run(ctx, src);
      await flush();
      await openPay(page, ctx);
      const payDo = findBtn(page, 'pay-do', '21');
      if (payDo) ctx._click(payDo);
      await flush();
      const head = page.head.innerHTML;
      check('[' + c.tag + '] pay 请求确实发出（坑 #258 中间证据）',
        countCall(calls, 'POST', 'pay') === 1, JSON.stringify(calls.filter(x => x.key === 'pay')));
      check('[' + c.tag + '] 结果回显服务端 message 原文',
        c.must.every(s => head.includes(s)), head.slice(0, 260));
      check('[' + c.tag + '] 不出现禁用的其它事实文案',
        c.mustnot.every(s => !head.includes(s)), head.slice(0, 260));
      check('[' + c.tag + '] 不回落成默认文案「打款已提交」',
        !head.includes('打款已提交'));
      check('[' + c.tag + '] toast 也是服务端原文，不是默认文案',
        toasts.length > 0 && toasts[toasts.length - 1] === c.pay.message,
        JSON.stringify(toasts));
    }
  }

  console.log('== 场景 7：失败态脚注 + 失败信息留在卡片里（规矩 319④） ==');
  {
    const page = buildPage(true);
    const spec = mkSpec({
      pay: { success: false, message: '微信拒绝了这次转账：收款账户异常', state: 'FAIL' }
    });
    const { ctx, calls } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    await openPay(page, ctx);
    const payDo = findBtn(page, 'pay-do', '21');
    if (payDo) ctx._click(payDo);
    await flush();
    const head = page.head.innerHTML;
    check('失败态：pay 请求确实发出', countCall(calls, 'POST', 'pay') === 1);
    check('失败态：回显服务端 message 原文', head.includes('微信拒绝了这次转账：收款账户异常'));
    check('失败态：脚注写「没有产生资金动作」', head.includes('没有产生资金动作'), head.slice(0, 300));
    check('失败态：脚注不出现「以微信回调为准」', !head.includes('以微信回调为准'));
    check('失败态：卡片里也留了失败信息（不只 toast）',
      page.pend.innerHTML.includes('微信拒绝了这次转账：收款账户异常'));
    check('失败态：结果行标 ok=false 的琥珀色',
      page.pend.innerHTML.includes('amber-soft'));
    check('失败态：不刷新列表（失败不重拉，避免掩盖现场）',
      countCall(calls, 'GET', 'list') === 1, String(countCall(calls, 'GET', 'list')));
  }

  console.log('== 场景 8：403 由服务端裁决 / 不按 role 字符串预判（规矩 319②） ==');
  {
    const page = buildPage(true);
    const spec = mkSpec({
      pay: { success: false, message: '需要店长权限' },
      my: { success: true, profile: { role: 'GUIDE' } }   // 故意给非店长身份
    });
    const { ctx, calls, roleCalls } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    await openPay(page, ctx);
    const payDo = findBtn(page, 'pay-do', '21');
    if (payDo) ctx._click(payDo);
    await flush();
    const head = page.head.innerHTML;
    check('403：身份是导购也真发 pay 请求（前端不预判 role）',
      countCall(calls, 'POST', 'pay') === 1, JSON.stringify(calls.filter(x => x.method === 'POST')));
    check('403：没有调用前端角色守卫做预判', roleCalls.length === 0,
      JSON.stringify(roleCalls));
    check('403：结果由服务端裁决「没有店长权限」', head.includes('没有店长权限'));
    check('403：结果写明「未产生任何资金动作」', head.includes('未产生任何资金动作'));
    check('403：不显示「已打款成功」', !head.includes('已打款成功'));
    check('403：失败不重拉列表', countCall(calls, 'GET', 'list') === 1,
      String(countCall(calls, 'GET', 'list')));
    check('源码里没有 role 字符串预判分支（静态补证，闭包内无法运行时穷举）',
      !/\.role\s*[!=]==?|profile\.role|AppRoleGuard\s*\.|role\s*===\s*['"]/.test(src));
  }

  console.log('== 场景 9：驳回原因必填；成功后重拉 + 回显原文 ==');
  {
    // 9a 空原因
    const p1 = buildPage(true);
    const s1 = mkSpec();
    const c1 = makeCtx(p1, s1);
    run(c1.ctx, src);
    await flush();
    const rb = findBtn(p1, 'reject-open', '21');
    check('渲染出「驳回」入口', !!rb);
    if (rb) c1.ctx._click(rb);
    await flush();
    check('驳回区渲染原因输入框', !!findField(p1, 'remark', '21'));
    const rdo = findBtn(p1, 'reject-do', '21');
    if (rdo) c1.ctx._click(rdo);
    await flush();
    check('驳回原因为空：不发 reject 请求',
      countCall(c1.calls, 'POST', 'reject') === 0,
      JSON.stringify(c1.calls.filter(x => x.method === 'POST')));
    check('驳回原因为空：toast 提示必填',
      c1.toasts.some(t => t.indexOf('请填驳回原因') === 0), JSON.stringify(c1.toasts));

    // 9b 填原因
    const p2 = buildPage(true);
    const s2 = mkSpec();
    const c2 = makeCtx(p2, s2);
    run(c2.ctx, src);
    await flush();
    const rb2 = findBtn(p2, 'reject-open', '21');
    if (rb2) c2.ctx._click(rb2);
    await flush();
    const field = findField(p2, 'remark', '21');
    if (field) c2.ctx._input(field, '银行卡信息不符');
    const rdo2 = findBtn(p2, 'reject-do', '21');
    if (rdo2) c2.ctx._click(rdo2);
    await flush();
    check('填原因后：reject 请求确实发出',
      countCall(c2.calls, 'POST', 'reject') === 1,
      JSON.stringify(c2.calls.filter(x => x.key === 'reject')));
    const rc = lastCall(c2.calls, 'POST', 'reject');
    check('填原因后：remark 原样传给服务端',
      !!rc && rc.remark === '银行卡信息不符', rc ? String(rc.remark) : 'no-call');
    check('驳回成功：回显服务端 message 原文',
      p2.head.innerHTML.includes('已驳回，金额已退回对方余额'));
    check('驳回成功：脚注是「金额已退回会员余额」而不是打款口径',
      p2.head.innerHTML.includes('金额已退回会员余额'));
    check('驳回成功：脚注不说「以微信回调为准」',
      !p2.head.innerHTML.includes('以微信回调为准'));
    check('驳回成功：重拉列表', countCall(c2.calls, 'GET', 'list') === 2,
      String(countCall(c2.calls, 'GET', 'list')));
  }

  console.log('== 场景 10：成功后重拉 / 页头笔数与合计金额同源同步变化 ==');
  {
    const page = buildPage(true);
    const spec = mkSpec();
    const { ctx, calls } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    check('重拉前页头 2 笔 / 合计 ¥320.00',
      page.head.innerHTML.includes('合计 ¥320.00'));
    // 模拟服务端：这单已放款，重拉时笔数与合计一起变
    spec.list = afterList();
    await openPay(page, ctx);
    const payDo = findBtn(page, 'pay-do', '21');
    if (payDo) ctx._click(payDo);
    await flush();
    check('打款成功后重拉列表（GET list 由 1 变 2）',
      countCall(calls, 'GET', 'list') === 2, String(countCall(calls, 'GET', 'list')));
    const head = page.head.innerHTML;
    check('重拉后页头笔数变 1（不是缓存的 2）',
      head.includes('>1<span'), head.slice(0, 220));
    check('重拉后合计同步变 ¥200.00（笔数变了合计不能没变）',
      head.includes('合计 ¥200.00'), head.slice(0, 260));
    check('重拉后不再显示旧合计 ¥320.00', !head.includes('¥320.00'), head.slice(0, 260));
    check('重拉后目录徽标同步变「1 笔待审 · 会员提现」',
      page.badge.textContent === '1 笔待审 · 会员提现', page.badge.textContent);
    check('重拉后待审分组计数变 1 笔', page.pendN.textContent === '1 笔',
      page.pendN.textContent);
  }

  console.log('== 场景 11：进屏无条件重拉（铁律①，不缓存待审列表） ==');
  {
    const page = buildPage(true);
    const spec = mkSpec();
    const { ctx, calls } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    const before = countCall(calls, 'GET', 'list');
    ctx._screenEnter('cash');
    await flush();
    check('screen:enter(cash) 后无条件重拉列表',
      countCall(calls, 'GET', 'list') === before + 1,
      before + ' -> ' + countCall(calls, 'GET', 'list'));
    // 换一份服务端数据再进屏，验证没有拿缓存
    spec.list = afterList();
    ctx._screenEnter('cash');
    await flush();
    check('再次进屏后页头用新响应（不缓存待审列表）',
      page.head.innerHTML.includes('合计 ¥200.00') && !page.head.innerHTML.includes('¥320.00'),
      page.head.innerHTML.slice(0, 260));
    const before2 = countCall(calls, 'GET', 'list');
    ctx._screenEnter('biz');
    await flush();
    check('非 cash 屏的 screen:enter 不触发本屏重拉',
      countCall(calls, 'GET', 'list') === before2,
      before2 + ' -> ' + countCall(calls, 'GET', 'list'));
  }

  console.log('== 场景 12：列表失败降级 + 点重读恢复 ==');
  {
    const page = buildPage(true);
    const spec = mkSpec({ list: { success: false, message: '读提现列表失败：mock' } });
    const { ctx, calls } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    check('列表失败：#cashPend 给「重新加载」按钮', !!findBtn(page, 'reload'));
    check('列表失败：页头整块清空（不显示任何金额，不造数）',
      page.head.innerHTML === '', JSON.stringify(page.head.innerHTML.slice(0, 120)));
    check('列表失败：目录徽标显示「—」', page.badge.textContent === '—', page.badge.textContent);
    check('列表失败：不渲染待审卡片', page.pend.querySelectorAll('.mcard').length === 0);
    spec.list = normalList();
    const rb = findBtn(page, 'reload');
    if (rb) ctx._click(rb);
    await flush();
    check('点重读后列表恢复（2 张待审卡片）',
      page.pend.querySelectorAll('.mcard').length === 2,
      String(page.pend.querySelectorAll('.mcard').length));
    check('点重读确实又发了一次 list 请求',
      countCall(calls, 'GET', 'list') === 2, String(countCall(calls, 'GET', 'list')));
  }

  console.log('\n===== 结果：' + pass + ' 通过 / ' + fail + ' 失败 =====');
  if (fail > 0) process.exit(1);
  console.log('OK 全部 ' + pass + ' 条断言通过');
})().catch(e => { console.error(e && e.stack || e); process.exit(1); });
