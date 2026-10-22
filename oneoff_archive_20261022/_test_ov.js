const { spawn } = require('child_process');
const path = require('path'), fs = require('fs');
const CHROME = 'C:/Users/Administrator/.agent-browser/browsers';
function fc(){ const d = fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop(); return path.join(CHROME, d, 'chrome.exe'); }
const PORT = 9721;
const child = spawn(fc(), ['--headless=new', `--remote-debugging-port=${PORT}`, '--no-sandbox',
  '--disable-gpu', '--allow-file-access-from-files', 'about:blank'], { stdio: 'ignore' });
const sleep = ms => new Promise(r => setTimeout(r, ms));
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
    if (g.method === 'Runtime.exceptionThrown') errs.push(g.params.exceptionDetails.text);
    if (g.method === 'Log.entryAdded' && g.params.entry.level === 'error') errs.push('LOG:' + g.params.entry.text.slice(0,120)); });
  await send('Runtime.enable'); await send('Log.enable'); await send('Page.enable');
  const ev = async e => { const r = await send('Runtime.evaluate', { expression: e, returnByValue: true }); return r.result?.result?.value; };
  await send('Emulation.setDeviceMetricsOverride', { width: 1280, height: 900, deviceScaleFactor: 1, mobile: false });
  await send('Page.navigate', { url: 'file:///' + path.resolve('_app_overview.html').replace(/\\/g, '/') });
  await sleep(2000);
  const T = []; const t = (n, ok, d = '') => T.push((ok ? 'PASS' : 'FAIL') + ' | ' + n + (d ? ' | ' + d : ''));
  const txt = await ev('document.body.innerText');
  t('内容非空', txt.length > 3000, 'len=' + txt.length);
  t('8 个章节', (await ev('document.querySelectorAll("h2").length')) === 8, String(await ev('document.querySelectorAll("h2").length')));
  const shots = await ev('document.querySelectorAll(".shot img").length');
  t('9 张截图卡', shots === 9, String(shots));
  const broken = await ev(`(()=>{const b=[];document.querySelectorAll('img').forEach(i=>{if(!i.complete||i.naturalWidth===0)b.push(i.src)});return b;})()`);
  t('截图全部加载成功', broken.length === 0, JSON.stringify(broken));
  t('无 undefined', txt.indexOf('undefined') === -1);
  t('无 NaN', !/\bNaN\b/.test(txt));
  t('无 [object Object]', txt.indexOf('[object Object]') === -1);
  t('含待确认清单', txt.includes('还没做的') && txt.includes('等你确认'));
  t('含 6 步计划', txt.includes('第 6 步'));
  t('含真实数据表', txt.includes('guide_id 全 NULL') && txt.includes('DRAFT'));
  const ov = await ev(`(()=>{const bad=[];document.querySelectorAll('table,.card,.shot').forEach(e=>{
      const w2=e.parentElement; if(w2 && e.scrollWidth>w2.clientWidth+6) bad.push(e.className||e.tagName);});return bad.slice(0,5);})()`);
  t('无横向溢出', ov.length === 0, JSON.stringify(ov));
  t('文档不横滚', (await ev('document.documentElement.scrollWidth > window.innerWidth+2')) === false);
  t('0 JS 错误', errs.length === 0, JSON.stringify(errs.slice(0,2)));
  const r = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: true,
    clip: { x: 0, y: 0, width: 1280, height: Math.min(3000, await ev('document.documentElement.scrollHeight')), scale: 1 } });
  fs.writeFileSync('D:/workspace-java/lenscabin-platform/_shots/overview_full.png', Buffer.from(r.result.data, 'base64'));
  console.log(T.join('\n'));
  const f = T.filter(x => x.startsWith('FAIL'));
  console.log('\n=== 汇总页: ' + (T.length - f.length) + '/' + T.length + ' PASS ===');
  sock.close(); child.kill(); process.exit(0);
})();
