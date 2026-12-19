// page-me.js 执行测试：node vm + 迷你 DOM（按 home.html 生成后的 s-me 真实结构搭）+ 桩 AppApi。
// 验证点：进屏才拉（home 落地不白打接口）/ 身份与角色中文化（STAFF 这种后端 switch 漏掉的值）/
//         不显示店名（/my 没有 storeName）/ 员工数取 /staff 真实值 /
//         monthSales 按「累计销售额」显示而不是「本月销售额」（后端字段口径不符）/
//         无导购档案的账号不给 0（避免把「不计」看成「零业绩」）/
//         权限三项来自 permissions 且无档案时为「—」/ 口径说明块写清没上屏的数与原因 /
//         改密弹层校验 + 调 /password + 成功后清 token 回登录 / 退出登录 / 60 秒刷新节流 / 未登录守卫。
// 用法：node _tools/test_page_me.js   （exit 1 = 有失败）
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
    focus() { this._focused = true; },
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

/* ---------- 搭 s-me 屏（与生成后的 home.html 结构一致） ---------- */
function buildPage() {
  const scr = el('div', 'screen'); scr.id = 's-me';
  const top = el('div', 'topbar'); scr.appendChild(top);
  const meTop = el('span', 'act', ''); meTop.id = 'meTop'; top.appendChild(meTop);

  const scroll = el('div', 'scroll'); scr.appendChild(scroll);

  const head = el('div', 'member-head'); scroll.appendChild(head);
  const nm = el('div', 'nm'); head.appendChild(nm);
  const meName = el('span', '', '—'); meName.id = 'meName'; nm.appendChild(meName);
  const meRole = el('span', 'merole', '—'); meRole.id = 'meRole'; nm.appendChild(meRole);
  const meMeta = el('div', 'mt', ''); meMeta.id = 'meMeta'; head.appendChild(meMeta);

  const g1 = el('div', 'grp'); scroll.appendChild(g1);
  const mePerfTag = el('em', '', '—'); mePerfTag.id = 'mePerfTag'; g1.appendChild(mePerfTag);
  const mePerf = el('div', ''); mePerf.id = 'mePerf'; scroll.appendChild(mePerf);

  const g2 = el('div', 'grp'); scroll.appendChild(g2);
  const mePermTag = el('em', '', '—'); mePermTag.id = 'mePermTag'; g2.appendChild(mePermTag);
  const mePerm = el('div', ''); mePerm.id = 'mePerm'; scroll.appendChild(mePerm);

  const g3 = el('div', 'grp'); scroll.appendChild(g3);
  const allBtn = el('button', 'entry'); allBtn.setAttribute('data-go', 'all'); scroll.appendChild(allBtn);
  const pwdBtn = el('button', 'entry'); pwdBtn.setAttribute('data-act', 'pwd'); scroll.appendChild(pwdBtn);
  const outBtn = el('button', 'entry'); outBtn.setAttribute('data-act', 'logout'); scroll.appendChild(outBtn);
  const meNote = el('div', 'menote', ''); meNote.id = 'meNote'; scroll.appendChild(meNote);

  return { scr, meTop, meName, meRole, meMeta, mePerfTag, mePerf, mePermTag, mePerm,
           allBtn, pwdBtn, outBtn, meNote };
}

/* ---------- 桩全局 ---------- */
function makeCtx(page, opts) {
  opts = opts || {};
  const calls = { my: 0, staff: 0, pwd: [], go: [], toast: [], confirm: [] };
  const docHandlers = {};   // type -> [fn]
  const byId = {
    's-me': page.scr, meTop: page.meTop, meName: page.meName, meRole: page.meRole,
    meMeta: page.meMeta, mePerfTag: page.mePerfTag, mePerf: page.mePerf,
    mePermTag: page.mePermTag, mePerm: page.mePerm, meNote: page.meNote
  };
  let fakeNow = 1700000000000;

  // 弹层里的输入框：按生成后的 id 预置（页面脚本只读 .value，不自己造节点）
  const meOld = el('input'); meOld.id = 'meOld';
  const meNew = el('input'); meNew.id = 'meNew';
  const meNew2 = el('input'); meNew2.id = 'meNew2';
  byId.meOld = meOld; byId.meNew = meNew; byId.meNew2 = meNew2;
  const saveBtn = el('button', 'btn', '保存'); saveBtn.setAttribute('data-me', 'pwd-save');

  const defaultMy = () => ({
    success: true,
    profile: { staffId: 3, realName: '导购小王', role: 'GUIDE', storeId: 1, guideProfileId: 1 },
    permissions: { canChangePrice: true, canOperateDevice: false, canViewInventory: true },
    performance: { monthOrders: 0, monthSales: 2375.00, totalOrders: 11,
                   avgTicket: 215.91, tryonCount: 0, tryonConversion: null }
  });
  const defaultStaff = () => ({
    success: true,
    list: [
      { id: 1, username: 'sjdz', realName: '店长张', role: 'MANAGER', status: 'ACTIVE' },
      { id: 2, username: 'store_admin', realName: '门店管理员', role: 'STORE_ADMIN', status: 'ACTIVE' },
      { id: 3, username: 'guide01', realName: '导购小王', role: 'GUIDE', status: 'ACTIVE' },
      { id: 4, username: 'li', realName: '李导购', role: 'STAFF', status: 'ACTIVE' },
      { id: 5, username: 'optician_zhang', realName: '张验光', role: 'OPTICIAN', status: 'ACTIVE' },
      { id: 6, username: 'manager_wang', realName: '王店长', role: 'MANAGER', status: 'ACTIVE' }
    ]
  });

  function resp(obj) {
    return {
      then(fn) { const r = fn(obj); return { catch() { return r; } }; },
      catch() {}
    };
  }

  const AppApi = {
    my: () => {
      calls.my++;
      if (opts.myFail) return resp({ success: false, message: '未登录或门店信息缺失' });
      return resp(opts.my || defaultMy());
    },
    staff: () => {
      calls.staff++;
      if (opts.staffFail) return resp({ success: false, message: 'x' });
      return resp(opts.staff || defaultStaff());
    },
    changePassword: body => {
      calls.pwd.push(body);
      if (opts.pwdFail) return resp({ success: false, message: '当前密码不正确' });
      return resp({ success: true, message: '密码已修改' });
    }
  };

  const doc = {
    getElementById: id => byId[id] || null,
    querySelector: sel => (sel === '[data-me="pwd-save"]' ? saveBtn : null),
    querySelectorAll: () => [],
    createElement: t => el(t),
    addEventListener: (t, fn) => { (docHandlers[t] = docHandlers[t] || []).push(fn); },
    body: (() => { const b = el('body'); b.appendChild = function (c) {
      this.children.push(c); c.parentNode = this;
      if (c.id) byId[c.id] = c;      // 弹层 #meMask 注册进去，重复打开才能被拦住
      return c;
    }; return b; })()
  };

  const ctx = {
    window: { __screenId: 'home', __screenParams: {} },
    AppFmt: {
      esc: s => String(s === null || s === undefined ? '' : s).replace(/[&<>"']/g,
        c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c])),
      money: v => (v === null || v === undefined || v === '') ? null : '¥' + Number(v).toFixed(2),
      dash: v => (v === null || v === undefined || v === '') ? '—' : v
    },
    AppApi,
    AppToken: {
      get: () => (opts.loggedOut ? null : 'tok'),
      clear: () => { calls.cleared = (calls.cleared || 0) + 1; }
    },
    AppGo: u => { calls.go.push(String(u)); },
    AppToast: m => { calls.toast.push(String(m)); },
    location: { pathname: '/home.html', hash: '', search: '', href: '' },
    document: doc,
    Date: { now: () => fakeNow },
    // 改密成功后是 setTimeout(900) 再跳登录；测试里立即执行，便于断言
    setTimeout: fn => { fn(); return 0; },
    console
  };
  ctx._advance = ms => { fakeNow += ms; };
  ctx._byId = byId;
  ctx._docClick = target => {
    const ev = { target, preventDefault() {} };
    ev.closest = s => target.closest(s);
    (docHandlers.click || []).forEach(fn => fn(ev));
  };
  ctx._screenEnter = id => {
    const ev = { detail: { id: id, params: {} } };
    (docHandlers['screen:enter'] || []).forEach(fn => fn(ev));
  };
  /* 退出登录 2026-11-12 已从原生 confirm 改成站内弹层 AppConfirm（返回 Promise<boolean>）。
     这里把 then 做成同步执行，测试才能保持同步断言；window.confirm 一并保留，
     用于兜住「AppConfirm 缺失」的旧壳分支。 */
  ctx._setConfirm = v => {
    calls.confirm.push(v);
    ctx.window.confirm = () => v;
    ctx.window.AppConfirm = () => ({ then: fn => { fn(v); } });
  };
  return { ctx, calls };
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ok  ' + name); }
  else { fail++; console.log('  FAIL ' + name + (detail ? ' :: ' + detail : '')); }
}
function run(ctx) {
  const js = fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split-src', 'page-me.js'), 'utf8');
  vm.runInNewContext(js, ctx, { filename: 'page-me.js' });
}

/* ================= 用例 ================= */
console.log('== 场景 A：未登录守卫 / 进屏才拉 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { loggedOut: true });
  run(ctx);
  check('未登录跳登录页并带 ret=home.html',
    calls.go.length === 1 && calls.go[0].indexOf('login.html?ret=') === 0, JSON.stringify(calls.go));
}
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page);
  run(ctx);
  check('首页落地（s-me 未激活）不发请求', calls.my === 0 && calls.staff === 0,
    JSON.stringify([calls.my, calls.staff]));

  ctx._screenEnter('me');
  check('进 s-me 拉一次 /my', calls.my === 1, String(calls.my));
  check('同时拉一次 /staff（员工数）', calls.staff === 1, String(calls.staff));

  ctx._screenEnter('me');
  check('60 秒内重复进屏不重拉（节流）', calls.my === 1 && calls.staff === 1,
    JSON.stringify([calls.my, calls.staff]));

  ctx._advance(61 * 1000);
  ctx._screenEnter('me');
  check('超过 60 秒再进屏会重拉', calls.my === 2 && calls.staff === 2,
    JSON.stringify([calls.my, calls.staff]));
}

console.log('== 场景 B：身份卡（真名 + 角色中文化，不显示店名）==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx); ctx._screenEnter('me');
  check('姓名来自 /my profile.realName', page.meName.textContent === '导购小王', page.meName.textContent);
  check('角色 GUIDE → 导购', page.meRole.textContent === '导购', page.meRole.textContent);

  const html = page.scr.innerHTML + page.meMeta.innerHTML;
  check('整屏不出现写死店名「南京西路店」（/my 无 storeName）', !html.includes('南京西路店'));
  check('员工数来自 /staff：6 人在册', page.meMeta.innerHTML.includes('<b>6</b>在册员工'), page.meMeta.innerHTML);
  check('角色数去重：5 种', page.meMeta.innerHTML.includes('<b>5</b>种角色'), page.meMeta.innerHTML);
  check('topbar 显示 6 人', page.meTop.textContent === '6 人', page.meTop.textContent);
}
{
  const page = buildPage();
  const my = {
    success: true,
    profile: { staffId: 2, realName: '门店管理员', role: 'STORE_ADMIN', storeId: 1, guideProfileId: null },
    permissions: { canChangePrice: false, canOperateDevice: false, canViewInventory: false },
    performance: {}
  };
  const { ctx } = makeCtx(page, { my });
  run(ctx); ctx._screenEnter('me');
  check('STORE_ADMIN → 门店管理员（后端 zhRole 有这一支）', page.meRole.textContent === '门店管理员', page.meRole.textContent);
}

console.log('== 场景 C：STAFF 角色不能吐英文码（后端 zhRole 的 switch 漏了这一支）==');
{
  const page = buildPage();
  const my = {
    success: true,
    profile: { staffId: 4, realName: '李导购', role: 'STAFF', storeId: 1, guideProfileId: 2 },
    permissions: { canChangePrice: true, canOperateDevice: true, canViewInventory: true },
    performance: { monthOrders: 2, monthSales: 500, totalOrders: 10, avgTicket: 50, tryonCount: 3, tryonConversion: 333.3 }
  };
  const { ctx } = makeCtx(page, { my });
  run(ctx); ctx._screenEnter('me');
  check('STAFF → 店员', page.meRole.textContent === '店员', page.meRole.textContent);
}

console.log('== 场景 D：业绩（monthSales 口径不符 → 按「累计销售额」显示）==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx); ctx._screenEnter('me');
  const h = page.mePerf.innerHTML;
  check('本月单数 0 单', h.includes('<b>0 <i>单</i></b>') && h.includes('本月单数'), h);
  check('累计单数 11 单', h.includes('<b>11 <i>单</i></b>') && h.includes('累计单数'), h);
  check('累计销售额 ¥2375.00（不是「本月销售额」）',
    h.includes('¥2375.00') && h.includes('累计销售额') && !h.includes('本月销售额'), h);
  check('累计客单价 ¥215.91', h.includes('¥215.91') && h.includes('累计客单价'), h);
  check('业绩标题标注导购档案号', page.mePerfTag.textContent === '导购档案 #1', page.mePerfTag.textContent);
  check('本月单数与累计额同时出现不算矛盾（本月 0 单 + 累计 2375 是生产真实数据）',
    h.includes('0 <i>单</i>') && h.includes('2375.00'));
}
{
  // 老数据/无档案：不能给 0
  const page = buildPage();
  const my = {
    success: true,
    profile: { staffId: 1, realName: '店长张', role: 'MANAGER', storeId: 1, guideProfileId: null },
    permissions: { canChangePrice: false, canOperateDevice: false, canViewInventory: false },
    performance: { monthOrders: 0, monthSales: 0, totalOrders: 0, avgTicket: null, tryonCount: 0, tryonConversion: null }
  };
  const { ctx } = makeCtx(page, { my });
  run(ctx); ctx._screenEnter('me');
  const h = page.mePerf.innerHTML;
  check('无导购档案 → 不出数字格（不给 0）', !h.includes('megrid'), h);
  check('说明「没有绑定导购档案」', h.includes('没有绑定导购档案'), h);
  check('明确写「不是本月 0 单」', h.includes('不是「本月 0 单」'), h);
  check('标题标注「不计个人」', page.mePerfTag.textContent === '不计个人', page.mePerfTag.textContent);
}

console.log('== 场景 E：权限三项来自 /my permissions ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx); ctx._screenEnter('me');
  const h = page.mePerm.innerHTML;
  check('改价 = 可', h.includes('改价') && h.includes('>可<'), h);
  check('操作设备 = 不可', h.includes('操作设备') && h.includes('>不可<'), h);
  check('查看库存 = 可', h.includes('查看库存'), h);
  check('标题标注「来自导购档案」', page.mePermTag.textContent === '来自导购档案', page.mePermTag.textContent);
}
{
  const page = buildPage();
  const my = {
    success: true,
    profile: { staffId: 1, realName: '店长张', role: 'MANAGER', storeId: 1, guideProfileId: null },
    permissions: { canChangePrice: false, canOperateDevice: false, canViewInventory: false },
    performance: {}
  };
  const { ctx } = makeCtx(page, { my });
  run(ctx); ctx._screenEnter('me');
  check('无档案时三项都是「—」而不是「不可」', page.mePerm.innerHTML.split('>—<').length - 1 === 3,
    page.mePerm.innerHTML);
  check('标题标注「未绑定档案」', page.mePermTag.textContent === '未绑定档案', page.mePermTag.textContent);
}

console.log('== 场景 F：口径说明块（改成商家话，且不得外泄内部字段）==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx); ctx._screenEnter('me');
  const h = page.meNote.innerHTML;
  check('说明业绩按导购档案归属、未绑定不计个人业绩',
    h.includes('导购档案') && h.includes('不计个人业绩'), h);
  check('说明档案由店长在电脑端绑定', h.includes('电脑端'), h);
  check('说明本人名下试戴记录条数', h.includes('试戴记录'), h);
  check('说明角色/档案改过要退出重进',
    h.includes('退出重进'), h);
  /* 反向断言：2026-11-15 真机走查发现这段原来直接把表名/字段名/生产实测数字
     印在店员端，改文案时不许再带回来。 */
  check('不得出现内部表名/字段名/token 等开发口径',
    !h.includes('lc_spectacle_order') && !h.includes('monthSales') &&
    !h.includes('token') && !h.includes('sid/storeId'), h);
}

console.log('== 场景 G：修改密码弹层 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page);
  run(ctx); ctx._screenEnter('me');

  // 点「修改密码」
  const inner = el('b', ''); inner.parentNode = page.pwdBtn;
  ctx._docClick(page.pwdBtn);
  const mask = ctx._byId.meMask;
  check('点修改密码弹出弹层', !!mask, 'mask=' + mask);
  check('弹层含三个密码输入框 id',
    mask && mask.innerHTML.includes('id="meOld"') && mask.innerHTML.includes('id="meNew"')
    && mask.innerHTML.includes('id="meNew2"'), mask && mask.innerHTML.slice(0, 200));
  check('弹层含取消/保存两个按钮',
    mask && mask.innerHTML.includes('data-me="pwd-cancel"') && mask.innerHTML.includes('data-me="pwd-save"'));

  // 空当前密码
  const save = el('button'); save.setAttribute('data-me', 'pwd-save');
  save.parentNode = mask;
  ctx._docClick(save);
  check('空当前密码 → 提示且不调接口', calls.pwd.length === 0 && calls.toast.join().includes('当前密码'),
    JSON.stringify(calls));

  // 新密码不足 6 位
  ctx._byId.meOld.value = 'old123';
  ctx._byId.meNew.value = '12345';
  ctx._byId.meNew2.value = '12345';
  ctx._docClick(save);
  check('新密码 5 位 → 拒绝（与后端 6 位规则一致）',
    calls.pwd.length === 0 && calls.toast.join().includes('至少 6 位'), JSON.stringify(calls.toast));

  // 两次不一致
  ctx._byId.meNew.value = 'newpass1';
  ctx._byId.meNew2.value = 'newpass2';
  ctx._docClick(save);
  check('两次不一致 → 拒绝', calls.pwd.length === 0 && calls.toast.join().includes('不一致'),
    JSON.stringify(calls.toast));

  // 新旧相同
  ctx._byId.meNew.value = 'old123';
  ctx._byId.meNew2.value = 'old123';
  ctx._docClick(save);
  check('新旧相同 → 拒绝', calls.pwd.length === 0 && calls.toast.join().includes('相同'),
    JSON.stringify(calls.toast));

  // 正常提交
  ctx._byId.meNew.value = 'newpass1';
  ctx._byId.meNew2.value = 'newpass1';
  ctx._docClick(save);
  check('参数按后端字段名传：oldPassword/newPassword/confirmPassword',
    calls.pwd.length === 1 && calls.pwd[0].oldPassword === 'old123'
    && calls.pwd[0].newPassword === 'newpass1' && calls.pwd[0].confirmPassword === 'newpass1',
    JSON.stringify(calls.pwd));
  check('成功后清 token 并回登录页',
    calls.cleared === 1 && calls.go.indexOf('login.html') >= 0, JSON.stringify(calls));
  check('成功后弹层关闭', !ctx._byId.meMask || ctx._byId.meMask.parentNode === null,
    String(ctx._byId.meMask && ctx._byId.meMask.parentNode));
}
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { pwdFail: true });
  run(ctx); ctx._screenEnter('me');
  ctx._docClick(page.pwdBtn);
  ctx._byId.meOld.value = 'old123';
  ctx._byId.meNew.value = 'newpass1';
  ctx._byId.meNew2.value = 'newpass1';
  const save = el('button'); save.setAttribute('data-me', 'pwd-save'); save.parentNode = ctx._byId.meMask;
  ctx._docClick(save);
  check('后端拒绝（当前密码不正确）→ 原样透出 message 且不清 token',
    calls.toast.join().includes('当前密码不正确') && !calls.cleared, JSON.stringify(calls));
}

console.log('== 场景 H：退出登录 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page);
  run(ctx); ctx._screenEnter('me');
  ctx._setConfirm(false);
  ctx._docClick(page.outBtn);
  check('confirm 取消 → 不清 token 不跳转', !calls.cleared && calls.go.length === 0, JSON.stringify(calls));

  ctx._setConfirm(true);
  ctx._docClick(page.outBtn);
  check('confirm 确认 → 清 token 并回 login.html',
    calls.cleared === 1 && calls.go.join().includes('login.html'), JSON.stringify(calls));
}

console.log('== 场景 I：切走屏要收弹层 / 接口失败不崩 ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx); ctx._screenEnter('me');
  ctx._docClick(page.pwdBtn);
  check('弹层已打开', !!ctx._byId.meMask);
  ctx._screenEnter('home');
  check('切到别的屏 → 弹层被移除', !ctx._byId.meMask || !ctx._byId.meMask.parentNode,
    String(ctx._byId.meMask && ctx._byId.meMask.parentNode));
}
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { myFail: true, staffFail: true });
  run(ctx); ctx._screenEnter('me');
  check('/my 失败 → toast 提示', calls.toast.join().includes('未登录或门店信息缺失'), JSON.stringify(calls.toast));
  check('/staff 失败 → 员工数显示「—」而不是 0',
    page.meMeta.innerHTML.includes('<b>—</b>在册员工'), page.meMeta.innerHTML);
  check('/my 失败不清空已有身份（保持「—」）', page.meName.textContent === '—', page.meName.textContent);
}

console.log('\n===== 结果：' + pass + ' 通过 / ' + fail + ' 失败 =====');
if (fail > 0) process.exit(1);
