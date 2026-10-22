// 实测：屏A（屏1）指令框能否真输入 + 切换是否仍正常
const http = require('http');
const { spawn } = require('child_process');
const CHROME = 'C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT = 9351;
const URL = 'file:///D:/workspace-java/lenscabin-platform/_design_app_chat2.html';
const sleep = ms => new Promise(r => setTimeout(r, ms));
const get = p => new Promise((res, rej) => {
  http.get({ host: '127.0.0.1', port: PORT, path: p }, r => {
    let d = ''; r.on('data', c => d += c); r.on('end', () => res(JSON.parse(d)));
  }).on('error', rej);
});

(async () => {
  const proc = spawn(CHROME, ['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
    '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_ta2','about:blank'],
    { stdio: 'ignore' });
  try {
    let tabs = null;
    for (let i=0;i<40;i++){ try{ tabs = await get('/json/list'); if(tabs.length) break; }catch(e){} await sleep(300); }
    const WS = require('ws');
    const ws = new WS(tabs[0].webSocketDebuggerUrl, { perMessageDeflate: false });
    let id = 0; const pend = new Map(); const errs = [];
    const send = (m,p) => new Promise((res,rej)=>{ const i=++id; pend.set(i,{res,rej});
      ws.send(JSON.stringify({id:i,method:m,params:p||{}})); });
    await new Promise(r=>ws.on('open',r));
    ws.on('message', raw => { const m = JSON.parse(raw);
      if (m.id && pend.has(m.id)) { const p = pend.get(m.id); pend.delete(m.id);
        m.error ? p.rej(new Error(JSON.stringify(m.error))) : p.res(m.result); }
      else if (m.method === 'Runtime.exceptionThrown') errs.push(m.params.exceptionDetails.text);
      else if (m.method === 'Runtime.consoleAPICalled' && m.params.type === 'error') errs.push('console.error'); });
    await send('Runtime.enable'); await send('Page.enable');
    await send('Page.addScriptToEvaluateOnNewDocument',{source:
      "window.SpeechRecognition=function(){};window.webkitSpeechRecognition=function(){};"
      +"if(!navigator.mediaDevices){Object.defineProperty(navigator,'mediaDevices',{value:{getUserMedia:function(){}}});}"});
    await send('Page.navigate',{url:URL}); await sleep(2200);
    const ev = async e => { const r = await send('Runtime.evaluate',{expression:e,returnByValue:true});
      if (r.exceptionDetails) throw new Error(r.exceptionDetails.text); return r.result.value; };

    const out = [];
    const add = (n, ok, d) => out.push([n, ok ? 'PASS':'FAIL', String(d)]);

    const diag = JSON.parse(await ev(`(function(){return JSON.stringify({
      screens:document.querySelectorAll('.screen').length,
      tas:document.querySelectorAll('.ta').length,
      sync:(typeof syncRight),fs:(typeof SUPPORTS_FIELD_SIZING==='undefined'?'?':SUPPORTS_FIELD_SIZING)});})()`));
    add('页面加载（2屏 / 2个 textarea）', diag.screens===2 && diag.tas===2 && diag.sync==='function',
        JSON.stringify(diag));
    if (diag.screens !== 2) { console.log('页面异常，终止'); process.exit(3); }

    const hs = JSON.parse(await ev(`(function(){var r=[];
      document.querySelectorAll('.screen').forEach(function(sc,i){
        var ta=sc.querySelector('.ta'); var b=ta.getBoundingClientRect();
        r.push({i:i,h:Math.round(b.height),w:Math.round(b.width),inl:ta.style.height||'none'});});
      return JSON.stringify(r);})()`));
    hs.forEach(x => add('屏'+(x.i===0?'A':'B')+' 初始高度≥24px（装得下17px字）',
      x.h>=24, x.w+'×'+x.h+'px inline='+x.inl));

    /* 遮挡检查：hold-layer 必须 display:none（否则盖住 textarea）。
       elementFromPoint 在 headless 下不可靠，改查遮挡层状态。 */
    const hit = JSON.parse(await ev(`(function(){var r=[];
      document.querySelectorAll('.screen').forEach(function(sc,i){
        var hl=sc.querySelector('.hold-layer');
        r.push({i:i,hl:getComputedStyle(hl).display,
          taH:Math.round(sc.querySelector('.ta').getBoundingClientRect().height)});});
      return JSON.stringify(r);})()`));
    hit.forEach(x => add('屏'+(x.i===0?'A':'B')+' 无遮挡层盖住 textarea',
      x.hl==='none', 'hold-layer='+x.hl+' ta='+x.taH+'px'));

    await ev(`(function(){document.querySelectorAll('.screen')[0].querySelector('#ta1').focus();})()`);
    await sleep(150);
    for (const k of ['张','伟','近','视','2','7','5']) {
      await send('Input.dispatchKeyEvent',{type:'char',text:k}); await sleep(25);
    }
    await sleep(300);
    const T = JSON.parse(await ev(`(function(){var ta=document.querySelectorAll('.screen')[0].querySelector('#ta1');
      return JSON.stringify({v:ta.value,h:Math.round(ta.getBoundingClientRect().height)});})()`));
    add('屏A 真实键盘逐字输入生效', T.v==='张伟近视275', 'val='+JSON.stringify(T.v)+' h='+T.h+'px');

    const A = JSON.parse(await ev(`(function(){var sc=document.querySelectorAll('.screen')[0];
      return JSON.stringify({send:getComputedStyle(sc.querySelector('.send-btn')).display,
        plus:getComputedStyle(sc.querySelector('.plus-btn')).display});})()`));
    add('屏A 输入后 ➤ 出现 / ➕ 隐藏', A.send==='flex'&&A.plus==='none', 'send='+A.send+' plus='+A.plus);

    await ev(`(function(){var ta=document.querySelectorAll('.screen')[0].querySelector('#ta1');
      ta.value='镜片换1.74的贵80，镜架要深棕色，加防蓝光，加工费20，收998';
      ta.dispatchEvent(new Event('input',{bubbles:true}));})()`);
    await sleep(300);
    const th = await ev(`(function(){return String(Math.round(document.querySelectorAll('.screen')[0]
      .querySelector('#ta1').getBoundingClientRect().height));})()`);
    add('屏A 长指令自动长高', parseInt(th)>=38, th+'px');

    await ev(`(function(){var ta=document.querySelectorAll('.screen')[0].querySelector('#ta1');
      ta.value='';ta.dispatchEvent(new Event('input',{bubbles:true}));})()`);
    await sleep(300);
    const B = JSON.parse(await ev(`(function(){var sc=document.querySelectorAll('.screen')[0];
      return JSON.stringify({h:Math.round(sc.querySelector('.ta').getBoundingClientRect().height),
        plus:getComputedStyle(sc.querySelector('.plus-btn')).display});})()`));
    add('屏A 清空后高度回落 ➕ 回来', B.h>=24&&B.plus==='flex', 'h='+B.h+' plus='+B.plus);

    const B2 = JSON.parse(await ev(`(function(){var sc=document.querySelectorAll('.screen')[1];
      var ta=sc.querySelector('.ta');
      return JSON.stringify({v:ta.value,send:getComputedStyle(sc.querySelector('.send-btn')).display,
        h:Math.round(ta.getBoundingClientRect().height)});})()`));
    add('屏B 预置文字仍显示 ➤', B2.send==='flex'&&B2.v.length>0, 'h='+B2.h+' val='+JSON.stringify(B2.v.slice(0,10)));

    await ev(`(function(){document.querySelectorAll('.screen')[0].querySelector('.mode-btn').click();})()`);
    await sleep(300);
    const V = JSON.parse(await ev(`(function(){var sc=document.querySelectorAll('.screen')[0];
      return JSON.stringify({vm:sc.classList.contains('voice-mode'),
        hl:getComputedStyle(sc.querySelector('.hold-layer')).display});})()`));
    add('屏A 语音切换仍正常', V.vm&&V.hl==='flex', JSON.stringify(V));

    await ev(`(function(){document.querySelectorAll('.screen')[0].querySelector('.mode-btn').click();})()`);
    await sleep(300);
    const V2 = JSON.parse(await ev(`(function(){var sc=document.querySelectorAll('.screen')[0];
      var ta=sc.querySelector('#ta1');
      ta.value='切回后再打字';
      ta.dispatchEvent(new Event('input',{bubbles:true}));
      return JSON.stringify({vm:sc.classList.contains('voice-mode'),v:ta.value});})()`));
    add('屏A 语音态切回后仍能输入', !V2.vm&&V2.v==='切回后再打字', JSON.stringify(V2));

    /* 11) 切语音 → 什么都不做 → 直接切回（用户指定场景） */
    // 先确保在键盘态
    await ev(`(function(){var sc=document.querySelectorAll('.screen')[0];
      if(sc.classList.contains('voice-mode')){sc.querySelector('.mode-btn').click();}})()`);
    await sleep(300);
    // 先清空输入，模拟「切语音前框是空的」
    await ev(`(function(){var ta=document.querySelectorAll('.screen')[0].querySelector('#ta1');
      ta.value='';ta.dispatchEvent(new Event('input',{bubbles:true}));})()`);
    await sleep(200);
    // 切到语音
    await ev(`(function(){document.querySelectorAll('.screen')[0].querySelector('.mode-btn').click();})()`);
    await sleep(400);
    const Vm = JSON.parse(await ev(`(function(){var sc=document.querySelectorAll('.screen')[0];
      return JSON.stringify({vm:sc.classList.contains('voice-mode'),
        hl:getComputedStyle(sc.querySelector('.hold-layer')).display,
        ta:sc.querySelector('#ta1').value});})()`));
    add('切到语音态（未做任何操作）', Vm.vm&&Vm.hl==='flex', JSON.stringify(Vm));
    // 什么都不做，等 1.2 秒（模拟用户发呆）
    await sleep(1200);
    // 直接切回键盘
    await ev(`(function(){document.querySelectorAll('.screen')[0].querySelector('.mode-btn').click();})()`);
    await sleep(400);
    const Bk = JSON.parse(await ev(`(function(){var sc=document.querySelectorAll('.screen')[0];
      var ta=sc.querySelector('#ta1');
      return JSON.stringify({vm:sc.classList.contains('voice-mode'),
        hl:getComputedStyle(sc.querySelector('.hold-layer')).display,
        taH:Math.round(ta.getBoundingClientRect().height),
        plus:getComputedStyle(sc.querySelector('.plus-btn')).display,
        send:getComputedStyle(sc.querySelector('.send-btn')).display});})()`));
    add('空转 1.2s 后直接切回键盘态（➕归位）',
      !Bk.vm && Bk.hl==='none' && Bk.taH>=24 && Bk.plus==='flex' && Bk.send==='none',
      JSON.stringify(Bk));
    // 切回后立刻能打字
    await ev(`(function(){document.querySelectorAll('.screen')[0].querySelector('#ta1').focus();})()`);
    await sleep(150);
    for (const k of ['回','来','打','字']) {
      await send('Input.dispatchKeyEvent',{type:'char',text:k}); await sleep(25);
    }
    await sleep(300);
    const T2 = JSON.parse(await ev(`(function(){
      var ta=document.querySelectorAll('.screen')[0].querySelector('#ta1');
      return JSON.stringify({v:ta.value,
        send:getComputedStyle(document.querySelectorAll('.screen')[0].querySelector('.send-btn')).display});})()`));
    add('切回后立刻能打字并出 ➤',
      T2.v.indexOf('回来打字')>-1 && T2.send==='flex', JSON.stringify(T2));

    /* 12) 反复切换 5 次不残留语音态 */
    await ev(`(function(){var ta=document.querySelectorAll('.screen')[0].querySelector('#ta1');
      ta.value='';ta.dispatchEvent(new Event('input',{bubbles:true}));})()`);
    await sleep(200);
    await ev(`(function(){var b=document.querySelectorAll('.screen')[0].querySelector('.mode-btn');
      for(var i=0;i<4;i++){b.click();}})()`);
    await sleep(500);
    const R5 = JSON.parse(await ev(`(function(){var sc=document.querySelectorAll('.screen')[0];
      return JSON.stringify({vm:sc.classList.contains('voice-mode'),
        rec:sc.classList.contains('recording'),
        hl:getComputedStyle(sc.querySelector('.hold-layer')).display,
        ta:sc.querySelector('#ta1').value,
        taH:Math.round(sc.querySelector('#ta1').getBoundingClientRect().height)});})()`));
    add('连点 4 次（回到键盘态）状态干净无残留',
      !R5.vm && !R5.rec && R5.hl==='none' && R5.ta==='' && R5.taH>=24, JSON.stringify(R5));

    console.log('\n============= 屏A 输入 + 切换 实测 ==========');
    let pass = 0;
    out.forEach(([n,r,d]) => { console.log(r+'  '+n+'   ['+d.slice(0,54)+']'); if (r==='PASS') pass++; });
    console.log('===========================================');
    console.log('通过 '+pass+'/'+out.length+' · JS 错误 '+errs.length+(errs.length?(' -> '+errs.slice(0,2).join(';')):''));
    proc.kill();
    process.exit(pass===out.length ? 0 : 1);
  } catch(e) { console.log('ERR:', e.message); try{proc.kill();}catch(_){} process.exit(2); }
})();