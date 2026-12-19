// page-tryon.js 执行测试：node vm + 迷你 DOM（按 home.html s-tryon 真实结构搭）+ 桩 AppApi。
// 验证点：进屏才拉数据（home 落地页不白打）/ 列表字段真实（按「次」不聚合成「人」）/
//         无 converted 就不出任何成单转化字样 / 未归属认领真调接口 / 真分页加载更多 /
//         筛选只有 unassignedOnly / 统计 tab 只放接口给得出的数（不显示跨店 members）/
//         media+face 两个 tab 因无 App 接口被隐藏 / 图片出口只放行 data:image·http·站内路径 /
//         拍照弹层带 data-go 跳开单 / 非法图片来源不渲染 / 未登录守卫。
// 用法：node _tools/test_page_tryon.js   （exit 1 = 有失败）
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
    addEventListener(t, fn) { (this._listeners[t] = this._listeners[t] || []).push(fn); },
    removeEventListener() {},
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
function dispatch(node, type, ev) {
  ev = ev || {};
  ev.target = ev.target || node;
  if (!ev.preventDefault) ev.preventDefault = () => {};
  if (!ev.closest) ev.closest = s => node.closest(s);
  (node._listeners[type] || []).forEach(fn => fn.call(node, ev));
}

/* ---------- 搭 s-tryon 屏 ---------- */
function buildPage() {
  const scr = el('div', 'screen'); scr.id = 's-tryon';
  const top = el('div', 'topbar'); scr.appendChild(top);
  const tyTitle = el('h1', '', '试戴顾客'); tyTitle.id = 'tyTitle'; top.appendChild(tyTitle);
  const tyFilterAct = el('span', 'act', '筛选'); tyFilterAct.id = 'tyFilterAct'; top.appendChild(tyFilterAct);

  const scroll = el('div', 'scroll'); scr.appendChild(scroll);
  const tyTab = el('div', 'segbar'); tyTab.id = 'tyTab'; scroll.appendChild(tyTab);
  const tabs = ['cust', 'stat', 'media', 'face'].map((k, i) => {
    const b = el('button', i === 0 ? 'on' : '');
    b.setAttribute('data-tyt', k);
    b.textContent = { cust: '顾客', stat: '记录统计', media: '屏保媒体', face: '脸型推荐' }[k];
    tyTab.appendChild(b);
    return b;
  });

  const tyPaneMain = el('div', ''); tyPaneMain.id = 'tyPaneMain'; scroll.appendChild(tyPaneMain);
  const tkbar = el('div', 'tkbar'); tyPaneMain.appendChild(tkbar);
  const tyToday = el('div', 'big', '9'); tyToday.id = 'tyToday'; tkbar.appendChild(tyToday);
  const tx = el('div', 'tx'); tkbar.appendChild(tx);
  const tySub = el('span', '', ''); tySub.id = 'tySub'; tx.appendChild(tySub);
  const grp = el('div', 'grp'); tyPaneMain.appendChild(grp);
  const tyUnN = el('em', '', '9'); tyUnN.id = 'tyUnN'; grp.appendChild(tyUnN);
  const tyList = el('div', ''); tyList.id = 'tyList'; tyPaneMain.appendChild(tyList);

  const shotOv = el('div', 'tryon-ov'); shotOv.id = 'shotOv'; shotOv.style.display = 'none';
  tyPaneMain.appendChild(shotOv);
  const shotImg = el('img'); shotImg.id = 'shotImg'; shotOv.appendChild(shotImg);
  const shotName = el('b', ''); shotName.id = 'shotName'; shotOv.appendChild(shotName);
  const shotCap = el('span', ''); shotCap.id = 'shotCap'; shotOv.appendChild(shotCap);
  const shotClose = el('button', 'btn ghost'); shotClose.setAttribute('data-shotclose', ''); shotOv.appendChild(shotClose);
  // 生成出来的 html 里这个按钮本来就没有 data-go（要 JS 动态加）
  const shotOrder = el('button', 'btn', '去开单'); shotOrder.id = 'shotOrder'; shotOv.appendChild(shotOrder);

  const tyNote = el('div', ''); tyNote.id = 'tyNote'; tyPaneMain.appendChild(tyNote);
  const tyPane = el('div', ''); tyPane.id = 'tyPane'; tyPane.hidden = true; scroll.appendChild(tyPane);

  const page = { scr, tabs, tyTitle, tyFilterAct, tyTab, tyPaneMain, tyToday, tySub, tyUnN, tyList,
                 shotOv, shotImg, shotName, shotCap, shotClose, shotOrder, tyNote, tyPane };
  return page;
}

/* ---------- 桩全局 ---------- */
function makeCtx(page, opts) {
  opts = opts || {};
  const calls = { list: [], claim: [], go: [], toast: [], gpCreate: [] };
  const pending = [];
  const docHandlers = [];
  const byId = {
    's-tryon': page.scr, tyTitle: page.tyTitle, tyFilterAct: page.tyFilterAct,
    tyPaneMain: page.tyPaneMain, tyToday: page.tyToday, tySub: page.tySub,
    tyUnN: page.tyUnN, tyList: page.tyList, shotOv: page.shotOv, shotImg: page.shotImg,
    shotName: page.shotName, shotCap: page.shotCap, shotOrder: page.shotOrder,
    tyNote: page.tyNote, tyPane: page.tyPane
  };

  const AppFmt = {
    esc: s => String(s === null || s === undefined ? '' : s).replace(/[&<>"']/g,
      c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c])),
    ago: iso => {
      if (!iso) return '—';
      const min = Math.floor((Date.now() - new Date(String(iso).replace(' ', 'T')).getTime()) / 60000);
      if (min < 60) return min + ' 分钟前';
      const h = Math.floor(min / 60);
      if (h < 24) return h + ' 小时前';
      return Math.floor(h / 24) + ' 天前';
    },
    dur: sec => {
      if (sec === null || sec === undefined) return '—';
      const s = Number(sec);
      const m = Math.floor(s / 60), r = s % 60;
      return m + '分' + (r < 10 ? '0' + r : r) + '秒';
    }
  };

  function resp(obj) {
    if (opts.manual) return { then(fn) { pending.push(fn); return { catch() {} }; }, catch() {} };
    if (opts.fail) return { then(fn) { fn({ success: false, message: opts.fail }); return { catch() {} }; }, catch() {} };
    return { then(fn) { fn(obj); return { catch() {} }; }, catch() {} };
  }

  const AppApi = {
    tryonRecords: q => {
      calls.list.push(q);
      if (opts.manual) return resp(null);
      if (opts.fail) return resp(null);
      // 数据集：每页 20 条，最后一页按剩余数量给（模拟真分页）
      const total = opts.total === undefined ? 2 : opts.total;
      const start = (q.page || 0) * 20;
      const n = Math.max(0, Math.min(20, total - start));
      const rows = [];
      const src = opts.rows || defaultRows();
      for (let i = 0; i < n; i++) {
        const base = src[(start + i) % src.length];
        rows.push(Object.assign({}, base, { id: start + i + 1 }));
      }
      return resp({ success: true, total, page: q.page || 0, size: 20, list: rows, stats: opts.stats || defaultStats() });
    },
    claimTryon: (id, guideId) => {
      calls.claim.push({ id: String(id), guideId: guideId || null });
      if (opts.claimFail) return resp({ success: false, message: '这条记录已归属其他导购，不能重复认领' });
      if (opts.noProfile && calls.claim.length === 1) return resp({ success: false, message: '你还没有导购档案，无法认领业绩' });
      return resp({ success: true, message: '已认领，业绩归到你名下' });
    },
    // 2026-11-16（P1-4）：一键建导购档案
    createGuideProfile: () => {
      calls.gpCreate.push(1);
      if (opts.gpCreateFail) return resp({ success: false, message: '建档失败：账号已停用' });
      return resp({ success: true, profileId: 42, guideType: 'MANAGER', existed: false,
        message: '导购档案已建立，现在可以认领业绩了' });
    }
  };

  const ctx = {
    window: { __screenId: 'home', __screenParams: {} },
    AppFmt, AppApi,
    AppToken: { get: () => (opts.loggedOut ? null : 'tok') },
    AppGo: u => { calls.go.push(String(u)); },
    AppToast: m => { calls.toast.push(String(m)); },
    location: { pathname: '/home.html', hash: '', search: '', href: '' },
    document: {
      getElementById: id => byId[id] || null,
      querySelectorAll: sel => (sel === '#tyTab button' ? page.tabs : []),
      createElement: t => el(t),
      addEventListener: (t, fn) => docHandlers.push(fn)
    },
    console
  };
  ctx._pending = pending;
  ctx._docHandlers = docHandlers;
  ctx._docClick = target => {
    const ev = { target, preventDefault() {} };
    ev.closest = s => target.closest(s);
    docHandlers.forEach(fn => { if (fn) fn(ev); });
  };
  ctx._screenEnter = id => {
    const ev = { detail: { id: id, params: {} } };
    docHandlers.forEach(fn => { if (fn) fn(ev); });
  };
  return { ctx, calls };
}

function defaultStats() {
  return { today: 27, week7: 182, unassigned: 9, members: 9999 };
}
function defaultRows() {
  return [
    { customerId: 3, customerName: '王女士', customerPhone: '13800000001', frameId: 11,
      frameName: 'TR90 圆框', source: 'DEVICE', deviceSn: 'A2', action: 'TRYON', durationSec: 192,
      createdAt: '2026-11-09T09:20:00', resultImage: 'data:image/png;base64,iVBORw0KGgo=', snapshotUrl: null,
      guideId: null, unassigned: true, hasImages: true, guideName: null },
    { customerId: null, customerName: null, customerPhone: null, frameId: 12,
      frameName: '板材方框', source: 'DEVICE', deviceSn: 'A3', action: 'COMPARE', durationSec: 41,
      createdAt: '2026-11-09T08:50:00', resultImage: null, snapshotUrl: '/uploads/20261109/a.jpg',
      guideId: null, unassigned: true, hasImages: true, guideName: null }
  ];
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ok  ' + name); }
  else { fail++; console.log('  FAIL ' + name + (detail ? ' :: ' + detail : '')); }
}
function run(ctx) {
  const js = fs.readFileSync(path.join(__dirname, '..', '_app_v2', 'split-src', 'page-tryon.js'), 'utf8');
  vm.runInNewContext(js, ctx, { filename: 'page-tryon.js' });
}

/* ================= 用例 ================= */
console.log('== 场景 A：home 落地不白打接口，进屏才拉 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page);
  run(ctx);
  check('首屏不是 tryon → 不发请求', calls.list.length === 0, JSON.stringify(calls.list));
  check('media / face 两个 tab 被隐藏（无 App 接口）',
    page.tabs[2].style.display === 'none' && page.tabs[3].style.display === 'none',
    JSON.stringify([page.tabs[2].style.display, page.tabs[3].style.display]));

  ctx._screenEnter('tryon');
  check('进 s-tryon 发一次 /tryon-records', calls.list.length === 1, JSON.stringify(calls.list));
  const q = calls.list[0];
  check('请求参数：page=0 / size=20 / 不带 unassignedOnly',
    q.page === 0 && q.size === 20 && q.unassignedOnly === '', JSON.stringify(q));
  check('重复进屏不重复拉（已加载过）', (ctx._screenEnter('tryon'), calls.list.length === 1), JSON.stringify(calls.list.length));
}

console.log('== 场景 B：列表字段全部来自真实返回（按「次」不聚合成「人」）==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page, { total: 2 });
  run(ctx); ctx._screenEnter('tryon');
  const html = page.tyList.innerHTML;

  check('渲染 2 张试戴卡', (html.match(/class="tcard"/g) || []).length === 2, html.slice(0, 160));
  check('显示会员真实姓名', html.includes('王女士'), html.slice(0, 200));
  check('显示镜架名（frameName）', html.includes('TR90 圆框') && html.includes('板材方框'));
  check('action 枚举中文化（COMPARE → 对比，不吐英文）', html.includes('对比') && !html.includes('COMPARE'));
  check('时长按秒转「3分12秒」', html.includes('3分12秒'), html.slice(0, 300));
  check('来源显示门店舱 + 设备号', html.includes('门店舱 A2') && html.includes('门店舱 A3'));
  check('试戴图懒加载（生产原图 ~740KB/张，不能一屏全下）',
    html.includes('loading="lazy"') && html.includes('decoding="async"'), html.slice(0, 260));
  check('未归属记录出「认领」按钮', html.includes('data-claim="1"') && html.includes('认领'));
  check('有 customerId 才出开单按钮并带 data-mid',
    html.includes('data-go="order"') && html.includes('data-mid="3"'), html.slice(0, 400));
  check('未建档记录不出开单按钮，标「未建档」', html.includes('未建档'));

  // 铁律：没有任何成单/转化字样（表里根本没有 converted）
  check('不出现「已转化 / 成单 / converted / 本次已开单」',
    !/已转化|成单|converted|本次已开单/.test(html), html.match(/已转化|成单|converted/));
  check('不写「试过 N 副」（接口按次返回，不能编聚合数）', !/试过 \d+ 副/.test(html));

  check('顶部今日次数取 stats.today', page.tyToday.innerHTML.includes('27') && page.tyToday.innerHTML.includes('次'), page.tyToday.innerHTML);
  check('副标题带近 7 日与未归属',
    page.tySub.textContent.includes('近 7 日 182 次') && page.tySub.textContent.includes('未归属 9 条'),
    page.tySub.textContent);
  check('待跟进计数 = stats.unassigned', page.tyUnN.textContent === '9', page.tyUnN.textContent);
  check('筛选按钮文案 = 只看未归属', page.tyFilterAct.textContent === '只看未归属', page.tyFilterAct.textContent);
  check('底部说明如实写「没有是否已开单字段」',
    page.tyNote.innerHTML.includes('没有「是否已开单」字段') && !page.tyNote.innerHTML.includes('converted'),
    page.tyNote.innerHTML);
}

console.log('== 场景 C：已归属记录不显示认领，显示导购名 ==');
{
  const page = buildPage();
  const rows = [{ customerId: 3, customerName: '王女士', frameName: 'TR90', source: 'ONLINE',
    action: 'TRYON', durationSec: 60, createdAt: '2026-11-08T10:00:00', resultImage: null,
    snapshotUrl: null, guideId: 7, unassigned: false, guideName: '张三' }];
  const { ctx } = makeCtx(page, { rows, total: 1 });
  run(ctx); ctx._screenEnter('tryon');
  const html = page.tyList.innerHTML;
  check('已归属不出认领按钮', !html.includes('data-claim'), html.slice(0, 300));
  check('显示导购名「张三 名下」', html.includes('张三 名下'), html.slice(0, 300));
  check('来源 ONLINE 显示线上试戴', html.includes('线上试戴'));
  check('无图出 NO IMG 占位', html.includes('NO IMG'));
}

console.log('== 场景 C2：生产实测的 5 种来源枚举都要中文化（不吐英文码）==');
{
  ['DEVICE', 'KIOSK', 'ONLINE', 'PC', 'MOBILE'].forEach(function (src, i) {
    const page = buildPage();
    const rows = [{ customerId: null, customerName: null, frameName: 'F', source: src,
      deviceSn: src === 'DEVICE' || src === 'KIOSK' ? 'A1' : null,
      action: 'TRYON', durationSec: 30, createdAt: '2026-11-09T09:00:00',
      resultImage: null, snapshotUrl: null, guideId: null, unassigned: true, guideName: null }];
    const { ctx } = makeCtx(page, { rows, total: 1 });
    run(ctx); ctx._screenEnter('tryon');
    const html = page.tyList.innerHTML;
    check('来源 ' + src + ' 中文化且不残留英文码',
      !new RegExp('>' + src + '<|· ' + src + ' ·|<div class="mt">' + src).test(html) && /门店舱|试镜舱|线上|电脑端|手机端/.test(html),
      html.slice(0, 220));
  });
}

console.log('== 场景 D：真分页 + 加载更多 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { total: 25 });
  run(ctx); ctx._screenEnter('tryon');
  check('首屏 20 条', (page.tyList.innerHTML.match(/class="tcard"/g) || []).length === 20,
    (page.tyList.innerHTML.match(/class="tcard"/g) || []).length);
  check('有「加载更多（已显示 20 / 25 条）」',
    page.tyList.innerHTML.includes('data-tymore') && page.tyList.innerHTML.includes('已显示 20 / 25 条'),
    page.tyList.innerHTML.slice(-200));

  const more = el('button', 'btn ghost block'); more.setAttribute('data-tymore', '');
  ctx._docClick(more);
  check('点加载更多请求 page=1', calls.list.length === 2 && calls.list[1].page === 1, JSON.stringify(calls.list));
  const n = (page.tyList.innerHTML.match(/class="tcard"/g) || []).length;
  check('追加后共 25 条（不重复、不漏）', n === 25, n);
  check('到底后不再有加载更多', !page.tyList.innerHTML.includes('data-tymore'));
  // 全量重绘的不变式：id 唯一
  const ids = (page.tyList.innerHTML.match(/data-claim="(\d+)"/g) || []);
  check('追加不产生重复卡（id 不重复）', new Set(ids).size === ids.length, ids.length + '/' + new Set(ids).size);
}

console.log('== 场景 E：筛选只有 unassignedOnly 一维 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { total: 2 });
  run(ctx); ctx._screenEnter('tryon');
  ctx._docClick(page.tyFilterAct);
  check('切「只看未归属」→ unassignedOnly=true 且回到第 0 页',
    calls.list.length === 2 && calls.list[1].unassignedOnly === 'true' && calls.list[1].page === 0,
    JSON.stringify(calls.list[1]));
  check('按钮文案翻转成「看全部」', page.tyFilterAct.textContent === '看全部', page.tyFilterAct.textContent);
  ctx._docClick(page.tyFilterAct);
  check('再点回来 → 不带 unassignedOnly', calls.list[2].unassignedOnly === '', JSON.stringify(calls.list[2]));
}

console.log('== 场景 F：认领 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { total: 2 });
  run(ctx); ctx._screenEnter('tryon');
  const btn = el('button', 'btn ghost', '认领'); btn.setAttribute('data-claim', '7');
  ctx._docClick(btn);
  check('点认领真调 /tryon/claim（不传 guideId = 归自己）',
    calls.claim.length === 1 && calls.claim[0].id === '7' && calls.claim[0].guideId === null,
    JSON.stringify(calls.claim));
  check('成功后 toast 服务端返回的 message', calls.toast.length === 1 && calls.toast[0].includes('已认领'), JSON.stringify(calls.toast));
  check('成功后重新拉列表（认领的那条要从「未归属」里消失）', calls.list.length === 2, JSON.stringify(calls.list.length));
}

console.log('== 场景 G：认领失败要给回原因，按钮要恢复 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { total: 2, claimFail: true });
  run(ctx); ctx._screenEnter('tryon');
  const btn = el('button', 'btn ghost', '认领'); btn.setAttribute('data-claim', '7');
  ctx._docClick(btn);
  check('失败把服务端原因透出来', calls.toast.length === 1 && calls.toast[0].includes('已归属其他导购'), JSON.stringify(calls.toast));
  check('失败不重拉列表', calls.list.length === 1, calls.list.length);
  check('按钮文案恢复为「认领」', btn.textContent === '认领', btn.textContent);
}

console.log('== 场景 G2：没导购档案 → 一键建档后自动重试认领（2026-11-16 P1-4） ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { total: 2, noProfile: true });
  run(ctx); ctx._screenEnter('tryon');
  const btn = el('button', 'btn ghost', '认领'); btn.setAttribute('data-claim', '7');
  ctx._docClick(btn);
  check('第一次认领被档案拦截，触发建档', calls.gpCreate.length === 1, String(calls.gpCreate.length));
  check('建档后自动重试认领（第二次 claim）',
    calls.claim.length === 2 && calls.claim[1].id === '7', JSON.stringify(calls.claim));
  check('toast 先说建档、再说已认领',
    calls.toast.join('|').includes('导购档案已建立') && calls.toast.join('|').includes('已认领'),
    calls.toast.join('|'));
  check('认领成功后重拉列表', calls.list.length === 2, String(calls.list.length));
  check('说明文案提到认领会自动建档', page.tyNote.innerHTML.includes('自动建档'), page.tyNote.innerHTML.slice(0, 90));
}

console.log('== 场景 G3：建档也失败 → 不吞错，按钮恢复 ==');
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { total: 2, noProfile: true, gpCreateFail: true });
  run(ctx); ctx._screenEnter('tryon');
  const btn = el('button', 'btn ghost', '认领'); btn.setAttribute('data-claim', '7');
  ctx._docClick(btn);
  check('建档失败原文透出（含电脑端指引）',
    calls.toast.join('|').includes('建档失败'), calls.toast.join('|'));
  check('建档失败不重试认领', calls.claim.length === 1, JSON.stringify(calls.claim));
  check('按钮文案恢复为「认领」', btn.textContent === '认领', btn.textContent);
}

console.log('== 场景 H：统计 tab 只放接口给得出的数 ==');{
  const page = buildPage();
  const { ctx } = makeCtx(page, { total: 25 });
  run(ctx); ctx._screenEnter('tryon');
  const statBtn = page.tabs[1];
  ctx._docClick(statBtn);
  check('切到统计：主 pane 隐藏、统计 pane 显示',
    page.tyPaneMain.hidden === true && page.tyPane.hidden === false,
    JSON.stringify([page.tyPaneMain.hidden, page.tyPane.hidden]));
  check('标题改「试戴记录统计」', page.tyTitle.textContent === '试戴记录统计', page.tyTitle.textContent);
  check('统计按钮选中、顾客按钮取消', statBtn.cls.includes('on') && !page.tabs[0].cls.includes('on'),
    JSON.stringify([statBtn.cls, page.tabs[0].cls]));
  const html = page.tyPane.innerHTML;
  check('三格 = 今日 / 近 7 日 / 未归属', html.includes('今日') && html.includes('近 7 日') && html.includes('未归属'), html.slice(0, 300));
  check('本店记录总数取真分页 total', html.includes('25 条'), html.slice(0, 400));
  check('不显示 stats.members（服务端没按门店过滤，跨店混算）',
    !/会员|9999/.test(html), html.match(/9999|会员/));
  check('明说成单/转化字段不存在', html.includes('converted') && html.includes('没有'), html.slice(0, 600));
  check('明说两个 tab 为何不出现（Session 接口）', html.includes('App token 调不通'), html.slice(0, 800));

  ctx._docClick(page.tabs[0]);
  check('切回顾客：主 pane 恢复', page.tyPaneMain.hidden === false && page.tyPane.hidden === true);
  check('筛选项在统计 tab 隐藏、回到顾客再显示',
    page.tyFilterAct.style.display === '', page.tyFilterAct.style.display);
}

console.log('== 场景 I：拍照弹层 ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page, { total: 2 });
  run(ctx); ctx._screenEnter('tryon');

  const shot = el('div', 'shot hasimg'); shot.setAttribute('data-shot', '1');
  ctx._docClick(shot);
  check('点试戴照打开弹层', page.shotOv.style.display === '', page.shotOv.style.display);
  check('弹层图片 = resultImage（合法的 data:image 放行）',
    String(page.shotImg.getAttribute('src') || '').startsWith('data:image/png;base64,'),
    page.shotImg.getAttribute('src'));
  check('弹层姓名 = 真实会员名', page.shotName.textContent === '王女士', page.shotName.textContent);
  check('弹层说明含来源/时间/镜架',
    page.shotCap.textContent.includes('门店舱') && page.shotCap.textContent.includes('TR90 圆框'),
    page.shotCap.textContent);
  check('有档案 → 「去开单」挂 data-go + data-mid',
    page.shotOrder.getAttribute('data-go') === 'order' && page.shotOrder.getAttribute('data-mid') === '3',
    JSON.stringify([page.shotOrder.getAttribute('data-go'), page.shotOrder.getAttribute('data-mid')]));

  ctx._docClick(page.shotClose);
  check('关闭按钮隐藏弹层', page.shotOv.style.display === 'none', page.shotOv.style.display);

  // 匿名记录的弹层：不能给可点的开单
  const shot2 = el('div', 'shot'); shot2.setAttribute('data-shot', '2');
  ctx._docClick(shot2);
  check('无档案 → 「去开单」不挂 data-go（点了不该跳空页）',
    page.shotOrder.getAttribute('data-go') === null && page.shotOrder.getAttribute('data-noorder') === '1',
    JSON.stringify([page.shotOrder.getAttribute('data-go'), page.shotOrder.getAttribute('data-noorder')]));
  check('无档案 → 按钮文案改「未建档，无法开单」', page.shotOrder.textContent === '未建档，无法开单', page.shotOrder.textContent);
  check('无 resultImage 时用 snapshotUrl 站内路径', String(page.shotImg.getAttribute('src')).startsWith('/uploads/'),
    page.shotImg.getAttribute('src'));
}

console.log('== 场景 J：图片来源白名单（防注入）==');
{
  const bad = [
    'javascript:alert(1)',
    'data:text/html;base64,PHNjcmlwdD4=',
    'http://x.jpg" onerror="alert(1)',
    '//evil.com/x.jpg'
  ];
  const good = [
    'data:image/jpeg;base64,/9j/4AAQ',
    'https://cdn.example.com/a.jpg',
    '/uploads/20261109/a.jpg'
  ];
  bad.concat(good).forEach(function (url, i) {
    const page = buildPage();
    const rows = [{ id: 1, customerId: null, customerName: null, frameName: 'F', source: 'DEVICE',
      action: 'TRYON', durationSec: 0, createdAt: '2026-11-09T09:00:00',
      resultImage: url, snapshotUrl: null, guideId: null, unassigned: true, guideName: null }];
    const { ctx } = makeCtx(page, { rows, total: 1 });
    run(ctx); ctx._screenEnter('tryon');
    const html = page.tyList.innerHTML;
    if (i < bad.length) {
      check('拒绝非法图片源：' + url.slice(0, 24), !html.includes('<img') && html.includes('NO IMG'), html.slice(0, 200));
    } else {
      check('放行合法图片源：' + url.slice(0, 24), html.includes('<img src="' + url), html.slice(0, 200));
    }
  });
}

console.log('== 场景 K：接口失败 / 未登录 ==');
{
  const page = buildPage();
  const { ctx } = makeCtx(page, { fail: '没有权限查看试戴记录' });
  run(ctx); ctx._screenEnter('tryon');
  check('接口失败显示服务端原因', page.tyList.innerHTML.includes('没有权限查看试戴记录'), page.tyList.innerHTML.slice(0, 160));
}
{
  const page = buildPage();
  const { ctx, calls } = makeCtx(page, { loggedOut: true });
  run(ctx);
  check('未登录 → 跳 login.html?ret=',
    calls.go.length === 1 && String(calls.go[0]).indexOf('login.html?ret=') === 0, JSON.stringify(calls.go));
  check('未登录不请求试戴接口', calls.list.length === 0, calls.list.length);
}

console.log('\n结果：' + pass + ' 通过 / ' + fail + ' 失败');
process.exit(fail ? 1 : 0);
