// page-staff.js 执行测试：node vm + 迷你 DOM（按生成后的 home.html s-staff 真实结构搭）+ 桩 AppApi。
// 验证点：未登录守卫 / 进屏才拉 + 60 秒节流 + 失败后立刻重试 /
//         员工列表用真字段（姓名 / 打码手机 / 登录名 / 角色 / 停用）/
//         导购店员未绑导购档案给提示（业绩不计的原因）/ 前端搜索（接口无 keyword）/
//         角色 tab 人数由名单汇总（不是写死）/ 权限细则不上屏 / 拉取失败不显示「0 人」/
//         删除的两个 tab（设备、运维授权）真的不在生成结果里 / 无「新增员工」按钮 /
//         角色中文映射与 page-me.js 一致（防两处漂移）。
// 用法：node _tools/test_page_staff.js   （exit 1 = 有失败）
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
    /* 支持 '#id' / 'tag' / '.cls' / '[attr]' / 'tag[attr]' / '#id tag[attr]' 这类后代选择器
       （page-staff.js 用了 '#sfTab button[data-sft]' 与 '#s-staff [data-act]'） */
    closest(sel) {
      const tokens = String(sel).trim().split(/\s+/).filter(Boolean);
      const parse = t => {
        const m = /^([a-z]+)?(?:#([\w-]+))?(\.[\w-]+)?(?:\[([\w-]+)(?:="([^"]*)")?\])?$/.exec(t);
        if (!m) return null;
        return { tag: m[1], id: m[2], cls: m[3] && m[3].slice(1), attr: m[4],
                 val: m[5] === undefined ? undefined : m[5] };
      };
      const match = (node, spec) => {
        if (!node || !spec) return false;
        if (spec.tag && node.tag !== spec.tag) return false;
        if (spec.id && node.id !== spec.id) return false;
        if (spec.cls && !node.cls.includes(spec.cls)) return false;
        if (spec.attr) {
          const has = node.attrs[spec.attr] !== undefined;
          if (!has) return false;
          if (spec.val !== undefined && node.attrs[spec.attr] !== spec.val) return false;
        }
        return true;
      };
      let node = e;
      const last = parse(tokens[tokens.length - 1]);
      while (node) {
        if (match(node, last)) {
          /* 前面的 token 依次往上找祖先（顺序敏感：最左的 token 必须在最外层） */
          let ok = true, cur = node, idx = tokens.length - 2;
          for (; idx >= 0; idx--) {
            const spec = parse(tokens[idx]);
            cur = cur.parentNode;
            let found = false;
            while (cur) { if (match(cur, spec)) { found = true; break; } cur = cur.parentNode; }
            if (!found) { ok = false; break; }
          }
          if (ok) return node;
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

/* ---------- 搭 s-staff 屏（与生成后 home.html 结构一致） ---------- */
function buildPage() {
  const scr = el('div', 'screen'); scr.id = 's-staff';
  const top = el('div', 'topbar'); scr.appendChild(top);
  const sfCnt = el('span', 'act', ''); sfCnt.id = 'sfCnt'; top.appendChild(sfCnt);

  const scroll = el('div', 'scroll'); scr.appendChild(scroll);
  const seg = el('div', 'segbar'); seg.id = 'sfTab'; scroll.appendChild(seg);
  const bStaff = el('button', 'on', '员工'); bStaff.setAttribute('data-sft', 'staff'); seg.appendChild(bStaff);
  const bRole = el('button', '', '角色'); bRole.setAttribute('data-sft', 'role'); seg.appendChild(bRole);

  const sfBar = el('div', 'fbar'); sfBar.id = 'sfBar'; scroll.appendChild(sfBar);
  const sfQ = el('input'); sfQ.id = 'sfQ'; sfQ.value = ''; sfBar.appendChild(sfQ);

  const sfPane = el('div', ''); sfPane.id = 'sfPane'; scroll.appendChild(sfPane);

  /* 重试按钮：真实 DOM 里由 staffHtml 的 innerHTML 生成，测试里单独挂一个真实节点，
     这样能走 closest('#s-staff [data-act]') 这条真实判定路径 */
  const reload = el('button', 'btn sm', '重新拉取');
  reload.setAttribute('data-act', 'sf-reload');
  scr.appendChild(reload);

  return { scr, sfCnt, seg, sfBar, sfQ, sfPane, reload, bStaff, bRole };
}

/* ---------- 桩：与生产 store 1 的 6 条记录同形（含 null / 空串 / 停用） ---------- */
const defaultStaff = () => ({
  success: true,
  list: [
    { id: 1, username: 'sjdz', realName: '店长张', role: 'MANAGER', phone: null,
      status: 'ACTIVE', guideProfileId: null },
    { id: 2, username: 'store_admin', realName: '门店管理员', role: 'STORE_ADMIN',
      phone: '13800001111', status: 'ACTIVE', guideProfileId: null },
    { id: 3, username: 'guide01', realName: '导购小王', role: 'GUIDE', phone: '13800000001',
      status: 'ACTIVE', guideProfileId: 1 },
    { id: 4, username: 'li', realName: '李导购', role: 'STAFF', phone: '',
      status: 'ACTIVE', guideProfileId: null },
    { id: 5, username: 'optician_zhang', realName: '张验光', role: 'OPTICIAN',
      phone: '15100151001', status: 'ACTIVE', guideProfileId: null },
    { id: 6, username: 'manager_wang', realName: '王店长', role: 'MANAGER',
      phone: '15200152001', status: 'DISABLED', guideProfileId: null }
  ]
});

function makeCtx(page, opts) {
  opts = opts || {};
  const calls = { staff: 0, go: [], toast: [] };
  const docHandlers = {};
  const byId = {
    's-staff': page.scr, sfCnt: page.sfCnt, sfTab: page.seg, sfBar: page.sfBar,
    sfQ: page.sfQ, sfPane: page.sfPane
  };
  const tabButtons = [page.bStaff, page.bRole];
  let fakeNow = 1700000000000;

  function resp(obj) {
    return {
      then(fn) { const r = fn(obj); return { catch() { return r; } }; },
      catch() {}
    };
  }

  const AppApi = {
    staff: () => {
      calls.staff++;
      /* failFirst：第一次失败、之后成功 —— 用来测「失败后重试能恢复」 */
      if (opts.staffFail || (opts.failFirst && calls.staff === 1)) {
        return resp({ success: false, message: '未登录或门店信息缺失' });
      }
      return resp(opts.staff || defaultStaff());
    }
  };

  const doc = {
    getElementById: id => byId[id] || null,
    querySelector: () => null,
    querySelectorAll: sel => (sel === '#sfTab button[data-sft]' ? tabButtons : []),
    createElement: t => el(t),
    addEventListener: (t, fn) => { (docHandlers[t] = docHandlers[t] || []).push(fn); },
    body: el('body')
  };

  const ctx = {
    window: { __screenId: 'home', __screenParams: {} },
    AppFmt: {
      esc: s => String(s === null || s === undefined ? '' : s).replace(/[&<>"']/g,
        c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]))
    },
    AppApi,
    AppToken: { get: () => (opts.loggedOut ? null : 'tok') },
    AppGo: u => { calls.go.push(String(u)); },
    AppToast: m => { calls.toast.push(String(m)); },
    location: { pathname: '/home.html', hash: '#s-staff', search: '', href: '' },
    document: doc,
    Date: { now: () => fakeNow },
    console
  };
  ctx._advance = ms => { fakeNow += ms; };
  ctx._byId = byId;
  ctx._docClick = target => {
    const ev = { target, preventDefault() {} };
    (docHandlers.click || []).forEach(fn => fn(ev));
  };
  ctx._docInput = target => {
    const ev = { target };
    (docHandlers.input || []).forEach(fn => fn(ev));
  };
  ctx._screenEnter = (id, params) => {
    const ev = { detail: { id: id, params: params || {} } };
    (docHandlers['screen:enter'] || []).forEach(fn => fn(ev));
  };
  return { ctx, calls };
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ok  ' + name); }
  else { fail++; console.log('  FAIL ' + name + (detail ? ' :: ' + detail : '')); }
}
function run(ctx) {
  const js = fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split-src', 'page-staff.js'), 'utf8');
  vm.runInNewContext(js, ctx, { filename: 'page-staff.js' });
}

/* ================= 用例 ================= */
console.log('== 场景 A：未登录守卫 / 进屏才拉 / 节流 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { loggedOut: true });
  run(ctx);
  check('未登录跳登录页并带 ret=home.html#s-staff',
    calls.go.length === 1 && calls.go[0].indexOf('login.html?ret=') === 0, JSON.stringify(calls.go));
}
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page);
  run(ctx);
  check('首页落地（s-staff 未激活）不发请求', calls.staff === 0, String(calls.staff));

  ctx._screenEnter('staff');
  check('进 s-staff 拉一次 /staff', calls.staff === 1, String(calls.staff));

  ctx._screenEnter('staff');
  check('60 秒内重复进屏不重拉（节流）', calls.staff === 1, String(calls.staff));

  ctx._advance(61 * 1000);
  ctx._screenEnter('staff');
  check('超过 60 秒再进屏会重拉', calls.staff === 2, String(calls.staff));
}

console.log('== 场景 B：员工列表用真字段 ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx);
  ctx._screenEnter('staff');
  const h = page.sfPane.innerHTML;

  check('顶栏计数 = 在职/总数（5/6，含一个 DISABLED）', page.sfCnt.textContent === '5/6',
    page.sfCnt.textContent);
  check('6 个员工行都渲染', (h.match(/class="item-row"/g) || []).length === 6,
    String((h.match(/class="item-row"/g) || []).length));
  check('显示真名', h.includes('店长张') && h.includes('导购小王'));
  check('手机号打码（13800001111 → 138****1111）', h.includes('138****1111'), '未见打码手机');
  check('手机号为 null 显示「未填手机」', h.includes('未填手机'));
  check('显示登录名（店长要知道对方用哪个账号登）', h.includes('登录名 sjdz'));
  check('MANAGER 打 seal 色「店长」标签', h.includes('<span class="tag seal"><i></i>店长</span>'),
    h.slice(0, 200));
  check('STORE_ADMIN 不落英文码', h.includes('门店管理员') && !h.includes('>STORE_ADMIN<'));
  check('DISABLED 显示「停用」标签', h.includes('停用'));
  check('只有 li（STAFF 且 gp 为空）提示未绑导购档案，已绑的 guide01 不提示',
    (h.match(/未绑导购档案/g) || []).length === 1,
    String((h.match(/未绑导购档案/g) || []).length));
  check('不放「新增员工」按钮（App 无写接口）',
    !h.includes('新增员工') && !h.includes('sf-add'));
  check('写明只读去向（电脑端）', h.includes('电脑端'));
}

console.log('== 场景 C：前端搜索（接口没有 keyword 参数）==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx);
  ctx._screenEnter('staff');

  page.sfQ.value = 'guide';
  ctx._docInput(page.sfQ);
  let h = page.sfPane.innerHTML;
  check('搜登录名命中 1 人', h.includes('导购小王') && !h.includes('店长张'),
    h.slice(0, 120));

  page.sfQ.value = '1111';
  ctx._docInput(page.sfQ);
  h = page.sfPane.innerHTML;
  check('搜手机尾号命中打码后的号码', h.includes('138****1111') && !h.includes('导购小王'),
    h.slice(0, 160));

  page.sfQ.value = 'zzz';
  ctx._docInput(page.sfQ);
  check('搜不到给空态而不是空白屏', page.sfPane.innerHTML.includes('没搜到匹配'),
    page.sfPane.innerHTML.slice(0, 120));

  page.sfQ.value = '';
  ctx._docInput(page.sfQ);
  check('清空搜索恢复全部', (page.sfPane.innerHTML.match(/class="item-row"/g) || []).length === 6);
}

console.log('== 场景 D：角色 tab 是汇总，不是写死 ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx);
  ctx._screenEnter('staff');
  ctx._docClick(page.bRole);

  const h = page.sfPane.innerHTML;
  check('切到角色 tab 后搜索框隐藏（无可搜行）', page.sfBar.hidden === true, String(page.sfBar.hidden));
  check('角色按钮高亮切过去', page.bRole.classList.contains('on') && !page.bStaff.classList.contains('on'));
  check('顶栏显示角色种数 5 种', page.sfCnt.textContent === '5 种角色', page.sfCnt.textContent);
  check('MANAGER 2 人（含停用 1）', h.includes('在职 1 / 停用 1'), h.slice(0, 300));
  check('OPTICIAN 中文化为验光师', h.includes('验光师'));
  check('不列权限细则（App 无权限接口）', !h.includes('收款/开单') && !h.includes('全权限'));
  check('说明权限在电脑端配', h.includes('电脑端') && h.includes('MerchantRoleController'));
}

console.log('== 场景 E：深链带 data-sft=role 直接进角色 tab ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page);
  run(ctx);
  ctx._screenEnter('staff', { sft: 'role' });
  check('参数 sft=role 生效', page.sfCnt.textContent === '5 种角色', page.sfCnt.textContent);
  ctx._screenEnter('staff', { sft: 'staff' });
  check('再带 sft=staff 切回员工', page.sfCnt.textContent === '5/6', page.sfCnt.textContent);
}

console.log('== 场景 F：拉取失败不冒充「0 人」，可重试 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { failFirst: true });
  run(ctx);
  ctx._screenEnter('staff');
  check('失败时顶栏是「—」不是「0/0」', page.sfCnt.textContent === '—', page.sfCnt.textContent);
  check('空态说清不是本店 0 人', page.sfPane.innerHTML.includes('不是「本店 0 人」'),
    page.sfPane.innerHTML.slice(0, 200));
  check('失败给一次 toast', calls.toast.length === 1, JSON.stringify(calls.toast));

  ctx._docClick(page.reload);
  check('点重试重新拉', calls.staff === 2, String(calls.staff));
  check('恢复后显示真名单', page.sfCnt.textContent === '5/6' && page.sfPane.innerHTML.includes('店长张'),
    page.sfCnt.textContent);
}

console.log('== 场景 G：空名单（真的一家店没员工）==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page, { staff: { success: true, list: [] } });
  run(ctx);
  ctx._screenEnter('staff');
  check('顶栏 0/0', page.sfCnt.textContent === '0/0', page.sfCnt.textContent);
  check('空态指向电脑端新增', page.sfPane.innerHTML.includes('这家店还没有员工'));
  ctx._docClick(page.bRole);
  check('角色 tab 也空态（不编角色）', page.sfPane.innerHTML.includes('这家店还没有员工'));
}

console.log('== 场景 H：生成结果（静态断言，防生成期补丁失效）==');
{
  const html = fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split', 'home.html'), 'utf8');
  const start = html.indexOf('<div class="screen" id="s-staff">');
  const next = html.indexOf('<div class="screen" id="s-sys">');
  const blk = html.slice(start, next);
  check('s-staff 屏存在', start > 0);
  check('接真数据后不再有设计稿横幅', !blk.includes('class="dgbar"'), blk.slice(0, 200));
  check('「设备」tab 已删（App 无设备接口）', !blk.includes('data-sft="device"'));
  check('「运维授权」tab 已删（lc_store_op_auth 表不存在）', !blk.includes('data-sft="opauth"'));
  check('角色 tab 名改成「角色」', blk.includes('data-sft="role">角色<') && !blk.includes('角色权限</button>'));
  check('搜索框静态存在（渲染不重建，输入不丢焦点）', blk.includes('id="sfQ"'));
  check('渲染容器 sfPane 存在', blk.includes('id="sfPane"'));
  check('说明块不再声称「设备管理都没有接口」', !blk.includes('设备管理 App / Web 后台都还没有接口'));
  check('home.html 加载 page-staff.js', html.includes('page-staff.js'));
}

console.log('== 场景 I：角色映射与 page-me.js 一致（防两处漂移）==');
{
  const read = f => fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split-src', f), 'utf8');
  const grab = src => {
    const m = /var ROLE_CN = \{([\s\S]*?)\};/.exec(src);
    if (!m) return null;
    const map = {};
    for (const p of m[1].matchAll(/(\w+)\s*:\s*'([^']*)'/g)) map[p[1]] = p[2];
    return map;
  };
  const a = grab(read('page-me.js'));
  const b = grab(read('page-staff.js'));
  check('两个文件都能解析 ROLE_CN', !!a && !!b);
  check('角色映射完全相同（改一处必须改两处）',
    JSON.stringify(a) === JSON.stringify(b), JSON.stringify({ me: a, staff: b }));
  check('STAFF 有中文（后端 zhRole 漏了这个分支）', b && b.STAFF === '店员');
}

/* ---------- 输出 ---------- */
console.log('');
if (fail) {
  console.log(`✗ ${pass} 通过，${fail} 失败`);
  process.exit(1);
}
console.log(`✓ 全部 ${pass} 条断言通过`);
