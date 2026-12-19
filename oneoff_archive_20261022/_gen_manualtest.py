# -*- coding: utf-8 -*-
"""生成 _test_manual.js —— 实测手动开单屏的金额算法与交互。
   金额期望值按后台 guide-orders.html 的真实算法手算，不用测试脚本自己的逻辑。"""
import io, os

BASE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(BASE, '_test_manual.js')

JS = r'''// 实测：手动开单屏 —— 金额算法 / 商品表 / 搜索 / 现场建档 / 支付
const http=require('http');const {spawn}=require('child_process');
const CHROME='C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT=9467;
const URL='file:///D:/workspace-java/lenscabin-platform/_design_app_manual.html';
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const get=p=>new Promise((res,rej)=>{http.get({host:'127.0.0.1',port:PORT,path:p},r=>{
  let d='';r.on('data',c=>d+=c);r.on('end',()=>res(JSON.parse(d)));}).on('error',rej);});

(async()=>{
 const proc=spawn(CHROME,['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
   '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_man','about:blank'],{stdio:'ignore'});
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
  await send('Page.navigate',{url:URL});await sleep(2400);
  const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});
    if(r.exceptionDetails){var x=r.exceptionDetails;console.log('EXPR>>>',String(e).slice(0,110));
      throw new Error(x.text+' | '+(x.exception?(x.exception.description||x.exception.value):''));}
    return r.result.value;};

  const out=[];const add=(n,ok,d)=>out.push([n,ok?'PASS':'FAIL',String(d)]);

  const diag=await ev("JSON.stringify({ready:typeof window.__READY,screens:document.querySelectorAll('.screen').length,calc:typeof calc,bc:typeof backCalc})");
  console.log('DIAG:',diag);
  if(!diag){proc.kill();process.exit(3);}

  /* ---------- 屏1 金额算法 ---------- */
  // 屏1 已选：镜架 380×1（可打折，折扣100）、蔡司 598×1（🔒限制打折）
  // 整体折扣 90%，加工费 50
  // 期望（照后台算法）：
  //   镜架参与打折：380 * 100% * 90% = 342
  //   蔡司限制打折：598 * 100% = 598（不乘整体折扣）
  //   actualGoods = 940；total = 978；gd = 38；实收 = 990
  const m1=await ev("JSON.stringify({gross:document.getElementById('gross1').textContent,"
    +"gd:document.getElementById('gd1').textContent,"
    +"fee:document.getElementById('fee1v').textContent,"
    +"tot:document.getElementById('tot1').textContent,"
    +"act:document.getElementById('act1').value})").then(JSON.parse);
  add('屏1 原价合计 ¥978.00（380+598）', m1.gross==='¥978.00', JSON.stringify(m1));
  add('屏1 整体折扣只对可打折商品生效（-¥38 = 380×10%）',
      m1.gd==='-¥38.00', 'gd='+m1.gd);
  add('屏1 实收 ¥990.00（🔒蔡司 598 不打折 + 镜架折后 342 + 加工费 50）',
      m1.tot==='¥990.00'&&m1.act==='990.00', 'tot='+m1.tot+' act='+m1.act);

  /* ---------- 屏2 三件商品金额 ---------- */
  // 屏2：镜架380×1、蔡司598×1、清洗液28×1，整体折扣90%，加工费50
  // 期望：goodsTotal=1006；全部可打折 → actualGoods = 1006*0.9 = 905.4；gd=100.6；实收=955.4
  const m2v=await ev("document.querySelectorAll('.screen')[1].querySelector('.amt .r.tot .v').textContent");
  const m2gd=await ev("document.querySelectorAll('.screen')[1].querySelectorAll('.amt .r')[1].children[1].textContent");
  add('屏2 三件商品实收 ¥955.40（(380+598+28)×90% + 50）',
      m2v==='¥955.40', 'tot='+m2v+' 折扣行='+m2gd);

  /* ---------- 实收倒推折扣 ---------- */
  await ev("(function(){var a=document.getElementById('act1');a.value='900';"
    +"a.dispatchEvent(new Event('input',{bubbles:true}));})()");
  await sleep(300);
  const bc=await ev("(function(){var tb=document.getElementById('items1');var r=[];"
    +"tb.querySelectorAll('tr').forEach(function(tr){var i=tr.querySelectorAll('input');"
    +"var d=tr.querySelector('input[disabled]');"
    +"r.push({n:tr.querySelector('.nm-t').textContent.slice(0,8),"
    +"pct:d?'LOCK':(i[2]?i[2].value:'-')});});return JSON.stringify(r);})()").then(JSON.parse);
  // 目标实收900 → 目标商品额 850；可打折的只有镜架 380 → 它必须独自承担 850/380
  // → 超过 100%，会被钳制为 100%（因为 850 > 380）
  add('实收倒推：🔒商品折扣锁定不被改', bc[1] && bc[1].pct==='LOCK', JSON.stringify(bc[1]));
  const totAfter=await ev("document.getElementById('tot1').textContent");
  add('实收倒推后总实收回填 ¥900.00', totAfter==='¥900.00', 'tot='+totAfter);

  // 合理的倒推：实收 800 → 目标商品 750，镜架 380 不够，得超 100% 被钳制
  // 改成 3 件都可打折的场景验证比例分摊：用屏2
  await ev("(function(){var tb=document.getElementById('items2');"
    +"tb.querySelectorAll('tr').forEach(function(tr){var i=tr.querySelectorAll('input');"
    +"i[0].value=i[0].value; i[1].value='1';});"
    +"var a=document.getElementById('act1');})()");
  await sleep(200);

  // 屏1 把加工费改成 0、整体折扣 100，实收填 950 → 目标商品 950
  // 镜架 380 可打折 → pct = 950/380*100 = 250 → 钳 100
  await ev("(function(){var sc=document.getElementById('sc1');"
    +"Array.prototype.forEach.call(sc.querySelectorAll('.row'),function(r){"
    +"var lb=r.querySelector('label');"
    +"if(lb&&lb.textContent.indexOf('加工费')>-1)r.querySelector('input').value='0';"
    +"if(lb&&lb.textContent.indexOf('整体折扣')>-1)r.querySelector('input').value='100';});"
    +"calc(1);})()");
  await sleep(300);
  await ev("(function(){var a=document.getElementById('act1');a.value='900';"
    +"a.dispatchEvent(new Event('input',{bubbles:true}));})()");
  await sleep(350);
  const bc2=await ev("(function(){var tb=document.getElementById('items1');var r=[];"
    +"tb.querySelectorAll('tr').forEach(function(tr){var i=tr.querySelectorAll('input');"
    +"var d=tr.querySelector('input[disabled]');"
    +"r.push({n:tr.querySelector('.nm-t').textContent.slice(0,8),"
    +"pct:d?'LOCK':(i[2]?parseFloat(i[2].value):null)});});return JSON.stringify(r);})()").then(JSON.parse);
  add('实收倒推：折扣被钳制在 0~100 之间',
      bc2[0] && bc2[0].pct!==null && bc2[0].pct>=0 && bc2[0].pct<=100,
      '镜架pct='+(bc2[0]?bc2[0].pct:'-'));

  /* ---------- 搜索并加入商品 ---------- */
  const before=await ev("document.querySelectorAll('.screen')[1].querySelectorAll('#items2 tr').length");
  await ev("doSearch(2)"); await sleep(300);
  const resN=await ev("document.querySelectorAll('.screen')[1].querySelectorAll('#res2 .ri2').length");
  add('屏2 搜索出结果列表', resN>0, '结果 '+resN+' 条');
  await ev("document.querySelectorAll('.screen')[1].querySelector('#res2 .ri2').click()");
  await sleep(300);
  const after=await ev("document.querySelectorAll('.screen')[1].querySelectorAll('#items2 tr').length");
  add('点搜索结果直接加入已选（一次点击）', after===before+1, before+' → '+after);

  /* ---------- 删除商品 ---------- */
  await ev("document.querySelectorAll('.screen')[1].querySelector('#items2 tr .del').click()");
  await sleep(250);
  const afterDel=await ev("document.querySelectorAll('.screen')[1].querySelectorAll('#items2 tr').length");
  add('点删除能移除该商品', afterDel===after-1, after+' → '+afterDel);

  /* ---------- 取镜方式联动发货地址 ---------- */
  const addrBefore=await ev("getComputedStyle(document.getElementById('addr1')).display");
  await ev("(function(){var s=document.getElementById('pm1');s.value='agent';"
    +"toggleAddr(s,1);})()");
  await sleep(250);
  const addrAfter=await ev("getComputedStyle(document.getElementById('addr1')).display");
  add('取镜方式选「代发货」→ 发货地址出现',
      addrBefore==='none'&&addrAfter!=='none', addrBefore+' → '+addrAfter);
  await ev("(function(){var s=document.getElementById('pm1');s.value='store';toggleAddr(s,1);})()");

  /* ---------- 首单优惠开关 ---------- */
  const tgBefore=await ev("document.getElementById('tg1').classList.contains('on')");
  await ev("document.getElementById('tg1').click()"); await sleep(250);
  const tgAfter=await ev("document.getElementById('tg1').classList.contains('on')");
  add('新客首单优惠开关可切换（默认开、可取消）',
      tgBefore===true&&tgAfter===false, tgBefore+' → '+tgAfter);
  await ev("document.getElementById('tg1').click()");

  /* ---------- 优惠券 ---------- */
  await ev("(function(){var sc=document.getElementById('sc1');"
    +"var sel=null;Array.prototype.forEach.call(sc.querySelectorAll('.row'),function(r){"
    +"var lb=r.querySelector('label');"
    +"if(lb&&lb.textContent.indexOf('优惠券')>-1&&!sel)sel=r.querySelector('select');});"
    +"if(sel){sel.selectedIndex=1;sel.dispatchEvent(new Event('change',{bubbles:true}));}})()");
  await sleep(300);
  const cpn=await ev("document.getElementById('cpn1').textContent");
  add('优惠券选中后金额明细显示该券', cpn!=='未使用', 'cpn='+cpn);
  // 取消优惠券应恢复
  await ev("(function(){var sc=document.getElementById('sc1');"
    +"var sel=null;Array.prototype.forEach.call(sc.querySelectorAll('.row'),function(r){"
    +"var lb=r.querySelector('label');"
    +"if(lb&&lb.textContent.indexOf('优惠券')>-1&&!sel)sel=r.querySelector('select');});"
    +"if(sel){sel.selectedIndex=0;sel.dispatchEvent(new Event('change',{bubbles:true}));}})()");
  await sleep(250);
  add('取消优惠券恢复为「未使用」',
      (await ev("document.getElementById('cpn1').textContent"))==='未使用', 'ok');

  /* ---------- 现场建档三项校验 ---------- */
  await ev("openNew(3)"); await sleep(300);
  const npVis=await ev("getComputedStyle(document.getElementById('np3')).display!=='none'");
  add('点「现场建档」弹出建档卡', npVis===true, 'visible='+npVis);
  // 名称空
  await ev("mkProd(3)"); await sleep(250);
  let t=await ev("(function(){var t=document.querySelectorAll('.screen')[2].querySelector('.mini-toast');"
    +"return t?t.textContent:'';})()");
  let still=await ev("getComputedStyle(document.getElementById('np3')).display!=='none'");
  add('建档：名称为空被拦住', /名称必填/.test(t)&&still===true, t);
  // 售价空
  await ev("(function(){document.getElementById('npn3').value='醋酸板材深棕方框';})()");
  await ev("mkProd(3)"); await sleep(250);
  t=await ev("(function(){var t=document.querySelectorAll('.screen')[2].querySelector('.mini-toast');"
    +"return t?t.textContent:'';})()");
  add('建档：售价为空被拦住', /售价必填/.test(t), t);
  // 没拍标签
  await ev("(function(){document.getElementById('npp3').value='380';})()");
  await ev("mkProd(3)"); await sleep(250);
  t=await ev("(function(){var t=document.querySelectorAll('.screen')[2].querySelector('.mini-toast');"
    +"return t?t.textContent:'';})()");
  add('建档：未拍标签被拦住（留证强制）', /标签/.test(t), t);
  // 拍标签后成功
  await ev("shoot(3)"); await sleep(200);
  await ev("mkProd(3)"); await sleep(350);
  still=await ev("getComputedStyle(document.getElementById('np3')).display!=='none'");
  t=await ev("(function(){var t=document.querySelectorAll('.screen')[2].querySelector('.mini-toast');"
    +"return t?t.textContent:'';})()");
  add('建档：三项齐全后成功并收起', still===false&&/已建档/.test(t), t);

  /* ---------- 空态按钮拦截 ---------- */
  await ev("document.querySelectorAll('.screen')[2].querySelector('.abar .go').click()");
  await sleep(250);
  t=await ev("(function(){var t=document.querySelectorAll('.screen')[2].querySelector('.mini-toast');"
    +"return t?t.textContent:'';})()");
  add('屏3 空态点确认给提示而非静默', /请先选商品|必填/.test(t), t);

  /* ---------- 支付方式互斥 ---------- */
  const payN=await ev("(function(){var n=0;"
    +"document.querySelectorAll('.screen')[0].querySelectorAll('#pay1 .p').forEach(function(p){if(p.classList.contains('on'))n++;});"
    +"return String(n);})()");
  add('支付方式单选互斥（同时只有 1 个选中）', payN==='1', '选中数='+payN);
  await ev("document.querySelectorAll('.screen')[0].querySelectorAll('#pay1 .p')[1].click()");
  await sleep(250);
  const payAfter=await ev("(function(){var ps=document.querySelectorAll('.screen')[0].querySelectorAll('#pay1 .p');"
    +"var on=[];ps.forEach(function(p,i){if(p.classList.contains('on'))on.push(i);});"
    +"return JSON.stringify(on);})()").then(JSON.parse);
  add('点微信后仅微信选中', payAfter.length===1&&payAfter[0]===1, JSON.stringify(payAfter));

  console.log('\n========= 手动开单屏 实测（对齐后台实现）=========');
  let pass=0;
  out.forEach(function(r){console.log(r[1]+'  '+r[0]+'   ['+r[2].slice(0,50)+']');if(r[1]==='PASS')pass++;});
  console.log('===============================================');
  console.log('通过 '+pass+'/'+out.length+' · JS 错误 '+errs.length+(errs.length?(' -> '+errs.slice(0,3).join(' | ')):''));
  proc.kill();process.exit(pass===out.length?0:1);
 }catch(e){console.log('ERR:',e.message);try{proc.kill();}catch(_){}process.exit(2);}
})();
'''

io.open(OUT, 'w', encoding='utf-8', newline='').write(JS)
print('已生成', OUT)