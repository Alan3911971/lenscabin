// 截图对比：设计稿（已确认）vs v2（我重写的）
const { spawn } = require('child_process');
const path = require('path'), fs = require('fs');
const CHROME = 'C:/Users/Administrator/.agent-browser/browsers';
function fc(){ const d = fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop(); return path.join(CHROME, d, 'chrome.exe'); }
const PORT = 9601;
const child = spawn(fc(), ['--headless=new', `--remote-debugging-port=${PORT}`, '--no-sandbox',
  '--disable-gpu', '--allow-file-access-from-files', 'about:blank'], { stdio: 'ignore' });
const sleep = ms => new Promise(r => setTimeout(r, ms));
const OUT = 'D:/workspace-java/lenscabin-platform/_shots';
fs.mkdirSync(OUT, { recursive: true });

(async () => {
  let ws = null;
  for (let i = 0; i < 40 && !ws; i++) {
    await sleep(300);
    try {
      const r = await fetch(`http://127.0.0.1:${PORT}/json/list`);
      const l = await r.json();
      const p = l.find(t => t.type === 'page');
      if (p) ws = p.webSocketDebuggerUrl;
    } catch (e) {}
  }
  const WebSocket = require('ws');
  const sock = new WebSocket(ws);
  const w = new Map(); let id = 0;
  sock.on('message', m => { const g = JSON.parse(m); if (g.id && w.has(g.id)) { w.get(g.id)(g); w.delete(g.id); } });
  await new Promise(r => sock.on('open', r));
  const send = (m, p = {}) => { const i = ++id; return new Promise(r => { w.set(i, r); sock.send(JSON.stringify({ id: i, method: m, params: p })); }); };
  const ev = async e => { const r = await send('Runtime.evaluate', { expression: e, returnByValue: true }); return r.result?.result?.value; };
  await send('Page.enable'); await send('Runtime.enable');
  const fs2 = require('fs');
  async function shot(file, clip) {
    const r = await send('Page.captureScreenshot', clip ? { format: 'png', clip: { ...clip, scale: 1 } } : { format: 'png' });
    fs2.writeFileSync(`${OUT}/${file}`, Buffer.from(r.result.data, 'base64'));
    console.log('saved', file);
  }
  const url = f => 'file:///' + path.resolve(f).replace(/\\/g, '/');

  // 1) 设计稿 ops：截三个手机里的屏1（待办）
  await send('Page.navigate', { url: url('_design_app_ops.html') });
  await sleep(1500);
  await ev('window.devicePixelRatio; document.body.style.zoom=1');
  const phones = await ev(`(()=>{const out=[];document.querySelectorAll('.phone,.screen-wrap,.device').forEach((e,i)=>{
    const r=e.getBoundingClientRect();
    if(r.width>200&&r.height>300) out.push({i,cls:e.className,x:r.x,y:r.y+window.scrollY,w:r.width,h:r.height});});
    return out.slice(0,4);})()`);
  console.log('phones:', JSON.stringify(phones));
  await shot('design_ops_full.png', { x: 0, y: 0, width: Math.min(1500, await ev('document.documentElement.scrollWidth')), height: Math.min(1400, await ev('document.documentElement.scrollHeight')) });

  // 2) 设计稿 chat2（微信式，最关键的一屏）
  await send('Page.navigate', { url: url('_design_app_chat2.html') });
  await sleep(1500);
  await shot('design_chat2_full.png', { x: 0, y: 0, width: Math.min(1500, await ev('document.documentElement.scrollWidth')), height: Math.min(1400, await ev('document.documentElement.scrollHeight')) });

  // 3) v2 todo
  await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });
  await send('Page.navigate', { url: url('_app_v2/todo.html') });
  await sleep(1400);
  await shot('v2_todo.png', { x: 0, y: 0, width: 390, height: 844 });

  // 4) v2 chat
  await send('Page.navigate', { url: url('_app_v2/chat.html') });
  await sleep(1400);
  await shot('v2_chat.png', { x: 0, y: 0, width: 390, height: 844 });

  sock.close(); child.kill(); process.exit(0);
})();
