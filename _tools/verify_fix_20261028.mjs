// 2026-10-28 后台 P1 修复复测（本机 Edge CDP 渲染级，遵守规矩 166 不在生产机跑 headful）
// 前置：powershell -File _tools/edge-cdp-start.ps1
// 用法：node _tools/verify_fix_20261028.mjs
import fs from 'node:fs';
import path from 'node:path';

const OUT = '_tools/_verify_shots_20261028';
fs.mkdirSync(OUT, { recursive: true });

const [port, wsPath] = fs.readFileSync(
  'C:/Users/Administrator/AppData/Local/Microsoft/Edge/User Data/DevToolsActivePort', 'utf8'
).trim().split('\n');
const ws = new WebSocket(`ws://127.0.0.1:${port}${wsPath}`);
await new Promise((r, j) => { ws.onopen = r; ws.onerror = j; });

let id = 1; const w = new Map();
let exc = null; let excAll = [];
ws.onmessage = e => {
  const m = JSON.parse(e.data);
  if (m.id && w.has(m.id)) { w.get(m.id)(m); w.delete(m.id); }
  if (m.method === 'Runtime.exceptionThrown') {
    exc = exc || m.params.exceptionDetails;
    excAll.push(m.params.exceptionDetails);
  }
};
const call = (method, params, sid) => new Promise(res => {
  const i = id++; w.set(i, res);
  ws.send(JSON.stringify({ id: i, method, params, ...(sid ? { sessionId: sid } : {}) }));
});
const sleep = ms => new Promise(r => setTimeout(r, ms));

// 建一个新 tab，全程复用
const { targetId } = (await call('Target.createTarget', { url: 'about:blank' })).result;
const sid = (await call('Target.attachToTarget', { targetId, flatten: true })).result.sessionId;
const evalJs = async expr => (await call('Runtime.evaluate', {
  expression: expr, returnByValue: true, awaitPromise: true
}, sid)).result?.result?.value;
await call('Runtime.enable', {}, sid);
await call('Page.enable', {}, sid);

async function goto(url, waitMs = 4500) {
  exc = null;
  await evalJs(`location.href='${url}'`);
  await sleep(waitMs);
}

async function shot(name) {
  // 再等一拍让字体/图表完成绘制，避免截到半渲染画面
  await sleep(2000);
  const r = (await call('Page.captureScreenshot', { format: 'png' }, sid)).result;
  if (r?.data) fs.writeFileSync(path.join(OUT, name + '.png'), Buffer.from(r.data, 'base64'));
}

const report = [];

async function login(base, user, pwd) {
  await goto(base + '/login', 3000);
  const hasForm = await evalJs(`!!document.querySelector('input[name=username]')`);
  if (!hasForm) return true; // 已有会话
  await evalJs(`
    document.querySelector('input[name=username]').value='${user}';
    document.querySelector('input[name=password]').value='${pwd}';
    document.querySelector('form').submit(); true;`);
  await sleep(4000);
  return !(await evalJs(`!!document.querySelector('input[name=username]')`));
}

async function check(site, base, path, name, domProbe) {
  await goto(base + path);
  const finalUrl = await evalJs(`location.href`);
  const status = await evalJs(`fetch('${base + path}',{method:'HEAD'}).then(r=>r.status).catch(e=>'ERR')`).catch(() => '?');
  let probe = null;
  try { probe = domProbe ? await evalJs(domProbe) : null; } catch (e) { probe = 'probe-err:' + e.message; }
  const err = exc ? String(exc.exception?.description || '').split('\n')[0].slice(0, 140) : null;
  await shot(`${site}_${name}`);
  report.push({ site, path, finalUrl, jsError: err, status, probe });
  console.log(`[${site}] ${path}  js=${err ? 'FAIL ' + err : 'OK'}  status=${status}  probe=${JSON.stringify(probe).slice(0, 100)}${finalUrl && !finalUrl.includes(path.split('?')[0]) ? '  REDIRECT->' + finalUrl : ''}`);
}

// ── 1) merchant ──────────────────────────────────────────
const M = 'https://lenscabin.com/merchant';
console.log('== merchant login admin/admin123 ==');
const mOk = await login(M, 'admin', 'admin123');
console.log('login:', mOk ? 'OK' : 'FAIL');
if (mOk) {
  await check('merchant', M, '/charges', 'charges',
    `({collect: !!document.getElementById('collectModal'), btns: document.querySelectorAll('[onclick*=collectModal]').length})`);
  await check('merchant', M, '/dict-config', 'dict-config',
    `({cfgRows: document.querySelectorAll('table tbody tr').length})`);
  await check('merchant', M, '/erp/materials', 'materials',
    `({materials: (typeof materials!=='undefined') ? materials.length : 'undef'})`);
  // 商品详情：先从列表抓一个链接
  await goto(M + '/products');
  const detailHref = await evalJs(`(document.querySelector('a[href*="/products/detail/"]')||{}).href||''`);
  if (detailHref) {
    const p = detailHref.replace(M, '');
    await check('merchant', M, p, 'product-detail',
      `({retail: typeof retailPriceVal!=='undefined'?retailPriceVal:'undef', canvas: document.querySelectorAll('canvas').length})`);
  } else console.log('(无商品详情链接，跳过)');
  // 占位图
  await goto('https://lenscabin.com/merchant/img/no-image.png', 1500);
  const imgOk = await evalJs(`document.contentType`);
  report.push({ site: 'merchant', path: '/merchant/img/no-image.png', jsError: null, status: imgOk, probe: null });
  console.log('[merchant] no-image.png contentType =', imgOk);
}

// ── 2) saas admin ────────────────────────────────────────
const A = 'https://saas.lenscabin.com/admin';
console.log('== saas admin login saas_admin/admin123 ==');
const aOk = await login(A, 'saas_admin', 'admin123');
console.log('login:', aOk ? 'OK' : 'FAIL');
if (aOk) {
  await check('admin', A, '/dashboard', 'dashboard',
    `({charts: (typeof Chart!=='undefined')?Object.keys(Chart.instances).length:'noChart', kpi: (document.getElementById('kTodayRevenue')||document.body).innerText? 'dom-ok':'?'})`);
  await check('admin', A, '/quota/report', 'quota-report',
    `({tryonN: (typeof tryonData!=='undefined')?tryonData.labels.length:'undef', canvas: document.querySelectorAll('canvas').length})`);
  await check('admin', A, '/store/quota', 'store-quota',
    `({body: (document.body.innerText||'').includes('Whitelabel') ? 'WHITELABEL' : 'ok'})`);
  await check('admin', A, '/purchase-records?type=store', 'purchase-records',
    `({storeRows: [...document.querySelectorAll('tbody tr')].filter(r=>r.innerText.includes('#')).length, timeFmt: (document.body.innerText.match(/\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}/)||[])[0]||'raw'})`);
  await check('admin', A, '/store/quota/purchase', 'quota-purchase',
    `({sel: !!document.getElementById('quotaType'), jsAlive: typeof getCurrentPrice==='function', price: (typeof getCurrentPrice==='function')?getCurrentPrice():'-'})`);
}

fs.writeFileSync(path.join(OUT, 'verify_report.json'), JSON.stringify({
  ts: new Date().toISOString(), excCount: excAll.length, report
}, null, 2));
console.log('\nJS exceptions total:', excAll.length);
console.log('report ->', OUT + '/verify_report.json');
ws.close(); process.exit(0);
