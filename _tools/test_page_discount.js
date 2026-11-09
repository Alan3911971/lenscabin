/**
 * page-discount.js（折扣屏 s-discount）零依赖运行时单测
 *
 * 范式照 _tools/test_page_cash.js / test_page_bizhome.js：
 *   node 内置 fs/path/vm + 手写迷你 DOM + 桩 AppApi/AppToast/AppFmt，不引入 jsdom / 不装 npm 包。
 * 用法：
 *     node _tools/test_page_discount.js                 （exit 1 = 有断言失败）
 *     PAGE_SRC=<副本绝对路径> node _tools/test_page_discount.js   （规矩 323 变异自检用）
 *
 * 锁的回归点（第 2 批折扣屏；坑 #253/#255/#261，规矩 315/316/318/321/323）：
 *   D1 多副折扣只读：不渲染「＋ 新建 / 改这一档」；命中订单显示「—」不是 0；
 *      「结算未接入」如实提示；横幅写明「配了也不打折」。
 *   D2 首单折扣状态一律取服务端 stateText（d.stateText），禁止写死
 *      「生效中 · 截止 2026-12-31」这类预览稿假数据；tagCls 随 stateKey。
 *   D3 金额/折扣率保留尾零：0.8 → 0.80（dec2，坑 #255），阶梯 discountPercent 同理。
 *   D4 深链入口 data-tab="first"|"multi"（壳转成 screen:enter 的 params.tab）各落对页签，
 *      切页签不再打第二次 discounts（同一接口一次给全两个页签）。
 *   D5 保存按钮 class 只能是 btn + 内联 width:100%，不得用 `btn block`（撞 .block 卡片类
 *      导致白底白字，坑 #253）。
 *   D6 限权接口 403 由服务端裁决（r.success !== true）、不按 role 字符串预判；
 *      错误态留在卡片里（「没读到折扣配置」+ 重新加载），不一闪而过；
 *      保存失败 toast 回显服务端 error/message 原文；保存成功 toast 回显服务端 stateText。
 *   D7 空态 `.mempty span` 必须是独立成行的 span 节点（用解析后的节点数，不数字符串）。
 *
 * 中间证据（规矩 321）：AppApi 桩记录 (method, key, args) 与保存 body；
 *   断言「请求确实发出」「请求参数」「服务端 message 原文」「渲染后 DOM 文本」，
 *   不只验元素存在 / disabled 这类终态。所有 mock 第一行带 success（坑 #259）。
 *
 * 迷你 DOM 自检（坑 #261）：解析 class 时同时写 attrs.class 与 cls 数组，
 *   并在场景 -1 用一段已知结构做解析器对照用例，防止「类选择器全落空」伪装成业务回归。
 *
 * 无法覆盖（如实列出，见文件尾 NOT COVERED 注释）：IIFE 私有状态 S.tab/S.draft/S.saving、
 *   原生 input/click 事件与 disabled 连点拦截、真实 screen:enter 广播链路、CSS 层叠与 .block 冲突的实际渲染。
 */
const fs = require('fs');
const vm = require('vm');
const path = require('path');

const DEFAULT_SRC = path.join(__dirname, '..', '_app_v2', 'split-src', 'page-discount.js');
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
    remove: c => { e.cls = e.cls.filter(x => x !== c); },
    toggle: (c, on) => { if (on) e.classList.add(c); else e.classList.remove(c); }
  };
  return e;
}

function descendants(n, out) {
  (n.children || []).forEach(c => { out.push(c); descendants(c, out); });
  return out;
}

/** 复合选择器：tag / .cls / #id / [attr] / [attr="v"] / tag[attr]，可连续拼接 */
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

/** querySelectorAll：逗号分组 + 空格后代序列 */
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

/** 把 innerHTML 解析成节点树；class 必须同步 cls（坑 #261） */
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
    // value 属性同时落到 .value，供表单读值
    if (n.attrs.value !== undefined) n.value = n.attrs.value;
    stack[stack.length - 1].appendChild(n);
    if (!VOID[tag] && !selfClose) stack.push(n);
  }
  if (last < html.length) pushText(html.slice(last));
}

/* ==================== 静态 DOM（照 biz.html 的 s-discount 真值容器） ==================== */
function buildPage(on) {
  const docRoot = el('#document');
  const scr = el('div', 'screen' + (on === false ? '' : ' on'));
  scr.id = 's-discount';
  docRoot.appendChild(scr);

  const tab = el('div', 'segbar'); tab.id = 'dsTab'; scr.appendChild(tab);
  const bMulti = el('button', 'on'); bMulti.setAttribute('data-dsk', 'multi'); tab.appendChild(bMulti);
  const bFirst = el('button'); bFirst.setAttribute('data-dsk', 'first'); tab.appendChild(bFirst);

  const paneM = el('div'); paneM.id = 'dsPaneMulti'; scr.appendChild(paneM);
  const boxM = el('div'); boxM.id = 'dsMulti'; paneM.appendChild(boxM);
  const paneF = el('div'); paneF.id = 'dsPaneFirst'; scr.appendChild(paneF);
  const boxF = el('div'); boxF.id = 'dsFirst'; paneF.appendChild(boxF);

  return { docRoot, scr, tab, bMulti, bFirst, paneM, paneF, boxM, boxF };
}

/* ==================== mock 响应工厂（每个第一行都是 success，坑 #259） ==================== */
function firstCfg(kw) {
  return Object.assign({
    exists: true, id: 1, enabled: 1, discountRate: 0.80, rateCn: '8 折',
    endTime: '2026-10-31 23:59', endTimeInput: '2026-10-31T23:59',
    expired: true, active: false,
    stateKey: 'EXPIRED', stateText: '已过期',
    reason: '到期时间 2026-10-31 23:59 已过，9 天新客下单不再打折',
    noticeEnabled: 1, noticeText: '新用户首单享 8 折优惠 · 免费镜片升级',
    noticePreview: null, updatedAt: '2026-10-17 08:51'
  }, kw || {});
}

function discSpec(kw) {
  return Object.assign({
    success: true, storeId: 1,
    multi: {
      total: 0, activeCount: 0, list: [],
      settlementWired: false,
      settlementNote: '开单与结算代码没有读这张表，配了不会影响成交金额'
    },
    first: firstCfg(),
    hits: {
      firstOrders: 0, firstAmount: 0,
      multiOrders: null,
      multiReason: '订单表没有多副折扣字段，结算也未接入，无法统计命中订单'
    }
  }, kw || {});
}

function stepRows() {
  return [
    { id: 3, count: 2, unit: '副', discountPercent: 0.90, percentCn: '9 折', status: 'ACTIVE', active: true },
    { id: 4, count: 3, unit: '副', discountPercent: 0.85, percentCn: '8.5 折', status: 'ACTIVE', active: true },
    { id: 5, count: 4, unit: '副', discountPercent: 0.80, percentCn: '8 折', status: 'DISABLED', active: false }
  ];
}

function mkSpec(kw) {
  return Object.assign({
    discounts: discSpec(),
    save: { success: true, first: firstCfg() }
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
    location: { pathname: '/biz.html', search: '', hash: '#s-discount' },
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
    // 若业务脚本将来加了「前端按 role 预判权限」，这个桩会被调用（且恒返回 false）
    AppRoleGuard: {
      has: a => { roleCalls.push(['has', a]); return false; },
      allow: a => { roleCalls.push(['allow', a]); return false; },
      can: a => { roleCalls.push(['can', a]); return false; }
    },
    AppApi: {
      discounts: () => {
        calls.push({ method: 'GET', key: 'discounts', args: {} });
        return Promise.resolve(spec.discounts);
      },
      saveFirstOrderDiscount: body => {
        calls.push({ method: 'PUT', key: 'saveFirst', args: {}, body: Object.assign({}, body) });
        return Promise.resolve(spec.save);
      }
    },
    document: {
      // 动态渲染出的 #inRate / #inEnd / #inNotice 不在静态 byId 里，需回退到实时树查询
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
  // 元素级 input 监听（bindForm 绑在 #inRate 等节点自身，不是 document 级）
  ctx._inputEl = (node, value) => {
    if (!node) return;
    node.value = value;
    (node._listeners.input || []).forEach(fn => fn({ target: node }));
  };
  ctx._screenEnter = (id, params) => {
    handlers.filter(h => h.type === 'screen:enter')
      .forEach(h => h.fn({ detail: { id: id, params: params || {} } }));
  };
  return { ctx: ctx, calls: calls, toasts: toasts, roleCalls: roleCalls, handlers: handlers };
}

function run(ctx, src) {
  vm.runInNewContext(src, ctx, { filename: 'page-discount.js' });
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
function findBtn(page, act) {
  return page.docRoot.querySelector('[data-dsact="' + act + '"]');
}
function field(page, id) {
  return page.docRoot.querySelector('#' + id);
}

/* ==================== 用例 ==================== */
(async function main() {
  const src = fs.readFileSync(SRC, 'utf8');

  console.log('== 场景 -1：迷你 DOM 解析器对照用例（坑 #261 自检） ==');
  {
    const probe = el('div');
    probe.innerHTML = '<div class="mempty zz">主文案<span>副文案</span></div>' +
      '<button class="btn" data-dsact="save" style="width:100%">保存</button>';
    check('解析器：class 选择器能查到 .mempty',
      probe.querySelectorAll('.mempty').length === 1,
      String(probe.querySelectorAll('.mempty').length));
    check('解析器：attrs.class 与 cls 数组同步（多类）',
      probe.querySelector('.mempty').attrs.class === 'mempty zz' &&
      probe.querySelector('.mempty').cls.length === 2);
    check('解析器：.mempty span 是独立节点且文本正确',
      probe.querySelectorAll('.mempty span').length === 1 &&
      probe.querySelector('.mempty span').textContent === '副文案');
    check('解析器：复合属性选择器 [data-dsact="save"] 命中',
      !!probe.querySelector('button[data-dsact="save"]'));
    check('解析器：后代选择器 div span 命中',
      probe.querySelectorAll('div span').length === 1);
  }

  console.log('== 场景 0：未登录守卫 ==');
  {
    const page = buildPage(true);
    const { ctx, calls } = makeCtx(page, mkSpec(), { loggedOut: true });
    run(ctx, src);
    await flush();
    check('未登录跳登录页带 ret', countCall(calls, 'NAV', 'go') === 1 &&
      lastCall(calls, 'NAV', 'go').url.indexOf('login.html?ret=') === 0,
      JSON.stringify(calls));
    check('未登录不发 discounts 请求', countCall(calls, 'GET', 'discounts') === 0,
      JSON.stringify(calls));
    check('未登录不发保存请求', countCall(calls, 'PUT', 'saveFirst') === 0);
  }

  console.log('== 场景 1：默认屏 class="screen on" 自己直接 load ==');
  {
    const page = buildPage(true);
    const spec = mkSpec();
    const { ctx, calls } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    check('脚本尾部自行发起 discounts 请求（不等 screen:enter）',
      countCall(calls, 'GET', 'discounts') === 1, JSON.stringify(calls));
    check('discounts 请求 method=GET / key=discounts（中间证据）',
      !!lastCall(calls, 'GET', 'discounts') &&
      lastCall(calls, 'GET', 'discounts').method === 'GET' &&
      lastCall(calls, 'GET', 'discounts').key === 'discounts');
    check('mock 响应全部带 success 字段（坑 #259 自检）',
      Object.keys(spec).every(k => spec[k] && Object.prototype.hasOwnProperty.call(spec[k], 'success')),
      Object.keys(spec).filter(k => !spec[k] || !Object.prototype.hasOwnProperty.call(spec[k], 'success')).join(','));
    check('初始页签是 multi：dsPaneMulti 显示',
      page.paneM.style.display === '', String(page.paneM.style.display));
    check('初始页签是 multi：dsPaneFirst 隐藏',
      page.paneF.style.display === 'none', String(page.paneF.style.display));
    check('segbar：data-dsk="multi" 按钮有 on class',
      page.bMulti.classList.contains('on'));
    check('segbar：data-dsk="first" 按钮无 on class',
      !page.bFirst.classList.contains('on'));
    check('dsMulti 已渲染，dsFirst 尚未渲染',
      page.boxM.innerHTML.length > 0 && page.boxF.innerHTML.length === 0,
      'multi=' + page.boxM.innerHTML.length + ' first=' + page.boxF.innerHTML.length);
  }

  console.log('== 场景 2：多副折扣只读 + 命中订单「—」+ 结算未接入（D1） ==');
  {
    const page = buildPage(true);
    const { ctx } = makeCtx(page, mkSpec());
    run(ctx, src);
    await flush();
    const h = page.boxM.innerHTML;
    check('不渲染「＋ 新建」', !h.includes('＋ 新建') && !h.includes('新建'), h.slice(0, 200));
    check('不渲染「改这一档」', !h.includes('改这一档'));
    check('不渲染任何写操作按钮（data-dsact 只有 reload）',
      page.boxM.querySelectorAll('[data-dsact]')
        .every(n => n.getAttribute('data-dsact') === 'reload'),
      JSON.stringify(page.boxM.querySelectorAll('[data-dsact]').map(n => n.getAttribute('data-dsact'))));
    check('横幅写明「配了也不打折」', h.includes('配了也不打折'));
    check('横幅写明「未接入结算」', h.includes('未接入结算'));
    check('横幅写明「不会影响任何一笔成交金额」', h.includes('不会影响任何一笔成交金额'));
    check('横幅写明「只给你看，不给改」', h.includes('只给你看，不给改'));
    const radar = page.boxM.querySelector('.radar');
    const vs = radar ? radar.querySelectorAll('.v') : [];
    check('三格概览渲染 3 个 .v', vs.length === 3, String(vs.length));
    check('命中订单格显示「—」不是 0（D1）',
      vs.length === 3 && vs[2].textContent.trim() === '—',
      vs.length === 3 ? vs[2].textContent : 'no-radar');
    check('命中订单格 .dn 写明「结算未接入」',
      !!radar && radar.querySelector('.dn') && radar.querySelector('.dn').textContent.includes('结算未接入'));
    check('hits.multiOrders 为 null 时命中块显示「—」',
      h.includes('多副折扣命中订单') && h.includes('<b class="mono">—</b>'));
    check('命中块回显服务端 multiReason 原文（中间证据）',
      h.includes('订单表没有多副折扣字段，结算也未接入，无法统计命中订单'));
    check('命中块说明「—」是没有数据源，不是查过了没有',
      h.includes('没有数据源') && h.includes('不是「查过了没有」'));
    check('空阶梯空态文案', h.includes('本店还没配阶梯'));
    check('空阶梯 .mempty span 独立成行（D7）',
      page.boxM.querySelectorAll('.mempty span').length === 1 &&
      page.boxM.querySelector('.mempty span').textContent.includes('配了也暂不生效'),
      String(page.boxM.querySelectorAll('.mempty span').length));
  }

  console.log('== 场景 3：多副有阶梯（尾零 D3、只读仍成立） ==');
  {
    const spec = mkSpec({ discounts: discSpec({
      multi: { total: 3, activeCount: 2, list: stepRows(), settlementWired: false, settlementNote: 'x' }
    }) });
    const page = buildPage(true);
    const { ctx } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    const rows = page.boxM.querySelectorAll('.item-row');
    const h = page.boxM.innerHTML;
    check('渲染 3 条阶梯 .item-row', rows.length === 3, String(rows.length));
    check('阶梯折扣率补尾零：discountPercent=0.90（坑 #255）',
      h.includes('discountPercent=0.90'), h.slice(0, 400));
    check('阶梯折扣率补尾零：discountPercent=0.85', h.includes('discountPercent=0.85'));
    check('阶梯折扣率补尾零：discountPercent=0.80', h.includes('discountPercent=0.80'));
    check('不出现缺尾零的 0.9 / 0.8 写法',
      !h.includes('discountPercent=0.9<') && !h.includes('discountPercent=0.8<'));
    check('概览规则数取服务端 total=3', h.includes('>3<small>条</small>'));
    check('概览生效档取服务端 activeCount=2', h.includes('>2<small>档</small>'));
    check('ACTIVE 档渲染 jade 标签', h.includes('tag jade'));
    check('停用档渲染 ghost 标签 + 服务端 status 原文',
      h.includes('tag ghost') && h.includes('DISABLED'));
    check('有阶梯时仍不渲染「新建 / 改这一档」',
      !h.includes('新建') && !h.includes('改这一档'));
  }

  console.log('== 场景 4：首单状态一律取服务端 stateText（D2） ==');
  {
    const cases = [
      { tag: 'EXPIRED', first: firstCfg({ stateKey: 'EXPIRED', stateText: '已过期' }), cls: 'amber' },
      { tag: 'ACTIVE', first: firstCfg({ stateKey: 'ACTIVE', stateText: '生效中·服务端裁决', expired: false, active: true }), cls: 'jade' },
      { tag: 'NOT_CONFIGURED', first: firstCfg({ stateKey: 'NONE', stateText: '未配置', exists: false }), cls: 'ghost' },
      { tag: '自定义文案', first: firstCfg({ stateKey: 'PAUSED', stateText: '已停用·限店长可见' }), cls: 'ghost' }
    ];
    for (const c of cases) {
      const page = buildPage(true);
      const spec = mkSpec({ discounts: discSpec({ first: c.first }) });
      const { ctx } = makeCtx(page, spec);
      run(ctx, src);
      await flush();
      const r = ctx._screenEnter('discount', { tab: 'first' });
      void r;
      await flush();
      const h = page.boxF.innerHTML;
      check('[' + c.tag + '] 首单渲染服务区 stateText 原文（中间证据）',
        h.includes(c.first.stateText), h.slice(0, 300));
      check('[' + c.tag + '] 状态徽章 class 随 stateKey=' + c.cls,
        h.includes('class="tag ' + c.cls + '"'), h.slice(0, 240));
      check('[' + c.tag + '] 不写死预览稿「生效中 · 截止 2026-12-31」',
        !h.includes('生效中 · 截止 2026-12-31') && !h.includes('截止 2026-12-31'));
    }
    // 注意：src 顶部的警示注释会引用「预览稿写的是…那是假数据」并点名 2026-12-31，
    // 那是合规的反面教材说明（规矩 318 要清的是「沿用全稿口径」这类会误导的假数字），
    // 所以静态补证只精确锁「渲染模板里状态取 d.stateText」，不全文禁日期串。
    check('源码静态补证：状态取 d.stateText，不写死预览稿假数据',
      /esc\(d\.stateText\s*\|\|\s*'—'\)/.test(src) &&
      !/'\s*生效中[^']*2026-12-31[^']*'/.test(src));
  }

  console.log('== 场景 5：折扣率尾零 dec2（D3，坑 #255） ==');
  {
    const cases = [
      { tag: '0.8', rate: 0.8, want: '0.80' },
      { tag: '0.85', rate: 0.85, want: '0.85' },
      { tag: '0.9', rate: 0.9, want: '0.90' }
    ];
    for (const c of cases) {
      const page = buildPage(true);
      const { ctx } = makeCtx(page, mkSpec({ discounts: discSpec({ first: firstCfg({ discountRate: c.rate }) }) }));
      run(ctx, src);
      await flush();
      ctx._screenEnter('discount', { tab: 'first' });
      await flush();
      const h = page.boxF.innerHTML;
      check('[' + c.tag + '] 状态卡大字保留尾零 ' + c.want,
        h.includes('>' + c.want + '</span>'), h.slice(0, 420));
      check('[' + c.tag + '] 表单 #inRate value 也是 ' + c.want,
        !!field(page, 'inRate') && field(page, 'inRate').getAttribute('value') === c.want,
        field(page, 'inRate') ? String(field(page, 'inRate').getAttribute('value')) : 'no-input');
    }
    const p2 = buildPage(true);
    const { ctx: c2 } = makeCtx(p2, mkSpec({ discounts: discSpec({ first: firstCfg({ discountRate: null }) }) }));
    run(c2, src);
    await flush();
    c2._screenEnter('discount', { tab: 'first' });
    await flush();
    check('discountRate 为 null 时大字显示「—」不造 0',
      p2.boxF.innerHTML.includes('letter-spacing:-.02em">—</span>'));
  }

  console.log('== 场景 6：data-tab 深链各落对页签 + 切页签不重复请求（D4） ==');
  {
    const page = buildPage(true);
    const { ctx, calls } = makeCtx(page, mkSpec());
    run(ctx, src);
    await flush();
    const before = countCall(calls, 'GET', 'discounts');

    ctx._screenEnter('discount', { tab: 'first' });
    await flush();
    check('params.tab=first 落 first 页签：dsPaneFirst 显示',
      page.paneF.style.display === '', String(page.paneF.style.display));
    check('params.tab=first 落 first 页签：dsPaneMulti 隐藏',
      page.paneM.style.display === 'none', String(page.paneM.style.display));
    check('params.tab=first：first 按钮 on / multi 按钮 off',
      page.bFirst.classList.contains('on') && !page.bMulti.classList.contains('on'));
    check('params.tab=first：dsFirst 实际渲染出内容',
      page.boxF.innerHTML.length > 0, String(page.boxF.innerHTML.length));

    ctx._screenEnter('discount', { tab: 'multi' });
    await flush();
    check('params.tab=multi 落 multi 页签：dsPaneMulti 显示',
      page.paneM.style.display === '' && page.paneF.style.display === 'none');
    check('params.tab=multi：multi 按钮 on / first 按钮 off',
      page.bMulti.classList.contains('on') && !page.bFirst.classList.contains('on'));

    const r = ctx._click(page.bFirst);
    check('点击 data-dsk="first" 切页签并阻止默认跳转',
      r.defaultPrevented === true && page.paneF.style.display === '');
    ctx._click(page.bMulti);
    check('点击 data-dsk="multi" 切回多副页签',
      page.paneM.style.display === '' && page.paneF.style.display === 'none');
    check('切页签不再打第二次 discounts（同一接口一次给全）',
      countCall(calls, 'GET', 'discounts') === before,
      before + ' -> ' + countCall(calls, 'GET', 'discounts'));
    check('非法 tab 值不改变页签（仍 multi）',
      (ctx._screenEnter('discount', { tab: 'nonsense' }),
       page.paneM.style.display === '' && page.paneF.style.display === 'none'));
    check('源码静态补证：只认 first/multi 两个 tab 值',
      /p\.tab === 'first' \|\| p\.tab === 'multi'/.test(src));

    // 深链默认屏：window.__screenParams.tab = first
    const p3 = buildPage(true);
    const c3 = makeCtx(p3, mkSpec(), { params: { tab: 'first' } });
    run(c3.ctx, src);
    await flush();
    check('深链 __screenParams.tab=first 默认屏直接落 first',
      p3.paneF.style.display === '' && p3.paneM.style.display === 'none' &&
      p3.bFirst.classList.contains('on'));

    // D4 前半环静态补证：目录入口「带对 data-tab」发生在生成产物 biz.html（壳 screens.js
    // 把 data-tab 转成 screen:enter 的 params.tab，page-discount.js 才据此落位）。上面几组
    // 锁的是「落位侧」，这里照 test_page_biz.js 场景 F 的只读范式锁「入口侧」，让 D4 闭环。
    // 只读、不改任何产物；壳 activate → CustomEvent → params.tab 的运行时转换仍不在本文件
    // 覆盖（见文末 NOT COVERED），这里只做入口属性的静态守门。
    const bizHtml = fs.readFileSync(
      path.join(__dirname, '..', '_app_v2', 'split', 'biz.html'), 'utf8');
    const goTags = bizHtml.match(/<[a-z][^>]*data-go="discount"[^>]*>/gi) || [];
    check('D4 入口静态补证：biz.html 存在多个 data-go="discount" 目录入口',
      goTags.length >= 2, String(goTags.length));
    check('D4 入口静态补证：存在 data-tab="first" 的首单折扣入口',
      goTags.some(t => /data-tab="first"/.test(t)),
      goTags.map(t => (/data-tab="([^"]+)"/.exec(t) || [])[1]).join(','));
    check('D4 入口静态补证：存在 data-tab="multi" 的多副折扣入口',
      goTags.some(t => /data-tab="multi"/.test(t)),
      goTags.map(t => (/data-tab="([^"]+)"/.exec(t) || [])[1]).join(','));
    check('D4 入口静态补证：每个 discount 入口都带 data-tab="first|multi"（不漏补、不落错）',
      goTags.length > 0 && goTags.every(t => /data-tab="(first|multi)"/.test(t)),
      goTags.filter(t => !/data-tab="(first|multi)"/.test(t)).join(' | '));
    check('D4 入口静态补证：无预览稿 data-mktt="discount:first" 残留',
      !/data-mktt="discount:first"/.test(bizHtml));
  }

  console.log('== 场景 7：保存按钮 class 不用 btn block（D5，坑 #253） ==');
  {
    const page = buildPage(true);
    const { ctx } = makeCtx(page, mkSpec());
    run(ctx, src);
    await flush();
    ctx._screenEnter('discount', { tab: 'first' });
    await flush();
    const btn = findBtn(page, 'save');
    check('渲染出保存按钮', !!btn);
    check('保存按钮 className 恰为 btn（不含 block）',
      !!btn && btn.className === 'btn', btn ? btn.className : 'no-btn');
    check('保存按钮 cls 数组不含 block（坑 #253 自检）',
      !!btn && !btn.cls.includes('block'));
    check('保存按钮用内联 width:100% 撑满',
      !!btn && String(btn.getAttribute('style') || '').includes('width:100%'),
      btn ? String(btn.getAttribute('style')) : 'no-btn');
    // 源码顶部有警示注释「⚠️ 不能用 class="btn block"」——那是合规的反面教材说明，
    // 全文禁字串会误伤。只精确锁「实际渲染模板里 save 按钮是 btn + 内联宽度」。
    check('源码静态补证：save 按钮模板不是 btn block（坑 #253）',
      !/data-dsact="save"'[\s\S]{0,80}class="btn block"|class="btn block"[\s\S]{0,80}data-dsact="save"/.test(src));
    check('源码静态补证：出现 class="btn" style="width:100%"',
      /class="btn" style="width:100%" data-dsact="save"/.test(src));
  }

  console.log('== 场景 8：403 由服务端裁决 / 不按 role 预判 / 失败信息留卡片（D6） ==');
  {
    const page = buildPage(true);
    const spec = mkSpec({ discounts: { success: false, message: '需要店长权限' } });
    const { ctx, calls, toasts, roleCalls } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    check('403：discounts 请求确实发出（不预判 role）',
      countCall(calls, 'GET', 'discounts') === 1, JSON.stringify(calls));
    check('403：没有调用前端角色守卫做预判', roleCalls.length === 0,
      JSON.stringify(roleCalls));
    check('403：源码里没有 role 字符串预判分支（静态补证）',
      !/\.role\s*[!=]==?|profile\.role|AppRoleGuard\s*\.|role\s*===\s*['"]/.test(src));
    check('403：按服务端 success !== true 裁决（静态补证）',
      /r\.success\s*!==\s*true/.test(src));
    check('403：失败信息留在卡片里「没读到折扣配置」',
      page.boxM.innerHTML.includes('没读到折扣配置'), page.boxM.innerHTML.slice(0, 200));
    check('403：卡片内 .mempty span 独立成行「检查网络后重试」（D7）',
      page.boxM.querySelectorAll('.mempty span').length === 1 &&
      page.boxM.querySelector('.mempty span').textContent.includes('检查网络后重试'));
    check('403：卡片内给「重新加载」按钮（失败留痕可恢复）',
      !!findBtn(page, 'reload'));
    check('403：不弹错误 toast（限权是预期状态，规矩 316②）',
      toasts.length === 0, JSON.stringify(toasts));
    check('403：不造数（三格概览不渲染）',
      !page.boxM.innerHTML.includes('class="radar"'));

    // 点重新加载：再发一次请求，恢复数据
    spec.discounts = discSpec();
    ctx._click(findBtn(page, 'reload'));
    await flush();
    check('点重新加载后 discounts 请求由 1 变 2',
      countCall(calls, 'GET', 'discounts') === 2,
      String(countCall(calls, 'GET', 'discounts')));
    check('点重新加载后卡片恢复三格概览',
      page.boxM.innerHTML.includes('class="radar"'));
  }

  console.log('== 场景 9：保存 body / 服务端原文回显 / 校验 / 草稿（中间证据） ==');
  {
    // 9a 正常保存：body 字段与服务端原文
    const page = buildPage(true);
    const spec = mkSpec({ save: { success: true, first: firstCfg({ stateText: '已保存·服务端判定生效中' }) } });
    const { ctx, calls, toasts } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    ctx._screenEnter('discount', { tab: 'first' });
    await flush();
    ctx._click(findBtn(page, 'save'));
    await flush();
    check('保存请求确实发出（method=PUT / key=saveFirst）',
      countCall(calls, 'PUT', 'saveFirst') === 1,
      JSON.stringify(calls.filter(c => c.method === 'PUT')));
    const sc = lastCall(calls, 'PUT', 'saveFirst');
    check('保存 body.enabled 来自服务端配置 1',
      !!sc && sc.body.enabled === 1, sc ? JSON.stringify(sc.body) : 'no-call');
    check('保存 body.discountRate 带尾零 0.80（D3 中间证据）',
      !!sc && sc.body.discountRate === '0.80', sc ? String(sc.body.discountRate) : 'no-call');
    check('保存 body.endTime 取 endTimeInput 原文',
      !!sc && sc.body.endTime === '2026-10-31T23:59', sc ? String(sc.body.endTime) : 'no-call');
    check('保存 body.noticeEnabled / noticeText 齐备',
      !!sc && sc.body.noticeEnabled === 1 &&
      sc.body.noticeText === '新用户首单享 8 折优惠 · 免费镜片升级',
      sc ? JSON.stringify(sc.body) : 'no-call');
    check('保存成功 toast 回显服务端 stateText 原文（D2 中间证据）',
      toasts.length > 0 && toasts[toasts.length - 1] === '已保存 · 当前已保存·服务端判定生效中',
      JSON.stringify(toasts));
    check('保存成功后用服务端 r.first 覆盖本地状态（渲染跟着变）',
      page.boxF.innerHTML.includes('已保存·服务端判定生效中'));

    // 9b 保存失败：toast 回显服务端 error 原文
    const p2 = buildPage(true);
    const s2 = mkSpec({ save: { success: false, error: '当前账号无权限修改折扣（限店长）' } });
    const c2 = makeCtx(p2, s2);
    run(c2.ctx, src);
    await flush();
    c2.ctx._screenEnter('discount', { tab: 'first' });
    await flush();
    c2.ctx._click(findBtn(p2, 'save'));
    await flush();
    check('保存 403：toast 回显服务端 error 原文（不吞成默认文案）',
      c2.toasts.length > 0 && c2.toasts[c2.toasts.length - 1] === '当前账号无权限修改折扣（限店长）',
      JSON.stringify(c2.toasts));
    check('保存 403：不显示「已保存」误导文案',
      !c2.toasts.some(t => t.includes('已保存')));
    check('保存 403：不刷新 discounts（失败不重拉）',
      countCall(c2.calls, 'GET', 'discounts') === 1,
      String(countCall(c2.calls, 'GET', 'discounts')));

    // 9c 前端校验：空 / 越界不发请求
    const p3 = buildPage(true);
    const c3 = makeCtx(p3, mkSpec());
    run(c3.ctx, src);
    await flush();
    c3.ctx._screenEnter('discount', { tab: 'first' });
    await flush();
    c3.ctx._inputEl(field(p3, 'inRate'), '');
    c3.ctx._click(findBtn(p3, 'save'));
    await flush();
    check('折扣率空：不发保存请求',
      countCall(c3.calls, 'PUT', 'saveFirst') === 0,
      JSON.stringify(c3.calls.filter(x => x.method === 'PUT')));
    check('折扣率空：toast「请填折扣率，例如 0.80」',
      c3.toasts.some(t => t.includes('请填折扣率，例如 0.80')), JSON.stringify(c3.toasts));
    const p4 = buildPage(true);
    const c4 = makeCtx(p4, mkSpec());
    run(c4.ctx, src);
    await flush();
    c4.ctx._screenEnter('discount', { tab: 'first' });
    await flush();
    c4.ctx._inputEl(field(p4, 'inRate'), '1.50');
    c4.ctx._click(findBtn(p4, 'save'));
    await flush();
    check('折扣率 >=1：不发保存请求',
      countCall(c4.calls, 'PUT', 'saveFirst') === 0);
    check('折扣率 >=1：toast 提示 0.01~0.99',
      c4.toasts.some(t => t.includes('0.01~0.99')), JSON.stringify(c4.toasts));

    // 9d 输入即改草稿：切页签回来不丢
    const p5 = buildPage(true);
    const c5 = makeCtx(p5, mkSpec());
    run(c5.ctx, src);
    await flush();
    c5.ctx._screenEnter('discount', { tab: 'first' });
    await flush();
    c5.ctx._inputEl(field(p5, 'inRate'), '0.66');
    check('输入后保存按钮文案变「有改动未保存」',
      !!findBtn(p5, 'save') && findBtn(p5, 'save').textContent.includes('有改动未保存'),
      findBtn(p5, 'save') ? findBtn(p5, 'save').textContent : 'no-btn');
    c5.ctx._click(p5.bMulti);
    c5.ctx._click(p5.bFirst);
    check('切到 multi 再回 first，草稿 inRate 仍是 0.66（不丢）',
      !!field(p5, 'inRate') && field(p5, 'inRate').getAttribute('value') === '0.66',
      field(p5, 'inRate') ? String(field(p5, 'inRate').getAttribute('value')) : 'no-input');
    check('草稿状态回来后仍标记「有改动未保存」',
      !!findBtn(p5, 'save') && findBtn(p5, 'save').textContent.includes('有改动未保存'));
  }

  console.log('== 场景 10：空态 .mempty span 独立成行（D7，各分支） ==');
  {
    const page = buildPage(true);
    const { ctx } = makeCtx(page, mkSpec());
    run(ctx, src);
    await flush();
    check('正常态多副空阶梯 span 是独立节点',
      page.boxM.querySelectorAll('.mempty span').length === 1);
    // 错误态 span
    const p2 = buildPage(true);
    const c2 = makeCtx(p2, mkSpec({ discounts: { success: false, message: 'x' } }));
    run(c2.ctx, src);
    await flush();
    check('错误态 .mempty span 是独立节点且文本是「检查网络后重试」',
      p2.boxM.querySelectorAll('.mempty span').length === 1 &&
      p2.boxM.querySelector('.mempty span').textContent === '检查网络后重试');
    // 首单公告空态 span
    const p3 = buildPage(true);
    const c3 = makeCtx(p3, mkSpec());
    run(c3.ctx, src);
    await flush();
    c3.ctx._screenEnter('discount', { tab: 'first' });
    await flush();
    check('首单公告空态 .mempty span 独立成行',
      p3.boxF.querySelectorAll('.mempty span').length >= 1,
      String(p3.boxF.querySelectorAll('.mempty span').length));
    check('公告空态说明活动没生效时不展示公告',
      p3.boxF.innerHTML.includes('活动没生效，公告也不展示'));
  }

  console.log('== 场景 11：esc 转义（不把服务端文案当 HTML 执行） ==');
  {
    const page = buildPage(true);
    const spec = mkSpec({ discounts: discSpec({ first: firstCfg({ reason: '<script>alert(1)</script>' }) }) });
    const { ctx } = makeCtx(page, spec);
    run(ctx, src);
    await flush();
    ctx._screenEnter('discount', { tab: 'first' });
    await flush();
    check('reason 里的 <script> 被转义，不出现裸标签',
      page.boxF.innerHTML.includes('&lt;script&gt;') &&
      !page.boxF.innerHTML.includes('<script>alert(1)</script>'));
  }

  console.log('\n===== 结果：' + pass + ' 通过 / ' + fail + ' 失败，共 ' + (pass + fail) + ' 条断言 =====');
  console.log('ASSERTIONS=' + (pass + fail) + ' PASS=' + pass + ' FAIL=' + fail);
  console.log('RESULT: ' + (fail > 0 ? 'FAIL' : 'PASS'));
  if (fail > 0) process.exit(1);
  console.log('OK 全部 ' + pass + ' 条断言通过');

  /* NOT COVERED（vm + 迷你 DOM 的能力边界，如实列出，不假装全覆盖）：
   *  - IIFE 私有状态 S.tab / S.draft / S.saving / S.err 不能直接读，只能通过渲染结果间接推断；
   *  - 原生 input / click 事件、元素 disabled 的连点拦截、textarea 真实输入不模拟（只派发桩监听）；
   *  - 真实 screen:enter 广播链路（壳 screens.js 的 activate → CustomEvent → dispatchEvent）不跑，
   *    只手工调用已注册的 handler；data-tab → params.tab 的壳转换不在本文件被测范围；
   *  - CSS 层叠与 `.btn` vs `.block` 冲突导致的白底白字是视觉问题，vm 里只能做 class 字符串断言；
   *  - Promise 之外的异步（真实网络、setTimeout 节流）不覆盖。
   */
})().catch(e => { console.error(e && e.stack || e); process.exit(1); });
