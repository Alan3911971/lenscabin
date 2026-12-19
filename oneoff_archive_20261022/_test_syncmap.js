const { spawn } = require('child_process');
const path = require('path');
const os = require('os');
const fs = require('fs');
const CHROME = 'C:/Users/Administrator/.agent-browser/browsers';
function findChrome(){
  const d = fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop();
  return path.join(CHROME, d, 'chrome.exe');
}
const PORT = 9331;
const child = spawn(findChrome(), [
  '--headless=new', `--remote-debugging-port=${PORT}`, '--no-sandbox',
  '--disable-gpu', '--disable-dev-shm-usage', '--allow-file-access-from-files',
  'about:blank'
], { stdio: 'ignore' });

const sleep = ms => new Promise(r => setTimeout(r, ms));
(async () => {
  let ws = null;
  for (let i=0;i<40 && !ws;i++){
    await sleep(300);
    try {
      const r = await fetch(`http://127.0.0.1:${PORT}/json/list`);
      const list = await r.json();
      const pg = list.find(t=>t.type==='page');
      if (pg) ws = pg.webSocketDebuggerUrl;
    } catch(e){}
  }
  if(!ws){ console.log('NO_WS'); child.kill(); process.exit(1); }
  const WebSocket = require('ws');
  let sock;
  try { sock = new WebSocket(ws); } catch(e){
    console.log('NO_WS_MODULE'); child.kill(); process.exit(1);
  }
  const waiters = new Map();
  let id = 0;
  sock.on('message', m => {
    const msg = JSON.parse(m);
    if (msg.id && waiters.has(msg.id)) { waiters.get(msg.id)(msg); waiters.delete(msg.id); }
  });
  await new Promise(r => sock.on('open', r));
  function send(method, params={}) {
    const mid = ++id;
    return new Promise(res => { waiters.set(mid, res); sock.send(JSON.stringify({id:mid, method, params})); });
  }
  const errs = [];
  await send('Runtime.enable');
  await send('Log.enable');
  await send('Page.enable');
  sock.on('message', m => {
    const msg = JSON.parse(m);
    if (msg.method === 'Runtime.exceptionThrown') errs.push(msg.params.exceptionDetails.text + ' ' + (msg.params.exceptionDetails.exception?.description||''));
    if (msg.method === 'Log.entryAdded' && msg.params.entry.level === 'error') errs.push('LOG: ' + msg.params.entry.text);
  });

  const fileUrl = 'file:///' + path.resolve('_app_data_sync_map.html').replace(/\\/g,'/');
  await send('Page.navigate', { url: fileUrl });
  await sleep(1800);
  const ev = async expr => {
    const r = await send('Runtime.evaluate', { expression: expr, returnByValue: true });
    return r.result?.result?.value;
  };
  const out = {};
  out.title = await ev('document.title');
  out.h2 = await ev('[...document.querySelectorAll("h2")].map(x=>x.textContent.trim())');
  out.tables = await ev('document.querySelectorAll("table").length');
  out.rows = await ev('document.querySelectorAll("tr").length');
  out.cards = await ev('document.querySelectorAll(".card").length');
  out.alerts = await ev('document.querySelectorAll(".alert").length');
  out.badTags = await ev(`(()=>{const t=document.body.innerText;
     const bad=[];
     if(t.includes('undefined')) bad.push('literal undefined');
     if(t.includes('NaN')) bad.push('NaN');
     if(t.includes('[object Object]')) bad.push('[object Object]');
     return bad;})()`);
  // 溢出检查
  out.overflow = await ev(`(()=>{const bad=[];document.querySelectorAll('table,div.card').forEach(e=>{
     if(e.scrollWidth>e.clientWidth+4) bad.push((e.className||e.tagName)+' '+e.scrollWidth+'>'+e.clientWidth);});
     return bad.slice(0,6);})()`);
  out.docScrollX = await ev('document.documentElement.scrollWidth > window.innerWidth+2');
  out.bodyLen = await ev('document.body.innerText.length');
  out.errs = errs;
  console.log(JSON.stringify(out, null, 1));
  sock.close(); child.kill();
  process.exit(0);
})();
