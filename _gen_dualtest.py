# -*- coding: utf-8 -*-
"""生成 _test_dual.js —— 避免 shell heredoc 插值问题，直接由 Python 写出完整 JS。"""
import io, os

BASE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(BASE, '_test_dual.js')

JS = r'''// 实测：开单助手(AI) <-> 手动填单 双向自由切换 + 商品现场建档
const http=require('http');const {spawn}=require('child_process');
const CHROME='C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT=9357;
const URL='file:///D:/workspace-java/lenscabin-platform/_design_app_dual.html';
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const get=p=>new Promise((res,rej)=>{http.get({host:'127.0.0.1',port:PORT,path:p},r=>{
  let d='';r.on('data',c=>d+=c);r.on('end',()=>res(JSON.parse(d)));}).on('error',rej);});

(async()=>{
 const proc=spawn(CHROME,['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
   '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_dual','about:blank'],{stdio:'ignore'});
 try{
  let tabs=null;
  for(let i=0;i<40;i++){try{tabs=await get('/json/list');if(tabs.length)break;}catch(e){}await sleep(300);}
  const WS=require('ws');const ws=new WS(tabs[0].webSocketDebuggerUrl,{perMessageDeflate:false});
  let id=0;const pend=new Map();const errs=[];
  const send=(m,p)=>new Promise((res,rej)=>{const i=++id;pend.set(i,{res,rej});
    ws.send(JSON.stringify({id:i,method:m,params:p||{}}));});
  await new Promise(r=>ws.on('open',r));
  ws.on('message',raw=>{const m=JSON.parse(raw);
    if(m.id&&pend.has(m.id)){const p=pend.get(m.id);pend.delete(m.id);m.error?p.rej(new Error(JSON.stringify(m.error))):p.res(m.result);}
    else if(m.method==='Runtime.exceptionThrown')errs.push(m.params.exceptionDetails.text);
    else if(m.method==='Runtime.consoleAPICalled'&&m.params.type==='error')errs.push('console.error');});
  await send('Runtime.enable');await send('Page.enable');
  await send('Emulation.setDeviceMetricsOverride',{width:1500,height:2200,deviceScaleFactor:1,mobile:false});
  await send('Page.addScriptToEvaluateOnNewDocument',{source:
    "window.SpeechRecognition=function(){};window.webkitSpeechRecognition=function(){};"
    +"if(!navigator.mediaDevices){Object.defineProperty(navigator,'mediaDevices',{value:{getUserMedia:function(){}}});}"});
  await send('Page.navigate',{url:URL});await sleep(2400);
  const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});
    if(r.exceptionDetails)throw new Error(r.exceptionDetails.text);return r.result.value;};

  const out=[];const add=(n,ok,d)=>out.push([n,ok?'PASS':'FAIL',String(d)]);
  const sc = i => "document.getElementById('sc'+(i+1))";

  function st(i){
    return ev("(function(i){"
      + "var sc=document.getElementById('sc'+(i+1));"
      + "var onBtn=sc.querySelector('.seg-btn.on');"
      + "var man=sc.querySelector('.manual'), mbar=sc.querySelector('.mbar');"
      + "var tip=sc.querySelector('.ctx-tip'), scroll=sc.querySelector('.scroll');"
      + "var go=sc.querySelector('.mbar .go');"
      + "return JSON.stringify({"
      + "mode:onBtn?onBtn.getAttribute('data-m'):'none',"
      + "manOn:getComputedStyle(man).display!=='none',"
      + "mbarOn:getComputedStyle(mbar).display!=='none',"
      + "tipOn:tip.classList.contains('on'),"
      + "scrollShown:getComputedStyle(scroll).display!=='none',"
      + "goText:go?go.textContent:'-',"
      + "goDis:go?go.classList.contains('dis'):null});})(" + i + ")")
      .then(JSON.parse);
  }
  function toastOf(i){
    return ev("(function(i){var t=document.querySelectorAll('.screen')[" + i + "]"
      + ".querySelector('.mini-toast');"
      + "return JSON.stringify({shown:t?getComputedStyle(t).display!=='none':false,txt:t?t.textContent:''});})(" + i + ")")
      .then(JSON.parse);
  }
  function vis(id){
    return ev("(function(){var a=document.getElementById('" + id + "');"
      + "return JSON.stringify({hidden:getComputedStyle(a).display==='none'});})()").then(JSON.parse);
  }

  /* 1) 三屏初始态 */
  const s0=await st(0), s1=await st(1), s2=await st(2);
  add('屏1 初始=AI模式（对话可见）', s0.mode==='ai'&&!s0.manOn&&s0.scrollShown, JSON.stringify(s0));
  add('屏2 初始=手动模式（表单可见）', s1.mode==='manual'&&s1.manOn&&s1.mbarOn, JSON.stringify(s1));
  add('屏3 初始=AI模式（建档演示）', s2.mode==='ai'&&!s2.manOn, JSON.stringify(s2));

  /* 2) 屏1 AI -> 手动 -> AI 往返 */
  await ev("switchMode(0,'manual')"); await sleep(300);
  const a1=await st(0);
  add('屏1 AI→手动（表单出+对话隐藏+提示条）',
      a1.mode==='manual'&&a1.manOn&&a1.mbarOn&&a1.tipOn&&!a1.scrollShown, JSON.stringify(a1));
  await ev("switchMode(0,'ai')"); await sleep(300);
  const a2=await st(0);
  add('屏1 手动→AI（对话回来+提示条消失）',
      a2.mode==='ai'&&!a2.manOn&&!a2.mbarOn&&!a2.tipOn&&a2.scrollShown, JSON.stringify(a2));

  /* 3) 连切 6 次不残留 */
  await ev("(function(){for(var i=0;i<6;i++){switchMode(0,i%2?'manual':'ai');}})()");
  await sleep(400);
  await ev("switchMode(0,'manual')"); await sleep(300);
  const a3=await st(0);
  add('屏1 连切6次后落到手动态，状态干净',
      a3.mode==='manual'&&a3.manOn&&a3.mbarOn&&a3.tipOn, JSON.stringify(a3));
  await ev("switchMode(0,'ai')"); await sleep(250);

  /* 4) 「回到对话」按钮 */
  await ev("switchMode(1,'manual')"); await sleep(250);
  await ev("backToChat(1)"); await sleep(300);
  const b1=await st(1);
  add('屏2 「回到对话」按钮生效', b1.mode==='ai'&&!b1.manOn&&b1.scrollShown, JSON.stringify(b1));

  /* 5) 缺项校验 */
  await ev("switchMode(1,'manual')"); await sleep(300);
  const c1=await st(1);
  add('屏2 缺加工费时按钮置灰并明写缺几项',
      c1.goDis===true && /缺\s*1\s*项/.test(c1.goText), 'go='+c1.goText);
  await ev("document.querySelectorAll('.screen')[1].querySelector('.mbar .go').click()");
  await sleep(300);
  const c2=await toastOf(1);
  add('屏2 缺项点确认被拦住并提示', c2.shown && /缺必填项/.test(c2.txt), JSON.stringify(c2));

  /* 6) 填上加工费 -> 解禁 */
  await ev("(function(){var i=document.querySelectorAll('.screen')[1].querySelector('#fee2');"
         + "i.value='50';i.dispatchEvent(new Event('input',{bubbles:true}));})()");
  await sleep(300);
  const d1=await st(1);
  add('屏2 填上加工费后按钮解禁',
      d1.goDis===false && /^确认开单/.test(d1.goText), 'go='+d1.goText);

  /* 7) 屏3 建档 */
  const e1=await vis('after3');
  add('屏3 建档前合并卡隐藏', e1.hidden===true, JSON.stringify(e1));
  await ev("createProduct(2)"); await sleep(400);
  const e2=await vis('after3');
  add('屏3 点「建档并用上」后出现合并完整卡', e2.hidden===false, JSON.stringify(e2));

  /* 8) 名称为空 -> 拦住 */
  await ev("(function(){document.getElementById('pn3').value='';"
         + "document.getElementById('after3').style.display='none';})()");
  await ev("createProduct(2)"); await sleep(300);
  const f1=await toastOf(2); const f2=await vis('after3');
  add('屏3 名称为空时建档被拦住', /名称必填/.test(f1.txt) && f2.hidden===true, JSON.stringify(f1));

  /* 9) 没拍标签 -> 拦住 */
  await ev("(function(){document.getElementById('pn3').value='醋酸板材深棕方框';"
         + "var s=document.getElementById('shot3');s.dataset.ok='';"
         + "if(s.style.background)s.style.background='';})()");
  await sleep(150);
  await ev("createProduct(2)"); await sleep(300);
  const g1=await toastOf(2); const g2=await vis('after3');
  add('屏3 没拍标签时建档被拦住（留证强制）',
      /标签/.test(g1.txt) && g2.hidden===true, JSON.stringify(g1));

  /* 10) 三屏互不干扰 */
  const x=await ev("(function(){var r=[];document.querySelectorAll('.screen').forEach(function(sc,i){"
                 + "var on=sc.querySelector('.seg-btn.on');"
                 + "r.push({i:i,mode:on?on.getAttribute('data-m'):'none'});});return JSON.stringify(r);})()")
             .then(JSON.parse);
  add('三屏各自独立（切一屏不影响另两屏）',
      x[0].mode==='ai'&&x[1].mode==='ai'&&x[2].mode==='ai', JSON.stringify(x));

  /* 11) 手动输入框真能打字 */
  await ev("switchMode(1,'manual')"); await sleep(300);
  await ev("(function(){document.querySelectorAll('.screen')[1].querySelector('#fee2').focus();})()");
  await sleep(120);
  for(const k of ['6','0']){ await send('Input.dispatchKeyEvent',{type:'char',text:k}); await sleep(25); }
  await sleep(250);
  const h1=await ev("(function(){var i=document.querySelectorAll('.screen')[1]"
                   + ".querySelector('#fee2');return JSON.stringify({v:i.value});})()").then(JSON.parse);
  add('手动表单输入框真能打字', String(h1.v).indexOf('60')>-1, JSON.stringify(h1));

  console.log('\n========== AI <-> 手动 切换 实测 ==========');
  let pass=0;
  out.forEach(function(r){ console.log(r[1]+'  '+r[0]+'   ['+r[2].slice(0,54)+']'); if(r[1]==='PASS')pass++; });
  console.log('=========================================');
  console.log('通过 '+pass+'/'+out.length+' · JS 错误 '+errs.length+(errs.length?(' -> '+errs.slice(0,2).join(';')):''));
  proc.kill(); process.exit(pass===out.length?0:1);
 }catch(e){ console.log('ERR:',e.message); try{proc.kill();}catch(_){} process.exit(2); }
})();
'''

io.open(OUT, 'w', encoding='utf-8', newline='').write(JS)
print('已生成', OUT)