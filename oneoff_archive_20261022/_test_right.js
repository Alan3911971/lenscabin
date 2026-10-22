// 实测：右侧按钮 ➕ ⇄ ➤ 双向切换
const http=require('http'); const {spawn}=require('child_process');
const CHROME='C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT=9350; const URL='file:///D:/workspace-java/lenscabin-platform/_design_app_chat2.html';
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const get=p=>new Promise((res,rej)=>{http.get({host:'127.0.0.1',port:PORT,path:p},r=>{let d='';r.on('data',c=>d+=c);r.on('end',()=>res(JSON.parse(d)));}).on('error',rej);});

(async()=>{
  const proc=spawn(CHROME,['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
    '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_r2','about:blank'],{stdio:'ignore'});
  try{
    let tabs=null;
    for(let i=0;i<40;i++){try{tabs=await get('/json/list');if(tabs.length)break;}catch(e){}await sleep(300);}
    const WS=require('ws');
    const ws=new WS(tabs[0].webSocketDebuggerUrl,{perMessageDeflate:false});
    let id=0;const pend=new Map();const errs=[];const logs=[];
    const send=(m,p)=>new Promise((res,rej)=>{const i=++id;pend.set(i,{res,rej});ws.send(JSON.stringify({id:i,method:m,params:p||{}}));});
    await new Promise(r=>ws.on('open',r));
    ws.on('message',raw=>{const m=JSON.parse(raw);
      if(m.id&&pend.has(m.id)){const p=pend.get(m.id);pend.delete(m.id);m.error?p.rej(new Error(JSON.stringify(m.error))):p.res(m.result);}
      else if(m.method==='Runtime.exceptionThrown')errs.push(m.params.exceptionDetails.text);
      else if(m.method==='Runtime.consoleAPICalled'){const a=(m.params.args||[]).map(x=>x.value||x.description||'').join(' ');logs.push(a);}
      else if(m.method==='Runtime.consoleAPICalled'&&m.params.type==='error')errs.push('console.error');});
    await send('Runtime.enable');await send('Page.enable');
    await send('Page.addScriptToEvaluateOnNewDocument',{source:
      "window.SpeechRecognition=function(){};window.webkitSpeechRecognition=function(){};"
      +"if(!navigator.mediaDevices){Object.defineProperty(navigator,'mediaDevices',{value:{getUserMedia:function(){}}});}"});
    await send('Page.navigate',{url:URL});await sleep(2000);
    const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});
      if(r.exceptionDetails)throw new Error(r.exceptionDetails.text);return r.result.value;};

    const probe=`(function(){
      var sc=document.querySelectorAll('.screen')[1];
      var row=sc.querySelector('.input-row');
      var ta=row.querySelector('.ta'), plus=row.querySelector('.plus-btn'), snd=row.querySelector('.send-btn');
      var pan=sc.querySelector('.plus-panel');
      function v(e){return e?getComputedStyle(e).display!=='none':false;}
      return JSON.stringify({val:ta.value, plus:v(plus), send:v(snd),
        panel:v(pan), boxW:Math.round(row.querySelector('.cmd-box').getBoundingClientRect().width)});
    })()`;

    const out=[];
    // 清空起步
    await ev(`(function(){var sc=document.querySelectorAll('.screen')[1];var ta=sc.querySelector('.ta');ta.value='';syncRight(ta);})()`);
    await sleep(150);
    out.push(['① 空输入', await ev(probe)]);

    // 点 ➕ 开面板
    await ev(`(function(){document.querySelectorAll('.screen')[1].querySelector('.plus-btn').click();})()`);
    await sleep(200);
    out.push(['② 点➕ 开面板', await ev(probe)]);

    // 收面板 + 输入文字 → ➤
    await ev(`(function(){var sc=document.querySelectorAll('.screen')[1];
      sc.querySelector('.plus-panel').classList.remove('on');
      sc.querySelector('.plus-btn').classList.remove('on');
      var ta=sc.querySelector('.ta'); ta.value='配镜 张伟'; syncRight(ta);})()`);
    await sleep(200);
    out.push(['③ 输入文字→➤', await ev(probe)]);

    // 点 ➤ 发送 → 清空回 ➕
    await ev(`(function(){document.querySelectorAll('.screen')[1].querySelector('.send-btn').click();})()`);
    await sleep(250);
    out.push(['④ 点➤ 发送', await ev(probe)]);

    // 再输入 → ➤ → 主动切回 ➕（清空+开面板）
    await ev(`(function(){var sc=document.querySelectorAll('.screen')[1];
      var ta=sc.querySelector('.ta'); ta.value='再来一条'; syncRight(ta);})()`);
    await sleep(180);
    out.push(['⑤ 再输入→➤', await ev(probe)]);

    await ev(`(function(){
      var sc=document.querySelectorAll('.screen')[1];
      var row=sc.querySelector('.input-row');
      var send=row.querySelector('.send-btn');
      /* 模拟「主动切回 ➕」：把 ➤ 隐藏、显示 ➕，再调 onRight */
      send.style.display='none';
      var plus=row.querySelector('.plus-btn'); plus.style.display='flex';
      onRight(plus);
    })()`);
    await sleep(250);
    out.push(['⑥ 主动切回➕', await ev(probe)]);

    console.log('\n========== 右侧按钮 双向切换实测 ==========');
    out.forEach(([n,d])=>console.log(n.padEnd(16)+' → '+d));
    console.log('=======================================');
    console.log('控制台:'); logs.slice(-6).forEach(l=>console.log('   '+l.slice(0,70)));

    const P=out.map(x=>JSON.parse(x[1]));
    let pass=0;
    const chk=(c,n)=>{console.log(n+' '+(c?'PASS':'FAIL')); if(c)pass++;};
    chk(P[0].plus && !P[0].send, '① 空输入显示➕');
    chk(P[1].panel && P[1].plus, '② 点➕开面板');
    chk(!P[2].plus && P[2].send && P[2].val==='配镜 张伟', '③ 输入文字显示➤');
    chk(P[3].plus && !P[3].send && !P[3].val, '④ 点➤发送后清空回➕');
    chk(!P[4].plus && P[4].send, '⑤ 再输入又变➤');
    chk(P[5].plus && P[5].panel, '⑥ 主动切回➕并开面板');
    console.log('通过 '+pass+'/6 · JS 错误 '+errs.length);
    ws.close();
  } finally { proc.kill(); }
})().catch(e=>{console.error('测试异常:',e.message);process.exit(1);});