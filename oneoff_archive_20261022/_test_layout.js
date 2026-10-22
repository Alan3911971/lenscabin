// 实测底部指令区是否真在同一行
const http = require('http');
const { spawn } = require('child_process');
const CHROME = 'C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT = 9345;
const URL = 'file:///D:/workspace-java/lenscabin-platform/_design_app_chat2.html';
const sleep = ms => new Promise(r => setTimeout(r, ms));
const get = p => new Promise((res, rej) => {
  http.get({ host: '127.0.0.1', port: PORT, path: p }, r => {
    let d = ''; r.on('data', c => d += c); r.on('end', () => res(JSON.parse(d)));
  }).on('error', rej);
});

(async () => {
  const proc = spawn(CHROME, ['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
    '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_layout','about:blank'],
    { stdio: 'ignore' });
  try {
    let tabs=null;
    for (let i=0;i<40;i++){ try{ tabs=await get('/json/list'); if(tabs.length) break; }catch(e){} await sleep(300); }
    const WS = require('ws');
    const ws = new WS(tabs[0].webSocketDebuggerUrl,{perMessageDeflate:false});
    let id=0; const pend=new Map(); const errs=[];
    const send=(m,p)=>new Promise((res,rej)=>{const i=++id;pend.set(i,{res,rej});ws.send(JSON.stringify({id:i,method:m,params:p||{}}));});
    await new Promise(r=>ws.on('open',r));
    ws.on('message',raw=>{const m=JSON.parse(raw);
      if(m.id&&pend.has(m.id)){const p=pend.get(m.id);pend.delete(m.id);m.error?p.rej(new Error(JSON.stringify(m.error))):p.res(m.result);}
      else if(m.method==='Runtime.exceptionThrown') errs.push(m.params.exceptionDetails.text);
      else if(m.method==='Runtime.consoleAPICalled'&&m.params.type==='error') errs.push('console.error');});
    await send('Runtime.enable'); await send('Page.enable');
    await send('Page.navigate',{url:URL}); await sleep(2200);
    const ev = async e => { const r = await send('Runtime.evaluate',{expression:e,returnByValue:true});
      if(r.exceptionDetails) throw new Error(r.exceptionDetails.text); return r.result.value; };

    const res = await ev(`(function(){
      var out=[];
      document.querySelectorAll('.screen').forEach(function(sc,si){
        var bar=sc.querySelector('.input-bar');
        var tb=bar.querySelector('.toolbar');
        var ir=bar.querySelector('.input-row');
        var mb=bar.querySelector('.mode-btn');
        var box=bar.querySelector('.cmd-box');
        var snd=bar.querySelector('.send-btn');
        function rc(e){var r=e.getBoundingClientRect();return {x:Math.round(r.x),y:Math.round(r.y),w:Math.round(r.width),h:Math.round(r.height),b:Math.round(r.bottom)};}
        out.push({screen:si+1, barH:rc(bar).h, tb:rc(tb), ir:rc(ir),
          tools: bar.querySelectorAll('.tool').length,
          modeBtn: rc(mb), box: rc(box),
          snd: snd?rc(snd):null, sndOn: snd? getComputedStyle(snd).display!=='none':false,
          rowOK: tb&&ir ? rc(tb).b<=rc(ir).y+2 : false,
          sameRow: mb&&box&&snd ? (Math.abs(rc(mb).y-rc(box).y)<20 && Math.abs(rc(box).y-rc(snd).y)<20) : null,
          orderOK: mb&&box ? rc(mb).b<=rc(box).y+2 && rc(box).x>rc(mb).x : false});
      });
      return JSON.stringify(out); })()`);

    const arr = JSON.parse(res);
console.log('\n============= 底部指令区布局实测 =============');
    let pass = 0;
    arr.forEach(r => {
      console.log('\n屏' + r.screen);
      console.log('   行1 工具 y=' + r.tb.y + ' h=' + r.tb.h + '  图标 ' + r.tools + ' 个');
      console.log('   行2 输入 y=' + r.ir.y + ' h=' + r.ir.h);
      console.log('   左键[' + r.modeBtn.w + 'px] 输入框[' + r.box.w + 'px] 发送[' + (r.sndOn? r.snd.w+'px':'隐藏') + ']');
      const c1=r.rowOK?'PASS':'FAIL';
      const c2=r.tools===2?'PASS':'FAIL';
      const c3=r.box.w>=290?'PASS':'FAIL';
      const c4=r.orderOK?'PASS':'FAIL';
      console.log('   两行结构=' + c1 + '  行1仅2图标=' + c2 + '  输入框≥290=' + c3 + '  左键在最左=' + c4);
      if(c1==='PASS'&&c2==='PASS'&&c3==='PASS'&&c4==='PASS') pass++;
    });
    console.log('===============================================');
    console.log('通过 ' + pass + '/' + arr.length + ' 屏 · JS 错误 ' + errs.length);
    ws.close();
  } finally { proc.kill(); }
})().catch(e=>{console.error('测试异常:',e.message);process.exit(1);});