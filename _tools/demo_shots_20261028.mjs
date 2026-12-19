// 演示截图：修复后的关键页面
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
async function shot(name){ await sleep(1500); const r=(await call('Page.captureScreenshot',{format:'png'},sid)).result; if(r?.data) fs.writeFileSync(OUT+'/'+name+'.png', Buffer.from(r.data,'base64')); }

// admin 端
await evalJs(`location.href='https://saas.lenscabin.com/admin/login'`); await sleep(3500);
await evalJs(`document.querySelector('input[name=username]').value='saas_admin';document.querySelector('input[name=password]').value='admin123';document.querySelector('form').submit();true;`);
await sleep(5000);
await evalJs(`location.href='https://saas.lenscabin.com/admin/dashboard?cb=${Date.now()}'`); await sleep(6000);
await shot('DEMO_admin_dashboard_图表修复');
await evalJs(`location.href='https://saas.lenscabin.com/admin/purchase-records?type=store&cb=${Date.now()}'`); await sleep(6000);
await shot('DEMO_admin_purchase-records_修复');
await evalJs(`location.href='https://saas.lenscabin.com/admin/store/quota/purchase?cb=${Date.now()}'`); await sleep(6000);
await shot('DEMO_admin_quota_purchase_修复');

// merchant 端
const M='https://lenscabin.com/merchant';
await evalJs(`location.href='${M}/login'`); await sleep(3000);
if (await evalJs(`!!document.querySelector('input[name=username]')`)) {
  await evalJs(`document.querySelector('input[name=username]').value='admin';document.querySelector('input[name=password]').value='admin123';document.querySelector('form').submit();true;`);
  await sleep(4500);
}
await evalJs(`location.href='${M}/charges?cb=${Date.now()}'`); await sleep(6000);
await shot('DEMO_merchant_charges_修复');
await evalJs(`location.href='${M}/erp/materials?cb=${Date.now()}'`); await sleep(6000);
await shot('DEMO_merchant_materials_修复');
console.log('done');
ws.close(); process.exit(0);
