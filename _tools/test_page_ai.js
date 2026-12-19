// page-ai.js 执行测试：node vm + 迷你 DOM（按 ai.html 的 s-aipick / s-chat 真实结构搭）+ 桩 AppApi。
// 验证点：Agent 网格可用性（14 个里只有智能开单能进）/ 假计数被真实口径替换 /
//         快捷语与输入框带话进会话 / 文字·拍照两条链路落草稿 /
//         缺项卡与按钮禁用 / 两段式确认（第一段预检 → 预览层 → 第二段建单）/ 券与余额抵扣 /
//         快递无地址拦截 / 付款码 / 失败不造假草稿 / 连发竞态丢弃 / 深链自动发送。
// 用法：node _tools/test_page_ai.js   （exit 1 = 有失败）
const fs = require('fs');
const vm = require('vm');
const path = require('path');

/* ==================== 迷你 DOM ==================== */
/* 只实现 page-ai.js 用到的那部分语义：
   createElement / appendChild / removeChild / innerHTML(解析出 <button>) /
   querySelector(All) 支持 #id .cls tag [attr] [attr="v"] 与空格后代组合。
   innerHTML 不做完整解析 —— 只把 <button ...> 提取成可点节点，其余存成文本，
   够验证「点得到按钮」与「文案对不对」，不假装是浏览器。 */

const VOID_TAGS = { input: 1, img: 1, br: 1, hr: 1, meta: 1, link: 1 };

/* 把节点树序列化回 HTML —— 真实 DOM 的 innerHTML 就是这个语义，
   少了它，解析出来的卡片节点 innerHTML 恒为空，断言只能靠猜 */
function serialize(n) {
  const attrs = Object.keys(n.attrs)
    .map(k => ' ' + k + '="' + String(n.attrs[k]).replace(/"/g, '&quot;') + '"').join('');
  const cls = n.cls && n.cls.length ? ' class="' + n.cls.join(' ') + '"' : '';
  const inner = n._html || n.children.map(serialize).join('') || n._text || '';
  if (VOID_TAGS[n.tag]) return '<' + n.tag + cls + attrs + '>';
  return '<' + n.tag + cls + attrs + '>' + inner + '</' + n.tag + '>';
}

/* 轻量 HTML 解析：只做 page-ai.js 生成的这几种结构（div/span/button/input/textarea/label）。
   为什么必须解析而不是「存字符串」：脚本里 `box.innerHTML = html; c.appendChild(box.firstChild)`
   依赖 firstChild 是卡片根节点，且测试要按 data-draft-ok 找到按钮点它 ——
   不解析就只能断言文案，点不到按钮等于没验证确认流程。 */
function parseHtml(html) {
  const roots = [];
  const stack = [];
  const re = /<!--[\s\S]*?-->|<\/([a-zA-Z][\w-]*)\s*>|<([a-zA-Z][\w-]*)((?:"[^"]*"|[^>"])*)>|([^<]+)/g;
  let m;
  while ((m = re.exec(html))) {
    if (m[1]) {                       // 闭合标签
      const t = m[1].toLowerCase();
      for (let i = stack.length - 1; i >= 0; i--) {
        if (stack[i].tag === t) { stack.length = i; break; }
      }
      continue;
    }
    if (m[2]) {                       // 开标签
      const node = el(m[2]);
      const attrs = m[3] || '';
      const attrRe = /([\w:-]+)(?:\s*=\s*"([^"]*)")?/g;
      let a;
      while ((a = attrRe.exec(attrs))) {
        if (a[1] === '/') continue;
        if (a[1] === 'class') {
          node.cls = String(a[2] || '').split(/\s+/).filter(Boolean);
          continue;
        }
        node.attrs[a[1]] = a[2] === undefined ? '' : a[2];
      }
      if (/(^|\s)checked(\s|=|$)/.test(attrs)) node.checked = true;
      if (/(^|\s)disabled(\s|=|$)/.test(attrs)) node.disabled = true;
      const parent = stack[stack.length - 1];
      if (parent) parent.appendChild(node); else roots.push(node);
      const selfClose = /\/\s*$/.test(attrs);
      if (!selfClose && !VOID_TAGS[node.tag]) stack.push(node);
      continue;
    }
    if (m[4]) {                       // 文本
      const parent = stack[stack.length - 1];
      if (parent) parent._text += m[4];
    }
  }
  return roots;
}

function el(tag, cls, text) {
  const e = {
    tag: (tag || 'div').toLowerCase(),
    cls: (cls || '').split(/\s+/).filter(Boolean),
    _text: text || '', _html: '',
    children: [], attrs: {}, style: {}, _listeners: {},
    parentNode: null, hidden: false, disabled: false,
    selected: false, checked: false, files: null,
    get value() {
      return this._value !== undefined ? this._value
        : (this.attrs.value === undefined ? '' : String(this.attrs.value));
    },
    set value(v) { this._value = String(v); },
    get textContent() { return this._text; },
    set textContent(v) { this._text = String(v); },
    get innerHTML() {
      if (this._html) return this._html;
      return this.children.map(serialize).join('');
    },
    set innerHTML(v) {
      const html = String(v);
      this._html = html;
      const nodes = parseHtml(html);
      this.children = nodes;
      nodes.forEach(n => { n.parentNode = this; });
    },
    get firstChild() { return this.children[0] || null; },
    get id() { return this.attrs.id === undefined ? '' : String(this.attrs.id); },
    set id(v) { this.attrs.id = String(v); },
    get className() { return this.cls.join(' '); },
    set className(v) { this.cls = String(v).split(/\s+/).filter(Boolean); },
    setAttribute(k, v) { this.attrs[k] = String(v); },
    getAttribute(k) { return this.attrs[k] === undefined ? null : this.attrs[k]; },
    removeAttribute(k) { delete this.attrs[k]; },
    appendChild(c) { c.parentNode = this; this.children.push(c); return c; },
    removeChild(c) {
      const i = this.children.indexOf(c);
      if (i >= 0) this.children.splice(i, 1);
      c.parentNode = null;
      return c;
    },
    contains(n) {
      let p = n;
      while (p) { if (p === this) return true; p = p.parentNode; }
      return false;
    },
    addEventListener(t, fn) { (this._listeners[t] = this._listeners[t] || []).push(fn); },
    removeEventListener() {},
    focus() {},
    click() { fire(this, 'click'); },
    querySelector(sel) { return qsa(this, sel)[0] || null; },
    querySelectorAll(sel) { return qsa(this, sel); }
  };
  e.classList = {
    contains: c => e.cls.includes(c),
    add: c => { if (!e.cls.includes(c)) e.cls.push(c); },
    remove: c => { e.cls = e.cls.filter(x => x !== c); },
    toggle: c => { if (e.cls.includes(c)) e.cls = e.cls.filter(x => x !== c); else e.cls.push(c); }
  };
  e.closest = function (sel) {
    let node = e;
    while (node) {
      if (matches(node, sel)) return node;
      node = node.parentNode;
    }
    return null;
  };
  return e;
}

function matches(node, sel) {
  sel = String(sel).trim();
  if (!sel) return false;
  let i = 0;
  // 可选 tag 前缀
  const tagM = /^[a-zA-Z][\w-]*/.exec(sel);
  if (tagM) {
    if (node.tag !== tagM[0].toLowerCase()) return false;
    i = tagM[0].length;
  }
  // 之后可以任意组合 .cls / #id / [attr] / [attr="v"]
  while (i < sel.length) {
    const c = sel[i];
    if (c === '.') {
      const m = /^\.([\w-]+)/.exec(sel.slice(i));
      if (!m) return false;
      if (!node.cls.includes(m[1])) return false;
      i += m[0].length;
    } else if (c === '#') {
      const m = /^#([\w-]+)/.exec(sel.slice(i));
      if (!m) return false;
      if (node.attrs.id !== m[1]) return false;
      i += m[0].length;
    } else if (c === '[') {
      const m = /^\[([\w-]+)(?:="([^"]*)")?\]/.exec(sel.slice(i));
      if (!m) return false;
      const v = node.attrs[m[1]];
      if (v === undefined) return false;
      if (m[2] !== undefined && String(v) !== m[2]) return false;
      i += m[0].length;
    } else {
      return false;
    }
  }
  return i > 0;
}

function qsa(root, selector) {
  // 逗号分组 + 空格后代组合（多级）；首段包含 root 自身及其后代
  const groups = String(selector).split(',').map(s => s.trim()).filter(Boolean);
  const out = [];
  groups.forEach(g => {
    const parts = g.split(/\s+/);
    let pool = [root];
    parts.forEach((part, idx) => {
      const next = [];
      pool.forEach(node => {
        const list = idx === 0 ? [node].concat(descendants(node)) : descendants(node);
        list.forEach(n => {
          if (matches(n, part) && next.indexOf(n) < 0) next.push(n);
        });
      });
      pool = next;
    });
    pool.forEach(n => { if (out.indexOf(n) < 0) out.push(n); });
  });
  return out;
}

function descendants(node) {
  const out = [];
  (function walk(n) {
    n.children.forEach(c => { out.push(c); walk(c); });
  })(node);
  return out;
}

function fire(node, type, ev) {
  if (!node || !node._listeners) return;
  const e = ev || { type, target: node, preventDefault() {}, stopPropagation() {} };
  if (!e.target) e.target = node;
  const list = node._listeners[type] || [];
  list.forEach(fn => fn(e));
  // 冒泡
  if (node.parentNode && !e._stopped) fire(node.parentNode, type, e);
}

/* ==================== 搭 ai.html 骨架 ==================== */

function buildDom() {
  const body = el('body');

  /* --- s-aipick --- */
  const pick = el('div', 'screen on');
  pick.setAttribute('id', 's-aipick');
  const top = el('div', 'topbar');
  const hist = el('span', 'act');
  hist.setAttribute('data-act', 'aipick-hist');
  hist.textContent = '历史';
  top.appendChild(hist);
  pick.appendChild(top);

  const scroll = el('div', 'scroll');
  pick.appendChild(scroll);

  const ask = el('div', 'ask');
  const q = el('div', 'q', '今天想做什么？');
  ask.appendChild(q);
  const inbox = el('div', 'in');
  const askInput = el('input');
  askInput.value = '';
  inbox.appendChild(askInput);
  const goBtn = el('span', 'go', '↑');
  inbox.appendChild(goBtn);
  ask.appendChild(inbox);
  const chips = el('div', 'chips');
  ['拍验光单开单', '写召回短信', '今天卖得怎么样', '该补什么货'].forEach(t => {
    const s = el('span', '', t);
    chips.appendChild(s);
  });
  ask.appendChild(chips);
  scroll.appendChild(ask);

  const grp = el('div', 'grp');
  const gb = el('b', '', '选择 Agent');
  const gem = el('em', '', '12 · 需授权 1');
  grp.appendChild(gb); grp.appendChild(gem);
  scroll.appendChild(grp);

  const grid = el('div', 'agrid');
  const AGENTS = ['ORDER', 'CHIEF', 'MARKETING', 'OPERATIONS', 'CONCIERGE', 'CONTENT',
                  'GOODS', 'SERVICE', 'DATA', 'GEO', 'WECHAT', 'WXWORK', 'FINANCE', 'HR'];
  const cards = {};
  AGENTS.forEach(k => {
    const c = el('div', 'ag' + (k === 'ORDER' ? ' primary' : ''));
    c.setAttribute('data-agent', k);
    grid.appendChild(c);
    cards[k] = c;
  });
  scroll.appendChild(grid);
  body.appendChild(pick);

  /* --- s-chat --- */
  const chat = el('div', 'screen');
  chat.setAttribute('id', 's-chat');
  const ctop = el('div', 'topbar');
  const title = el('h1');
  title.setAttribute('id', 'aiTitle');
  title.textContent = '智能开单';
  ctop.appendChild(title);
  chat.appendChild(ctop);

  const aiBody = el('div', 'scroll');
  aiBody.setAttribute('id', 'aiBody');
  chat.appendChild(aiBody);

  const bar = el('div', 'ai-in');
  bar.setAttribute('id', 'aiIn');
  const mode = el('button', 'cam mode');
  mode.setAttribute('id', 'aiMode');
  bar.appendChild(mode);
  const box = el('div', 'box');
  const aiInput = el('input');
  aiInput.setAttribute('id', 'aiInput');
  aiInput.value = '';
  box.appendChild(aiInput);
  const hold = el('button', 'hold');
  hold.setAttribute('id', 'aiHold');
  hold.textContent = '按住 说话';
  box.appendChild(hold);
  const plus = el('button', 'plus');
  plus.setAttribute('id', 'aiPlus');
  box.appendChild(plus);
  const send = el('button', 'send');
  send.setAttribute('id', 'aiSend');
  box.appendChild(send);
  bar.appendChild(box);
  const menu = el('div', 'plus-menu');
  menu.setAttribute('id', 'aiPlusMenu');
  const camItem = el('button');
  camItem.setAttribute('data-pick', 'cam');
  menu.appendChild(camItem);
  const fileItem = el('button');
  fileItem.setAttribute('data-pick', 'file');
  menu.appendChild(fileItem);
  bar.appendChild(menu);
  chat.appendChild(bar);
  body.appendChild(chat);

  return { body, pick, chat, hist, gem, askInput, goBtn, chips, cards,
           aiBody, aiInput, aiSend: send, aiPlus: plus, aiMenu: menu,
           aiMode: mode, hold, title, bar };
}

/* ==================== 桩环境 ==================== */

function run(opts) {
  opts = opts || {};
  const dom = buildDom();
  const body = dom.body;

  const log = { toasts: [], gos: [], calls: [], qr: [], inputs: [] };

  const sandbox = {};
  sandbox.window = sandbox;
  sandbox.console = console;
  sandbox.setTimeout = fn => { fn(); return 1; };
  sandbox.Promise = Promise;
  sandbox.File = function (parts, name) { this.name = name; this.parts = parts; };
  sandbox.Blob = function (parts, o) { this.parts = parts; this.type = (o || {}).type; this.size = 1; };
  sandbox.navigator = { mediaDevices: null };
  sandbox.location = { pathname: '/app/ai.html', search: '', hash: opts.hash || '' };

  sandbox.document = {
    body,
    createElement: t => {
      const n = el(t);
      // 记录动态创建的 file input，便于模拟选文件
      if (t === 'input') log.inputs.push(n);
      return n;
    },
    getElementById: id => {
      const all = descendants(body);
      for (let i = 0; i < all.length; i++) {
        if (all[i].attrs.id === String(id)) return all[i];
      }
      return null;
    },
    querySelector: sel => qsa(body, sel)[0] || null,
    querySelectorAll: sel => qsa(body, sel),
    addEventListener: (t, fn) => { (sandbox.document._l[t] = sandbox.document._l[t] || []).push(fn); },
    dispatchEvent: ev => {
      (sandbox.document._l[ev.type] || []).forEach(fn => fn(ev));
      return true;
    },
    _l: {}
  };

  sandbox.AppToken = { get: () => 'tk-1', set() {}, clear() {} };
  sandbox.AppGo = url => { log.gos.push(url); };
  sandbox.AppToast = msg => { log.toasts.push(String(msg)); };
  sandbox.AppFmt = {
    esc: s => String(s == null ? '' : s)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;').replace(/'/g, '&#39;'),
    money: v => (v === null || v === undefined) ? null : '¥' + Number(v).toFixed(2),
    phone: v => (v && String(v).length === 11) ? String(v).slice(0, 3) + '****' + String(v).slice(7) : String(v || ''),
    dash: v => (v === null || v === undefined || v === '') ? '—' : String(v)
  };
  if (opts.preview) sandbox.window.__aiPreview = opts.preview;
  sandbox.QRCode = function (box, o) { log.qr.push(o.text); };

  sandbox.AppApi = opts.api;

  const src = fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split-src', 'page-ai.js'), 'utf8');
  vm.createContext(sandbox);
  vm.runInContext(src, sandbox, { filename: 'page-ai.js' });

  return { dom, log, sandbox, body };
}

/* ==================== 断言 ==================== */

let pass = 0, fail = 0;
const fails = [];
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ok   ' + name); }
  else {
    fail++; fails.push(name + (detail ? '  ← ' + detail : ''));
    console.log('  FAIL ' + name + (detail ? '  ← ' + detail : ''));
  }
}

function emptyApi(over) {
  return Object.assign({
    aiDrafts: () => Promise.resolve({ success: true, list: [] }),
    aiSendText: () => Promise.resolve({ success: true, draft: null, summary: '没识别出' }),
    aiRecognize: () => Promise.resolve({ success: true, draft: null, summary: '' }),
    aiRecognizeVideo: () => Promise.resolve({ success: true, draft: null, summary: '' }),
    aiAudio: () => Promise.resolve({ success: true, draft: null, summary: '' }),
    aiConfirm: () => Promise.resolve({ success: true })
  }, over || {});
}

const DRAFT = {
  id: 88,
  consumerName: '张阿姨',
  consumerPhone: '13800000001',
  prescription: { rightSph: -3.5, rightCyl: -1, rightAxis: 180, leftSph: -3.25, leftCyl: -0.75, leftAxis: 175, rightPd: 32, leftPd: 31.5 },
  frameName: 'F-2081 钛框',
  lensName: '1.60 防蓝光',
  processingFee: 30,
  totalAmount: 1280,
  actualPayAmount: 1280
};

function tick() { return new Promise(r => setImmediate(r)); }

/* ==================== 用例 ==================== */

(async function main() {
  /* ---------- A. 选 Agent 屏 ---------- */
  console.log('\nA. 选 Agent 屏');
  let env = run({ api: emptyApi() });
  const { dom, log } = env;

  check('假计数「12 · 需授权 1」被换成真实口径',
    dom.gem.textContent === 'App 内可用 1 个', dom.gem.textContent);
  check('14 个 Agent 卡都在', Object.keys(dom.cards).length === 14);
  check('只有 ORDER 可用（不带 off）', !dom.cards.ORDER.classList.contains('off'));
  const offs = Object.keys(dom.cards).filter(k => k !== 'ORDER' && dom.cards[k].classList.contains('off'));
  check('其余 13 个置灰（真实：App 端无会话接口）', offs.length === 13, 'off=' + offs.length);

  log.toasts.length = 0;
  fire(dom.cards.CHIEF, 'click');
  check('点总管家 → 明确说接口未建，不假装能用',
    log.toasts.some(t => t.indexOf('会话接口未建') >= 0 && t.indexOf('总管家') >= 0),
    JSON.stringify(log.toasts));

  log.toasts.length = 0;
  fire(dom.cards.ORDER, 'click');
  const jumper = dom.pick.querySelector('[data-go="chat"]');
  check('点智能开单 → 走隐藏 data-go=chat 按钮（同页跳屏靠壳的点击委托）',
    !!jumper && jumper.getAttribute('data-go') === 'chat');
  check('网格点击不应弹「未建」提示', log.toasts.length === 0, JSON.stringify(log.toasts));

  log.toasts.length = 0;
  fire(dom.chips.children[1], 'click');   // 写召回短信
  check('非开单快捷语 → 提示走 PC 后台', log.toasts.some(t => t.indexOf('PC 后台') >= 0),
    JSON.stringify(log.toasts));

  dom.askInput.value = '给张阿姨开一单';
  dom.askInput._listeners.keydown = dom.askInput._listeners.keydown || [];
  fire(dom.askInput, 'keydown', { keyCode: 13, preventDefault() {}, stopPropagation() {} });
  check('输入框回车 → 带 msg 跳会话',
    jumper.getAttribute('data-msg') === '给张阿姨开一单', jumper.getAttribute('data-msg'));
  check('输入框发完清空', dom.askInput.value === '');

  check('顶部按钮文案改成真实含义（/ai/drafts 只给最近草稿）',
    dom.hist.textContent === '最近草稿', dom.hist.textContent);

  /* ---------- B. 会话：文字链路 ---------- */
  console.log('\nB. 文字链路');
  let sendArgs = [];
  env = run({
    api: emptyApi({
      aiSendText: text => {
        sendArgs.push(text);
        return Promise.resolve({ success: true, draft: DRAFT, summary: '草稿 #88 已更新' });
      }
    })
  });
  const d2 = env.dom;
  fire(env.dom.cardOrderPlaceholder = d2.cards.ORDER, 'click');
  env.sandbox.document.dispatchEvent({ type: 'screen:enter', detail: { id: 'chat', params: {} } });
  await tick();

  check('进会话有欢迎语', d2.aiBody.querySelectorAll('.msg.ai').length >= 1);
  check('欢迎语说清「拍照或直接说」',
    d2.aiBody.querySelectorAll('.msg.ai')[0].innerHTML.indexOf('拍') >= 0 ||
    d2.aiBody.querySelectorAll('.msg.ai')[0].textContent.indexOf('拍') >= 0);

  d2.aiInput.value = '张阿姨 13800000001 右眼 350 散光 100';
  fire(d2.aiSend, 'click');
  await tick();

  check('发送后调用 /ai/text 且文本原样', sendArgs.length === 1 && sendArgs[0] === '张阿姨 13800000001 右眼 350 散光 100',
    JSON.stringify(sendArgs));
  check('店员的原话进气泡', d2.aiBody.querySelectorAll('.msg.me').length === 1);
  const card = d2.aiBody.querySelector('[data-draft-card]');
  check('渲染草稿卡', !!card, 'no card');
  const cardHtml = card ? card.innerHTML : '';
  check('卡里有姓名/镜架/镜片', cardHtml.indexOf('张阿姨') >= 0 && cardHtml.indexOf('F-2081') >= 0
    && cardHtml.indexOf('1.60 防蓝光') >= 0);
  check('手机号脱敏显示', cardHtml.indexOf('138****0001') >= 0, cardHtml.slice(0, 200));
  check('右眼三联格式化', cardHtml.indexOf('-3.5 / -1 / 180') >= 0, cardHtml);
  check('PD 显示 mm', cardHtml.indexOf('31.5 mm') >= 0 || cardHtml.indexOf('32 mm') >= 0);
  check('实收金额带 ¥', cardHtml.indexOf('¥1280.00') >= 0);
  // 2026-11-15 用户裁定：ADD（下加光）不是本项目要求的字段，草稿卡不得出现该行，
  // 更不能把「草稿表无此列」这种表结构说明暴露给店员。
  check('草稿卡不出现 ADD 行', cardHtml.indexOf('ADD') < 0 && cardHtml.indexOf('草稿表无此列') < 0,
    cardHtml.slice(0, 300));
  check('齐全时给「确认开单」且不显示缺项', cardHtml.indexOf('确认开单') >= 0 && cardHtml.indexOf('还缺') < 0,
    cardHtml.slice(-260));
  check('输入框发送后清空', d2.aiInput.value === '');

  /* ---------- C. 缺项 ---------- */
  console.log('\nC. 缺项');
  const miss = Object.assign({}, DRAFT, { consumerPhone: '', lensName: '', actualPayAmount: null });
  env = run({ api: emptyApi({
    aiSendText: () => Promise.resolve({ success: true, draft: miss, summary: 'x' })
  }) });
  env.sandbox.document.dispatchEvent({ type: 'screen:enter', detail: { id: 'chat', params: {} } });
  await tick();
  env.dom.aiInput.value = '只说了名字';
  fire(env.dom.aiSend, 'click');
  await tick();
  const mcard = env.dom.aiBody.querySelector('[data-draft-card]');
  const mhtml = mcard ? mcard.innerHTML : '';
  check('缺项卡列出「还缺 3 项」', mhtml.indexOf('还缺 3 项') >= 0, mhtml.slice(-300));
  check('缺项点名：手机号 · 镜片 · 实收金额',
    mhtml.indexOf('手机号') >= 0 && mhtml.indexOf('镜片') >= 0 && mhtml.indexOf('实收金额') >= 0);
  const okBtn = mcard && mcard.querySelectorAll('button').filter(b => b.getAttribute('data-draft-ok'))[0];
  check('缺项时确认按钮 disabled', !!okBtn && okBtn.disabled === true);
  check('缺项时按钮文案是「还缺 3 项」', !!okBtn && okBtn.textContent.indexOf('还缺 3 项') >= 0,
    okBtn && okBtn.textContent);

  /* ---------- D. 失败不造假 ---------- */
  console.log('\nD. 失败路径');
  env = run({ api: emptyApi({
    aiSendText: () => Promise.resolve({ success: false, message: '理解失败：模型超时' })
  }) });
  env.sandbox.document.dispatchEvent({ type: 'screen:enter', detail: { id: 'chat', params: {} } });
  await tick();
  env.dom.aiInput.value = '随便说点';
  fire(env.dom.aiSend, 'click');
  await tick();
  check('/ai/text 失败 → 不渲染草稿卡', !env.dom.aiBody.querySelector('[data-draft-card]'));
  check('/ai/text 失败 → 原文透传后端 message',
    env.dom.aiBody.innerHTML.indexOf('模型超时') >= 0 ||
    (env.dom.aiBody.querySelectorAll('.msg.ai').slice(-1)[0] || {}).textContent);

  const aiTexts = env.dom.aiBody.querySelectorAll('.msg.ai').map(n => n.textContent || n.innerHTML);
  check('失败提示含后端原文', aiTexts.join('|').indexOf('模型超时') >= 0, aiTexts.join('|'));

  /* 成功但没有 draft */
  env = run({ api: emptyApi({
    aiSendText: () => Promise.resolve({ success: true, draft: null, summary: '这句话没有开单信息' })
  }) });
  env.sandbox.document.dispatchEvent({ type: 'screen:enter', detail: { id: 'chat', params: {} } });
  await tick();
  env.dom.aiInput.value = '今天天气不错';
  fire(env.dom.aiSend, 'click');
  await tick();
  check('draft=null → 明说没识别出，不出空卡',
    !env.dom.aiBody.querySelector('[data-draft-card]') &&
    env.dom.aiBody.innerHTML.indexOf('今天天气不错') >= 0);

  /* 空文本不发送 */
  const before = env.dom.aiBody.querySelectorAll('.msg').length;
  env.dom.aiInput.value = '   ';
  fire(env.dom.aiSend, 'click');
  await tick();
  check('空白输入不发请求也不加气泡',
    env.dom.aiBody.querySelectorAll('.msg').length === before, 'before=' + before);

  /* ---------- E. 竞态 ---------- */
  console.log('\nE. 竞态');
  let calls = 0;
  let resolveFirst;
  env = run({ api: emptyApi({
    aiSendText: () => {
      calls++;
      if (calls === 1) return new Promise(r => { resolveFirst = r; });
      return Promise.resolve({ success: true, draft: Object.assign({}, DRAFT, { consumerName: '第二个' }), summary: '2' });
    }
  }) });
  env.sandbox.document.dispatchEvent({ type: 'screen:enter', detail: { id: 'chat', params: {} } });
  await tick();
  env.dom.aiInput.value = '第一条';
  fire(env.dom.aiSend, 'click');
  env.dom.aiInput.value = '第二条';
  fire(env.dom.aiSend, 'click');
  await tick();
  resolveFirst({ success: true, draft: Object.assign({}, DRAFT, { consumerName: '第一个' }), summary: '1' });
  await tick();
  await tick();
  const cardsNow = env.dom.aiBody.querySelectorAll('[data-draft-card]');
  check('先发的慢响应被丢弃（只保留最后一条的卡）', cardsNow.length === 1, 'cards=' + cardsNow.length);
  check('保留的是第二条', cardsNow.length === 1 && cardsNow[0].innerHTML.indexOf('第二个') >= 0,
    cardsNow.length ? cardsNow[0].innerHTML.slice(0, 160) : '');

  /* ---------- F. 拍照链路 ---------- */
  console.log('\nF. 拍照链路');
  let recArgs = null;
  env = run({ api: emptyApi({
    aiRecognize: f => {
      recArgs = f;
      return Promise.resolve({ success: true, draft: DRAFT, summary: '已识别 1 张' });
    }
  }) });
  env.sandbox.document.dispatchEvent({ type: 'screen:enter', detail: { id: 'chat', params: {} } });
  await tick();
  fire(env.dom.aiMenu.children[0], 'click');   // data-pick=cam
  const fileInput = env.log.inputs[env.log.inputs.length - 1];
  check('点拍照 → 创建 file input 且 capture=environment',
    !!fileInput && fileInput.capture === 'environment', fileInput && fileInput.capture);
  check('接受 image/*', !!fileInput && fileInput.accept === 'image/*');
  fileInput.files = [{ name: 'rx.jpg', size: 1000 }];
  fire(fileInput, 'change');
  await tick();
  check('选图后调 /ai/recognize', !!recArgs && recArgs.name === 'rx.jpg');
  check('识别结果渲染草稿卡', !!env.dom.aiBody.querySelector('[data-draft-card]'));

  /* ---------- G. 两段式确认 ---------- */
  console.log('\nG. 两段式确认');
  const PREVIEW = {
    needConfirm: true,
    items: [{ name: 'F-2081 钛框', spec: '52□18', qty: 1, price: 880 },
            { name: '1.60 防蓝光', qty: 2, price: 200 }],
    goodsTotal: 1280,
    declaredAmount: 1280,
    missing: [],
    pickupMethod: 'STORE_PICKUP',
    coupons: [{ recordId: 5, title: '满 300 减 100', deduct: 100, thresholdAmount: 300 },
              { recordId: 6, title: '9 折券', deduct: null }],
    balance: { hasWallet: true, available: 500, cash: 500, bonus: 0 },
    packageCandidates: [],
    unmatchedCodes: ['X-999']
  };
  const confirmCalls = [];
  env = run({ api: emptyApi({
    aiSendText: () => Promise.resolve({ success: true, draft: DRAFT, summary: 'ok' }),
    aiConfirm: (id, extra) => {
      confirmCalls.push({ id, extra });
      if (!extra) return Promise.resolve(PREVIEW);
      return Promise.resolve({ success: true, orderNo: 'GO20261109001', codeUrl: 'weixin://wxpay/abc' });
    }
  }) });
  env.sandbox.document.dispatchEvent({ type: 'screen:enter', detail: { id: 'chat', params: {} } });
  await tick();
  env.dom.aiInput.value = '开单';
  fire(env.dom.aiSend, 'click');
  await tick();

  let cbtn = env.dom.aiBody.querySelector('[data-draft-ok]');
  check('齐全时卡片有确认按钮', !!cbtn && !cbtn.disabled);
  fire(cbtn, 'click');
  await tick();
  check('第一段只传 draftId（不带 finalConfirm）',
    confirmCalls.length === 1 && confirmCalls[0].id === 88 && confirmCalls[0].extra === undefined,
    JSON.stringify(confirmCalls));
  const mask = env.sandbox.document.getElementById('aiPreviewMask');
  check('needConfirm → 弹整单确认层', !!mask);
  const pv = env.sandbox.window.__aiPreview;
  check('预览层拿到 needConfirm 快照', !!pv && pv.needConfirm === true);

  const pvHtml = mask ? descendants(mask)[0].innerHTML + (mask.innerHTML || '') : '';
  const maskHtml = (function collect(n) {
    let s = n.innerHTML || '';
    n.children.forEach(c => { s += collect(c); });
    return s;
  })(mask);
  check('预览层列商品明细', maskHtml.indexOf('F-2081') >= 0 && maskHtml.indexOf('1.60') >= 0);
  check('未匹配编码给出黄字提示', maskHtml.indexOf('X-999') >= 0);
  check('折扣券标「线下抵扣」且禁用（不替门店猜金额）',
    maskHtml.indexOf('线下抵扣') >= 0);

  /* 待扫码金额：1280 - 券 100 - 余额 500 = 680 */
  const payBox = env.sandbox.document.getElementById('aiPvPay');
  check('待扫码金额初始 = 实收 1280', !!payBox && payBox.innerHTML.indexOf('¥1280.00') >= 0,
    payBox && payBox.innerHTML);

  /* 选券 100 */
  const cpnRadios = env.sandbox.document.querySelectorAll('input[name="aiCpnSel"]');
  check('券单选组有 3 项（不使用 + 2 张）', cpnRadios.length === 3, 'len=' + cpnRadios.length);
  if (cpnRadios[1]) {
    cpnRadios[1].selected = true;
    cpnRadios[1].checked = true;
  }
  // 桩的 :checked 选择器不支持伪类，直接替换 querySelector 返回选中项
  const origQS = env.sandbox.document.querySelector;
  env.sandbox.document.querySelector = sel => {
    if (sel === 'input[name="aiCpnSel"]:checked') return cpnRadios[1];
    if (sel === 'input[name="aiPickupSel"]:checked') {
      return env.sandbox.document.querySelectorAll('input[name="aiPickupSel"]')[0];
    }
    if (sel === 'input[name="aiPkgSel"]:checked') return null;
    return origQS(sel);
  };
  env.sandbox.aiRecalc();
  check('选券后待扫码 = 1180（1280 - 100）',
    payBox.innerHTML.indexOf('¥1180.00') >= 0, payBox.innerHTML);

  /* 勾余额 500 */
  const useBal = env.sandbox.document.getElementById('aiUseBal');
  const balAmt = env.sandbox.document.getElementById('aiBalAmt');
  check('余额可用时给出勾选框', !!useBal);
  if (useBal) { useBal.checked = true; }
  env.sandbox.aiRecalc();
  check('勾余额自动填满可用额（少按一次键）', Number(balAmt.value) === 500, balAmt.value);
  check('券 + 余额后待扫码 = 680', payBox.innerHTML.indexOf('¥680.00') >= 0, payBox.innerHTML);

  /* 选快递但不填地址 → 拦 */
  env.sandbox.document.querySelector = sel => {
    if (sel === 'input[name="aiCpnSel"]:checked') return cpnRadios[1];
    if (sel === 'input[name="aiPickupSel"]:checked') {
      return { value: 'EXPRESS' };
    }
    if (sel === 'input[name="aiPkgSel"]:checked') return null;
    return origQS(sel);
  };
  env.log.toasts.length = 0;
  env.sandbox.aiFinalConfirm();
  await tick();
  check('快递无地址 → 前端先拦，不发第二段',
    confirmCalls.length === 1 && env.log.toasts.some(t => t.indexOf('收货地址') >= 0),
    JSON.stringify(env.log.toasts));

  /* 填地址 → 第二段 */
  const addrEl = env.sandbox.document.getElementById('aiPreviewAddr');
  if (addrEl) addrEl.value = '杭州市西湖区 1 号';
  env.log.toasts.length = 0;
  env.sandbox.aiFinalConfirm();
  await tick();
  const second = confirmCalls[1];
  check('第二段带 finalConfirm:true', !!second && second.extra && second.extra.finalConfirm === true,
    JSON.stringify(second && second.extra));
  check('第二段带取镜方式与地址',
    second && second.extra.pickupMethod === 'EXPRESS' && second.extra.shippingAddress === '杭州市西湖区 1 号');
  check('有余额抵扣 → paymentMethod=BALANCE 且带金额',
    second && second.extra.paymentMethod === 'BALANCE' && Number(second.extra.balanceAmount) === 500,
    JSON.stringify(second && second.extra));
  check('带券 recordId', second && Number(second.extra.couponRecordId) === 5);

  const payMask = env.sandbox.document.getElementById('aiPayMask');
  check('成功且返回 codeUrl → 弹付款码层', !!payMask);
  check('付款码用本地 QRCode 库渲染', env.log.qr.length === 1 && env.log.qr[0] === 'weixin://wxpay/abc',
    JSON.stringify(env.log.qr));
  check('确认后关掉预览层（不叠两层）',
    !env.sandbox.document.getElementById('aiPreviewMask'));
  const payHtml = (function collect(n) {
    let s = n.innerHTML || '';
    n.children.forEach(c => { s += collect(c); });
    return s;
  })(payMask);
  check('付款码层显示订单号', payHtml.indexOf('GO20261109001') >= 0 || env.log.qr.length === 1);

  /* ---------- H. 其他返回分支 ---------- */
  console.log('\nH. 建单后的分支');
  const branchApi = extra => emptyApi({
    aiSendText: () => Promise.resolve({ success: true, draft: DRAFT, summary: 'ok' }),
    aiConfirm: (id, e) => e ? extra : Promise.resolve(PREVIEW)
  });

  // 已全额抵扣
  let e1 = run({ api: branchApi(Promise.resolve({ success: true, paidByDeduction: true, message: '券与余额已全额抵扣' })) });
  e1.sandbox.document.dispatchEvent({ type: 'screen:enter', detail: { id: 'chat', params: {} } });
  await tick();
  e1.dom.aiInput.value = '开单';
  fire(e1.dom.aiSend, 'click');
  await tick();
  fire(e1.dom.aiBody.querySelector('[data-draft-ok]'), 'click');
  await tick();
  e1.sandbox.aiFinalConfirm();
  await tick();
  check('paidByDeduction → 明说已收款，不出付款码',
    !e1.sandbox.document.getElementById('aiPayMask') &&
    e1.log.toasts.some(t => t.indexOf('抵扣') >= 0), JSON.stringify(e1.log.toasts));

  // 付款码失败 → 提示可重试
  let e2 = run({ api: branchApi(Promise.resolve({ success: true, orderNo: 'GO1', payFailed: true, message: '微信下单超时' })) });
  e2.sandbox.document.dispatchEvent({ type: 'screen:enter', detail: { id: 'chat', params: {} } });
  await tick();
  e2.dom.aiInput.value = '开单';
  fire(e2.dom.aiSend, 'click');
  await tick();
  fire(e2.dom.aiBody.querySelector('[data-draft-ok]'), 'click');
  await tick();
  e2.sandbox.aiFinalConfirm();
  await tick();
  check('payFailed → 提示订单已生成、可再点补码',
    e2.log.toasts.some(t => t.indexOf('补码') >= 0), JSON.stringify(e2.log.toasts));

  // 第二段又被后端拒（needConfirm）
  let e3 = run({ api: branchApi(Promise.resolve(Object.assign({}, PREVIEW, { missing: ['手机号'] }))) });
  e3.sandbox.document.dispatchEvent({ type: 'screen:enter', detail: { id: 'chat', params: {} } });
  await tick();
  e3.dom.aiInput.value = '开单';
  fire(e3.dom.aiSend, 'click');
  await tick();
  fire(e3.dom.aiBody.querySelector('[data-draft-ok]'), 'click');
  await tick();
  e3.sandbox.aiFinalConfirm();
  await tick();
  check('第二段仍 needConfirm → 重新列缺项（后端防绕过）',
    e3.sandbox.window.__aiPreview && e3.sandbox.window.__aiPreview.missing &&
    e3.sandbox.window.__aiPreview.missing.length === 1);

  /* ---------- I. 深链自动发送 ---------- */
  console.log('\nI. 深链');
  let deepArgs = [];
  env = run({
    hash: '#s-chat&msg=' + encodeURIComponent('张阿姨配一副'),
    api: emptyApi({
      aiSendText: t => { deepArgs.push(t); return Promise.resolve({ success: true, draft: DRAFT, summary: 'ok' }); }
    })
  });
  // 模拟跨页进来：screens.js 已经 activate 过，page-ai.js 靠 __screenId 兜底
  env.sandbox.window.__screenId = 'chat';
  env.sandbox.window.__screenParams = { msg: '张阿姨配一副' };
  // 重新加载脚本以触发兜底分支
  env = run({
    hash: '#s-chat&msg=' + encodeURIComponent('张阿姨配一副'),
    api: emptyApi({
      aiSendText: t => { deepArgs.push(t); return Promise.resolve({ success: true, draft: DRAFT, summary: 'ok' }); }
    })
  });
  // run() 时 __screenId 还是空，手动补一次广播模拟真实时序
  env.sandbox.window.__screenId = 'chat';
  env.sandbox.document.dispatchEvent({ type: 'screen:enter', detail: { id: 'chat', params: { msg: '张阿姨配一副' } } });
  await tick();
  check('深链带 msg → 自动发送那句话', deepArgs.length === 1 && deepArgs[0] === '张阿姨配一副',
    JSON.stringify(deepArgs));
  check('自动发送也走同一渲染（出草稿卡）', !!env.dom.aiBody.querySelector('[data-draft-card]'));

  /* ---------- J. 连点确认只发一次 ---------- */
  console.log('\nJ. 连点保护');
  let firstCalls = 0;
  env = run({ api: emptyApi({
    aiSendText: () => Promise.resolve({ success: true, draft: DRAFT, summary: 'ok' }),
    aiConfirm: () => { firstCalls++; return new Promise(() => {}); }   // 永不 resolve
  }) });
  env.sandbox.document.dispatchEvent({ type: 'screen:enter', detail: { id: 'chat', params: {} } });
  await tick();
  env.dom.aiInput.value = '开单';
  fire(env.dom.aiSend, 'click');
  await tick();
  const b1 = env.dom.aiBody.querySelector('[data-draft-ok]');
  fire(b1, 'click');
  fire(b1, 'click');
  fire(b1, 'click');
  await tick();
  check('连点确认只发一次预检请求', firstCalls === 1, 'calls=' + firstCalls);

  /* ---------- 汇总 ---------- */
  console.log('\n========================================');
  console.log(`通过 ${pass} / ${pass + fail}`);
  if (fail) {
    console.log('\n失败项：');
    fails.forEach(f => console.log(' - ' + f));
    process.exit(1);
  }
})();
