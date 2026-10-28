// 数字员工工作台演示截图：中心入口 → 工作台 → 下达任务 → 结果（含轨迹与待确认）
import fs from 'node:fs';
const [port, wsPath] = fs.readFileSync('C:/Users/Administrator/AppData/Local/Microsoft/Edge/User Data/DevToolsActivePort','utf8').trim().split('\n');
const ws = new WebSocket(`ws://127.0.0.1:${port}${wsPath}`);
await new Promise((r,j)=>{ws.onopen=r;ws.onerror=j;});
let id=1; const w=new Map();
ws.onmessage = e => { const m=JSON.parse(e.data); if (m.id && w.has(m.id)) { w.get(m.id)(m); w.delete(m.id); } };
const call=(method,params,sid)=>new Promise(res=>{const i=id++;w.set(i,res);ws.send(JSON.stringify({id:i,method,params,...(sid?{sessionId:sid}:{})}));});
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const {targetId}=(await call('Target.createTarget',{url:'about:blank'})).result;
const sid=(await call('Target.attachToTarget',{targetId,flatten:true})).result.sessionId;
const evalJs=async e=>(await call('Runtime.evaluate',{expression:e,returnByValue:true,awaitPromise:true},sid)).result?.result?.value;
await call('Runtime.enable',{},sid);
await call('Page.enable',{},sid);
await call('Network.enable',{},sid);
await call('Network.clearBrowserCookies',{},sid);
const OUT='_tools/_verify_shots_20261028';
fs.mkdirSync(OUT,{recursive:true});
async function shot(name){ await sleep(1200); const r=(await call('Page.captureScreenshot',{format:'png'},sid)).result; if(r?.data) fs.writeFileSync(OUT+'/'+name+'.png', Buffer.from(r.data,'base64')); }

const B='https://saas.lenscabin.com';
// 登录
await evalJs(`location.href='${B}/admin/login'`); await sleep(3500);
await evalJs(`document.querySelector('input[name=username]').value='saas_admin';document.querySelector('input[name=password]').value='admin123';document.querySelector('form').submit();true;`);
await sleep(5000);
console.log('after login:', await evalJs(`location.href`));

// 1. 数字员工中心（两个卡片已接入引擎）
await evalJs(`location.href='${B}/admin/store/mavis?cb='+Date.now()`); await sleep(5000);
await shot('DEMO_数字员工中心_入口');

// 2. 工作台空态
await evalJs(`location.href='${B}/admin/store/digital-employee?agent=MARKETING&cb='+Date.now()`); await sleep(5000);
await shot('DEMO_数字员工工作台_下达任务');

// 3. 填任务并执行（真实跑一次，等结果）
await evalJs(`(function(){var t=document.getElementById('goalInput');if(t){t.value='针对沉睡90天以上的老顾客做一次回流活动，预算控制在500元内';}return !!t;})()`);
await evalJs(`document.getElementById('runBtn').click();true;`);
console.log('task submitted, waiting...');
for (let i=0;i<40;i++){
  await sleep(4000);
  const st = await evalJs(`document.getElementById('runStatus').textContent`);
  if (i%4===0) console.log('  ', i*4+'s:', st);
  if (st && (st.indexOf('完成')>=0 || st.indexOf('失败')>=0 || st.indexOf('超时')>=0)) break;
}
await shot('DEMO_数字员工工作台_执行结果');
// 展开轨迹再拍一张
await evalJs(`document.getElementById('traceToggle').click();true;`);
await sleep(1500);
await shot('DEMO_数字员工工作台_执行轨迹');
console.log('done');
process.exit(0);
