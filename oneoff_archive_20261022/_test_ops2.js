const { spawn } = require('child_process');
const path = require('path'), fs = require('fs');
const CHROME='C:/Users/Administrator/.agent-browser/browsers';
function fc(){const d=fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop();return path.join(CHROME,d,'chrome.exe');}
const PORT=9332;
const child=spawn(fc(),['--headless=new',`--remote-debugging-port=${PORT}`,'--no-sandbox','--disable-gpu','--allow-file-access-from-files','about:blank'],{stdio:'ignore'});
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
(async()=>{
 let ws=null;
 for(let i=0;i<40&&!ws;i++){await sleep(300);
  try{const r=await fetch(`http://127.0.0.1:${PORT}/json/list`);const l=await r.json();
   const p=l.find(t=>t.type==='page'); if(p) ws=p.webSocketDebuggerUrl;}catch(e){}}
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
 await send('Page.navigate',{url:'file:///'+path.resolve('_design_app_ops.html').replace(/\\/g,'/')});
 await sleep(1600);
 const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});return r.result?.result?.value;};
 const T=[];
 const t=(n,ok,d='')=>T.push((ok?'PASS':'FAIL')+' | '+n+(d?' | '+d:''));

 // 1 售后类型 6 枚举
 const types=await ev(`[...document.querySelectorAll('#vdType .v')].map(e=>e.textContent.replace(/\\s+/g,''))`);
 t('售后类型6枚举', types.length===6, JSON.stringify(types));
 t('类型无编造词', !types.join().includes('质量问题')&&!types.join().includes('个人后悔')&&!types.join().includes('部分缺失'));

 // 2 全页无编造词（推送工厂/个人后悔等）
 const txt=await ev('document.body.innerText');
 for(const w of ['推送工厂','送工厂','提交工厂','个人后悔','部分缺失'])
   t('无残留:'+w, !txt.includes(w));
 // 「门店自担/厂家承担」只允许以"字段不存在"的否定说明出现，不允许作为可选项
 t('无自担/承担选项', !/[<>"'][^<>"']*(门店自担|厂家承担)[^<>"']*[>"]/.test(
     require('fs').readFileSync('_design_app_ops.html','utf8')) ||
   (txt.includes('没有"门店自担 / 厂家承担"这个字段') && !txt.includes('判为个人后悔')));

 // 3 refund_type 三方向
 const vd=await ev(`[...document.querySelectorAll('#vd .v')].map(e=>e.textContent.replace(/\\s+/g,''))`);
 t('处理方向3项', vd.length===3, JSON.stringify(vd));

 // 4 点击类型 -> 提示随类型变
 await ev(`document.querySelectorAll('#vdType .v')[1].click()`);
 const h1=await ev(`document.getElementById('rfhint').innerText`);
 t('类型联动提示', h1.includes('寄回'), h1);
 await ev(`document.querySelectorAll('#vdType .v')[2].click()`);
 const h2=await ev(`document.getElementById('rfhint').innerText`);
 t('度数重配提示', h2.includes('重配'), h2);

 // 5 选换货 -> 金额置 0
 await ev(`document.querySelectorAll('#vd .v')[1].click()`);
 const amt=await ev(`document.getElementById('rfamt3').value`);
 t('换货金额=0', amt==='0.00', amt);
 // 6 选仅退款 -> 金额不被自动改
 await ev(`document.getElementById('rfamt3').value='0.00'`);
 await ev(`document.querySelectorAll('#vd .v')[2].click()`);
 const amt2=await ev(`document.getElementById('rfamt3').value`);
 t('仅退款不代填金额', amt2==='0.00', amt2);

 // 7 发货判据说明存在
 t('发货判据说明', txt.includes('PENDING_DELIVERY'));
 t('处方空值说明', txt.includes('处方未录入') && txt.includes('只有 2 单'));

 // 8 无 undefined/NaN
 t('无undefined', !txt.includes('undefined'));
 t('无NaN', !txt.includes('NaN'));

 // 9 溢出
 const ov=await ev(`(()=>{const bad=[];document.querySelectorAll('.screen,.note,.card,.ocard').forEach(e=>{if(e.scrollWidth>e.clientWidth+4)bad.push(e.className);});return bad.slice(0,5);})()`);
 t('无横向溢出', ov.length===0, JSON.stringify(ov));

 // 10 所有按钮可点
 const btns=await ev(`[...document.querySelectorAll('button,.b,.t,.chip,.e,.v,.c,.go')].filter(e=>getComputedStyle(e).display!=='none').length`);
 t('可交互元素数>50', btns>50, String(btns));

 console.log(T.join('\n'));
 const fail=T.filter(x=>x.startsWith('FAIL'));
 console.log('\n=== '+(T.length-fail.length)+'/'+T.length+' PASS, errs='+JSON.stringify(errs)+' ===');
 sock.close();child.kill();process.exit(0);
})();
