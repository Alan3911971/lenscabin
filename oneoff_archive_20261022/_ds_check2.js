const fs=require('fs');
const html=fs.readFileSync('_preview_distribute.html','utf8');
const js=html.match(/<script>([\s\S]*?)<\/script>/)[1];
const els={};
function el(id){ if(!els[id]) els[id]={id,innerHTML:'',textContent:'',value:'',style:{},classList:{add(){},remove(){}},querySelectorAll:()=>[],appendChild(){},remove(){}}; return els[id]; }
global.document={getElementById:el,querySelectorAll:()=>[],createElement:()=>({style:{},innerHTML:'',firstChild:{},appendChild(){},classList:{add(){},remove(){}}}),body:{appendChild(){}}};
global.location={href:'',search:''};
eval(js);
setTimeout(()=>{
  openPlatCfg();
  const box=els['platCfgBox'];
  const h=box.innerHTML;
  console.log('platCfgBox len:',h.length);
  console.log('账号输入框数量(accId):',(h.match(/class="accId"/g)||[]).length);
  console.log('备注输入框数量(accName):',(h.match(/class="accName"/g)||[]).length);
  console.log('平台区块数:',(h.match(/border:1px solid #e4e4e7;border-radius:10px;padding:12px/g)||[]).length);
  const dy=h.split('id="accBox_');
  console.log('抖音区首行:',(dy[1]||'').slice(0,260).replace(/<[^>]+>/g,'|').replace(/\|+/g,'|'));
  console.log('BAD:',/undefined|NaN|\[object/.test(h));
},400);
