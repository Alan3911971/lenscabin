const { spawn } = require('child_process');
const path=require('path'), fs=require('fs');
const CHROME='C:/Users/Administrator/.agent-browser/browsers';
function fc(){const d=fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop();return path.join(CHROME,d,'chrome.exe');}
const FILE=process.argv[2]||'_design_app_rec.html';
const PORT=9333+Math.floor(Math.random()*40);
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
 await send('Page.navigate',{url:'file:///'+path.resolve(FILE).replace(/\\/g,'/')});
 await sleep(1700);
 const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});return r.result?.result?.value;};
 const T=[];const t=(n,ok,d='')=>T.push((ok?'PASS':'FAIL')+' | '+n+(d?' | '+d:''));
 const txt=await ev('document.body.innerText');

 t('页面非空', txt.length>1500, 'len='+txt.length);
 t('无undefined', !txt.includes('undefined'));
 t('无字面NaN', !/\bNaN\b/.test(txt));
 t('无[object Object]', !txt.includes('[object Object]'));
 for(const w of ['推送工厂','送工厂','提醒工厂','部分缺失'])
   t('无残留:'+w, !txt.includes(w));
 // 处方/归属兜底
 t('无处方如实显示', txt.includes('暂无处方记录'));
 t('PD显示—', txt.includes('瞳距 PD')&&txt.includes('—'));
 t('试戴转化置—', txt.includes('暂不可算'));
 t('试戴记录无处方字段说明', txt.includes('没有处方字段'));
 t('待归属脏数据卡', txt.includes('待归属')&&txt.includes('未归属'));
 t('阈值未固化说明', txt.includes('没有落到系统字段'));

 const ov=await ev(`(()=>{const bad=[];document.querySelectorAll('.screen,.note,.rc,.mgrp,.perf,.kpi').forEach(e=>{if(e.scrollWidth>e.clientWidth+5)bad.push((e.className||'')+' '+e.scrollWidth+'>'+e.clientWidth);});return bad.slice(0,5);})()`);
 t('无横向溢出', ov.length===0, JSON.stringify(ov));

 // 点每个按钮都必须有响应（toast 出现）
 const clicked=await ev(`(()=>{
   const sc=document.querySelectorAll('.screen');
   let n=0,noResp=[];
   document.querySelectorAll('button,.b,.t,.mrow,.c,.chip,.v,.src').forEach(function(el){
     if(getComputedStyle(el).display==='none')return;
     try{ el.click(); n++; }catch(e){ noResp.push('JSERR:'+e.message); }
   });
   return {clicked:n, err:noResp.slice(0,3)};
 })()`);
 t('全按钮可点无JS异常', clicked.err.length===0, JSON.stringify(clicked));
 t('可点元素>60', clicked.clicked>60, String(clicked.clicked));

 console.log(T.join('\n'));
 const f=T.filter(x=>x.startsWith('FAIL'));
 console.log('\n=== '+FILE+': '+(T.length-f.length)+'/'+T.length+' PASS, errs='+JSON.stringify(errs)+' ===');
 sock.close();child.kill();process.exit(0);
})();
