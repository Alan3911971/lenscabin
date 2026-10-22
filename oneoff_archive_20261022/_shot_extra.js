// 补关键交互态截图：发货扫码、售后类型选择、订单表格
const { spawn } = require('child_process');
const path = require('path'), fs = require('fs');
const CHROME = 'C:/Users/Administrator/.agent-browser/browsers';
function fc(){ const d = fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop(); return path.join(CHROME, d, 'chrome.exe'); }
const PORT = 9711;
const OUT = 'D:/workspace-java/lenscabin-platform/_shots';
const child = spawn(fc(), ['--headless=new', `--remote-debugging-port=${PORT}`, '--no-sandbox', '--disable-gpu', 'about:blank'], { stdio: 'ignore' });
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
  const ev = async e => { const r = await send('Runtime.evaluate', { expression: e, returnByValue: true }); return r.result?.result?.value; };
  await send('Runtime.enable'); await send('Page.enable');
  const shot = async n => { const r = await send('Page.captureScreenshot', { format: 'png' });
    fs.writeFileSync(`${OUT}/${n}.png`, Buffer.from(r.result.data, 'base64')); console.log('saved', n); };
  await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });
  const BASE = 'https://lenscabin.com/storeapp/';
  await send('Page.navigate', { url: BASE + 'login.html' }); await sleep(1600);
  await ev(`document.getElementById('u').value='sjdz';document.getElementById('p').value='admin321';document.getElementById('go').click()`);
  await sleep(2600);

  // 1) 售后：选一个类型 + 方向，看联动提示
  await send('Page.navigate', { url: BASE + 'refunds.html' }); await sleep(2400);
  const hasVd = await ev(`!!document.getElementById('vdType')`);
  console.log('售后有 vdType:', hasVd);
  if (hasVd) {
    await ev(`document.querySelectorAll('#vdType .v')[1].click()`); await sleep(500);
    await ev(`document.getElementById('rfrm3').value='镜片运输压碎，已拍开箱照';document.getElementById('rfrm3').dispatchEvent(new Event('input'))`);
    await sleep(400);
    await shot('live_refunds_verdict');
  }

  // 2) 发货：找一个 PENDING_DELIVERY 订单进详情（库里可能 0 单，则用扫货态）
  await send('Page.navigate', { url: BASE + 'ship.html' }); await sleep(2400);
  await shot('live_ship_empty');

  // 3) 手动开单：加两件商品看金额算法
  await send('Page.navigate', { url: BASE + 'order.html' }); await sleep(2200);
  await ev(`(function(){
    var tb=document.getElementById('items1');
    if(!tb) return;
    tb.innerHTML =
      '<tr><td></td><td class="nm"><div class="nm-t">醋酸板材深棕方框</div><div class="sub">¥380</div></td>'+
      '<td><input value="380"></td><td><input value="1"></td><td>¥380.00</td>'+
      '<td><input value="100"></td><td class="del">✕</td></tr>'+
      '<tr><td class="no-lock">🔒</td><td class="nm"><div class="nm-t">蔡司 1.67 非球面钻膜</div><div class="sub">¥598 · 不参与打折</div></td>'+
      '<td><input value="598"></td><td><input value="1"></td><td>¥598.00</td>'+
      '<td><input value="100" disabled></td><td class="del">✕</td></tr>';
    if (typeof calc==='function') calc(1);
  })()`);
  await sleep(700);
  await ev(`document.querySelector('#man1 .scroll') && (document.querySelector('#man1 .scroll').scrollTop = 520)`);
  await sleep(400);
  await shot('live_order_calc');
  console.log('done');
  sock.close(); child.kill(); process.exit(0);
})();
