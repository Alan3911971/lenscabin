# -*- coding: utf-8 -*-
"""生成 _test_proc3.js —— 实测加工台 v3（本店自己加工，无工厂推送）。
   核心断言：界面上不得出现「推送工厂」等工厂推送动作；加工人分配可操作；外包默认关。"""
import io, os
BASE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(BASE, '_test_proc3.js')

JS = r'''// 实测：加工台 v3 —— 本店自己加工
const http=require('http');const {spawn}=require('child_process');
const CHROME='C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT=9491;
const URL='file:///D:/workspace-java/lenscabin-platform/_design_app_proc3.html';
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const get=p=>new Promise((res,rej)=>{http.get({host:'127.0.0.1',port:PORT,path:p},r=>{
  let d='';r.on('data',c=>d+=c);r.on('end',()=>res(JSON.parse(d)));}).on('error',rej);});

(async()=>{
 const proc=spawn(CHROME,['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
   '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_proc3','about:blank'],{stdio:'ignore'});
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
  await send('Page.navigate',{url:URL});await sleep(2300);
  const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});
    if(r.exceptionDetails){var x=r.exceptionDetails;console.log('EXPR>>>',String(e).slice(0,110));
      throw new Error(x.text+' | '+(x.exception?(x.exception.description||x.exception.value):''));}
    return r.result.value;};

  const out=[];const add=(n,ok,d)=>out.push([n,ok?'PASS':'FAIL',String(d)]);
  const diag=await ev("JSON.stringify({ready:typeof window.__READY,screens:document.querySelectorAll('.screen').length})").then(JSON.parse);
  console.log('DIAG:',JSON.stringify(diag));
  if(!diag||diag.screens!==3){proc.kill();process.exit(3);}

  /* ===== 核心：界面上不能有「推送工厂」这类动作 ===== */
  const noPush=await ev("(function(){"
    +"var bad=[];"
    +"document.querySelectorAll('.acts .b,.mbar .go,.tabbar .t,button').forEach(function(b){"
    +"  var t=(b.textContent||'').trim();"
    +"  if(/推送工厂|送工厂|发往工厂|提交工厂/.test(t)) bad.push(t);});"
    +"return JSON.stringify({bad:bad, n:bad.length});})()").then(JSON.parse);
  add('★界面上没有任何「推送工厂」按钮', noPush.n===0, JSON.stringify(noPush));

  const bench=await ev("(function(){var sc=document.getElementById('sc1');var t=sc.textContent;"
    +"return JSON.stringify({self:/本店自己加工/.test(t), noFactory:/没有工厂推送/.test(t),"
    +"worker:/分配给店里的加工师傅/.test(t),"
    +"outsource0:/外包中/.test(t)&&/0/.test(t)});})()").then(JSON.parse);
  add('明确写「本店自己加工，没有工厂推送」',
      bench.self===true&&bench.noFactory===true, JSON.stringify(bench));
  add('明写「分配给店里的加工师傅」', bench.worker===true, 'worker='+bench.worker);
  add('顶部汇总含「外包中 0」', bench.outsource0===true, JSON.stringify(bench));

  /* ===== 加工人分配 ===== */
  const asg=await ev("(function(){var sc=document.getElementById('sc1');"
    +"return JSON.stringify({blocks:sc.querySelectorAll('.assign').length,"
    +"hasWorker:/李师傅/.test(sc.textContent),"
    +"hasWage:/工费/.test(sc.textContent),"
    +"hasQueue:/已排队/.test(sc.textContent),"
    +"hasChg:sc.querySelectorAll('.assign .chg').length});})()").then(JSON.parse);
  add('每张卡有「加工人」栏', asg.blocks>=2, 'assign '+asg.blocks+' 个');
  add('显示具体加工师傅（李师傅·本店加工）', asg.hasWorker===true, 'worker='+asg.hasWorker);
  add('显示工费（¥15/副）', asg.hasWage===true, 'wage='+asg.hasWage);
  add('未分配的显示排队时长', asg.hasQueue===true, 'queue='+asg.hasQueue);
  add('有「分配 / 换人」入口', asg.hasChg>=2, asg.hasChg+' 个');

  /* ===== 步骤从 5 步简化为 4 步（无推送工厂环） ===== */
  const steps=await ev("(function(){var sc=document.getElementById('sc1');"
    +"var s=sc.querySelector('.steps');"
    +"return JSON.stringify({count:s?s.querySelectorAll('.s').length:0,"
    +"labels:s?Array.prototype.map.call(s.querySelectorAll('.s .t'),function(x){return x.textContent.replace(/\\s/g,'');}):[]});})()").then(JSON.parse);
  add('工序 4 步（含「开单入队」，无推送工厂）',
      steps.count===4&&/开单入队/.test(steps.labels[0]), JSON.stringify(steps.labels));

  /* ===== 判定规则仍是商品勾选框 ===== */
  const rule=await ev("(function(){var sc=document.getElementById('sc1');var t=sc.textContent;"
    +"return JSON.stringify({copy:/选中=需要，取消=不需要/.test(t),"
    +"any:/勾选了「需要加工」/.test(t), noGuess:/不猜|不做推断/.test(t)||/判定仍按商品设置/.test(t)});})()").then(JSON.parse);
  add('判定仍按商品设置勾选框（未因改版丢掉）',
      rule.copy===true&&rule.any===true, JSON.stringify(rule));

  /* ===== 不进加工的：明写去向本店加工台之外 ===== */
  const skip=await ev("(function(){var sc=document.getElementById('sc1');var s=sc.querySelector('.skip');"
    +"if(!s)return JSON.stringify({none:true});var t=s.textContent;"
    +"return JSON.stringify({none:false,unchecked:/未勾选/.test(t),"
    +"noAny:/无任何商品勾选/.test(t),notBench:/不进本店加工台/.test(t),ship:/直接走发货/.test(t)});})()").then(JSON.parse);
  add('不需加工卡明写「未勾选」', skip.unchecked===true, JSON.stringify(skip));
  add('明写「不进本店加工台，直接走发货」',
      skip.notBench===true&&skip.ship===true, JSON.stringify(skip));

  /* ===== 屏2 工位屏：本机加工参数 ===== */
  const d2=await ev("(function(){var sc=document.getElementById('sc2');var t=sc.textContent;"
    +"return JSON.stringify({"
    +"params:/加工参数（本机）/.test(t),"
    +"machine:/磨边机/.test(t),"
    +"thick:/中心厚|边缘厚/.test(t),"
    +"pdLock:/按处方，不许改/.test(t),"
    +"frameOnly:/只装配，不磨/.test(t),"
    +"film:/膜层/.test(t),"
    +"qc:/度数与处方是否一致/.test(t),"
    +"bar:/暂停/.test(t)&&/完成加工/.test(t)&&/异常/.test(t)});})()").then(JSON.parse);
  add('工位屏有「加工参数（本机）」', d2.params===true, JSON.stringify(d2));
  add('有磨边机与中心厚/边缘厚（本机活）',
      d2.machine===true&&d2.thick===true, 'machine='+d2.machine);
  add('PD 标注「按处方，不许改」', d2.pdLock===true, 'pdLock='+d2.pdLock);
  add('镜架标注「只装配，不磨」', d2.frameOnly===true, 'frameOnly='+d2.frameOnly);
  add('膜层未确认有提醒', d2.film===true, 'film='+d2.film);
  add('质检必做度数核对', d2.qc===true, 'qc='+d2.qc);
  add('底栏是「暂停/完成加工/异常」而非推送工厂',
      d2.bar===true, 'bar='+d2.bar);

  /* ===== 屏3 外包：默认关 ===== */
  const d3=await ev("(function(){var sc=document.getElementById('sc3');var t=sc.textContent;"
    +"return JSON.stringify({"
    +"defOwn:/否 · 本店自己加工/.test(t),"
    +"tgOff:!document.getElementById('tg3').classList.contains('on'),"
    +"outHidden:getComputedStyle(document.getElementById('outF')).display==='none',"
    +"ownShown:getComputedStyle(document.getElementById('ownF')).display!=='none',"
    +"exception:/例外，不是常规/.test(t),"
    +"why:/外包原因/.test(t),"
    +"demoWarn:/Demo眼镜工厂/.test(t),"
    +"days:/2~3 天/.test(t)});})()").then(JSON.parse);
  add('外包默认是「否 · 本店自己加工」', d3.defOwn===true&&d3.tgOff===true, JSON.stringify(d3));
  add('默认状态下外包表单隐藏、本店流程显示',
      d3.outHidden===true&&d3.ownShown===true, JSON.stringify(d3));
  add('明写「外包是例外，不是常规」', d3.exception===true, 'exception='+d3.exception);
  add('外包原因必填（防乱用）', d3.why===true, 'why='+d3.why);
  add('明写「Demo眼镜工厂是演示数据不是真实外包方」', d3.demoWarn===true, 'demo='+d3.demoWarn);
  add('提醒外包多等 2~3 天', d3.days===true, 'days='+d3.days);

  /* ===== 开外包 → 表单出现 + 校验 ===== */
  await ev("document.getElementById('tg3').click()"); await sleep(300);
  const on=await ev("(function(){return JSON.stringify({"
    +"outShown:getComputedStyle(document.getElementById('outF')).display!=='none',"
    +"ownHidden:getComputedStyle(document.getElementById('ownF')).display==='none',"
    +"label:document.getElementById('swT3').textContent});})()").then(JSON.parse);
  add('开外包后表单出现、本店流程收起',
      on.outShown===true&&on.ownHidden===true&&/送到外面磨/.test(on.label), JSON.stringify(on));
  await ev("document.getElementById('ok3').click()"); await sleep(250);
  let t=await ev("(function(){var t=document.querySelectorAll('.screen')[2].querySelector('.mini-toast');return t?t.textContent:'';})()");
  add('外包三项没填齐被拦住并说明差什么', /还差/.test(t)&&/外包方/.test(t), t.slice(0,50));
  await ev("(function(){document.getElementById('cost3').value='20';"
    +"var w=document.getElementById('who3');w.innerHTML+='<option value=\\\"手工档口\\\">城东手工磨片</option>';w.selectedIndex=1;"
    +"var y=document.getElementById('why3');y.selectedIndex=1;})()");
  await ev("document.getElementById('ok3').click()"); await sleep(300);
  t=await ev("(function(){var t=document.querySelectorAll('.screen')[2].querySelector('.mini-toast');return t?t.textContent:'';})()");
  add('四项填齐后确认外包成功', /已标记为外包/.test(t), t.slice(0,50));
  await ev("document.getElementById('tg3').click()"); await sleep(250);
  const back=await ev("JSON.stringify({tg:document.getElementById('tg3').classList.contains('on'),"
    +"out:getComputedStyle(document.getElementById('outF')).display})");
  add('可切回「本店自己加工」', /false/.test(back)&&/none/.test(back), back);

  /* ===== toast 不残留 ===== */
  await ev("document.querySelectorAll('.screen')[0].querySelector('.pc .acts .b.pri').click()");
  await sleep(200);
  const t1=await ev("(function(){var t=document.querySelectorAll('.screen')[0].querySelector('.mini-toast');return t?t.textContent:'';})()");
  await ev("document.querySelectorAll('.screen')[0].querySelector('.pc .acts .b.blu').click()");
  await sleep(200);
  const t2=await ev("(function(){var t=document.querySelectorAll('.screen')[0].querySelector('.mini-toast');return t?t.textContent:'';})()");
  add('连续点击 toast 不残留上次文案', t1!==t2&&t2.length>0, 'A='+t1+' B='+t2);

  console.log('\n========= 加工台 v3 实测（本店自己加工）=========');
  let pass=0;
  out.forEach(function(r){console.log(r[1]+'  '+r[0]+'   ['+r[2].slice(0,48)+']');if(r[1]==='PASS')pass++;});
  console.log('=================================================');
  console.log('通过 '+pass+'/'+out.length+' · JS 错误 '+errs.length+(errs.length?(' -> '+errs.slice(0,3).join(' | ')):''));
  proc.kill();process.exit(pass===out.length?0:1);
 }catch(e){console.log('ERR:',e.message);try{proc.kill();}catch(_){}process.exit(2);}
})();
'''
io.open(OUT,'w',encoding='utf-8',newline='').write(JS)
print('已生成',OUT)