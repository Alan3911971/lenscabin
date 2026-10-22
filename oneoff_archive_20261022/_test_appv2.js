const { spawn } = require('child_process');
const path=require('path'), fs=require('fs');
const CHROME='C:/Users/Administrator/.agent-browser/browsers';
function fc(){const d=fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop();return path.join(CHROME,d,'chrome.exe');}
const PORT=9501;
const BASE=process.argv[2]||'file:///'+path.resolve('_app_v2').replace(/\\/g,'/');
const PAGES=['login.html','todo.html','ship.html','processing.html','records.html','refunds.html','me.html','chat.html','order.html','orders.html'];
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
  if(g.method==='Runtime.exceptionThrown')errs.push('EXC:'+(g.params.exceptionDetails.exception?.description||g.params.exceptionDetails.text).slice(0,120));
  if(g.method==='Log.entryAdded'&&g.params.entry.level==='error')errs.push('LOG:'+g.params.entry.text.slice(0,120));});
 await send('Runtime.enable');await send('Log.enable');await send('Page.enable');
 const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true,awaitPromise:false});return r.result?.result?.value;};
 const T=[];const t=(n,ok,d='')=>T.push((ok?'PASS':'FAIL')+' | '+n+(d?' | '+d:''));

 for(const pg of PAGES){
   errs.length=0;
   await send('Page.navigate',{url:BASE+'/'+pg});
   await sleep(1100);
   const info=await ev(`(()=>{
     const t=document.body.innerText;
     return {
       len:t.length,
       hasUndef:t.includes('undefined'),
       hasNaN:/\\bNaN\\b/.test(t),
       hasObj:t.includes('[object Object]'),
       hasNull:t.includes('null'),
       overflow:(()=>{const bad=[];document.querySelectorAll('*').forEach(e=>{
          if(e.scrollWidth>e.clientWidth+8 && getComputedStyle(e).overflowX==='visible') bad.push(e.tagName+'.'+(e.className||'').toString().slice(0,20));});
         return bad.slice(0,3);})(),
       docScroll:document.documentElement.scrollWidth>window.innerWidth+2,
       scripts:(document.querySelectorAll('script').length),
       appCss:!!document.querySelector('link[href*=app.css]'),
       appJs:!!document.querySelector('script[src*=app.js]')
     };})()`);
   const tag='['+pg+']';
   t(tag+' 有内容', info.len>80, 'len='+info.len);
   t(tag+' 无undefined', !info.hasUndef);
   t(tag+' 无NaN', !info.hasNaN);
   t(tag+' 无[object Object]', !info.hasObj);
   t(tag+' 无裸null', !info.hasNull);
   t(tag+' 无横向溢出', info.overflow.length===0, JSON.stringify(info.overflow));
   t(tag+' 文档不横滚', !info.docScroll);
   t(tag+' 引入app.css', info.appCss);
   t(tag+' 引入app.js', info.appJs);
   t(tag+' 0 JS错误', errs.length===0, JSON.stringify(errs));
 }
 console.log(T.join('\n'));
 const f=T.filter(x=>x.startsWith('FAIL'));
 console.log('\n=== '+(T.length-f.length)+'/'+T.length+' PASS ===');
 sock.close();child.kill();process.exit(0);
})();
