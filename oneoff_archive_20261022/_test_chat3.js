const { spawn } = require('child_process');
const path=require('path'), fs=require('fs');
const CHROME='C:/Users/Administrator/.agent-browser/browsers';
function fc(){const d=fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop();return path.join(CHROME,d,'chrome.exe');}
const PORT=9411;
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
 await send('Page.navigate',{url:'file:///'+path.resolve('_design_app_chat2.html').replace(/\\/g,'/')});
 await sleep(1800);
 const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});return r.result?.result?.value;};
 const T=[];const t=(n,ok,d='')=>T.push((ok?'PASS':'FAIL')+' | '+n+(d?' | '+d:''));

 // 找到可编辑的 textarea（屏A 的）
 const info=await ev(`(()=>{const ts=[...document.querySelectorAll('textarea')];
   return ts.map((x,i)=>({i,h:Math.round(x.getBoundingClientRect().height),
     ph:x.placeholder,vis:getComputedStyle(x).display!=='none'}));})()`);
 t('textarea存在', info.length>0, JSON.stringify(info));
 const visIdx=info.findIndex(x=>x.vis);
 t('至少一个可见textarea', visIdx>=0, JSON.stringify(info));

 if(visIdx>=0){
   // 真实聚焦 + 真实键盘输入（不用 element.value= 赋值，那绕过一切真实路径）
   await ev(`(()=>{const x=[...document.querySelectorAll('textarea')].filter(e=>getComputedStyle(e).display!=='none')[0];
     window.__ta=x; x.focus(); return true;})()`);
   const h0=await ev(`Math.round(window.__ta.getBoundingClientRect().height)`);
   await send('Input.insertText',{text:'顾客要配一副蔡司1.67非球面，右眼负三百度散光五十轴位一百七十五'});
   await sleep(400);
   const after=await ev(`({h:Math.round(window.__ta.getBoundingClientRect().height),v:window.__ta.value.length,
     fsz:getComputedStyle(window.__ta).fieldSizing})`);
   t('真实键盘输入生效', after.v>20, 'len='+after.v);
   t('输入后高度增长', after.h>h0, h0+' -> '+after.h);
   t('field-sizing生效', after.fsz==='content', after.fsz);

   // 多行
   await send('Input.insertText',{text:'\n第二行内容测试'});
   await sleep(400);
   const after2=await ev(`({h:Math.round(window.__ta.getBoundingClientRect().height),lines:window.__ta.value.split('\\n').length})`);
   t('换行后继续增长', after2.h>=after.h, after.h+' -> '+after2.h+' lines='+after2.lines);

   // 右侧按钮应为 ➤ 而非 ➕
   // 正确元素：.plus-btn / .send-btn（之前 [class*=plus] 抓到的是 .plus-panel）
   const pb=await ev(`(()=>{const e=document.getElementById('right1');return e?{d:getComputedStyle(e).display,t:e.textContent.trim()}:null;})()`);
   const sb=await ev(`(()=>{const e=window.__ta.closest('.screen').querySelector('.send-btn');return e?{d:getComputedStyle(e).display,t:e.textContent.trim()}:null;})()`);
   t('有字时➕隐藏', pb && pb.d==='none', JSON.stringify(pb));
   t('有字时➤显示', sb && sb.d!=='none' && sb.t==='➤', JSON.stringify(sb));

   // 清空后应回到 ➕
   await ev(`window.__ta.value='';window.__ta.dispatchEvent(new Event('input',{bubbles:true}));`);
   await sleep(300);
   const pb2=await ev(`(()=>{const e=document.getElementById('right1');return e?{d:getComputedStyle(e).display}:null;})()`);
   const sb2=await ev(`(()=>{const e=window.__ta.closest('.screen').querySelector('.send-btn');return e?{d:getComputedStyle(e).display}:null;})()`);
   t('清空后➕恢复', pb2 && pb2.d!=='none', JSON.stringify(pb2));
   t('清空后➤隐藏', sb2 && sb2.d==='none', JSON.stringify(sb2));
 }

 console.log(T.join('\n'));
 const f=T.filter(x=>x.startsWith('FAIL'));
 console.log('\n=== chat2 输入链路: '+(T.length-f.length)+'/'+T.length+' PASS, errs='+JSON.stringify(errs)+' ===');
 sock.close();child.kill();process.exit(0);
})();
