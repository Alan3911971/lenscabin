// 实测 ➕ 面板：点开/收起 + 布局尺寸
const http = require('http');
const { spawn } = require('child_process');
const CHROME = 'C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT = 9346;
const URL = 'file:///D:/workspace-java/lenscabin-platform/_design_app_chat2.html';
const sleep = ms => new Promise(r => setTimeout(r, ms));
const get = p => new Promise((res, rej) => {
  http.get({ host: '127.0.0.1', port: PORT, path: p }, r => {
    let d=''; r.on('data',c=>d+=c); r.on('end',()=>res(JSON.parse(d)));
  }).on('error', rej);
});

(async () => {
  const proc = spawn(CHROME, ['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
    '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_plus','about:blank'],
    { stdio:'ignore' });
  try {
    let tabs=null;
    for(let i=0;i<40;i++){ try{tabs=await get('/json/list'); if(tabs.length)break;}catch(e){} await sleep(300); }
    const WS=require('ws');
    const ws=new WS(tabs[0].webSocketDebuggerUrl,{perMessageDeflate:false});
    let id=0; const pend=new Map(); const errs=[];
    const send=(m,p)=>new Promise((res,rej)=>{const i=++id;pend.set(i,{res,rej});ws.send(JSON.stringify({id:i,method:m,params:p||{}}));});
    await new Promise(r=>ws.on('open',r));
    ws.on('message',raw=>{const m=JSON.parse(raw);
      if(m.id&&pend.has(m.id)){const p=pend.get(m.id);pend.delete(m.id);m.error?p.rej(new Error(JSON.stringify(m.error))):p.res(m.result);}
      else if(m.method==='Runtime.exceptionThrown') errs.push(m.params.exceptionDetails.text);
      else if(m.method==='Runtime.consoleAPICalled'&&m.params.type==='error') errs.push('console.error');});
    await send('Runtime.enable'); await send('Page.enable');
    await send('Page.navigate',{url:URL}); await sleep(2200);
    const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});
      if(r.exceptionDetails) throw new Error(r.exceptionDetails.text); return r.result.value;};

    const results=[];
    // 1) 屏1 默认收起
    const s1 = await ev(`(function(){
      var sc=document.querySelectorAll('.screen')[0];
      var bar=sc.querySelector('.input-bar');
      var pan=bar.querySelector('.plus-panel');
      var pb=bar.querySelector('.plus-btn');
      var box=bar.querySelector('.cmd-box');
      function vis(e){return getComputedStyle(e).display!=='none';}
      return JSON.stringify({panelVisible: vis(pan), btnVisible: vis(pb),
        items: pan.querySelectorAll('.pp-item').length,
        itemLabels: [].map.call(pan.querySelectorAll('.pp-label'),function(x){return x.textContent;}),
        barH: Math.round(bar.getBoundingClientRect().height),
        boxW: Math.round(box.getBoundingClientRect().width)});
    })()`);
    results.push(['屏1 默认收起', s1]);

    // 2) 点屏1 的 ➕ 打开面板
    const s2 = await ev(`(function(){
      var sc=document.querySelectorAll('.screen')[0];
      sc.querySelector('.plus-btn').click();
      var bar=sc.querySelector('.input-bar');
      var pan=bar.querySelector('.plus-panel');
      var pb=bar.querySelector('.plus-btn');
      function vis(e){return getComputedStyle(e).display!=='none';}
      var pr=pan.getBoundingClientRect();
      return JSON.stringify({afterClick_panelOpen: vis(pan),
        btnOnClass: pb.className.indexOf('on')>=0,
        panelH: Math.round(pr.height),
        panelBottom: Math.round(pr.bottom),
        inputTop: Math.round(bar.querySelector('.input-row').getBoundingClientRect().y),
        panelAboveInput: pr.bottom <= bar.querySelector('.input-row').getBoundingClientRect().y + 2,
        barH: Math.round(bar.getBoundingClientRect().height)});
    })()`);
    results.push(['屏1 点➕ 展开', s2]);

    // 3) 屏2 默认展开态
    const s3 = await ev(`(function(){
      var sc=document.querySelectorAll('.screen')[1];
      var bar=sc.querySelector('.input-bar');
      var pan=bar.querySelector('.plus-panel');
      function vis(e){return getComputedStyle(e).display!=='none';}
      var pr=pan.getBoundingClientRect();
      var ir=bar.querySelector('.input-row').getBoundingClientRect();
      return JSON.stringify({panelOpen: vis(pan),
        items: pan.querySelectorAll('.pp-item').length,
        labels: [].map.call(pan.querySelectorAll('.pp-label'),function(x){return x.textContent;}),
        panelH: Math.round(pr.height), panelAbove: pr.bottom<=ir.y+2,
        boxW: Math.round(bar.querySelector('.cmd-box').getBoundingClientRect().width)});
    })()`);
    results.push(['屏2 展开态', s3]);

    console.log('\n============== ➕ 面板实测 ==============');
    results.forEach(([n,d])=>{ console.log(n + ': ' + d); });
    console.log('==========================================');
    console.log('JS 错误 ' + errs.length + (errs.length? ' -> '+errs.join('|') : ''));
    ws.close();
  } finally { proc.kill(); }
})().catch(e=>{console.error('测试异常:',e.message);process.exit(1);});