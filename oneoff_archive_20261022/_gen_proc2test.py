# -*- coding: utf-8 -*-
"""生成 _test_proc2.js —— 实测新版加工屏（按商品设置勾选判定）。
   核心：判定只看勾选框，且要标出开关来源（单品/分类/默认）。"""
import io, os
BASE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(BASE, '_test_proc2.js')

JS = r'''// 实测：加工屏 v2 —— 按商品设置里勾选的「需要加工」开关
const http=require('http');const {spawn}=require('child_process');
const CHROME='C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT=9487;
const URL='file:///D:/workspace-java/lenscabin-platform/_design_app_proc2.html';
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const get=p=>new Promise((res,rej)=>{http.get({host:'127.0.0.1',port:PORT,path:p},r=>{
  let d='';r.on('data',c=>d+=c);r.on('end',()=>res(JSON.parse(d)));}).on('error',rej);});

(async()=>{
 const proc=spawn(CHROME,['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
   '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_proc2','about:blank'],{stdio:'ignore'});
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

  /* ===== 判定规则必须照抄后台勾选框文案 ===== */
  const rule=await ev("(function(){var sc=document.getElementById('sc1');var t=sc.textContent;"
    +"return JSON.stringify({"
    +"copy:/选中=需要，取消=不需要/.test(t),"
    +"noGuess:/不猜/.test(t),"
    +"anyOne:/有一个勾选|任一商品勾选/.test(t),"
    +"noneToShip:/一个都没勾/.test(t)&&/直接走发货/.test(t),"
    +"cnt:sc.querySelectorAll('.judge .cnt .c').length});})()").then(JSON.parse);
  add('规则原文照抄后台「选中=需要，取消=不需要」', rule.copy===true, JSON.stringify(rule));
  add('明写「不猜」（不按类型/材质推断）', rule.noGuess===true, 'noGuess='+rule.noGuess);
  add('明写「任一商品勾选就进加工」', rule.anyOne===true, 'anyOne='+rule.anyOne);
  add('明写「一个都没勾 → 不进加工，直接走发货」', rule.noneToShip===true, JSON.stringify(rule));
  add('顶部三个汇总（有勾选/都没勾/快递单）', rule.cnt===3, rule.cnt+' 个');

  /* ===== 开关来源三态标注（可追溯） ===== */
  const src=await ev("(function(){var sc=document.getElementById('sc1');"
    +"var lv=sc.querySelectorAll('.src .lv');var kinds={};"
    +"Array.prototype.forEach.call(lv,function(l){kinds[l.textContent]=1;});"
    +"return JSON.stringify({blocks:sc.querySelectorAll('.src').length,"
    +"kinds:Object.keys(kinds), hasItem:/商品开关/.test(sc.textContent),"
    +"hasCat:/分类/.test(sc.textContent), hasDef:/默认/.test(sc.textContent)});})()").then(JSON.parse);
  add('每张加工卡都标开关来源', src.blocks>=3, 'src 块 '+src.blocks);
  add('来源标签含「商品开关」（单品自己勾的）', src.kinds.indexOf('商品开关')>-1, JSON.stringify(src.kinds));
  add('来源标签含「默认」（没设过按需要加工）', src.kinds.indexOf('默认')>-1, JSON.stringify(src.kinds));
  add('有卡片走分类级开关', src.hasCat===true, 'hasCat='+src.hasCat);

  /* ===== 三种履约都在加工列表 ===== */
  const ful=await ev("(function(){var sc=document.getElementById('sc1');var t=sc.textContent;"
    +"return JSON.stringify({ship:/快递/.test(t), store:/到店/.test(t), self:/自提/.test(t),"
    +"last:{ship:/待发货/.test(t), store:/当面交付/.test(t), self:/待取货/.test(t)}});})()").then(JSON.parse);
  add('★快递单在加工列表（末步=待发货）', ful.ship===true&&ful.last.ship===true, JSON.stringify(ful.last));
  add('★到店单在加工列表（末步=当面交付）', ful.store===true&&ful.last.store===true, JSON.stringify(ful.last));
  add('★自提单在加工列表（末步=待取货）', ful.self===true&&ful.last.self===true, JSON.stringify(ful.last));

  /* ===== 不需加工的：明写开关状态与去向 ===== */
  const skip=await ev("(function(){var sc=document.getElementById('sc1');var s=sc.querySelector('.skip');"
    +"if(!s)return JSON.stringify({none:true});var t=s.textContent;"
    +"return JSON.stringify({none:false,tag:/不需加工/.test(t),"
    +"unchecked:/未勾选/.test(t),noAny:/无任何商品勾选/.test(t),"
    +"toShip:/不进加工，直接进发货/.test(t)});})()").then(JSON.parse);
  add('存在「不需加工」卡片', skip.none===false, JSON.stringify(skip));
  add('明写开关状态「未勾选」', skip.unchecked===true, 'unchecked='+skip.unchecked);
  add('明写「无任何商品勾选」', skip.noAny===true, 'noAny='+skip.noAny);
  add('明写去向「不进加工，直接进发货」', skip.toShip===true, 'toShip='+skip.toShip);

  /* ===== 屏2：逐件看开关 ===== */
  const d2=await ev("(function(){var sc=document.getElementById('sc2');var t=sc.textContent;"
    +"return JSON.stringify({"
    +"head:/本单商品的/.test(t)&&/需要加工/.test(t),"
    +"oneIn:/1\\.67防蓝光近视镜片/.test(t)&&/已勾选/.test(t),"
    +"oneOut:/醋酸板材深棕方框/.test(t)&&/未勾选/.test(t),"
    +"verdict:/判定结果/.test(t),"
    +"oneItem:/1 件勾选/.test(t),"
    +"grindIt:/磨的是镜片/.test(t),"
    +"orig:/验光单原图/.test(t)&&/以原图为准/.test(t)});})()").then(JSON.parse);
  add('详情页有「本单商品的『需要加工』开关」区', d2.head===true, JSON.stringify(d2));
  add('逐件列出勾选的那件（1.67镜片 已勾选）', d2.oneIn===true, 'oneIn='+d2.oneIn);
  add('逐件列出未勾的那件（镜架 未勾选）', d2.oneOut===true, 'oneOut='+d2.oneOut);
  add('有「判定结果」结论区', d2.verdict===true, 'verdict='+d2.verdict);
  add('结论写明「1 件勾选 → 本单进加工」', d2.oneItem===true, 'oneItem='+d2.oneItem);
  add('结论点明「磨的是镜片」', d2.grindIt===true, 'grindIt='+d2.grindIt);
  add('有验光单原图 + 「以原图为准」', d2.orig===true, 'orig='+d2.orig);

  /* ===== 屏3：现场建档必须带上开关 ===== */
  const d3=await ev("(function(){var sc=document.getElementById('sc3');var t=sc.textContent;"
    +"var tg=document.getElementById('tg3');"
    +"return JSON.stringify({"
    +"hasSw:!!tg, on:tg?tg.classList.contains('on'):false,"
    +"same:/与后台商品列表同一个开关/.test(t),"
    +"guide:/镜架通常/.test(t)&&/取消勾选/.test(t),"
    +"guideLens:/镜片\\/成镜/.test(t),"
    +"safeHint:/拿不准就/.test(t),"
    +"catLabel:/分类开关/.test(t),"
    +"noGuess:/否则/.test(t)&&/判定不了/.test(t)});})()").then(JSON.parse);
  add('现场建档带「需要加工」开关（默认勾选）', d3.hasSw===true&&d3.on===true, JSON.stringify(d3));
  add('明写「与后台商品列表同一个开关」', d3.same===true, 'same='+d3.same);
  add('给出明确指引：镜架取消 / 镜片成镜保持', d3.guide===true&&d3.guideLens===true, JSON.stringify(d3));
  add('说明「拿不准就勾上」及原因', d3.safeHint===true, 'hint='+d3.safeHint);
  add('分类下拉标出该分类开关状态', d3.catLabel===true, 'cat='+d3.catLabel);
  add('明写不配开关的后果（判定不了）', d3.noGuess===true, 'noGuess='+d3.noGuess);

  /* ===== 屏3 开关可切且语义同步 ===== */
  await ev("document.getElementById('tg3').click()"); await sleep(250);
  const off=await ev("(function(){var tg=document.getElementById('tg3');"
    +"var row=tg.closest('.swrow');var t=row.querySelector('.t');var d=row.querySelector('.d');"
    +"return JSON.stringify({on:tg.classList.contains('on'),warn:row.classList.contains('warn'),"
    +"label:t.textContent,desc:d.textContent});})()").then(JSON.parse);
  add('开关取消后标签变「☐ 不需要加工」',
      off.on===false&&/不需要加工/.test(off.label), JSON.stringify(off));
  add('开关取消后说明改为「不进加工，直接走发货」',
      /直接走发货/.test(off.desc), 'desc='+off.desc.slice(0,40));
  await ev("document.getElementById('tg3').click()"); await sleep(200);

  /* ===== 建档三项校验 ===== */
  await ev("(function(){document.getElementById('nm3').value='';})()");
  await ev("mk()"); await sleep(250);
  let t=await ev("(function(){var t=document.querySelectorAll('.screen')[2].querySelector('.mini-toast');return t?t.textContent:'';})()");
  add('建档：名称为空被拦住', /名称必填/.test(t), t);
  await ev("(function(){document.getElementById('nm3').value='醋酸板材深棕方框';})()");
  await ev("mk()"); await sleep(250);
  t=await ev("(function(){var t=document.querySelectorAll('.screen')[2].querySelector('.mini-toast');return t?t.textContent:'';})()");
  add('建档：未拍标签被拦住', /标签/.test(t), t);
  await ev("shoot()"); await sleep(200);
  await ev("mk()"); await sleep(300);
  t=await ev("(function(){var t=document.querySelectorAll('.screen')[2].querySelector('.mini-toast');return t?t.textContent:'';})()");
  add('建档成功且回显开关状态', /已建档并用上/.test(t)&&/需要加工/.test(t), t.slice(0,60));

  /* ===== toast 不残留 ===== */
  await ev("document.querySelectorAll('.screen')[0].querySelector('.pc .acts .b.pri').click()");
  await sleep(200);
  const t1=await ev("(function(){var t=document.querySelectorAll('.screen')[0].querySelector('.mini-toast');return t?t.textContent:'';})()");
  await ev("document.querySelectorAll('.screen')[0].querySelector('.pc .acts .b').click()");
  await sleep(200);
  const t2=await ev("(function(){var t=document.querySelectorAll('.screen')[0].querySelector('.mini-toast');return t?t.textContent:'';})()");
  add('连续点击 toast 不残留上次文案', t1!==t2&&t2.length>0, 'A='+t1+' B='+t2);

  console.log('\n========= 加工屏 v2 实测（按商品勾选）=========');
  let pass=0;
  out.forEach(function(r){console.log(r[1]+'  '+r[0]+'   ['+r[2].slice(0,48)+']');if(r[1]==='PASS')pass++;});
  console.log('================================================');
  console.log('通过 '+pass+'/'+out.length+' · JS 错误 '+errs.length+(errs.length?(' -> '+errs.slice(0,3).join(' | ')):''));
  proc.kill();process.exit(pass===out.length?0:1);
 }catch(e){console.log('ERR:',e.message);try{proc.kill();}catch(_){}process.exit(2);}
})();
'''
io.open(OUT,'w',encoding='utf-8',newline='').write(JS)
print('已生成',OUT)