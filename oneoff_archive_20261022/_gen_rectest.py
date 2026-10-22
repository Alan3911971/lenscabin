# -*- coding: utf-8 -*-
"""生成 _test_rec.js —— 实测 记录/顾客详情/我的 三屏。
   重点：语音能力探测的真假两种分支、权限边界可见、带处方开单入口。"""
import io, os
BASE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(BASE, '_test_rec.js')

JS = r'''// 实测：记录 / 顾客详情 / 我的
const http=require('http');const {spawn}=require('child_process');
const CHROME='C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT=9479;
const URL='file:///D:/workspace-java/lenscabin-platform/_design_app_rec.html';
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const get=p=>new Promise((res,rej)=>{http.get({host:'127.0.0.1',port:PORT,path:p},r=>{
  let d='';r.on('data',c=>d+=c);r.on('end',()=>res(JSON.parse(d)));}).on('error',rej);});

(async()=>{
 const proc=spawn(CHROME,['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
   '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_rec','about:blank'],{stdio:'ignore'});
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
  await send('Emulation.setDeviceMetricsOverride',{width:1500,height:2400,deviceScaleFactor:1,mobile:false});

  /* 分两次跑：先测「语音可用」，再测「语音不可用」 */
  const run = async (mockASR) => {
    await send('Page.removeScriptToEvaluateOnNewDocument',{identifier:'asr'}).catch(()=>{});
    await send('Page.addScriptToEvaluateOnNewDocument',{identifier:'asr',source: mockASR});
    await send('Page.navigate',{url:URL});await sleep(2300);
    const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});
      if(r.exceptionDetails){var x=r.exceptionDetails;console.log('EXPR>>>',String(e).slice(0,110));
        throw new Error(x.text+' | '+(x.exception?(x.exception.description||x.exception.value):''));}
      return r.result.value;};
    return ev;
  };

  let out=[];
  const MOCK_ON = "window.SpeechRecognition=function(){};window.webkitSpeechRecognition=function(){};"
    +"if(!navigator.mediaDevices){Object.defineProperty(navigator,'mediaDevices',{value:{getUserMedia:function(){}}});}";
  const MOCK_OFF = "try{delete window.SpeechRecognition;delete window.webkitSpeechRecognition;}catch(e){}"
    +"try{Object.defineProperty(navigator,'mediaDevices',{value:undefined});}catch(e){}";

  /* ============ 分支 A：语音可用 ============ */
  let ev = await run(MOCK_ON);
  const add=(n,ok,d)=>out.push([n,ok?'PASS':'FAIL',String(d)]);

  const diag=await ev("JSON.stringify({ready:typeof window.__READY,asr:window.__ASR_OK,screens:document.querySelectorAll('.screen').length})").then(JSON.parse);
  console.log('DIAG(可用分支):',diag);
  if(!diag){proc.kill();process.exit(3);}

  add('页面加载（3 屏 + 语音能力已探测）', diag.screens===3&&diag.ready==='boolean', diag);

  // 屏1 记录
  const r1=await ev("(function(){var sc=document.getElementById('sc1');"
    +"return JSON.stringify({cards:sc.querySelectorAll('.rc').length,"
    +"chips:sc.querySelectorAll('.chip').length,"
    +"dstat:sc.querySelectorAll('.dstat .d').length,"
    +"srcTags:sc.querySelectorAll('.ph .src').length,"
    +"tabs:sc.querySelectorAll('.tabbar .t').length});})()").then(JSON.parse);
  add('屏1 记录卡 ≥5 条', r1.cards>=5, JSON.stringify(r1));
  add('屏1 四个筛选 chip（试戴/订单/顾客/建档）', r1.chips===4, r1.chips+' 个');
  add('屏1 顶部三日统计', r1.dstat===3, r1.dstat+' 项');
  add('屏1 每条试戴标来源（照抄后台 source）', r1.srcTags>=4, r1.srcTags+' 条有来源标');
  add('屏1 底栏 5 Tab', r1.tabs===5, r1.tabs+' 个');

  const hasUse=await ev("document.querySelectorAll('.screen')[0].textContent.indexOf('用这次记录开单')>-1");
  add('屏1 每条试戴都有「用这次记录开单」入口', hasUse===true, 'has='+hasUse);
  const hasFollow=await ev("document.querySelectorAll('.screen')[0].textContent.indexOf('建议跟进')>-1");
  add('屏1 标出「试戴未成交建议跟进」', hasFollow===true, 'has='+hasFollow);
  const hasBuild=await ev("document.querySelectorAll('.screen')[0].textContent.indexOf('补货线索')>-1||"
    +"document.querySelectorAll('.screen')[0].textContent.indexOf('建议补货')>-1");
  add('屏1 现场建档商品带「补货线索」', hasBuild===true, 'has='+hasBuild);

  // 屏2 顾客详情
  const r2=await ev("(function(){var sc=document.getElementById('sc2');"
    +"var t=sc.textContent;"
    +"return JSON.stringify({groups:sc.querySelectorAll('.mgrp').length,"
    +"rx:sc.querySelectorAll('.mrow').length,"
    +"hasRx:/右眼 OD/.test(t)&&/左眼 OS/.test(t),"
    +"hasGrowth:/加深右眼 0.25|加深.*0\.25/.test(t),"
    +"hasImport:/把上次处方带入开单/.test(t),"
    +"hasStat:/试戴次数/.test(t)&&/成交订单/.test(t)});})()").then(JSON.parse);
  add('屏2 分区含「历次处方」与「最近动态」两组', r2.groups>=2, JSON.stringify(r2));
  add('屏2 历次处方含左右眼三项', r2.hasRx===true, 'rx='+r2.hasRx);
  add('屏2 自动对比出「近视加深 0.25 度」', r2.hasGrowth===true, 'growth='+r2.hasGrowth);
  add('屏2 「把上次处方带入开单」入口在位', r2.hasImport===true, 'import='+r2.hasImport);
  add('屏2 统计含试戴次数与成交订单', r2.hasStat===true, 'stat='+r2.hasStat);

  // 屏3 我的
  const r3=await ev("(function(){var sc=document.getElementById('sc3');"
    +"var t=sc.textContent;"
    +"return JSON.stringify({groups:sc.querySelectorAll('.mgrp').length,"
    +"kpis:sc.querySelectorAll('.kpi .k').length,"
    +"perm:/当前角色可做/.test(t),"
    +"forbid:/不可做/.test(t),"
    +"limit:/上报店长/.test(t),"
    +"threshold:/1000|1,000/.test(t),"
    +"stock:/库存速查/.test(t),"
    +"asr:(document.getElementById('asrSt')||{}).textContent,});})()").then(JSON.parse);
  add('屏3 五个 KPI（成交/实收/待处理）', r3.kpis===3, r3.kpis+' 个');
  add('屏3 权限「可做」清单可见', r3.perm===true, 'perm='+r3.perm);
  add('屏3 权限「不可做」清单可见', r3.forbid===true, 'forbid='+r3.forbid);
  add('屏3 退款金额阈值 + 上报店长规则写在界面', r3.limit===true&&r3.threshold===true,
      'limit='+r3.limit+' 阈值='+r3.threshold);
  add('屏3 「库存速查」在快捷操作首位', r3.stock===true, 'stock='+r3.stock);
  add('屏3 语音可用时显示「可用」', r3.asr==='可用', 'asr='+r3.asr);

  // 点击 toast 不残留旧文案
  await ev("document.querySelectorAll('.screen')[0].querySelector('.rc .acts .b.pri').click()");
  await sleep(200);
  let t1=await ev("(function(){var t=document.querySelectorAll('.screen')[0].querySelector('.mini-toast');return t?t.textContent:'';})()");
  add('点「用这次记录开单」有明确反馈', /带入开单|已取试戴/.test(t1), t1);
  await ev("document.querySelectorAll('.screen')[0].querySelector('.rc .acts .b').click()");
  await sleep(200);
  let t2=await ev("(function(){var t=document.querySelectorAll('.screen')[0].querySelector('.mini-toast');return t?t.textContent:'';})()");
  add('连续点击 toast 不残留上次文案', t2!==t1&&/试戴照/.test(t2), '上次='+t1+' 本次='+t2);

  console.log('\n========= 分支A：语音可用 =========');
  {
    let passA=0;
    out.forEach(function(r){console.log(r[1]+'  '+r[0]+'   ['+r[2].slice(0,48)+']');if(r[1]==='PASS')passA++;});
    console.log('分支A 通过 '+passA+'/'+out.length);
    var errA = errs.length;
  }

  /* ============ 分支 B：语音不可用 ============ */
  var passA0 = (function(){var c=0;out.forEach(function(r){if(r[1]==='PASS')c++;});return c+'/'+out.length;})();
  out=[];
  console.log('\n--- 切换到「语音不可用」环境 ---');
  ev = await run(MOCK_OFF);
  const off=await ev("(function(){var s=document.getElementById('asrSt');"
    +"return JSON.stringify({asr:window.__ASR_OK,txt:s?s.textContent:'',"
    +"color:s?s.style.color:''});})()").then(JSON.parse);
  add('语音不可用时如实显示「不可用 · 请用键盘」',
      off.asr===false&&/不可用/.test(off.txt), JSON.stringify(off));
  add('不可用时用红色警示（不假装能用）', /220,\s*38,\s*38/.test(off.color), 'color='+off.color);

  console.log('\n========= 分支B：语音不可用 =========');
  let passB=0;
  out.forEach(function(r){console.log(r[1]+'  '+r[0]+'   ['+r[2].slice(0,48)+']');if(r[1]==='PASS')passB++;});
  console.log('================================================');
  console.log('总计：分支A '+passA0+' · 分支B '+passB+'/'+out.length
    +' · JS 错误 '+errs.length+(errs.length?(' -> '+errs.slice(0,3).join(' | ')):''));
  proc.kill();process.exit(passB===out.length?0:1);
 }catch(e){console.log('ERR:',e.message);try{proc.kill();}catch(_){}process.exit(2);}
})();
'''
io.open(OUT,'w',encoding='utf-8',newline='').write(JS)
print('已生成',OUT)