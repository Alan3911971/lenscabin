// 实测：按住说话 左右滑动
const http=require('http'); const {spawn}=require('child_process');
const CHROME='C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT=9349; const URL='file:///D:/workspace-java/lenscabin-platform/_design_app_chat2.html';
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const get=p=>new Promise((res,rej)=>{http.get({host:'127.0.0.1',port:PORT,path:p},r=>{let d='';r.on('data',c=>d+=c);r.on('end',()=>res(JSON.parse(d)));}).on('error',rej);});

(async()=>{
  const proc=spawn(CHROME,['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
    '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_swipe','about:blank'],{stdio:'ignore'});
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
    await send('Page.navigate',{url:URL});await sleep(2000);
    const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});
      if(r.exceptionDetails)throw new Error(r.exceptionDetails.text);return r.result.value;};

    // 进入屏2 语音态
    await ev(`document.querySelectorAll('.screen')[1].querySelector('.mode-btn').click()`);
    await sleep(250);

    const state=`(function(){
      var sc=document.querySelectorAll('.screen')[1];
      var hl=sc.querySelector('.hold-layer');
      var hints=[].map.call(sc.querySelectorAll('.side-hint'),function(x){return x.textContent.trim();});
      return JSON.stringify({rec: sc.classList.contains('recording'),
        dir: hl.getAttribute('data-dir')||'', hints: hints,
        leftOn: getComputedStyle(sc.querySelector('.side-hint.left')).opacity,
        rightOn: getComputedStyle(sc.querySelector('.side-hint.right')).opacity,
        voiceMode: sc.classList.contains('voice-mode'),
        btn: sc.querySelector('.mode-btn').textContent.trim()});
    })()`;

    // 造鼠标事件
    const mk=(type,x,y)=>`(function(){
      var hl=document.querySelectorAll('.screen')[1].querySelector('.hold-layer');
      var r=hl.getBoundingClientRect();
      var ev=new MouseEvent('${type}',{clientX:${x},clientY:${y},bubbles:true,cancelable:true});
      hl.dispatchEvent(ev);
    })()`;

    const out=[];
    // 1) 按住
    await ev(mk('mousedown',200,0)); await sleep(150);
    out.push(['① 按住不放', await ev(state)]);
    // 2) 左滑
    await ev(mk('mousemove',150,0)); await sleep(120);
    out.push(['② 左滑', await ev(state)]);
    await ev(mk('mousemove',100,0)); await sleep(120);
    out.push(['③ 左滑更多', await ev(state)]);
    // 3) 松手 → 应切回键盘
    await ev(mk('mouseup',100,0)); await sleep(300);
    out.push(['④ 松手(左滑)', await ev(state)]);

    // 4) 重新进入语音，右滑取消
    await ev(`document.querySelectorAll('.screen')[1].querySelector('.mode-btn').click()`);
    await sleep(250);
    await ev(mk('mousedown',150,0)); await sleep(120);
    await ev(mk('mousemove',250,0)); await sleep(120);
    out.push(['⑤ 右滑', await ev(state)]);
    await ev(mk('mouseup',250,0)); await sleep(250);
    out.push(['⑥ 松手(右滑取消)', await ev(state)]);

    // 5) 上滑取消
    await ev(mk('mousedown',200,0)); await sleep(120);
    await ev(mk('mousemove',200,-40)); await sleep(120);
    out.push(['⑦ 上滑', await ev(state)]);
    await ev(mk('mouseup',200,-40)); await sleep(200);

    console.log('\n======== 按住说话 · 左右滑动实测 ========');
    out.forEach(([n,d])=>console.log(n.padEnd(16)+' → '+d));
    console.log('=======================================');

    const P=out.map(x=>JSON.parse(x[1]));
    let pass=0;
    const chk=(c,n)=>{console.log(n+' '+(c?'PASS':'FAIL')); if(c)pass++;};
    chk(P[0].rec && P[0].dir==='' , '① 按住进录音态');
    chk(P[1].dir==='left' && parseFloat(P[1].leftOn)>0.5, '② 左滑出键盘提示');
    chk(P[2].dir==='left', '③ 保持左滑');
    chk(!P[3].rec && !P[3].voiceMode && P[3].btn==='⌨️', '④ 左滑松手回键盘');
    chk(P[4].dir==='right' && parseFloat(P[4].rightOn)>0.5, '⑤ 右滑出取消提示');
    chk(!P[5].rec && P[5].voiceMode && P[5].btn==='⌨️', '⑥ 右滑松手仅取消不退出语音态');
    chk(P[6].dir==='up', '⑦ 上滑');
    console.log('通过 '+pass+'/7 · JS 错误 '+errs.length);
    ws.close();
  } finally { proc.kill(); }
})().catch(e=>{console.error('测试异常:',e.message);process.exit(1);});