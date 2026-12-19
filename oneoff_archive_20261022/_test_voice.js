// 实测：键盘 ⇄ 语音切换（整个框变按住说话）
const http=require('http'); const {spawn}=require('child_process');
const CHROME='C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT=9348; const URL='file:///D:/workspace-java/lenscabin-platform/_design_app_chat2.html';
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const get=p=>new Promise((res,rej)=>{http.get({host:'127.0.0.1',port:PORT,path:p},r=>{let d='';r.on('data',c=>d+=c);r.on('end',()=>res(JSON.parse(d)));}).on('error',rej);});

(async()=>{
  const proc=spawn(CHROME,['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
    '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_voice','about:blank'],{stdio:'ignore'});
  try{
    let tabs=null;
    for(let i=0;i<40;i++){try{tabs=await get('/json/list');if(tabs.length)break;}catch(e){}await sleep(300);}
    const WS=require('ws');
    const ws=new WS(tabs[0].webSocketDebuggerUrl,{perMessageDeflate:false});
    let id=0;const pend=new Map();const errs=[];
    const send=(m,p)=>new Promise((res,rej)=>{const i=++id;pend.set(i,{res,rej});ws.send(JSON.stringify({id:i,method:m,params:p||{}}));});
    await new Promise(r=>ws.on('open',r));
    ws.on('message',raw=>{const m=JSON.parse(raw);
      if(m.id&&pend.has(m.id)){const p=pend.get(m.id);pend.delete(m.id);m.error?p.rej(new Error(JSON.stringify(m.error))):p.res(m.result);}
      else if(m.method==='Runtime.exceptionThrown')errs.push(m.params.exceptionDetails.text);
      else if(m.method==='Runtime.consoleAPICalled'&&m.params.type==='error')errs.push('console.error');});
    await send('Runtime.enable');await send('Page.enable');
    /* 测试用：默认认为支持语音，才能测语音态 */
    await send('Page.addScriptToEvaluateOnNewDocument',{source:
      "window.SpeechRecognition=function(){};window.webkitSpeechRecognition=function(){};"
      +"if(!navigator.mediaDevices){Object.defineProperty(navigator,'mediaDevices',{value:{getUserMedia:function(){}}});}"});

    await send('Page.navigate',{url:URL});await sleep(2000);
    const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});
      if(r.exceptionDetails){
        var ex=r.exceptionDetails;
        var msg=ex.text+' '+(ex.exception? (ex.exception.description||ex.exception.value):'');
        console.log('EVAL EXPR >>>', e.slice(0,120));
        throw new Error(msg);
      } return r.result.value;};

    // 屏2 键盘态 → 点 ⌨️ → 语音态 → 点 🎤 → 回键盘
    const probeFn=(n)=>`(function(){
      var sc=document.querySelectorAll('.screen')[1];
      var mb=sc.querySelector('.mode-btn');
      var box=sc.querySelector('.cmd-box');
      var plus=sc.querySelector('.plus-btn');
      var send2=sc.querySelector('.send-btn');
      var ta=sc.querySelector('.ta');
      function v(e){return e?getComputedStyle(e).display!=='none':false;}
      return JSON.stringify({btn:mb.textContent.trim(), voiceCls:box.classList.contains('voice'),
        hasHold: !!sc.querySelector('.hold-layer'), voiceMode: sc.classList.contains('voice-mode'), hasTa: !!ta,
        plus:v(plus), send:v(send2), boxW:Math.round(box.getBoundingClientRect().width)});
    })()`;

    const out=[];
    out.push(['屏2 初始(键盘态)', await ev(probeFn(1))]);
    try{ await ev(`(function(){document.querySelectorAll('.screen')[1].querySelector('.mode-btn').click(); return 'clicked';})()`); }catch(e){ console.log('STEP2 ERR:', e.message); }
    await sleep(250);
    out.push(['点 ⌨️ 后(语音态)', await ev(probeFn(1))]);
    await ev(`(function(){var hl=document.querySelectorAll('.screen')[1].querySelector('.hold-layer');
  hl.dispatchEvent(new MouseEvent('mousedown',{clientX:200,clientY:0,bubbles:true,cancelable:true}));})()`);
    await sleep(200);
    const rec = await ev(`(function(){var sc=document.querySelectorAll('.screen')[1];
      var b=sc.querySelector('.cmd-box');
      return JSON.stringify({recCls:sc.classList.contains('recording'),
        tip:(sc.querySelector('.tip')||{textContent:''}).textContent,
        hintOn: (sc.querySelector('.hold-hint')||{className:''}).className.indexOf('on')>=0});})()`);
    out.push(['按住说话中', rec]);
    try{ await ev(`(function(){document.querySelectorAll('.screen')[1].querySelector('.mode-btn').click(); return 'clicked';})()`); }catch(e){ console.log('STEP2 ERR:', e.message); }
    await sleep(250);
    out.push(['再点 🎤(回键盘)', await ev(probeFn(1))]);

    console.log('\n============ 键盘 ⇄ 语音 实测 ============');
    out.forEach(([n,d])=>console.log(n.padEnd(18)+' → '+d));
    console.log('=========================================');

    const P=out.map(x=>JSON.parse(x[1]));
    let pass=0;
    const chk=(c,n)=>{console.log(n+' '+(c?'PASS':'FAIL')); if(c)pass++;};
    chk(!P[0].voiceMode && P[0].hasTa && P[0].btn==='⌨️','① 初始键盘态');
    chk(P[1].voiceMode && P[1].hasHold && P[1].btn==='⌨️','② 点后变语音态且左下仍显⌨️');
    const R=JSON.parse(out[2][1]);
    chk(R.recCls && R.tip.indexOf('松开')>=0 && R.hintOn,'③ 按住变绿+提示');
    chk(!P[3].rec && !P[3].voiceMode && P[3].hasTa && P[3].btn==='⌨️','④ 松手/再点回键盘态');
    console.log('通过 '+pass+'/4 · JS 错误 '+errs.length);
    ws.close();
  } finally { proc.kill(); }
})().catch(e=>{console.error('测试异常:',e.message);process.exit(1);});