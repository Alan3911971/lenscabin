const { spawn } = require('child_process');
const path=require('path'), fs=require('fs');
const CHROME='C:/Users/Administrator/.agent-browser/browsers';
function fc(){const d=fs.readdirSync(CHROME).filter(x=>x.startsWith('chrome-')).sort().pop();return path.join(CHROME,d,'chrome.exe');}
const PORT=9511;
const BASE='https://lenscabin.com/storeapp/';
const child=spawn(fc(),['--headless=new',`--remote-debugging-port=${PORT}`,'--no-sandbox','--disable-gpu','--disable-web-security','about:blank'],{stdio:'ignore'});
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
  if(g.method==='Runtime.exceptionThrown')errs.push('EXC:'+(g.params.exceptionDetails.exception?.description||'').slice(0,150));
  if(g.method==='Log.entryAdded'&&g.params.entry.level==='error')errs.push('LOG:'+g.params.entry.text.slice(0,150));});
 await send('Runtime.enable');await send('Log.enable');await send('Page.enable');
 const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});return r.result?.result?.value;};
 const T=[];const t=(n,ok,d='')=>T.push((ok?'PASS':'FAIL')+' | '+n+(d?' | '+d:''));

 // 1) 登录页
 errs.length=0;
 await send('Page.navigate',{url:BASE+'login.html'});
 await sleep(1500);
 t('登录页加载', (await ev('document.body.innerText')).includes('LensCabin 店员端'));
 t('登录页0错误', errs.length===0, JSON.stringify(errs));

 // 2) 填账号密码并点登录
 await ev(`document.getElementById('u').value='sjdz';document.getElementById('p').value='admin321';document.getElementById('go').click();`);
 await sleep(2500);
 const url1=await ev('location.pathname');
 t('登录后跳todo', url1.indexOf('todo')>=0, url1);
 const tokLen=await ev(`(localStorage.getItem('lc_app_token')||'').length`);
 t('token已存localStorage', tokLen>50, 'len='+tokLen);

 // 3) todo 页 —— 真实数据
 errs.length=0;
 await send('Page.navigate',{url:BASE+'todo.html'});
 await sleep(2200);
 const todoTxt=await ev('document.body.innerText');
 t('todo有真实数据', todoTxt.includes('待发货')&&todoTxt.includes('待加工')&&todoTxt.length>300, 'len='+todoTxt.length);
 t('todo数字非0', /待加工\s*5\d|5\d/.test(todoTxt)||todoTxt.includes('56')||todoTxt.includes('54'));
 t('todo有真实单号', /\b[A-Z]{2}\d{10,}/.test(todoTxt), (todoTxt.match(/\b[A-Z]{2}\d{10,}/)||[''])[0]);
 t('todo无undefined', !todoTxt.includes('undefined'));
 t('todo 0错误', errs.length===0, JSON.stringify(errs));

 // 4) 加工台
 errs.length=0;
 await send('Page.navigate',{url:BASE+'processing.html'});
 await sleep(2200);
 const pTxt=await ev('document.body.innerText');
 t('加工台有数据', pTxt.includes('待加工')&&pTxt.length>200, 'len='+pTxt.length);
 t('加工台显示加工状态', pTxt.includes('待加工')||pTxt.includes('加工中')||pTxt.includes('待取货'));
 t('加工台0错误', errs.length===0, JSON.stringify(errs));

 // 5) 记录页
 errs.length=0;
 await send('Page.navigate',{url:BASE+'records.html'});
 await sleep(2200);
 const rTxt=await ev('document.body.innerText');
 t('记录页有数据', rTxt.length>200, 'len='+rTxt.length);
 t('记录页显示待归属', rTxt.includes('待归属')||rTxt.includes('未归属'));
 t('记录页0错误', errs.length===0, JSON.stringify(errs));

 // 6) 售后页
 errs.length=0;
 await send('Page.navigate',{url:BASE+'refunds.html'});
 await sleep(2200);
 const fTxt=await ev('document.body.innerText');
 t('售后页有数据', fTxt.length>200, 'len='+fTxt.length);
 t('售后页显示真实类型', fTxt.includes('退货退款')||fTxt.includes('仅退款')||fTxt.includes('常规售后'));
 t('售后页0错误', errs.length===0, JSON.stringify(errs));

 // 7) 我的页
 errs.length=0;
 await send('Page.navigate',{url:BASE+'me.html'});
 await sleep(2200);
 const mTxt=await ev('document.body.innerText');
 t('我的页有数据', mTxt.includes('我的业绩')&&mTxt.includes('我的权限'));
 t('我的页显示姓名', mTxt.includes('店长张'));
 t('我的页0错误', errs.length===0, JSON.stringify(errs));

 // 8) 发货页
 errs.length=0;
 await send('Page.navigate',{url:BASE+'ship.html'});
 await sleep(2200);
 const sTxt=await ev('document.body.innerText');
 t('发货页有数据或空态', sTxt.length>150, 'len='+sTxt.length);
 t('发货页0错误', errs.length===0, JSON.stringify(errs));

 // 9) 手动开单页
 errs.length=0;
 await send('Page.navigate',{url:BASE+'order.html'});
 await sleep(2000);
 const oTxt=await ev('document.body.innerText');
 t('开单页有表单', oTxt.includes('顾客')&&oTxt.includes('处方')&&oTxt.includes('商品'));
 t('开单页套餐显未配置', oTxt.includes('暂未配置套餐'));
 t('开单页券显暂无可用', oTxt.includes('暂无可用券'));
 t('开单页0错误', errs.length===0, JSON.stringify(errs));

 console.log(T.join('\n'));
 const f=T.filter(x=>x.startsWith('FAIL'));
 console.log('\n=== 真实联调 '+(T.length-f.length)+'/'+T.length+' PASS ===');
 sock.close();child.kill();process.exit(0);
})();
