// 生产真机联调：真实登录 → 逐屏走 → 验真实数据 + 交互没丢
const { spawn } = require('child_process');
const path = require('path'), fs = require('fs');
const CHROME = 'C:/Users/Administrator/.agent-browser/browsers';
function fc(){ const d = fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop(); return path.join(CHROME, d, 'chrome.exe'); }
const PORT = 9681;
const BASE = 'https://lenscabin.com/storeapp/';
const OUT = 'D:/workspace-java/lenscabin-platform/_shots';
fs.mkdirSync(OUT, { recursive: true });
const child = spawn(fc(), ['--headless=new', `--remote-debugging-port=${PORT}`, '--no-sandbox',
  '--disable-gpu', 'about:blank'], { stdio: 'ignore' });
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
    if (g.method === 'Runtime.exceptionThrown') errs.push('EXC:' + (g.params.exceptionDetails.exception?.description || '').slice(0, 180));
    if (g.method === 'Log.entryAdded' && g.params.entry.level === 'error') errs.push('LOG:' + g.params.entry.text.slice(0, 180)); });
  await send('Runtime.enable'); await send('Log.enable'); await send('Page.enable');
  const ev = async e => { const r = await send('Runtime.evaluate', { expression: e, returnByValue: true, awaitPromise: false }); return r.result?.result?.value; };
  const T = []; const t = (n, ok, d = '') => T.push((ok ? 'PASS' : 'FAIL') + ' | ' + n + (d ? ' | ' + d : ''));
  const shot = async n => { const r = await send('Page.captureScreenshot', { format: 'png' });
    fs.writeFileSync(`${OUT}/${n}.png`, Buffer.from(r.result.data, 'base64')); };

  await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });

  // 登录
  errs.length = 0;
  await send('Page.navigate', { url: BASE + 'login.html' });
  await sleep(1600);
  await ev(`document.getElementById('u').value='sjdz';document.getElementById('p').value='admin321';document.getElementById('go').click();`);
  await sleep(2800);
  t('登录成功并跳转', (await ev('location.pathname')).indexOf('todo') >= 0, await ev('location.pathname'));
  t('token 已存', (await ev(`(localStorage.getItem('lc_app_token')||'').length`)) > 50);
  t('登录页 0 JS 错误', errs.length === 0, JSON.stringify(errs.slice(0,2)));

  // 设计稿里写死的假数据，任何一处还在页面上就是没换干净
  const FAKES = ['张伟','刘敏','王海涛','李芳','陈静','赵先生','SH2026','#A2026','醋酸板材深棕方框','蔡司 1.67 非球面钻膜','1390000'];

  async function visit(page, tag, extra) {
    errs.length = 0;
    await send('Page.navigate', { url: BASE + page });
    await sleep(2400);
    const txt = await ev('document.body.innerText');
    const path = await ev('location.pathname');
    // innerText 不含 SCRIPT 内容，但保险起见再剥一次（数据层里的字符串常量不算残留）
    t(tag + ' 未被踢回登录', path.indexOf('login') < 0, path);
    t(tag + ' 有真实内容', txt.length > 300, 'len=' + txt.length);
    const visible = txt.replace(/<[^>]*>/g, '');
    const hit = FAKES.filter(f => visible.indexOf(f) >= 0);
    t(tag + ' 无设计稿假数据', hit.length === 0, hit.join(','));
    t(tag + ' 无 undefined', txt.indexOf('undefined') === -1);
    t(tag + ' 无 NaN', !/\bNaN\b/.test(txt));
    const ov = await ev(`(()=>{const bad=[];document.querySelectorAll('.screen,.ocard,.pc,.card,.rc,.today,.mine').forEach(e=>{
        if(e.scrollWidth>e.clientWidth+6) bad.push(e.className);});return bad.slice(0,4);})()`);
    t(tag + ' 无横向溢出', ov.length === 0, JSON.stringify(ov));
    t(tag + ' 0 JS 错误', errs.length === 0, JSON.stringify(errs.slice(0,2)));
    // 按钮必须有可见文字（模板拼接错位会导致文字跑到 class 里，按钮变空白）
    const btns = await ev(`(()=>{const bad=[];
      document.querySelectorAll('button').forEach(function(b){
        if(b.offsetParent===null) return;
        if(!b.textContent.trim()) bad.push('EMPTY:'+(b.className||'').slice(0,40));
        if(/location|function|undefined/.test(b.className||'')) bad.push('BADCLASS:'+(b.className||'').slice(0,40));
      }); return bad.slice(0,4);})()`);
    t(tag + ' 按钮文字正常', btns.length === 0, JSON.stringify(btns));
    if (extra) { const r = await extra(txt); if (r) T.push(r); }
    return txt;
  }

  await visit('todo.html', '待办', (txt) => {
    const nums = (txt.match(/待发货\s*(\d+|—)/) || [])[1];
    return null;
  });
  await shot('live_todo');
  await visit('ship.html', '发货');
  await shot('live_ship');
  await visit('processing.html', '加工台', (txt) =>
    txt.indexOf('本店自己加工') >= 0 ? 'PASS | 加工台声明本店自加工' : 'FAIL | 加工台声明本店自加工');
  await shot('live_processing');
  await visit('records.html', '记录', (txt) =>
    txt.indexOf('待归属') >= 0 ? 'PASS | 记录页标出待归属' : 'FAIL | 记录页标出待归属');
  await shot('live_records');
  await visit('refunds.html', '售后');
  await shot('live_refunds');
  await visit('me.html', '我的', (txt) =>
    (txt.indexOf('店长') >= 0 || txt.indexOf('MANAGER') >= 0) ? 'PASS | 我的页显示真实身份' : 'FAIL | 我的页显示真实身份');
  await shot('live_me');
  await visit('order.html', '手动开单', (txt) =>
    (txt.indexOf('暂未配置套餐') >= 0 && txt.indexOf('暂无可用券') >= 0)
      ? 'PASS | 套餐/券按生产真实状态置灰' : 'FAIL | 套餐/券按生产真实状态置灰');
  await shot('live_order');

  // chat：交互专项（生产环境）
  errs.length = 0;
  await send('Page.navigate', { url: BASE + 'chat.html' });
  await sleep(2200);
  const chatTxt = await ev('document.body.innerText');
  t('chat 有内容', chatTxt.length > 200, 'len=' + chatTxt.length);
  // 语音切换往返
  await ev(`document.querySelector('.mode-btn').click()`); await sleep(350);
  const vm1 = await ev(`document.querySelector('.screen').classList.contains('voice-mode')`);
  await ev(`document.querySelector('.mode-btn').click()`); await sleep(350);
  const vm2 = await ev(`document.querySelector('.screen').classList.contains('voice-mode')`);
  t('chat 语音往返切换', vm1 === true && vm2 === false, vm1 + '->' + vm2);
  // ➕ 面板
  await ev(`document.getElementById('right1').click()`); await sleep(300);
  const pp = await ev(`getComputedStyle(document.querySelector('.plus-panel')).display`);
  t('chat ➕ 面板可开', pp !== 'none', pp);
  const items = await ev(`[...document.querySelectorAll('.pp-label')].map(e=>e.textContent)`);
  t('chat 面板含相机相册', JSON.stringify(items) === '["相机","相册"]', JSON.stringify(items));
  // 左滑切键盘
  await ev(`document.querySelector('.mode-btn').click()`); await sleep(300);
  await ev(`holdStart(document.querySelector('.hold-layer'),{clientX:200,clientY:500,preventDefault:function(){}});
             holdMove({clientX:120,clientY:500,preventDefault:function(){}});holdEnd();true`);
  await sleep(350);
  t('chat 左滑切回键盘', (await ev(`document.querySelector('.screen').classList.contains('voice-mode')`)) === false);
  t('chat 0 JS 错误', errs.length === 0, JSON.stringify(errs.slice(0,2)));
  await shot('live_chat');

  console.log(T.join('\n'));
  const f = T.filter(x => x.startsWith('FAIL'));
  console.log('\n=== 生产真机联调: ' + (T.length - f.length) + '/' + T.length + ' PASS ===');
  if (f.length) console.log('FAIL 明细:\n' + f.join('\n'));
  sock.close(); child.kill(); process.exit(0);
})();
