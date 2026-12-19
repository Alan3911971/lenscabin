// 实测：空输入显示 ➕，输入文字后显示 ➤，清空后回到 ➕
const http = require('http');
const { spawn } = require('child_process');
const CHROME = 'C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT = 9347;
const URL = 'file:///D:/workspace-java/lenscabin-platform/_design_app_chat2.html';
const sleep = ms => new Promise(r => setTimeout(r, ms));
const get = p => new Promise((res, rej) => {
  http.get({ host:'127.0.0.1', port:PORT, path:p }, r => {
    let d=''; r.on('data',c=>d+=c); r.on('end',()=>res(JSON.parse(d)));
  }).on('error', rej);
});

(async () => {
  const proc = spawn(CHROME, ['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
    '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_sync','about:blank'],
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
    /* 与其他测试保持一致：注入语音能力，避免 enterVoice 守卫拦下 */
    await send('Page.addScriptToEvaluateOnNewDocument',{source:
      "window.SpeechRecognition=function(){};window.webkitSpeechRecognition=function(){};"
      +"if(!navigator.mediaDevices){Object.defineProperty(navigator,'mediaDevices',{value:{getUserMedia:function(){}}});}"});

    await send('Page.navigate',{url:URL}); await sleep(2000);
    const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});
      if(r.exceptionDetails) throw new Error(r.exceptionDetails.text); return r.result.value;};

    const probe = `(function(){
      var sc=document.querySelectorAll('.screen')[1];
      var ta=sc.querySelector('#ta2');
      var row=ta.closest('.input-row');
      var plus=row.querySelector('.plus-btn');
      var send2=row.querySelector('.send-btn');
      function v(e){return e? getComputedStyle(e).display!=='none' : false;}
      var box=ta.closest('.cmd-box');
      return JSON.stringify({val:ta.value, plus:v(plus), send:v(send2),
        boxW:Math.round(box.getBoundingClientRect().width),
        boxH:Math.round(box.getBoundingClientRect().height)});
    })()`;

    const out=[];
    // 1) 初始空
    out.push(['① 初始（空输入）', await ev(probe)]);

    // 2) 输入短文本
    await ev(`(function(){var ta=document.querySelectorAll('.screen')[1].querySelector('#ta2');
      ta.value='配镜'; syncRight(ta);})()`);
    await sleep(200);
    out.push(['② 输入「配镜」', await ev(probe)]);

    // 3) 输入长指令
    await ev(`(function(){var ta=document.querySelectorAll('.screen')[1].querySelector('#ta2');
      ta.value='镜片换1.74的贵80，镜架要深棕，加工费20，收998'; syncRight(ta);})()`);
    await sleep(200);
    out.push(['③ 输入长指令', await ev(probe)]);

    // 4) 清空
    await ev(`(function(){var ta=document.querySelectorAll('.screen')[1].querySelector('#ta2');
      ta.value=''; syncRight(ta);})()`);
    await sleep(200);
    out.push(['④ 清空后', await ev(probe)]);

    // 5) 只输空格（应视为空）
    await ev(`(function(){var ta=document.querySelectorAll('.screen')[1].querySelector('#ta2');
      ta.value='   '; syncRight(ta);})()`);
    await sleep(200);
    out.push(['⑤ 只输入空格', await ev(probe)]);

    // 6) 空输入时点 ➕ 应展开面板（先确保收起态）
    await ev(`(function(){var sc=document.querySelectorAll('.screen')[1];
      var ta=sc.querySelector('#ta2'); ta.value=''; syncRight(ta);
      var p=sc.querySelector('.plus-panel'); if(p.classList.contains('on')){ p.classList.remove('on'); }
      var b=sc.querySelector('.plus-btn'); if(b.classList.contains('on')){ b.classList.remove('on'); }
    })()`);
    await sleep(150);
    const pan = await ev(`(function(){
      var sc=document.querySelectorAll('.screen')[1];
      var btn=sc.querySelector('.plus-btn');
      btn.click();
      var p=btn.closest('.input-bar').querySelector('.plus-panel');
      return JSON.stringify({panelOpen: getComputedStyle(p).display!=='none',
        items:[].map.call(p.querySelectorAll('.pp-label'),function(x){return x.textContent;})});
    })()`);
    out.push(['⑥ 空输入点 ➕', pan]);

    console.log('\n============ ＋ / ➤ 互斥实测 ============');
    out.forEach(([n,d])=>console.log(n.padEnd(20)+' → '+d));
    console.log('=======================================');

    // 判定
    const P = out.map(function(x){ return JSON.parse(x[1]); });
    let pass=0;
    if(P[0].send && !P[0].plus) { console.log('① 预置文字显示➤  PASS'); pass++; } else console.log('① FAIL (val='+P[0].val+')');
    if(P[1].val && !P[1].plus && P[1].send)   { console.log('② 有输入显示➤  PASS'); pass++; } else console.log('② FAIL');
    if(P[2].val && !P[2].plus && P[2].send)   { console.log('③ 长指令显示➤  PASS'); pass++; } else console.log('③ FAIL');
    if(!P[3].val && P[3].plus && !P[3].send)  { console.log('④ 清空回到＋  PASS'); pass++; } else console.log('④ FAIL');
    if(P[4].plus && !P[4].send)  { console.log('⑤ 空格视为空显示＋  PASS'); pass++; } else console.log('⑤ FAIL');
    const p5=JSON.parse(out[5][1]);
    if(p5.panelOpen && p5.items.length===2)    { console.log('⑥ 点＋开面板  PASS'); pass++; } else console.log('⑥ FAIL');
    console.log('通过 '+pass+'/6 · JS 错误 '+errs.length);
    ws.close();
  } finally { proc.kill(); }
})().catch(e=>{console.error('测试异常:',e.message);process.exit(1);});