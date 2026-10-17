const { spawn } = require('child_process');
const path=require('path'), fs=require('fs');
const CHROME='C:/Users/Administrator/.agent-browser/browsers';
function fc(){const d=fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop();return path.join(CHROME,d,'chrome.exe');}
const PORT=9391;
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
 await send('Page.navigate',{url:'file:///'+path.resolve('_design_app_manual.html').replace(/\\/g,'/')});
 await sleep(1700);
 const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});return r.result?.result?.value;};
 const T=[];const t=(n,ok,d='')=>T.push((ok?'PASS':'FAIL')+' | '+n+(d?' | '+d:''));
 const txt=await ev('document.body.innerText');

 t('页面非空', txt.length>1500, 'len='+txt.length);
 t('无undefined', !txt.includes('undefined'));
 t('无NaN', !/\bNaN\b/.test(txt));

 // 套餐 select 必须 disabled 且文案为"暂未配置"
 const pkg=await ev(`(()=>{const s=[...document.querySelectorAll('select')].find(x=>/套餐|未配置/.test(x.textContent));
   return s?{dis:s.disabled,txt:s.textContent.trim()}:null;})()`);
 t('套餐表disabled', pkg && pkg.dis===true, JSON.stringify(pkg));
 t('套餐显未配置', pkg && pkg.txt.includes('暂未配置'), pkg&&pkg.txt);

 // 优惠券 select disabled
 const cpn=await ev(`(()=>{const rows=[...document.querySelectorAll('.row')].filter(r=>/优惠券/.test(r.textContent));
   const s=rows.map(r=>r.querySelector('select')).find(Boolean);
   return s?{dis:s.disabled,txt:s.textContent.trim()}:null;})()`);
 t('券表disabled', cpn && cpn.dis===true, JSON.stringify(cpn));
 t('券显暂无可用', cpn && cpn.txt.includes('暂无可用券'), cpn&&cpn.txt);

 // 空 select 里不能有演示选项
 const demoOpts=await ev(`(()=>{const bad=[];
   document.querySelectorAll('select option').forEach(o=>{if(/商务套餐|学生套餐|渐进套餐|满1000减100|88折/.test(o.textContent))bad.push(o.textContent);});
   return bad;})()`);
 t('下拉无演示数据', demoOpts.length===0, JSON.stringify(demoOpts));

 // 商品来源说明
 t('商品来源说明', txt.includes('lc_merchant_product')&&txt.includes('lc_store_product'));
 t('双条件筛选说明', txt.includes('两个条件'));
 // 金额算法没被改坏
 t('金额行齐全', txt.includes('商品原价合计')&&txt.includes('整体折扣')&&txt.includes('实收金额'));
 // 首单优惠仍保留（唯一生效的营销配置）
 t('首单优惠保留', txt.includes('首单优惠'));

 const ov=await ev(`(()=>{const bad=[];document.querySelectorAll('.screen,.note,.sec,.sb').forEach(e=>{if(e.scrollWidth>e.clientWidth+5)bad.push(e.className);});return bad.slice(0,5);})()`);
 t('无横向溢出', ov.length===0, JSON.stringify(ov));

 const clicked=await ev(`(()=>{let n=0,err=[];
   document.querySelectorAll('button,.btn-s,.row,.tab,.t').forEach(function(el){
     if(getComputedStyle(el).display==='none')return;
     if(el.tagName==='SELECT')return;
     try{el.click();n++;}catch(e){err.push(e.message);}});
   return {clicked:n,err:err.slice(0,3)};})()`);
 t('按钮无JS异常', clicked.err.length===0, JSON.stringify(clicked));

 console.log(T.join('\n'));
 const f=T.filter(x=>x.startsWith('FAIL'));
 console.log('\n=== manual: '+(T.length-f.length)+'/'+T.length+' PASS, errs='+JSON.stringify(errs)+' ===');
 sock.close();child.kill();process.exit(0);
})();
