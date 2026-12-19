# -*- coding: utf-8 -*-
"""生成 _test_proc.js —— 实测加工屏。
   核心断言：快递/到店/自提三种履约的单都出现在加工列表（用户拍板的规则）。"""
import io, os
BASE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(BASE, '_test_proc.js')

JS = r'''// 实测：加工屏 —— 按「含镜片就加工」判定
const http=require('http');const {spawn}=require('child_process');
const CHROME='C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT=9483;
const URL='file:///D:/workspace-java/lenscabin-platform/_design_app_proc.html';
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const get=p=>new Promise((res,rej)=>{http.get({host:'127.0.0.1',port:PORT,path:p},r=>{
  let d='';r.on('data',c=>d+=c);r.on('end',()=>res(JSON.parse(d)));}).on('error',rej);});

(async()=>{
 const proc=spawn(CHROME,['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
   '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_proc','about:blank'],{stdio:'ignore'});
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

  /* ============ 核心：三种履约都在加工列表 ============ */
  const ful=await ev("(function(){var sc=document.getElementById('sc1');var t=sc.textContent;"
    +"return JSON.stringify({"
    +"ship:t.indexOf('快递')>-1, store:t.indexOf('到店')>-1, self:t.indexOf('自提')>-1,"
    +"tags:sc.querySelectorAll('.tag').length, why:sc.querySelectorAll('.why').length});})()").then(JSON.parse);
  add('★快递单在加工列表', ful.ship===true, JSON.stringify(ful));
  add('★到店单在加工列表', ful.store===true, JSON.stringify(ful));
  add('★自提单在加工列表', ful.self===true, JSON.stringify(ful));
  add('每张加工卡都写「为什么这单要加工」', ful.why>=3, 'why 块 '+ful.why);

  /* ============ 判定规则写在界面上 ============ */
  const rule=await ev("(function(){var sc=document.getElementById('sc1');var t=sc.textContent;"
    +"return JSON.stringify({rule:/只要订单含镜片就进加工/.test(t),"
    +"indep:/跟履约方式无关/.test(t),"
    +"three:/快递 ✚ 到店 ✚ 自提/.test(t)||/快递/.test(t)&&/到店/.test(t)&&/自提/.test(t),"
    +"excl:/纯成品/.test(t),"
    +"cnt:sc.querySelectorAll('.judge .cnt .c').length});})()").then(JSON.parse);
  add('顶部蓝条写明判定规则原文', rule.rule===true, JSON.stringify(rule));
  add('明确写「跟履约方式无关」', rule.indep===true, 'indep='+rule.indep);
  add('明确写纯成品不进加工', rule.excl===true, 'excl='+rule.excl);
  add('顶部三个汇总数字（含镜片/纯成品/快递单）', rule.cnt===3, rule.cnt+' 个');

  /* ============ 加工五步流程（照抄后台 processingStatus 5 值）============ */
  const steps=await ev("(function(){var sc=document.getElementById('sc1');"
    +"return JSON.stringify({chips:Array.prototype.map.call(sc.querySelectorAll('.chip'),function(c){return c.textContent.trim();}),"
    +"stepBoxes:sc.querySelectorAll('.steps').length,"
    +"stepLabels:sc.querySelectorAll('.steps')[0]?sc.querySelectorAll('.steps')[0].querySelectorAll('.s').length:0});})()").then(JSON.parse);
  add('筛选 chip = 5 个加工态（待确认处方/待加工/加工中/质检/待取货）',
      steps.chips.length===5&&/待确认处方/.test(steps.chips[0])&&/待加工/.test(steps.chips[1]),
      JSON.stringify(steps.chips));
  add('步骤条 5 步', steps.stepBoxes>=3&&steps.stepLabels===5,
      '步骤条 '+steps.stepBoxes+' 个，每条 '+steps.stepLabels+' 步');

  /* ============ 履约方式决定最后一步 ============ */
  const last=await ev("(function(){var sc=document.getElementById('sc1');"
    +"var t=sc.textContent;"
    +"return JSON.stringify({shipLast:/待发货/.test(t), storeLast:/当面交付/.test(t),"
    +"selfLast:/待取货/.test(t)});})()").then(JSON.parse);
  add('快递单最后一步是「待发货」（加工完接着发货）', last.shipLast===true, JSON.stringify(last));
  add('到店单最后一步是「当面交付」', last.storeLast===true, JSON.stringify(last));
  add('自提单最后一步是「待取货」', last.selfLast===true, JSON.stringify(last));

  /* ============ 不进加工的：明写理由，不静默隐藏 ============ */
  const skip=await ev("(function(){var sc=document.getElementById('sc1');"
    +"var s=sc.querySelector('.skip');if(!s)return JSON.stringify({none:true});"
    +"var t=s.textContent;"
    +"return JSON.stringify({none:false, tag:/不需加工/.test(t),"
    +"why:/不含镜片/.test(t), toShip:/直接进发货/.test(t),"
    +"hasProduct:/硬质镜盒/.test(t)});})()").then(JSON.parse);
  add('存在「不进加工」卡片（不静默隐藏）', skip.none===false, JSON.stringify(skip));
  add('标「不需加工」', skip.tag===true, 'tag='+skip.tag);
  add('明写理由「不含镜片」', skip.why===true, 'why='+skip.why);
  add('明写去向「直接进发货」', skip.toShip===true, 'toShip='+skip.toShip);
  add('列出具体是哪个商品（硬质镜盒）', skip.hasProduct===true, 'prod='+skip.hasProduct);

  /* ============ 屏2 加工详情：判定可追溯 ============ */
  const d2=await ev("(function(){var sc=document.getElementById('sc2');var t=sc.textContent;"
    +"return JSON.stringify({"
    +"why:/为什么这单要加工/.test(t),"
    +"type:/type=LENS/.test(t),"
    +"refr:/折射率 1\\.67/.test(t),"
    +"frameNo:/type=FRAME/.test(t),"
    +"rx:/处方/.test(t),"
    +"pd:/瞳距 PD/.test(t),"
    +"orig:/验光单原图/.test(t),"
    +"origRule:/以原图为准/.test(t),"
    +"film:/膜层/.test(t),"
    +"filmPending:/待确认/.test(t),"
    +"addWarn:/ADD/.test(t)&&/渐进/.test(t)});})()").then(JSON.parse);
  add('详情页有「为什么这单要加工」判定依据', d2.why===true, JSON.stringify(d2));
  add('逐件列出 type（LENS 触发 / FRAME 不触发）', d2.type===true&&d2.frameNo===true, 'type='+d2.type);
  add('列出折射率作为加工依据', d2.refr===true, 'refr='+d2.refr);
  add('有验光单原图作为核对依据', d2.orig===true, 'orig='+d2.orig);
  add('明写「AI 值与原图不一致以原图为准」', d2.origRule===true, 'rule='+d2.origRule);
  add('膜层未确认时标出', d2.film===true&&d2.filmPending===true, 'film='+d2.film);
  add('ADD 缺失时提示确认是否渐进片', d2.addWarn===true, 'add='+d2.addWarn);

  /* ============ 屏3 数据体检：只报告不动生产 ============ */
  const d3=await ev("(function(){var sc=document.getElementById('sc3');var t=sc.textContent;"
    +"return JSON.stringify({"
    +"np:/need_processing/.test(t),"
    +"empty:/0\\/15/.test(t)||/全部为空/.test(t),"
    +"dirty:/已发货/.test(t)&&/SHIPPED/.test(t),"
    +"dirtyN:/3 单|共 3 单|3 ⚠/.test(t),"
    +"lost:/凭空/.test(t)||/漏掉/.test(t),"
    +"noTouch:/我未动生产数据/.test(t),"
    +"rows:sc.querySelectorAll('.scroll > div').length});})()").then(JSON.parse);
  add('体检页报告 need_processing 字段全空', d3.np===true&&d3.empty===true, JSON.stringify(d3));
  add('体检页报告 processing_status 混入发货状态', d3.dirty===true, 'dirty='+d3.dirty);
  add('点明后果：3 单会被筛选漏掉', d3.lost===true, 'lost='+d3.lost);
  add('明写「我未动生产数据」', d3.noTouch===true, 'noTouch='+d3.noTouch);

  /* ============ toast 不残留 ============ */
  await ev("document.querySelectorAll('.screen')[0].querySelector('.pc .acts .b.pri').click()");
  await sleep(200);
  const t1=await ev("(function(){var t=document.querySelectorAll('.screen')[0].querySelector('.mini-toast');return t?t.textContent:'';})()");
  await ev("document.querySelectorAll('.screen')[0].querySelector('.pc .acts .b.dan').click()");
  await sleep(200);
  const t2=await ev("(function(){var t=document.querySelectorAll('.screen')[0].querySelector('.mini-toast');return t?t.textContent:'';})()");
  add('连续点击 toast 不残留上次文案', t1!==t2&&t2.length>0, 'A='+t1+' B='+t2);

  console.log('\n========= 加工屏 实测（含镜片就加工）=========');
  let pass=0;
  out.forEach(function(r){console.log(r[1]+'  '+r[0]+'   ['+r[2].slice(0,48)+']');if(r[1]==='PASS')pass++;});
  console.log('============================================');
  console.log('通过 '+pass+'/'+out.length+' · JS 错误 '+errs.length+(errs.length?(' -> '+errs.slice(0,3).join(' | ')):''));
  proc.kill();process.exit(pass===out.length?0:1);
 }catch(e){console.log('ERR:',e.message);try{proc.kill();}catch(_){}process.exit(2);}
})();
'''
io.open(OUT,'w',encoding='utf-8',newline='').write(JS)
print('已生成',OUT)