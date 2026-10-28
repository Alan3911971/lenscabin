// admin 端复测（清 cookie 版）：CDP Network.clearBrowserCookies 后全新登录
import fs from 'node:fs';
const [port, wsPath] = fs.readFileSync('C:/Users/Administrator/AppData/Local/Microsoft/Edge/User Data/DevToolsActivePort','utf8').trim().split('\n');
const ws = new WebSocket(`ws://127.0.0.1:${port}${wsPath}`);
await new Promise((r,j)=>{ws.onopen=r;ws.onerror=j;});
let id=1; const w=new Map(); let exc=null; const excAll=[];
ws.onmessage = e => { const m=JSON.parse(e.data);
  if (m.id && w.has(m.id)) { w.get(m.id)(m); w.delete(m.id); }
  if (m.method==='Runtime.exceptionThrown') { exc = exc||m.params.exceptionDetails; excAll.push(m.params.exceptionDetails); } };
const call=(method,params,sid)=>new Promise(res=>{const i=id++;w.set(i,res);ws.send(JSON.stringify({id:i,method,params,...(sid?{sessionId:sid}:{})}));});
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const {targetId}=(await call('Target.createTarget',{url:'about:blank'})).result;
const sid=(await call('Target.attachToTarget',{targetId,flatten:true})).result.sessionId;
const evalJs=async e=>(await call('Runtime.evaluate',{expression:e,returnByValue:true,awaitPromise:true},sid)).result?.result?.value;
await call('Runtime.enable',{},sid);
await call('Network.enable',{},sid);
await call('Network.clearBrowserCookies',{},sid);
const A='https://saas.lenscabin.com/admin';
await evalJs(`location.href='${A}/login'`); await sleep(3500);
console.log('has form:', await evalJs(`!!document.querySelector('input[name=username]')`));
await evalJs(`document.querySelector('input[name=username]').value='saas_admin';document.querySelector('input[name=password]').value='admin123';document.querySelector('form').submit();true;`);
await sleep(4500);
console.log('after login url:', await evalJs(`location.href`));

async function check(path, name, probe) {
  exc=null;
  await evalJs(`location.href='${A}${path}'`); await sleep(5000);
  const url=await evalJs(`location.href`);
  let p=null; try{p=probe?await evalJs(probe):null}catch(e){p='probe-err:'+e.message}
  const err=exc?String(exc.exception?.description||'').split('\n')[0].slice(0,120):null;
  console.log(`${path}  js=${err?'FAIL '+err:'OK'}  final=${url.endsWith('/login')?'KICKED-TO-LOGIN':'ok'}  probe=${JSON.stringify(p).slice(0,110)}`);
  return {path, err, p, url};
}
const rs=[];
rs.push(await check('/dashboard','dashboard',`({charts:(typeof Chart!=='undefined')?Object.keys(Chart.instances).length:'noChart'})`));
rs.push(await check('/quota/report','report',`({tryonN:(typeof tryonData!=='undefined')?tryonData.labels.length:'undef',canvas:document.querySelectorAll('canvas').length})`));
rs.push(await check('/store/quota','store-quota',`({body:(document.body.innerText||'').includes('Whitelabel')?'WHITELABEL':'ok'})`));
rs.push(await check('/purchase-records?type=store','purchase-records',`({rows:[...document.querySelectorAll('tbody tr')].filter(r=>r.innerText.includes('#')).length, timeFmt:(document.body.innerText.match(/\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}/)||[])[0]||'raw'})`));
rs.push(await check('/store/quota/purchase','quota-purchase',`({sel:!!document.getElementById('quotaType'), jsAlive:typeof getCurrentPrice==='function', price:(typeof getCurrentPrice==='function')?getCurrentPrice():'-'})`));
fs.writeFileSync('_tools/_verify_shots_20261028/_admin_cleancookie.json', JSON.stringify({ts:new Date().toISOString(), excCount:excAll.length, rs},null,2));
console.log('exc total:', excAll.length);
ws.close(); process.exit(0);
