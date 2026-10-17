const { spawn } = require('child_process');
const path=require('path'), fs=require('fs');
const CHROME='C:/Users/Administrator/.agent-browser/browsers';
function fc(){const d=fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop();return path.join(CHROME,d,'chrome.exe');}
const PORT=9421;
const child=spawn(fc(),['--headless=new',`--remote-debugging-port=${PORT}`,'--no-sandbox','--disable-gpu','--allow-file-access-from-files','about:blank'],{stdio:'ignore'});
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
(async()=>{
 let ws=null;
 for(let i=0;i<40&&!ws;i++){await sleep(300);
  try{const r=await fetch(`http://127.0.0.1:${PORT}/json/list`);const l=await r.json();
   const p=l.find(t=>t.type==='page');if(p)ws=p.webSocketDebuggerUrl;}catch(e){}}
 if(!ws){console.log('NO_WS');child.kill();process.exit(1);}
 const WebSocket=require('ws');const sock=new WebSocket(ws);
 const w=new Map();let id=0;
 sock.on('message',m=>{const g=JSON.parse(m);if(g.id&&w.has(g.id)){w.get(g.id)(g);w.delete(g.id);}});
 await new Promise(r=>sock.on('open',r));
 const send=(m,p={})=>{const i=++id;return new Promise(r=>{w.set(i,r);sock.send(JSON.stringify({id:i,method:m,params:p}));});};
 const errs=[];
 sock.on('message',m=>{const g=JSON.parse(m);
  if(g.method==='Runtime.exceptionThrown')errs.push(g.params.exceptionDetails.text);
  if(g.method==='Log.entryAdded'&&g.params.entry.level==='error')errs.push('LOG:'+g.params.entry.text);});
 await send('Runtime.enable');await send('Log.enable');await send('Page.enable');
 await send('Page.navigate',{url:'file:///'+path.resolve('_app_api_plan.html').replace(/\\/g,'/')});
 await sleep(1600);
 const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});return r.result?.result?.value;};
 const T=[];const t=(n,ok,d='')=>T.push((ok?'PASS':'FAIL')+' | '+n+(d?' | '+d:''));
 const txt=await ev('document.body.innerText');
 t('页面非空', txt.length>3000, 'len='+txt.length);
 t('无undefined', !txt.includes('undefined'));
 t('无NaN', !/\bNaN\b/.test(txt));
 t('无[object Object]', !txt.includes('[object Object]'));
 t('6个章节', await ev('document.querySelectorAll("h2").length')===6, String(await ev('document.querySelectorAll("h2").length')));
 t('表格齐全', await ev('document.querySelectorAll("table").length')>=11, String(await ev('document.querySelectorAll("table").length')));
 t('复用9个', txt.includes('可��接复用')||txt.includes('可直接复用'));
 t('新建接口12个', await ev('document.querySelectorAll(".phase").length')===4);
 t('4个待拍板', txt.includes('需要你拍板'));
 // 关键事实核对
 t('99个JSON接口', txt.includes('99 个 JSON 接口'));
 t('340个路由', txt.includes('340'));
 t('PENDING_DELIVERY判据', txt.includes('PENDING_DELIVERY'));
 t('need_processing', txt.includes('need_processing'));
 t('SPEC标准确认', txt.includes('SpectacleOrderRepository'));
 // 卡片有 overflow-x:auto，内部表格宽是允许的；只测表格内容是否超出其容器
const ov=await ev(`(()=>{const bad=[];document.querySelectorAll('table').forEach(t=>{
  const w=t.parentElement; if(w && t.scrollWidth>w.clientWidth+6) bad.push('table overflow');});return bad.slice(0,5);})()`);
 t('无横向溢出', ov.length===0, JSON.stringify(ov));
 t('文档横滚', (await ev('document.documentElement.scrollWidth > window.innerWidth+2'))===false);
 console.log(T.join('\n'));
 const f=T.filter(x=>x.startsWith('FAIL'));
 console.log('\n=== '+(T.length-f.length)+'/'+T.length+' PASS, errs='+JSON.stringify(errs)+' ===');
 sock.close();child.kill();process.exit(0);
})();
