const { spawn } = require('child_process');
const path=require('path'), fs=require('fs');
const CHROME='C:/Users/Administrator/.agent-browser/browsers';
function fc(){const d=fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop();return path.join(CHROME,d,'chrome.exe');}
const PORT=9380;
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
 await send('Page.navigate',{url:'file:///'+path.resolve('_design_app_proc3.html').replace(/\\/g,'/')});
 await sleep(1700);
 const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});return r.result?.result?.value;};
 const T=[];const t=(n,ok,d='')=>T.push((ok?'PASS':'FAIL')+' | '+n+(d?' | '+d:''));
 const txt=await ev('document.body.innerText');
 const src=fs.readFileSync('_design_app_proc3.html','utf8');

 // 「推送工厂」只允许以否定说明出现（不是按钮/不是操作项）
 const asButton=await ev(`(()=>{const bad=[];
   document.querySelectorAll('button,.b,.t,.v,.m,.act').forEach(function(e){
     if(/推送工厂|送工厂|提交工厂/.test(e.textContent) && !/不是|没有|改掉|不存在/.test(e.textContent)) bad.push(e.textContent.trim().slice(0,40));});
   return bad;})()`);
 t('无推送工厂按钮', asButton.length===0, JSON.stringify(asButton));
 t('本店自加工声明', txt.includes('本店自己加工'));

 // 外包方必须是自由文本 input（不是下拉塞演示数据）
 const whoTag=await ev(`(()=>{const e=document.getElementById('who3');return e?e.tagName:'NOT_FOUND';})()`);
 t('外包方是自由输入', whoTag==='INPUT', whoTag);
 const demoInSelect=await ev(`(()=>{const bad=[];
   document.querySelectorAll('select option').forEach(function(o){if(/Demo眼镜工厂/.test(o.textContent))bad.push(o.textContent);});
   return bad;})()`);
 t('下拉里无演示工厂', demoInSelect.length===0, JSON.stringify(demoInSelect));

 // 必须先切到"外包"态（outF 默认 display:none，不打开点 ok3 无意义）
 await ev(`document.getElementById('tg3').click()`);
 const outVisible=await ev(`getComputedStyle(document.getElementById('outF')).display!=='none'`);
 t('切外包后表单出现', outVisible===true, String(outVisible));

 // 演示数据校验：填 Demo眼镜工厂 应被拦
 await ev(`document.getElementById('who3').value='Demo眼镜工厂';document.getElementById('cost3').value='30';document.getElementById('why3').selectedIndex=1;`);
 await ev(`document.getElementById('ok3').click();`);
 const toastTxt=await ev(`(()=>{const t=document.getElementById('ok3').closest('.screen').querySelector('.mini-toast');return t&&getComputedStyle(t).display!=='none'?t.textContent:'';})()`);
 t('演示工厂被拦截', toastTxt.includes('演示数据'), toastTxt);

 // 单价非数字被拦
 await ev(`document.getElementById('who3').value='河西老张磨片';document.getElementById('cost3').value='abc';`);
 await ev(`document.getElementById('ok3').click();`);
 const t2=await ev(`(()=>{const t=document.getElementById('ok3').closest('.screen').querySelector('.mini-toast');return t&&getComputedStyle(t).display!=='none'?t.textContent:'';})()`);
 t('非数字单价被拦', t2.includes('数字'), t2);

 // 切回本店态
 await ev(`document.getElementById('tg3').click()`);
 const backOwn=await ev(`getComputedStyle(document.getElementById('outF')).display==='none' && getComputedStyle(document.getElementById('ownF')).display!=='none'`);
 t('可切回本店自加工', backOwn===true, String(backOwn));

 // 加工判据仍是商品 need_processing 勾选框
 t('加工判据=商品勾选框', txt.includes('需要加工')&&(txt.includes('勾')||txt.includes('need_processing')));

 const ov=await ev(`(()=>{const bad=[];document.querySelectorAll('.screen,.note,.out,.pcard').forEach(e=>{if(e.scrollWidth>e.clientWidth+5)bad.push(e.className);});return bad.slice(0,5);})()`);
 t('无横向溢出', ov.length===0, JSON.stringify(ov));

 console.log(T.join('\n'));
 const f=T.filter(x=>x.startsWith('FAIL'));
 console.log('\n=== proc3: '+(T.length-f.length)+'/'+T.length+' PASS, errs='+JSON.stringify(errs)+' ===');
 sock.close();child.kill();process.exit(0);
})();
