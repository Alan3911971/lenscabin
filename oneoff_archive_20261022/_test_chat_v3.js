// v3 chat 页验收：拿设计稿那套交互断言来跑
const { spawn } = require('child_process');
const path = require('path'), fs = require('fs');
const CHROME = 'C:/Users/Administrator/.agent-browser/browsers';
function fc(){ const d = fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop(); return path.join(CHROME, d, 'chrome.exe'); }
const PORT = 9611;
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
    if (g.method === 'Runtime.exceptionThrown') errs.push('EXC:' + (g.params.exceptionDetails.exception?.description || '').slice(0, 160));
    if (g.method === 'Log.entryAdded' && g.params.entry.level === 'error') errs.push('LOG:' + g.params.entry.text.slice(0, 160)); });
  await send('Runtime.enable'); await send('Log.enable'); await send('Page.enable');
  const ev = async e => { const r = await send('Runtime.evaluate', { expression: e, returnByValue: true }); return r.result?.result?.value; };
  const T = []; const t = (n, ok, d = '') => T.push((ok ? 'PASS' : 'FAIL') + ' | ' + n + (d ? ' | ' + d : ''));

  // 用手机视口（App 全屏）
  await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });
  // 先落到 login.html 同源，注入 token 后再进 chat
  // （file:// 下 AppToken.get() 读不到 token 会跳登录页，测的就不是 chat 了）
  await send('Page.navigate', { url: 'file:///' + path.resolve('_app_v2/login.html').replace(/\\/g, '/') });
  await sleep(800);
  await ev(`localStorage.setItem('lc_app_token','test-token-for-layout-assertions'); true`);
  await send('Page.navigate', { url: 'file:///' + path.resolve('_app_v2/chat.html').replace(/\\/g, '/') });
  await sleep(1800);
  // 确认真的停在 chat 而不是被踢回登录
  const onChat = await ev(`!!document.querySelector('.screen') && location.pathname.indexOf('login') < 0`);
  if (!onChat) { console.log('*** 被踢回登录页：token 未生效，无法测 chat ***'); sock.close(); child.kill(); process.exit(1); }
  const txt = await ev('document.body.innerText');

  // --- 1) 设计稿关键 DOM 结构必须原样存在 ---
  const sel = ['.screen', '.status-bar', '.navbar', '.scroll', '.bubble-time', '.msg.bot', '.msg.me',
    '.avatar', '.bubble', '.card', '.card-h', '.sec', '.kv', '.rx', '.rx-box', '.warn',
    '.foot', '.fb', '.fq', '.input-bar', '.input-row', '.plus-btn', '.plus-panel',
    '.pp-grid', '.pp-item', '.pp-icon', '.mode-btn', '.cmd-box', '.ta', '.hold-layer',
    '.side-hint.left', '.side-hint.right', '.hold', '.mic', '.send-btn', '.hold-hint'];
  const miss = [];
  for (const s of sel) { const n = await ev(`document.querySelectorAll(${JSON.stringify(s)}).length`); if (!n) miss.push(s); }
  t('设计稿 DOM 结构完整', miss.length === 0, miss.join(','));

  // --- 2) 14 个交互函数必须存在 ---
  const fns = ['togglePlus','syncRight','onRight','onSend','toggleVoice','holdStart','holdMove',
    'holdEnd','toggleRecord','showToastIn','voiceSupported','enterVoice','pickCamera','pickAlbum','HOLD'];
  const fmiss = [];
  for (const f of fns) { const has = await ev(`typeof ${f} !== 'undefined'`); if (!has) fmiss.push(f); }
  t('14 个交互函数齐全', fmiss.length === 0, fmiss.join(','));

  // --- 3) 微信式输入栏：空时 ➕ 有字时 ➤ ---
  let pb = await ev(`getComputedStyle(document.getElementById('right1')).display`);
  let sb = await ev(`getComputedStyle(document.getElementById('send1')).display`);
  t('空输入显示 ➕', pb !== 'none', pb);
  t('空输入隐藏 ➤', sb === 'none', sb);

  // 真键盘输入（Input.insertText，不走 element.value=）
  await ev(`document.getElementById('ta1').focus(); true`);
  // 先真实点一下 textarea，确保页面/元素都拿到焦点（headless 下 insertText 需要）
  const pt = await ev(`(()=>{const t=document.getElementById('ta1');if(!t)return null;
    const r=t.getBoundingClientRect();
    return {x:Math.round(r.x+r.width/2), y:Math.round(r.y+r.height/2)};})()`);
  if (pt) {
    await send('Input.dispatchMouseEvent', { type: 'mousePressed', x: pt.x, y: pt.y, button: 'left', clickCount: 1 });
    await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: pt.x, y: pt.y, button: 'left', clickCount: 1 });
    await sleep(250);
    await ev(`document.getElementById('ta1').focus(); true`);
  }
  const h0 = await ev(`Math.round(document.getElementById('ta1').getBoundingClientRect().height)`);
  await send('Input.insertText', { text: '顾客要配一副蔡司1.67非球面，右眼负三百度散光五十轴位一百七十五' });
  await sleep(500);
  const after = await ev(`(()=>{const e=document.getElementById('ta1');if(!e)return null;
    return {h:Math.round(e.getBoundingClientRect().height), v:e.value.length,
      fsz:getComputedStyle(e).fieldSizing};})()`);
  t('真实键盘输入生效', !!after && after.v > 20, JSON.stringify(after));
  t('输入框自动长高', !!after && after.h > h0, h0 + ' -> ' + (after && after.h));
  t('field-sizing 生效', !!after && after.fsz === 'content', after && after.fsz);
  pb = await ev(`getComputedStyle(document.getElementById('right1')).display`);
  sb = await ev(`getComputedStyle(document.getElementById('send1')).display`);
  t('有字时 ➕ 隐藏', pb === 'none', pb);
  t('有字时 ➤ 显示', sb !== 'none', sb);

  // --- 4) ➕ 面板：相机/相册 + 旋转 45° ---
  await ev(`document.getElementById('ta1').value='';syncRight(document.getElementById('ta1'));true`);
  await sleep(200);
  await ev(`document.getElementById('right1').click();true`);
  await sleep(300);
  const pp = await ev(`getComputedStyle(document.querySelector('.plus-panel')).display`);
  t('➕ 展开面板', pp !== 'none', pp);
  const rot = await ev(`document.getElementById('right1').classList.contains('on')`);
  t('➕ 旋转 45°', rot === true, String(rot));
  const ppItems = await ev(`[...document.querySelectorAll('.pp-label')].map(e=>e.textContent)`);
  t('面板含相机/相册', JSON.stringify(ppItems) === '["相机","相册"]', JSON.stringify(ppItems));
  // 再点收起
  await ev(`document.getElementById('right1').click();true`);
  await sleep(250);
  const pp2 = await ev(`getComputedStyle(document.querySelector('.plus-panel')).display`);
  t('➕ 再点收起', pp2 === 'none', pp2);

  // --- 5) 键盘↔语音 来回切换（用户反复确认过的路径）---
  await ev(`document.querySelector('.mode-btn').click();true`);
  await sleep(300);
  let vm = await ev(`document.querySelector('.screen').classList.contains('voice-mode')`);
  let holdVis = await ev(`getComputedStyle(document.querySelector('.hold-layer')).display`);
  t('切到语音态', vm === true, String(vm));
  t('按住说话层出现', holdVis !== 'none', holdVis);
  // 语音态下什么都不做，直接切回
  await ev(`document.querySelector('.mode-btn').click();true`);
  await sleep(300);
  vm = await ev(`document.querySelector('.screen').classList.contains('voice-mode')`);
  holdVis = await ev(`getComputedStyle(document.querySelector('.hold-layer')).display`);
  t('切回键盘态', vm === false, String(vm));
  t('按住说话层隐藏', holdVis === 'none', holdVis);
  const taVis = await ev(`getComputedStyle(document.getElementById('ta1')).visibility`);
  t('textarea 恢复可见', taVis === 'visible', taVis);
  // 切回后 ➕/➤ 状态必须是重算过的（不能残留语音态结果）
  const pb2 = await ev(`getComputedStyle(document.getElementById('right1')).display`);
  t('切回后 ➕ 状态正确', pb2 !== 'none', pb2);

  // 带字切语音→切回（验证 syncRight 被调用）
  await ev(`document.getElementById('ta1').value='测试带字切换';syncRight(document.getElementById('ta1'));true`);
  await sleep(200);
  await ev(`document.querySelector('.mode-btn').click();true`); await sleep(250);
  await ev(`document.querySelector('.mode-btn').click();true`); await sleep(250);
  const pb3 = await ev(`getComputedStyle(document.getElementById('right1')).display`);
  const sb3 = await ev(`getComputedStyle(document.getElementById('send1')).display`);
  t('带字切回后 ➕ 隐藏', pb3 === 'none', pb3);
  t('带字切回后 ➤ 显示', sb3 !== 'none', sb3);
  await ev(`document.getElementById('ta1').value='';syncRight(document.getElementById('ta1'));true`);

  // --- 6) 手势：左滑切键盘 / 右滑取消 / 上滑取消 ---
  await ev(`document.querySelector('.mode-btn').click();true`); await sleep(250);
  await ev(`holdStart(document.querySelector('.hold-layer'),{clientX:200,clientY:400,preventDefault:function(){}});true`);
  let rec = await ev(`document.querySelector('.screen').classList.contains('recording')`);
  t('按住开始录音', rec === true, String(rec));
  let hh = await ev(`document.querySelector('.hold-hint').classList.contains('on')`);
  t('松开发送提示出现', hh === true, String(hh));
  // 左滑
  await ev(`holdMove({clientX:140,clientY:400,preventDefault:function(){}});true`);
  const dir = await ev(`document.querySelector('.hold-layer').getAttribute('data-dir')`);
  t('左滑识别为 left', dir === 'left', String(dir));
  const tipL = await ev(`(()=>{const e=document.querySelector('.hold-layer .tip');return e?e.textContent:'';})()`);
  t('左滑提示切键盘', dir === 'left' && tipL.length > 0, dir + ' | ' + tipL);
  await ev(`holdEnd();true`);
  vm = await ev(`document.querySelector('.screen').classList.contains('voice-mode')`);
  t('左滑松手切回键盘', vm === false, String(vm));

  // 上滑取消
  await ev(`document.querySelector('.mode-btn').click();true`); await sleep(250);
  await ev(`holdStart(document.querySelector('.hold-layer'),{clientX:200,clientY:400,preventDefault:function(){}});
             holdMove({clientX:200,clientY:360,preventDefault:function(){}});true`);
  const dirUp = await ev(`document.querySelector('.hold-layer').getAttribute('data-dir')`);
  t('上滑识别为 up', dirUp === 'up', String(dirUp));
  await ev(`holdEnd();true`);
  const toastTxt = await ev(`(()=>{const t=document.querySelector('.screen .mini-toast');return t&&getComputedStyle(t).display!=='none'?t.textContent:'';})()`);
  t('上滑松手提示已取消', toastTxt.indexOf('取消') > -1, toastTxt);
  // 切回键盘收尾
  vm = await ev(`document.querySelector('.screen').classList.contains('voice-mode')`);
  if (vm) await ev(`document.querySelector('.mode-btn').click();true`);

  // --- 7) 渲染健康度 ---
  t('无 undefined', txt.indexOf('undefined') === -1);
  t('无 NaN', !/\bNaN\b/.test(txt));
  t('无 [object Object]', txt.indexOf('[object Object]') === -1);
  const ov = await ev(`(()=>{const bad=[];document.querySelectorAll('.screen,.card,.bubble,.input-bar,.rx-box').forEach(e=>{
      if(e.scrollWidth>e.clientWidth+6) bad.push(e.className);});return bad.slice(0,5);})()`);
  t('无横向溢出', ov.length === 0, JSON.stringify(ov));
  const docOv = await ev('document.documentElement.scrollWidth > window.innerWidth+2');
  t('文档不横滚', docOv === false, String(docOv));
  t('0 JS 错误', errs.length === 0, JSON.stringify(errs.slice(0, 3)));

  console.log(T.join('\n'));
  const f = T.filter(x => x.startsWith('FAIL'));
  console.log('\n=== chat v3: ' + (T.length - f.length) + '/' + T.length + ' PASS, errs=' + JSON.stringify(errs.slice(0,3)) + ' ===');
  sock.close(); child.kill(); process.exit(0);
})();
