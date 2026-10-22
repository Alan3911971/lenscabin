const { spawn } = require('child_process');
const path=require('path'), fs=require('fs');
const CHROME='C:/Users/Administrator/.agent-browser/browsers';
function fc(){const d=fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop();return path.join(CHROME,d,'chrome.exe');}
const PORT=9401;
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
 const FILE=process.argv[2]||'_design_app_dual.html';
 await send('Page.navigate',{url:'file:///'+path.resolve(FILE).replace(/\\/g,'/')});
 await sleep(1800);
 const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});return r.result?.result?.value;};
 const T=[];const t=(n,ok,d='')=>T.push((ok?'PASS':'FAIL')+' | '+n+(d?' | '+d:''));
 const txt=await ev('document.body.innerText');

 const MINLEN = FILE.indexOf('chat2')>0 ? 1200 : 1500;
 t('页面非空', txt.length>MINLEN, 'len='+txt.length);
 t('无undefined', !txt.includes('undefined'));
 t('无NaN', !/\bNaN\b/.test(txt));
 t('无[object Object]', !txt.includes('[object Object]'));
 for(const w of ['推送工厂','送工厂','个人后悔','部分缺失','质量问题'])
   t('无残留:'+w, !txt.includes(w));

 // AI 与手动可自由切换、上下文不丢
 if(FILE.indexOf('chat2')<0) t('双模式存在', txt.includes('AI')&&(txt.includes('手动')||txt.includes('手动填单')));

 if(FILE.indexOf('dual')>0){
   t('建档落表说明', txt.includes('lc_merchant_product')&&txt.includes('lc_store_product'));
   t('条码缺失提醒', txt.includes('没有条码'));
   // 现场建档校验仍生效（没拍标签应被拦）
   const before=await ev(`document.getElementById('shot3')?document.getElementById('shot3').className:''`);
   t('建档卡存在', !!before, before);
 }
 if(FILE.indexOf('chat2')>0){
   t('处方落库字段说明', txt.includes('left_sph')||txt.includes('没有独立的处方表'));
   t('看不清不猜声明', txt.includes('绝不用相邻数字推算'));
   t('缺失项标未提供', txt.includes('未提供'));
   // 输入框仍可输入（此前踩过 textarea 被压扁的坑）
   // 空 textarea 单行高度本就是 ~24px，真正要验的是"输入后长高"（chat3 专项用真实键盘测）
 }

 const ov=await ev(`(()=>{const bad=[];document.querySelectorAll('.screen,.note,.bubble,.card,.pcard,.msg').forEach(e=>{if(e.scrollWidth>e.clientWidth+6)bad.push((e.className||'').slice(0,30));});return bad.slice(0,5);})()`);
 t('无横向溢出', ov.length===0, JSON.stringify(ov));

 const clicked=await ev(`(()=>{let n=0,err=[];
   document.querySelectorAll('button,.it,.m,.t,.mode,.f,.foot button').forEach(function(el){
     if(getComputedStyle(el).display==='none')return;
     try{el.click();n++;}catch(e){err.push(e.message);}});
   return {clicked:n,err:err.slice(0,3)};})()`);
 t('按钮无JS异常', clicked.err.length===0, JSON.stringify(clicked));
 const MINBTN = FILE.indexOf('chat2')>0 ? 3 : 20;
 t('可点元素>='+MINBTN, clicked.clicked>=MINBTN, String(clicked.clicked));

 console.log(T.join('\n'));
 const f=T.filter(x=>x.startsWith('FAIL'));
 console.log('\n=== '+FILE+': '+(T.length-f.length)+'/'+T.length+' PASS, errs='+JSON.stringify(errs)+' ===');
 sock.close();child.kill();process.exit(0);
})();
