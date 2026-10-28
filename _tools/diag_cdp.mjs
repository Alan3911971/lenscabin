// LensCabin SaaS 后台渲染级取证：用本机 Edge（真实 profile）打开指定页面，
// 抓未捕获异常的精确行列号 + 出错 script 的源码上下文。
// 用法：先跑 _tools/edge-cdp-start.ps1 起 CDP 通道，再 node _tools/diag_cdp.mjs
// 修改下面的 PATHS 即可换页面。详见 _tools/后台SaaS平台测试报告_20261027.md

import fs from 'node:fs';
const [port, wsPath] = fs.readFileSync('C:/Users/Administrator/AppData/Local/Microsoft/Edge/User Data/DevToolsActivePort','utf8').trim().split('\n');
const ws = new WebSocket(`ws://127.0.0.1:${port}${wsPath}`);
await new Promise(r => ws.onopen = r);
let id=1; const w=new Map(); let exc=null;
ws.onmessage = e => { const m=JSON.parse(e.data);
  if (m.id && w.has(m.id)) { w.get(m.id)(m); w.delete(m.id); }
  if (m.method==='Runtime.exceptionThrown' && !exc) exc = m.params.exceptionDetails; };
const call=(method,params,sid)=>new Promise(res=>{const i=id++;w.set(i,res);ws.send(JSON.stringify({id:i,method,params,...(sid?{sessionId:sid}:{})}));});
const ts=(await call('Target.getTargets')).result.targetInfos.filter(x=>(x.url||'').includes('saas.lenscabin'));
const sid=(await call('Target.attachToTarget',{targetId:ts[ts.length-1].targetId,flatten:true})).result.sessionId;
const evalJs=async e=>(await call('Runtime.evaluate',{expression:e,returnByValue:true,awaitPromise:true},sid)).result?.result?.value;
await call('Runtime.enable',{},sid); await call('Debugger.enable',{},sid);

for (const path of paths) {
  exc=null;
  await evalJs(`location.href='https://saas.lenscabin.com${path}'`);
  await new Promise(r=>setTimeout(r,4000));
  console.log(`\n===== ${path} =====`);
  if (!exc) { console.log(' (本次未捕获)'); continue; }
  console.log(' scriptId:', exc.scriptId, ' line:', exc.lineNumber+1, ' col:', exc.columnNumber+1, ' url:', (exc.url||'(inline)').replace('https://saas.lenscabin.com',''));
  const src=(await call('Debugger.getScriptSource',{scriptId:exc.scriptId},sid)).result?.scriptSource||'(取不到)';
  const lines=src.split('\n');
  console.log(' 脚本总行数:', lines.length);
  for (let i=Math.max(0,exc.lineNumber-3); i<Math.min(lines.length, exc.lineNumber+2); i++)
    console.log(String(i+1).padStart(5)+' | '+lines[i].slice(0,170));
  console.log(' 异常描述:', String(exc.exception?.description||'').split('\n')[0].slice(0,140));
}
ws.close(); process.exit(0);
