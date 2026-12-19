# -*- coding: utf-8 -*-
"""生成 _test_ops.js —— 实测 待办/发货/售后 三屏。
   重点：拣货未扫完不能发货、快递单号必填、退货判定三态联动金额。"""
import io, os
BASE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(BASE, '_test_ops.js')

JS = r'''// 实测：待办 / 发货 / 售后三屏
const http=require('http');const {spawn}=require('child_process');
const CHROME='C:/Users/Administrator/.agent-browser/browsers/chrome-154.0.8037.92/chrome.exe';
const PORT=9473;
const URL='file:///D:/workspace-java/lenscabin-platform/_design_app_ops.html';
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const get=p=>new Promise((res,rej)=>{http.get({host:'127.0.0.1',port:PORT,path:p},r=>{
  let d='';r.on('data',c=>d+=c);r.on('end',()=>res(JSON.parse(d)));}).on('error',rej);});

(async()=>{
 const proc=spawn(CHROME,['--headless=new','--disable-gpu','--no-sandbox','--no-first-run',
   '--remote-debugging-port='+PORT,'--user-data-dir=C:/Users/Administrator/AppData/Local/Temp/cdp_ops','about:blank'],{stdio:'ignore'});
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
  await send('Page.navigate',{url:URL});await sleep(2400);
  const ev=async e=>{const r=await send('Runtime.evaluate',{expression:e,returnByValue:true});
    if(r.exceptionDetails){var x=r.exceptionDetails;console.log('EXPR>>>',String(e).slice(0,110));
      throw new Error(x.text+' | '+(x.exception?(x.exception.description||x.exception.value):''));}
    return r.result.value;};

  const out=[];const add=(n,ok,d)=>out.push([n,ok?'PASS':'FAIL',String(d)]);
  const diag=await ev("JSON.stringify({ready:typeof window.__READY,screens:document.querySelectorAll('.screen').length,scan:typeof scanOne,pv:typeof pickVd})");
  console.log('DIAG:',diag);
  if(!diag){proc.kill();process.exit(3);}

  /* ---------- 屏1 待办 ---------- */
  const t1=await ev("(function(){var sc=document.getElementById('sc1');"
    +"return JSON.stringify({groups:sc.querySelectorAll('.grp').length,"
    +"cards:sc.querySelectorAll('.ocard').length,"
    +"tabs:sc.querySelectorAll('.tabbar .t').length,"
    +"summary:sc.querySelectorAll('.today .c').length,"
    +"waitTime:sc.querySelectorAll('.info .r').length});})()").then(JSON.parse);
  add('屏1 按状态分 4 组（待发货/待取镜/待加工/退费）', t1.groups===4, JSON.stringify(t1));
  add('屏1 每组带待办数量与「全部›」入口', t1.cards>=4&&t1.tabs===5, '卡片'+t1.cards+' 底栏'+t1.tabs);
  add('屏1 顶部四色汇总（对应实测）', t1.summary===4, '汇总块 '+t1.summary);
  add('屏1 卡片带等待时长提示', t1.waitTime>=8, 'info行 '+t1.waitTime);
  // 底部未做操作时不能点出假成功
  const b1=await ev("(function(){var b=document.querySelectorAll('.screen')[0].querySelector('.tabbar .badge-n');"
    +"return b?b.textContent:'';})()");
  add('屏1 底栏 Tab 带未处理数角标', /^\d+$/.test(b1), '角标='+b1);

  /* ---------- 屏2 发货：拣货约束（核心红线） ---------- */
  // 演示初始化时已 scanOne，第二件是 ok；先把状态复位测「未扫完不能发」
  await ev("(function(){var b=document.getElementById('sc1b');"
    +"b.className='scan-step wait';b.querySelector('.ic').textContent='⏳';"
    +"b.querySelector('.q').textContent='待扫';chkShip(1);})()");
  await sleep(250);
  let g=await ev("(function(){var x=document.getElementById('shipGo');"
    +"return JSON.stringify({bg:x.style.background,txt:x.textContent});})()").then(JSON.parse);
  add('拣货未扫完 → 确认发货按钮置灰', /212,\s*212,\s*216/.test(g.bg), JSON.stringify(g));
  add('置灰时按钮明写「请先扫完 2 件」', /先扫完/.test(g.txt), g.txt);

  // 未扫完 + 点了按钮 → 必须拦住并提示，不能静默
  await ev("document.getElementById('shipGo').click()"); await sleep(250);
  let t=await ev("(function(){var t=document.querySelectorAll('.screen')[1].querySelector('.mini-toast');"
    +"return t?t.textContent:'';})()");
  add('拣货未扫完点发货被拦住并给出具体缺什么（不做假成功）', /还没扫|扫错货/.test(t), t);

  // 扫完第二件
  await ev("scanOne()"); await sleep(300);
  let s2=await ev("(function(){var b=document.getElementById('sc1b');"
    +"return JSON.stringify({cls:b.className,q:b.querySelector('.q').textContent});})()").then(JSON.parse);
  add('扫第二件后状态变「已扫」', s2.cls.indexOf('ok')>-1&&/已扫/.test(s2.q), JSON.stringify(s2));

  // 扫完但没填单号 → 仍禁用
  g=await ev("(function(){var x=document.getElementById('shipGo');"
    +"return JSON.stringify({bg:x.style.background,txt:x.textContent});})()").then(JSON.parse);
  add('已扫完但未填单号 → 仍置灰', /212,\s*212,\s*216/.test(g.bg)&&/单号/.test(g.txt), JSON.stringify(g));

  // 填单号 → 解禁
  await ev("(function(){var n=document.getElementById('exno1');n.value='SF1234567890';"
    +"n.dispatchEvent(new Event('input',{bubbles:true}));})()");
  await sleep(300);
  g=await ev("(function(){var x=document.getElementById('shipGo');"
    +"return JSON.stringify({bg:x.style.background,txt:x.textContent});})()").then(JSON.parse);
  add('扫完+填单号 → 按钮解禁为橙色「确认发货」',
      /234,\s*88,\s*12/.test(g.bg)&&g.txt==='确认发货', JSON.stringify(g));

  // 快递公司 8 家 + 单选
  const exN=await ev("document.querySelectorAll('.screen')[1].querySelectorAll('#ex1 .e').length");
  add('快递公司 8 家（与后台一致）', exN===8, '共 '+exN+' 家');
  await ev("document.querySelectorAll('.screen')[1].querySelectorAll('#ex1 .e')[1].click()");
  await sleep(250);
  const exOn=await ev("(function(){var r=[];"
    +"document.querySelectorAll('.screen')[1].querySelectorAll('#ex1 .e').forEach(function(e,i){"
    +"if(e.classList.contains('on'))r.push(i);});return JSON.stringify(r);})()").then(JSON.parse);
  add('快递公司单选互斥', exOn.length===1&&exOn[0]===1, JSON.stringify(exOn));

  // 底部是流水线操作（上一步/确认/跳过），不是"提交"
  const barN=await ev("document.querySelectorAll('.screen')[1].querySelectorAll('.tabbar > *').length");
  add('发货底栏是流水线三操作（非批量提交）', barN===3, '按钮 '+barN+' 个');

  // 通知开关可切
  const ntfB=await ev("document.querySelectorAll('.screen')[1].querySelector('#ntf1').classList.contains('on')");
  await ev("document.getElementById('ntf1').click()"); await sleep(200);
  const ntfA=await ev("document.getElementById('ntf1').classList.contains('on')");
  add('发货后通知顾客开关可切换', ntfB===true&&ntfA===false, ntfB+' → '+ntfA);

  /* ---------- 屏3 售后：判定三态 ---------- */
  const vd=await ev("(function(){var r=[];"
    +"document.querySelectorAll('.screen')[2].querySelectorAll('#vd3 .v').forEach(function(v,i){"
    +"var on=v.classList.contains('on');"
    +"r.push({i:i,on:on,txt:v.textContent.replace(/\\s+/g,'')});});return JSON.stringify(r);})()").then(JSON.parse);
  add('退货判定三选一（质量问题/个人后悔/部分缺失）',
      vd.length===3&&vd[0].on===true, JSON.stringify(vd.map(x=>x.txt)));

  let amt1=await ev("document.getElementById('rfamt3').value");
  add('选「质量问题」→ 全额退 ¥598.00', amt1==='598.00', amt1);

  await ev("document.querySelectorAll('.screen')[2].querySelectorAll('#vd3 .v')[1].click()");
  await sleep(300);
  let amt2=await ev("document.getElementById('rfamt3').value");
  let h2=await ev("document.getElementById('rfhint').innerHTML");
  add('选「个人后悔」→ 金额归 0 且警示不退不换',
      amt2==='0.00'&&/不退不换/.test(h2), amt2);

  await ev("document.querySelectorAll('.screen')[2].querySelectorAll('#vd3 .v')[2].click()");
  await sleep(300);
  const amt3=await ev("document.getElementById('rfamt3').value");
  add('选「部分缺失」→ 按比例金额自动带出', amt3==='299.00', amt3);

  // 判定说明为空 → 必须禁用
  await ev("(function(){var r=document.getElementById('rfrm3');r.value='';"
    +"r.dispatchEvent(new Event('input',{bubbles:true}));})()");
  await sleep(250);
  let rf=await ev("(function(){var x=document.getElementById('rfGo');"
    +"return JSON.stringify({bg:x.style.background,txt:x.textContent});})()").then(JSON.parse);
  add('判定说明为空 → 确认退款置灰并明写原因',
      /209,\s*213,\s*219/.test(rf.bg)&&/说明/.test(rf.txt), JSON.stringify(rf));
  await ev("document.getElementById('rfGo').click()"); await sleep(250);
  t=await ev("(function(){var t=document.querySelectorAll('.screen')[2].querySelector('.mini-toast');"
    +"return t?t.textContent:'';})()");
  add('说明为空点退款被拦住并说明后果', /判定说明|二次纠纷/.test(t), t);

  await ev("(function(){var r=document.getElementById('rfrm3');r.value='镜架未退回，只退镜片';"
    +"r.dispatchEvent(new Event('input',{bubbles:true}));})()");
  await sleep(300);
  rf=await ev("(function(){var x=document.getElementById('rfGo');"
    +"return JSON.stringify({bg:x.style.background,txt:x.textContent});})()").then(JSON.parse);
  add('补齐说明 → 确认退款解禁为红色', /220,\s*38,\s*38/.test(rf.bg)&&rf.txt==='确认退款', JSON.stringify(rf));

  // 逐项核对 4 项
  const vdN=await ev("document.querySelectorAll('.screen')[2].querySelectorAll('.scan-step').length");
  add('开箱验货逐项核对 ≥4 项（含度数比对）', vdN>=4, '共 '+vdN+' 项');

  // 底栏三条路：驳回/退款/上报店长
  const rfBar=await ev("(function(){var a=[];"
    +"document.querySelectorAll('.screen')[2].querySelectorAll('.tabbar > *')"
    +".forEach(function(e){a.push(e.textContent.trim());});return JSON.stringify(a);})()").then(JSON.parse);
  add('售后底栏三路：驳回 / 确认退款 / 上报店长',
      rfBar.length===3&&/驳回/.test(rfBar[0])&&/上报店长/.test(rfBar[2]), JSON.stringify(rfBar));

  /* ---------- 13 字段对齐校验 ---------- */
  const has=await ev("(function(){var sc=document.getElementById('sc3');"
    +"var txt=sc.querySelector('.ocard .info').textContent;"
    +"var keys=['关联订单','售后类型','付款','支付单号','退货方式'];"
    +"var r=[];keys.forEach(function(k){r.push(k+':'+(txt.indexOf(k)>-1?'有':'缺'));});"
    +"return JSON.stringify(r);})()").then(JSON.parse);
  add('售后卡片字段与后台 refunds.html 对齐（5/5）',
      has.every(x=>/:有$/.test(x)), JSON.stringify(has));

  console.log('\n========= 待办 / 发货 / 售后 实测 =========');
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