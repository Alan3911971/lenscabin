// 路由壳执行测试：在 node vm 里桩掉 DOM/location/history，直接跑 split/screens.js。
// 用法：node _tools/test_split_router.js   （exit 1 = 有失败）
const fs = require('fs');
const vm = require('vm');
const path = require('path');

const SPLIT = path.join(__dirname, '..', '_app_v2', 'split');
const nav = JSON.parse(fs.readFileSync(path.join(__dirname, '..', '_app_v2', '_nav_map.json'), 'utf8'));

function parsePage(file) {
  const html = fs.readFileSync(path.join(SPLIT, file), 'utf8');
  const ids = [...html.matchAll(/id="(s-[\w-]+)"/g)].map(m => m[1]);
  const defaultScreen = html.match(/window\.__APP_DEFAULT__ = "([\w-]+)"/);
  const tabBtns = [...html.matchAll(/<button data-go="([\w-]+)"[^>]*>/g)].map(m => m[1]);
  return { ids, default: defaultScreen && defaultScreen[1], tabBtns, hasTabbar: html.includes('id="tabbar"') };
}

function makeContext(page, hash) {
  const info = parsePage(page);
  const els = {};
  info.ids.forEach(id => {
    els[id] = {
      id, _on: false,
      classList: {
        add(c) { if (c === 'on') els[id]._on = true; },
        remove(c) { if (c === 'on') els[id]._on = false; },
        toggle() {}
      }
    };
  });
  const btns = info.tabBtns.map(go => ({
    _go: go, _on: false,
    getAttribute(k) { return k === 'data-go' ? this._go : null; },
    classList: { toggle(_, on) { this._on = on; }, add() {}, remove() {} }
  }));
  const log = { push: [], hrefs: [], backs: 0 };
  const window = {
    __APP_DEFAULT__: info.default,
    __screenParams: null, __screenId: null,
    addEventListener(ev, fn) { if (ev === 'popstate') ctx._popstate = fn; },
    scrollTo() {}
  };
  const location = {
    pathname: '/' + page,
    hash: hash || '',
    get href() { return this._href || ('/' + page + (this.hash || '')); },
    set href(v) { this._href = v; log.hrefs.push(v); }
  };
  const history = {
    pushState(a, b, h) { log.push.push(h); location.hash = h.slice(h.indexOf('#')); },
    back() { log.backs++; }
  };
  const document = {
    getElementById(id) { return els[id] || null; },
    querySelectorAll(sel) { return sel === '#tabbar button' ? btns : []; },
    addEventListener() {}
  };
  const ctx = { window, location, history, document, console, els, btns, log, _popstate: null };
  return ctx;
}

function loadRouter(ctx) {
  const js = fs.readFileSync(path.join(SPLIT, 'screens.js'), 'utf8');
  vm.runInNewContext(js, ctx, { filename: 'screens.js' });
}

function click(ctx, attrs) {
  const el = {
    getAttribute(k) { return attrs[k] !== undefined ? attrs[k] : null; }
  };
  const ev = { target: { closest(sel) { return sel === '[data-go]' ? el : null; } }, preventDefault() {} };
  ctx.document.addEventListener = (type, fn) => { if (type === 'click') ctx._click = fn; };
  // screens.js 在加载时已把 listener 挂到 document —— 重新挂一次拿引用
  loadRouter.attach && loadRouter.attach(ctx);
  ctx._click(ev);
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ok  ' + name); }
  else { fail++; console.log('  FAIL ' + name + (detail ? ' :: ' + detail : '')); }
}

// ---- 用例 ----
// 1. home 无 hash → 默认屏 s-home on
{
  const ctx = makeContext('home.html', '');
  // 先把 click listener 捕获：造一个能记录 addEventListener 的 document
  const listeners = {};
  ctx.document.addEventListener = (t, fn) => { listeners[t] = fn; };
  loadRouter(ctx);
  check('home 默认屏 = s-home', ctx.els['s-home'] && ctx.els['s-home']._on === true);
  check('home 无 hash 不 pushState', ctx.log.push.length === 0);
  // 2. 同页跳转：home → members
  listeners.click({ target: { closest: s => s === '[data-go]' ? { getAttribute: k => k === 'data-go' ? 'members' : null } : null }, preventDefault() {} });
  check('home→members 同页切换 on', ctx.els['s-members'] && ctx.els['s-members']._on === true);
  check('home→members 走 pushState', ctx.log.push.length === 1 && ctx.log.push[0] === '#s-members');
  check('home→members 不换页', ctx.log.hrefs.length === 0);
}

// 3. 跨页带参：home → orders data-seg=process
{
  const ctx = makeContext('home.html', '');
  const listeners = {};
  ctx.document.addEventListener = (t, fn) => { listeners[t] = fn; };
  loadRouter(ctx);
  listeners.click({ target: { closest: s => s === '[data-go]' ? { getAttribute: k => ({ 'data-go': 'orders', 'data-seg': 'process' })[k] || null } : null }, preventDefault() {} });
  check('home→orders(seg) 跨页跳转', ctx.log.hrefs[0] === 'orders.html#s-orders&seg=process', ctx.log.hrefs[0]);
}

// 4. biz → ai 页 chat
{
  const ctx = makeContext('biz.html', '');
  const listeners = {};
  ctx.document.addEventListener = (t, fn) => { listeners[t] = fn; };
  loadRouter(ctx);
  listeners.click({ target: { closest: s => s === '[data-go]' ? { getAttribute: k => k === 'data-go' ? 'chat' : null } : null }, preventDefault() {} });
  check('biz→chat 跨页到 ai.html', ctx.log.hrefs[0] === 'ai.html#s-chat', ctx.log.hrefs[0]);
}

// 5. ai.html 默认屏 = aipick
{
  const ctx = makeContext('ai.html', '');
  ctx.document.addEventListener = () => {};
  loadRouter(ctx);
  check('ai 默认屏 = s-aipick', ctx.els['s-aipick'] && ctx.els['s-aipick']._on === true);
}

// 6. 深链恢复：orders.html#s-detail
{
  const ctx = makeContext('orders.html', '#s-detail');
  ctx.document.addEventListener = () => {};
  loadRouter(ctx);
  check('orders 深链 s-detail on', ctx.els['s-detail'] && ctx.els['s-detail']._on === true);
}

// 7. C 端：cact → corder（一屏一页）
{
  const ctx = makeContext('cact.html', '');
  const listeners = {};
  ctx.document.addEventListener = (t, fn) => { listeners[t] = fn; };
  loadRouter(ctx);
  listeners.click({ target: { closest: s => s === '[data-go]' ? { getAttribute: k => k === 'data-go' ? 'corder' : null } : null }, preventDefault() {} });
  check('cact→corder 一屏一页', ctx.log.hrefs[0] === 'corder.html#s-corder', ctx.log.hrefs[0]);
}

// 8. 返回按钮 data-back → history.back
{
  const ctx = makeContext('biz.html', '#s-coupon');
  const listeners = {};
  ctx.document.addEventListener = (t, fn) => { listeners[t] = fn; };
  loadRouter(ctx);
  listeners.click({ target: { closest: s => s === 'button[data-back]' ? {} : null }, preventDefault() {} });
  check('data-back 走 history.back', ctx.log.backs === 1);
}

// 9. popstate 恢复
{
  const ctx = makeContext('biz.html', '#s-coupon');
  ctx.document.addEventListener = () => {};
  loadRouter(ctx);
  ctx.location.hash = '#s-fin';
  ctx._popstate && ctx._popstate();
  check('popstate 恢复 s-fin', ctx.els['s-fin'] && ctx.els['s-fin']._on === true);
}

// 10. 未知屏告警不炸
{
  const ctx = makeContext('home.html', '');
  const listeners = {};
  const warns = [];
  const c2 = Object.assign({}, ctx, { console: { warn: m => warns.push(m), log() {} } });
  c2.document.addEventListener = (t, fn) => { listeners[t] = fn; };
  loadRouter(c2);
  listeners.click({ target: { closest: s => s === '[data-go]' ? { getAttribute: k => k === 'data-go' ? 'no-such-screen' : null } : null }, preventDefault() {} });
  check('未知屏只告警不跳转', warns.length === 1 && c2.log.hrefs.length === 0);
}

console.log(`\n${pass} pass, ${fail} fail`);
process.exit(fail ? 1 : 0);
