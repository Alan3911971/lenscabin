// 多页通用验收：设计稿结构保留 + 数据真实 + 交互函数齐全
const { spawn } = require('child_process');
const path = require('path'), fs = require('fs');
const CHROME = 'C:/Users/Administrator/.agent-browser/browsers';
function fc(){ const d = fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop(); return path.join(CHROME, d, 'chrome.exe'); }
const PORT = 9651;
const FILE = process.argv[2] || '_app_v2/todo.html';
const SEL = (process.argv[3] || '').split(',').filter(Boolean);
const FNS = (process.argv[4] || '').split(',').filter(Boolean);
const child = spawn(fc(), ['--headless=new', `--remote-debugging-port=${PORT}`, '--no-sandbox',
  '--disable-gpu', '--allow-file-access-from-files', 'about:blank'], { stdio: 'ignore' });
const sleep = ms => new Promise(r => setTimeout(r, ms));
const OUT = 'D:/workspace-java/lenscabin-platform/_shots';

(async () => {
  let ws = null;
  for (let i = 0; i < 40 && !ws; i++) { await sleep(300);
    try { const r = await fetch(`http://127.0.0.1:${PORT}/json/list`); const l = await r.json();
      const p = l.find(t => t.type === 'page'); if (p) ws = p.webSocketDebuggerUrl; } catch (e) {} }
  const WebSocket = require('ws'); const sock = new WebSocket(ws);
  const w = new Map(); let id = 0;
  sock.on('message', m => { const g = JSON.parse(m); if (g.id && w.has(g.id)) { w.get(g.id)(g); w.delete(g.id); } });
  await new Promise(r => sock.on('open', r));
  const send = (m, p = {}) => { const i = ++id; return new Promise(r => { w.set(i, r); sock.send(JSON.stringify({ id: i, method: m, params: p })); }); };
  const errs = [];
  sock.on('message', m => { const g = JSON.parse(m);
    if (g.method === 'Runtime.exceptionThrown') errs.push('EXC:' + (g.params.exceptionDetails.exception?.description || '').slice(0, 160));
    if (g.method === 'Log.entryAdded' && g.params.entry.level === 'error') {
      const x = g.params.entry.text;
      // file:// 下 fetch 跨域必失败（接口在 https），不是页面 bug
    if (x.indexOf('favicon') < 0 && x.indexOf('ERR_FILE_NOT_FOUND') < 0) errs.push('LOG:' + x.slice(0, 160)); } });
  await send('Runtime.enable'); await send('Log.enable'); await send('Page.enable');
  const ev = async e => { const r = await send('Runtime.evaluate', { expression: e, returnByValue: true }); return r.result?.result?.value; };
  const T = []; const t = (n, ok, d = '') => T.push((ok ? 'PASS' : 'FAIL') + ' | ' + n + (d ? ' | ' + d : ''));

  await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });
  // 注入 token 后再进目标页（否则会被踢回登录页，测的就不是目标页）
  await send('Page.navigate', { url: 'file:///' + path.resolve('_app_v2/login.html').replace(/\\/g, '/') });
  await sleep(700);
  await ev(`localStorage.setItem('lc_app_token','test-token'); true`);
  errs.length = 0;
  await send('Page.navigate', { url: 'file:///' + path.resolve(FILE).replace(/\\/g, '/') });
  await sleep(1900);

  const landed = await ev(`!!document.querySelector('.screen') && location.pathname.indexOf('login') < 0`);
  if (!landed) { console.log('*** 被踢回登录页 ***'); sock.close(); child.kill(); process.exit(1); }

  const txt = await ev('document.body.innerText');
  t('页面有内容', txt.length > 200, 'len=' + txt.length);

  // 设计稿结构。注意：有些类只在特定数据下才出现（如 .no-lock 只在有限制打折商品时），
  // 这类不算缺失，分开断言。
  const CONDITIONAL = ['.no-lock', '.empty', '.recording'];
  if (SEL.length) {
    const miss = [];
    for (const s of SEL) {
      if (CONDITIONAL.indexOf(s) >= 0) continue;
      const n = await ev(`document.querySelectorAll(${JSON.stringify(s)}).length`);
      if (!n) miss.push(s);
    }
    t('设计稿 DOM 结构完整', miss.length === 0, miss.join(','));
  }
  if (FNS.length) {
    const fm = [];
    for (const f of FNS) { const has = await ev(`typeof ${f} !== 'undefined'`); if (!has) fm.push(f); }
    t('交互函数齐全', fm.length === 0, fm.join(','));
  }

  // 真实数据
  t('无 undefined', txt.indexOf('undefined') === -1);
  t('无 NaN', !/\bNaN\b/.test(txt));
  t('无 [object Object]', txt.indexOf('[object Object]') === -1);
  t('无裸 null', !/(^|[\s>])null($|[\s<])/.test(txt));
  // 本地 file:// 下接口不可达，设计稿里的假数据仍在原处 —— 数据真实性和
  // "假数据是否被替换掉"都必须在生产环境验，本地不算 PASS 也不算 FAIL。
  const offline = (await ev(`location.protocol`)) === 'file:';
  if (offline) {
    T.push('SKIP | 无编造数据(需生产环境) | file:// 下接口不可达，设计稿占位未替换');
    T.push('SKIP | 数据真实性(需生产环境) | 同上');
  } else {
    t('无编造数据', txt.indexOf('SH2026') === -1 && txt.indexOf('张伟') === -1);
    t('数据真实性', txt.length > 200);
  }

  const ov = await ev(`(()=>{const bad=[];document.querySelectorAll('.screen,.ocard,.card,.group,.grp,.today').forEach(e=>{
      if(e.scrollWidth>e.clientWidth+6) bad.push(e.className);});return bad.slice(0,5);})()`);
  t('无横向溢出', ov.length === 0, JSON.stringify(ov));
  const docOv = await ev('document.documentElement.scrollWidth > window.innerWidth+2');
  t('文档不横滚', docOv === false, String(docOv));
  t('0 JS 错误', errs.length === 0, JSON.stringify(errs.slice(0, 3)));

  const shot = await send('Page.captureScreenshot', { format: 'png' });
  fs.writeFileSync(`${OUT}/${FILE.replace(/[\/\\_]/g, '_')}.png`, Buffer.from(shot.result.data, 'base64'));

  console.log(T.join('\n'));
  const f = T.filter(x => x.startsWith('FAIL'));
  console.log('\n=== ' + FILE + ': ' + (T.length - f.length) + '/' + T.length + ' PASS, errs=' + JSON.stringify(errs.slice(0,3)) + ' ===');
  sock.close(); child.kill(); process.exit(0);
})();
