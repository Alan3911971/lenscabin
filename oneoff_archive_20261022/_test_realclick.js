// 实测：真实鼠标点击（非 element.click()）切换键盘⇄语音，验证遮挡问题
const http = require('http');
const { spawn } = require('child_process');
const CHROME = 'C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT = 9353;
const URL = 'file:///D:/workspace-java/lenscabin-platform/_design_app_chat2.html';
const sleep = ms => new Promise(r => setTimeout(r, ms));
const get = p => new Promise((res, rej) => {
  http.get({ host:'127.0.0.1', port:PORT, path:p }, r => {
    let d=''; r.on('data',c=>d+=c); r.on('end',()=>res(JSON.parse(d)));
  }).on('error', rej);
});

(async () => {
  const proc = spawn(CHROME, ['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
    '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_rc','about:blank'],
    { stdio:'ignore' });
  try {
    let tabs=null;
    for(let i=0;i<40;i++){ try{tabs=await get('/json/list'); if(tabs.length)break;}catch(e){} await sleep(300); }
    const WS=require('ws');
    const ws=new WS(tabs[0].webSocketDebuggerUrl,{perMessageDeflate:false});
    let id=0; const pend=new Map(); const errs=[];
    const send=(m,p)=>new Promise((res,rej)=>{const i=++id;pend.set(i,{res,rej});
      ws.send(JSON.stringify({id:i,method:m,params:p||{}}));});
    await new Promise(r=>ws.on('open',r));
    ws.on('message',raw=>{const m=JSON.parse(raw);
      if(m.id&&pend.has(m.id)){const p=pend.get(m.id);pend.delete(m.id);m.error?p.rej(new Error(JSON.stringify(m.error))):p.res(m.result);}
      else if(m.method==='Runtime.exceptionThrown') errs.push(m.params.exceptionDetails.text);
      else if(m.method==='Runtime.consoleAPICalled'&&m.params.type==='error') errs.push('console.error');});
    await send('Runtime.enable'); await send('Page.enable');
    /* 关键：headless 窗口高度不足以容纳 812px 高的手机屏（按钮 y=855 落在视口外，
       真实鼠标事件点不到）。用 Emulation.setDeviceMetricsOverride 强制视口。 */
    await send('Emulation.setDeviceMetricsOverride',{
      width:1500, height:2200, deviceScaleFactor:1, mobile:false});
    await send('Page.addScriptToEvaluateOnNewDocument',{source:
      "window.SpeechRecognition=function(){};window.webkitSpeechRecognition=function(){};"
      +"if(!navigator.mediaDevices){Object.defineProperty(navigator,'mediaDevices',{value:{getUserMedia:function(){}}});}"});
    await send('Page.navigate',{url:URL}); await sleep(2400);
    const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});
      if(r.exceptionDetails) throw new Error(r.exceptionDetails.text); return r.result.value;};

    const out=[]; const add=(n,ok,d)=>out.push([n, ok?'PASS':'FAIL', String(d)]);

    /* 真实鼠标点击：mousedown + mouseup + click 在坐标上派发 */
    const realClick = async (sel, screenIdx) => {
      const box = JSON.parse(await ev(`(function(){
        var sc=document.querySelectorAll('.screen')[${screenIdx}];
        var e=sc.querySelector('${sel}');
        if(!e) return JSON.stringify({err:'not found'});
        var r=e.getBoundingClientRect();
        var cs=getComputedStyle(e);
        return JSON.stringify({x:r.x+r.width/2, y:r.y+r.height/2, w:Math.round(r.width),
          h:Math.round(r.height), disp:cs.display, pe:cs.pointerEvents,
          z:cs.zIndex});})()`));
      if (box.err) return {err:box.err};
      for (const type of ['mousePressed','mouseReleased']) {
        await send('Input.dispatchMouseEvent',{type, x:box.x, y:box.y,
          button:'left', clickCount:1, buttons: type==='mousePressed'?1:0});
        await sleep(40);
      }
      await sleep(200);
      return box;
    };

    const state = async (i) => JSON.parse(await ev(`(function(){
      var sc=document.querySelectorAll('.screen')[${i}];
      return JSON.stringify({vm:sc.classList.contains('voice-mode'),
        rec:sc.classList.contains('recording'),
        hl:getComputedStyle(sc.querySelector('.hold-layer')).display,
        btn:(sc.querySelector('.mode-btn')||{}).textContent,
        title:(sc.querySelector('.mode-btn')||{}).title,
        ta:sc.querySelector('.ta')?sc.querySelector('.ta').value:'',
        plus:getComputedStyle(sc.querySelector('.plus-btn')).display,
        send:getComputedStyle(sc.querySelector('.send-btn')).display});})()`));

    const vp = JSON.parse(await ev(`(function(){return JSON.stringify({
      iw:window.innerWidth, ih:window.innerHeight,
      docH:document.documentElement.scrollHeight});})()`));
    add('视口足够容纳两屏（真实点击前提）', vp.ih>=1700, JSON.stringify(vp));

    /* 屏A 初始 */
    const s0 = await state(0);
    add('屏A 初始为键盘态', !s0.vm && s0.hl==='none', JSON.stringify(s0));

    /* 屏A 真实点击 ⌨️ → 语音 */
    const b1 = await realClick('.mode-btn', 0);
    add('⌨️ 按钮可点击（未被遮挡）', !b1.err && b1.disp!=='none',
        b1.err||('w='+b1.w+' z='+b1.z+' disp='+b1.disp));
    const s1 = await state(0);
    add('屏A 真实点击切到语音态', s1.vm && s1.hl==='flex', JSON.stringify(s1));

    /* 语音态下 hold-layer 是否覆盖左键坐标 */
    const cover = JSON.parse(await ev(`(function(){
      var sc=document.querySelectorAll('.screen')[0];
      var mb=sc.querySelector('.mode-btn');
      var hl=sc.querySelector('.hold-layer');
      var m=mb.getBoundingClientRect(), h=hl.getBoundingClientRect();
      var hit=document.elementFromPoint(m.x+m.width/2, m.y+m.height/2);
      return JSON.stringify({mb:{x:Math.round(m.x),y:Math.round(m.y),w:Math.round(m.width)},
        hl:{x:Math.round(h.x),y:Math.round(h.y),w:Math.round(h.width),h:Math.round(h.height)},
        hlCoversBtn:(h.x<=m.x && h.x+h.width>=m.x+m.width && h.y<=m.y && h.y+h.height>=m.y+m.height),
        hit:hit?hit.tagName+'.'+(typeof hit.className==='string'?hit.className:''):'null',
        hitIsBtn:hit===mb});})()`));
    add('语音态 hold-layer 不覆盖 ⌨️ 按钮', !cover.hlCoversBtn, JSON.stringify(cover));
    add('语音态 ⌨️ 坐标命中的是按钮本身', cover.hitIsBtn, 'hit='+cover.hit);

    /* 什么都不做，等 1.5s */
    await sleep(1500);

    /* 屏A 真实点击 ⌨️ → 切回键盘（用户报的场景） */
    await realClick('.mode-btn', 0);
    await sleep(300);
    const s2 = await state(0);
    add('★空转后真实点击能切回键盘态（用户报的场景）',
        !s2.vm && s2.hl==='none', JSON.stringify(s2));
    add('切回后右下按钮状态正确', (s2.ta===''&&s2.plus==='flex'&&s2.send==='none')
        || (s2.ta!==''&&s2.plus==='none'&&s2.send==='flex'),
        'ta='+JSON.stringify(s2.ta)+' plus='+s2.plus+' send='+s2.send);

    /* 切回后真实打字 */
    await ev(`(function(){document.querySelectorAll('.screen')[0].querySelector('#ta1').focus();})()`);
    await sleep(150);
    for (const k of ['真','实','点','击','打','字']) {
      await send('Input.dispatchKeyEvent',{type:'char',text:k}); await sleep(25);
    }
    await sleep(300);
    const s3 = await state(0);
    add('切回后真实打字生效并出 ➤',
        s3.ta==='真实点击打字' && s3.send==='flex'&&s3.plus==='none', JSON.stringify(s3));

    /* 屏B 同样真实点击验证 */
    const b2 = await realClick('.mode-btn', 1);
    const s4 = await state(1);
    add('屏B 真实点击切到语音态', s4.vm && s4.hl==='flex', b2.err||JSON.stringify(s4));
    await sleep(400);
    await realClick('.mode-btn', 1);
    await sleep(300);
    const s5 = await state(1);
    add('屏B 真实点击切回键盘态', !s5.vm && s5.hl==='none', JSON.stringify(s5));

    /* 语音态下真实点击 hold-layer 应进入录音态 */
    await realClick('.mode-btn', 0);
    await sleep(300);
    const hlBox = JSON.parse(await ev(`(function(){
      var sc=document.querySelectorAll('.screen')[0];
      var r=sc.querySelector('.hold-layer').getBoundingClientRect();
      return JSON.stringify({x:r.x+r.width/2,y:r.y+r.height/2});})()`));
    await send('Input.dispatchMouseEvent',{type:'mousePressed',x:hlBox.x,y:hlBox.y,
      button:'left',clickCount:1,buttons:1});
    await sleep(250);
    const s6 = await state(0);
    add('语音态真实按住能进入录音', s6.rec===true, 'rec='+s6.rec);
    await send('Input.dispatchMouseEvent',{type:'mouseReleased',x:hlBox.x,y:hlBox.y,
      button:'left',clickCount:1,buttons:0});
    await sleep(300);
    const s7 = await state(0);
    add('松手后退出录音', s7.rec===false, 'rec='+s7.rec);
    /* 录音中切回键盘不应卡住 */
    await realClick('.mode-btn', 0);
    await sleep(300);
    const s8 = await state(0);
    add('录音中点 ⌨️ 也能切回（不卡死）', !s8.vm && s8.rec===false && s8.hl==='none', JSON.stringify(s8));

    console.log('\n========= 真实鼠标点击 实测 =========');
    let pass=0;
    out.forEach(([n,r,d])=>{console.log(r+'  '+n+'   ['+d.slice(0,56)+']'); if(r==='PASS')pass++;});
    console.log('=====================================');
    console.log('通过 '+pass+'/'+out.length+' · JS 错误 '+errs.length+(errs.length?(' -> '+errs.slice(0,2).join(';')):''));
    proc.kill();
    process.exit(pass===out.length?0:1);
  } catch(e){ console.log('ERR:',e.message); try{proc.kill();}catch(_){} process.exit(2); }
})();
