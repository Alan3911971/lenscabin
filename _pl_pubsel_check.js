const fs=require('fs');
const html=fs.readFileSync('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html','utf8');
const js=html.match(/<script>([\s\S]*?)<\/script>/)[1];
const els={};
function el(id){ if(!els[id]) els[id]={id,innerHTML:'',textContent:'',value:'',style:{},classList:{add(){},remove(){}},querySelectorAll:()=>[],appendChild(){},remove(){},focus(){}}; return els[id]; }
global.document={getElementById:el,querySelectorAll:()=>[],querySelector:()=>null,createElement:()=>({style:{},innerHTML:'',firstChild:{},appendChild(){},classList:{add(){},remove(){}}}),body:{appendChild(){}}};
global.location={href:'',search:''};
global.window={innerWidth:1200};
try{ eval(js); }catch(e){ console.log('eval warn:',String(e).slice(0,160)); }
const map={
  "抖音":[{"id":"69c92aac398e5ae930132536","name":"门店主号"},{"id":"69c92aac398e5ae930139999","name":"员工小号"}],
  "快手":[{"id":"69c92af5546bcc77c0b1bd7b","name":"门店主号"}],
  "小红书":[{"id":"69c92b95398e5ae9301332b6","name":""}]
};
try{
  plPublishConfirm(map);
  const h=els['pubSelList'].innerHTML;
  console.log('弹窗HTML长度:',h.length);
  console.log('checkbox 数量:',(h.match(/class="pubSelBox"/g)||[]).length);
  console.log('默认勾选 checked:',(h.match(/checked/g)||[]).length);
  console.log('计数文案:',els['pubSelCount'].textContent);
  console.log('片段:',h.slice(0,300).replace(/<[^>]+>/g,'|').replace(/\|+/g,'|'));
  console.log('BAD:',/undefined|NaN|\[object/.test(h));
  // 解析兼容性测试
  console.log('旧单值兼容:',JSON.stringify(plAccListOf("abc123")));
  console.log('字符串数组兼容:',JSON.stringify(plAccListOf(["a","b"])));
}catch(e){ console.log('run fail:',String(e).slice(0,300)); }
