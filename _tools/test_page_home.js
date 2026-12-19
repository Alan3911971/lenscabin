// page-home.js 执行测试：node vm + 迷你 DOM 树（按 s-home 真实结构搭）+ 桩 AppApi。
// 验证点：待办条四格绑定 / 经营雷达「—」+原因 / 演示段隐藏 / 今日待办与提现注入位置与链接参数。
// 用法：node _tools/test_page_home.js   （exit 1 = 有失败）
const fs = require('fs');
const vm = require('vm');
const path = require('path');

/* ---------- 迷你 DOM ---------- */
function el(tag, cls, text) {
  const e = {
    tag: (tag || 'div').toLowerCase(),
    cls: (cls || '').split(/\s+/).filter(Boolean),
    _text: text || '', _html: '',
    children: [], attrs: {}, style: {},
    classList: null, parentNode: null,
    get textContent() { return this._text; },
    set textContent(v) { this._text = String(v); },
    get innerHTML() { return this._html; },
    set innerHTML(v) { this._html = String(v); },
    setAttribute(k, v) { this.attrs[k] = String(v); },
    getAttribute(k) { return this.attrs[k] === undefined ? null : this.attrs[k]; },
    removeAttribute(k) { delete this.attrs[k]; },
    get className() { return this.cls.join(' '); },
    set className(v) { this.cls = String(v).split(/\s+/).filter(Boolean); },
    appendChild(c) { c.parentNode = this; this.children.push(c); return c; },
    insertBefore(c, ref) {
      // 真实 DOM：插入 DocumentFragment 会展开为其子节点
      const nodes = c.tag === '#fragment' ? c.children.slice() : [c];
      const i = ref ? this.children.indexOf(ref) : -1;
      nodes.forEach((n, k) => {
        const at = (i < 0 ? this.children.length : i) + k;
        this.children.splice(at, 0, n);
        n.parentNode = this;
      });
      return c;
    }
  };
  e.classList = {
    contains: c => e.cls.includes(c),
    add: c => { if (!e.cls.includes(c)) e.cls.push(c); },
    remove: c => { e.cls = e.cls.filter(x => x !== c); },
    toggle: () => {}
  };
  // b 文本：优先真实 <b> 子节点，其次 innerHTML 里的 <b>，最后自身文本
  Object.defineProperty(e, 'bText', {
    get() {
      const b = this.children.find(c => c.tag === 'b');
      if (b) return b.textContent;
      const m = /<b>([^<]*)<\/b>/.exec(this._html);
      return m ? m[1] : this._text;
    }
  });
  // nextSibling 活取（真 DOM 语义，插入后会变）
  Object.defineProperty(e, 'nextSibling', {
    get() {
      if (!this.parentNode) return null;
      const i = this.parentNode.children.indexOf(this);
      return this.parentNode.children[i + 1] || null;
    }
  });
  return e;
}
function matchOne(node, part) {
  if (part[0] === '.') return node.cls.includes(part.slice(1));
  return node.tag === part.toLowerCase();
}
function qDescendant(root, parts) {
  const want = parts[parts.length - 1];
  const out = [];
  (function walk(n) {
    (n.children || []).forEach(c => {
      if (matchOne(c, want)) out.push(c);
      walk(c);
    });
  })(root);
  return out.filter(n => {
    // 校验剩余 parts 是否是祖先链
    let cur = n.parentNode, rest = parts.slice(0, -1).reverse(), ok = true;
    for (const p of rest) {
      let found = false;
      while (cur) { if (matchOne(cur, p)) { found = true; break; } cur = cur.parentNode; }
      if (!found) { ok = false; break; }
    }
    return ok;
  });
}
function qs(root, sel) {
  const direct = sel.includes('>');
  const parts = sel.split(/\s*>\s*|\s+/).filter(Boolean).map(s => s.trim());
  if (direct) {
    // 只支持一层 '>'：a > b
    const [a, b] = parts;
    const parents = a[0] === '.' ? qDescendant(root, [a]) : (matchOne(root, a) ? [root] : []);
    for (const p of parents) for (const c of p.children) if (matchOne(c, b)) return c;
    return null;
  }
  const hits = qDescendant(root, parts);
  return hits[0] || null;
}
function qsa(root, sel) {
  const parts = sel.split(/\s*>\s*|\s+/).filter(Boolean);
  return qDescendant(root, parts);
}

/* ---------- 搭 s-home 骨架（结构与 split/home.html 一致） ---------- */
function buildHome() {
  const home = el('div', 'screen');
  const sheet = el('div', 'sheet-head'); home.appendChild(sheet);
  const shopRow = el('div', 'shop-row'); sheet.appendChild(shopRow);
  const live = el('span', 'live', '南京西路店 · 营业中'); shopRow.appendChild(live);
  const scanEntry = el('button', 'scan-entry'); shopRow.appendChild(scanEntry);
  const meEntry = el('button', 'me-entry'); meEntry.innerHTML = '<span class="av">张</span>张店长'; shopRow.appendChild(meEntry);
  const dateLine = el('div', 'date-line'); sheet.appendChild(dateLine);
  dateLine.appendChild(el('b', '', '11月5日'));
  dateLine.appendChild(el('span', '', '周四'));

  const scroll = el('div', 'scroll'); home.appendChild(scroll);
  const ledger = el('div', 'ledger'); scroll.appendChild(ledger);
  [['process'], ['ship'], ['refund'], ['pend']].forEach(([seg]) => {
    const cell = el('div', '');
    cell.setAttribute('data-seg', seg);
    const n = el('div', 'n', '9'); const l = el('div', 'l', 'x');
    cell.appendChild(n); cell.appendChild(l);
    ledger.appendChild(cell);
  });
  const grpRadar = el('div', 'grp'); grpRadar.appendChild(el('b', '', '经营雷达')); scroll.appendChild(grpRadar);
  const radar = el('div', 'radar'); scroll.appendChild(radar);
  for (let i = 0; i < 6; i++) {
    const c = el('div', '');
    c.appendChild(el('div', 'k', 'k' + i));
    c.appendChild(el('div', 'v', '8,420'));
    c.appendChild(el('div', 'd', '+12.4%'));
    radar.appendChild(c);
  }
  const grpCommon = el('div', 'grp'); grpCommon.appendChild(el('b', '', '常用')); scroll.appendChild(grpCommon);
  scroll.appendChild(el('div', 'quick'));
  const grpMkt = el('div', 'grp'); grpMkt.appendChild(el('b', '', '营销')); scroll.appendChild(grpMkt);
  scroll.appendChild(el('div', 'quick q5'));
  scroll.appendChild(el('div', 'block'));
  const grpAppr = el('div', 'grp'); grpAppr.appendChild(el('b', '', '待我审批')); scroll.appendChild(grpAppr);
  scroll.appendChild(el('button', 'entry'));
  const grpContent = el('div', 'grp'); grpContent.appendChild(el('b', '', '内容与到店')); scroll.appendChild(grpContent);
  scroll.appendChild(el('button', 'entry'));
  return { home, scroll, ledger, meEntry, live };
}

/* ---------- 桩全局 ---------- */
function makeCtx(home) {
  const calls = { go: [], toast: [] };
  const window = { __screenId: 'home', __screenParams: {} };
  const AppFmt = {
    dash: v => (v === null || v === undefined || v === '') ? '—' : v,
    esc: s => String(s === null || s === undefined ? '' : s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c])),
    money: v => (v === null || v === undefined || v === '') ? null : '¥' + Number(v).toFixed(2)
  };
  const P = resp => ({ then(fn) { fn(resp); return { catch() {} }; }, catch() {} });
  const AppApi = {
    /* performance 必须给（哪怕是空对象）：page-home 只有在 minePerf 非空时才
       降级填雷达，否则 6 格停在静态占位「…」 */
    my: () => P({ success: true, profile: { realName: '李四', role: 'MANAGER', staffId: 12 }, performance: {} }),
    todo: () => P({
      success: true,
      counts: { pendingProcess: 3, pendingDelivery: 2, refundReview: 1, readyPickup: 0 },
      pendingDeliveryList: [{ id: 101, orderNo: 'SP1024001', consumerName: '王女士', actualPayAmount: 1280 }],
      readyPickupList: [],
      pendingProcessList: [{ id: 102, orderNo: 'SP1024002', consumerName: '赵先生', actualPayAmount: 620 },
                           { id: 103, orderNo: 'SP1024003', consumerName: '钱女士', actualPayAmount: 899 }],
      refundReviewList: [{ id: 201, orderNo: 'SP1024004', consumerName: '孙女士', refundAmount: 350 }]
    }),
    fissionWithdraws: () => P({ success: true, pendingCount: 2,
      list: [{ amount: 150, userId: 88, payMethod: '微信', realName: '王五' }] }),
    /* page-home.js:270 经营雷达走门店口径 /board/stats；之前桩里没这个键，
       整个 home 套件在加载阶段就 TypeError 退出（不是断言失败，是跑不起来）。
       这里按「接口不可用」返回，保留本套件原本要验的降级路径（雷达 6 格 —）。 */
    boardStats: () => P({ success: false }),
    /* page-home.js:458 待确认入库那格读 /inventory/orders?type=IN */
    inventoryOrders: () => P({ success: true, total: 0, list: [] })
  };
  const ctx = {
    window, AppFmt, AppApi,
    AppToken: { get: () => 'tok', set() {}, clear() {} },
    AppGo: u => { calls.go.push(String(u)); },
    AppToast: m => { calls.toast.push(String(m)); },
    location: { pathname: '/home.html', hash: '', search: '', href: '' },
    document: {
      getElementById: id => id === 's-home' ? home : null,
      createElement: t => el(t),
      createDocumentFragment: () => el('#fragment'),
      addEventListener() {}
    },
    console
  };
  ctx.window.AppToast = ctx.AppToast;
  ctx.window.__screenId = 'home';
  return { ctx, calls };
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ok  ' + name); }
  else { fail++; console.log('  FAIL ' + name + (detail ? ' :: ' + detail : '')); }
}

const { home, scroll, ledger, meEntry, live } = buildHome();
const { ctx, calls } = makeCtx(home);
// mini-DOM 的 querySelector 挂到元素上
function attach(root) {
  root.querySelector = s => qs(root, s);
  root.querySelectorAll = s => qsa(root, s);
  root.children.forEach(attach);
}
attach(home);
// createElement 出来的节点也要能用（注入行会被 querySelector 走查）
const origCreate = ctx.document.createElement;
ctx.document.createElement = t => { const e = el(t); e.querySelector = s => qs(e, s); e.querySelectorAll = s => qsa(e, s); return e; };

const js = fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split-src', 'page-home.js'), 'utf8');
vm.runInNewContext(js, ctx, { filename: 'page-home.js' });

/* ---------- 断言 ---------- */
check('身份行 = 姓名 · 角色（不造假店名）', live.textContent === '李四 · MANAGER', live.textContent);
check('头像格 = 姓氏首字', /<span class="av">李<\/span>李四/.test(meEntry.innerHTML), meEntry.innerHTML);
check('日期 = 客户端今天', /^(\d{1,2})月(\d{1,2})日$/.test(qs(home, '.date-line b').textContent), qs(home, '.date-line b').textContent);

const cells = ledger.children;
const ns = cells.map(c => c.querySelector('.n'));
check('待办条·待加工 = 3 且带 alert', ns[0].textContent === '3' && /alert/.test(ns[0].className), ns[0].textContent + '/' + ns[0].className);
check('待办条·待发货 = 2', ns[1].textContent === '2');
check('待办条·待退款 = 1 且带 alert', ns[2].textContent === '1' && /alert/.test(ns[2].className));
check('待办条·待确认 = —（接口未建）', ns[3].textContent === '—' && !/alert/.test(ns[3].className));

function radarEmText(root) {
  const gs = root.querySelectorAll('.scroll .grp');
  for (const g of gs) {
    const b = g.querySelector('b');
    if (b && /经营雷达/.test(b.textContent)) { const em = g.querySelector('em'); return em ? em.textContent : ''; }
  }
  return '';
}

const radarCells = qs(home, '.radar').children;
/* 2026-11-15：page-home.js 已改成「门店口径 /board/stats 优先，失败降级个人口径」。
   桩里 boardStats 返回 success:false、/my 无 performance ⇒ 6 格仍全是 —，
   但口径标签会切成「我的」，副标题也换成个人口径文案。原断言写死在
   「接口未返回」那一版静态 HTML 上，属于测试比代码旧。 */
/* 迷你 DOM 的 .v 是 innerHTML 赋值，桩里接不住 ⇒ 改看 setRadar 打的 data-empty 标记
   （setRadar 判定空值时 setAttribute('data-empty','1')，CSS 也靠它降底色）。 */
check('雷达 6 格全部判空（data-empty 全命中）',
  radarCells.length === 6 && radarCells.every(c => c.getAttribute('data-empty') === '1'),
  radarCells.map(c => c.getAttribute('data-empty')).join(','));
check('board/stats 不可用时降级为个人口径（首格副标题=累计实收）',
  radarCells[0].querySelector('.d').textContent === '累计实收', radarCells[0].querySelector('.d').textContent);

const kids = scroll.children;
const visible = kids.filter(k => k.style.display !== 'none');
const hidden = kids.filter(k => k.style.display === 'none');
check('营销/待我审批/内容与到店演示段已隐藏（7 个节点）', hidden.length === 7, 'hidden=' + hidden.length);
check('隐藏的是三个演示分组', ['营销', '待我审批', '内容与到店'].every(t => {
  return !!hidden.find(h => h.bText === t);
}));
check('常用/雷达分组未被隐藏', ['常用', '经营雷达'].every(t => {
  const g = kids.find(k => k.bText === t);
  return g && g.style.display !== 'none';
}));

const todoGrp = kids.find(k => /<b>今日待办<\/b>/.test(k.innerHTML));
check('今日待办分组已注入', !!todoGrp);
check('今日待办计数 = 3+2+1+0', /<em>6<\/em>/.test(todoGrp.innerHTML), todoGrp.innerHTML);
const quickIdx = kids.findIndex(k => k.cls.includes('quick') && !k.cls.includes('q5'));
const todoIdx = kids.indexOf(todoGrp);
check('注入位置在「常用」之后', todoIdx === quickIdx + 1, `quick@${quickIdx} todo@${todoIdx}`);
const entries = kids.filter(k => k.cls.includes('entry') && k.getAttribute && k.getAttribute('data-seg'));
check('待办行 4 条（发货1+加工2+退款1）', entries.length === 4, 'n=' + entries.length);
check('第一行跳单据发货段', entries[0].getAttribute('data-go') === 'orders' && entries[0].getAttribute('data-seg') === 'ship');
check('金额格式 ¥1280.00 转义安全', entries[0].innerHTML.indexOf('¥1280.00') >= 0);
const procRows = entries.filter(e => e.getAttribute('data-seg') === 'process');
check('加工两行都在', procRows.length === 2);
const fissionGrp = kids.find(k => /<b>297 提现待打款<\/b>/.test(k.innerHTML));
check('提现分组已注入（pendingCount=2）', !!fissionGrp && /<em>2<\/em>/.test(fissionGrp.innerHTML));
check('提现在待办全段之后、隐藏段之前', kids.indexOf(fissionGrp) > todoIdx &&
  kids.indexOf(fissionGrp) < kids.findIndex(k => k.style.display === 'none'));
check('未触发登录跳转', calls.go.length === 0);
check('无 toast（接口全成功）', calls.toast.length === 0);

console.log(`\n${pass} pass, ${fail} fail`);
process.exit(fail ? 1 : 0);
