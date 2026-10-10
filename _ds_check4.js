const fs=require('fs');
const html=fs.readFileSync('_preview_distribute.html','utf8');
const js=html.match(/<script>([\s\S]*?)<\/script>/)[1];
const els={};
function el(id){ if(!els[id]) els[id]={id,innerHTML:'',textContent:'',value:'',style:{},classList:{add(){},remove(){}},querySelectorAll:()=>[],appendChild(){},remove(){}}; return els[id]; }
global.window={};
global.document={getElementById:el,querySelectorAll:()=>[],createElement:()=>({style:{},innerHTML:'',firstChild:{},appendChild(){},classList:{add(){},remove(){}}}),body:{appendChild(){}}};
global.location={href:'',search:''};
eval(js);
setTimeout(()=>{
  console.log('图标数据集大小:', Object.keys(window.__ICON_DATA||{}).length);
  const h=els['platGrid'].innerHTML;
  const img=(h.match(/<img src="data:image\//g)||[]).length;
  const blk=(h.match(/class="p-icon" style="background:/g)||[]).length;
  console.log('渲染卡片:',(h.match(/class="platform-card"/g)||[]).length,'| 有图标:',img,'| 首字色块:',blk);
  const gray=(h.match(/filter:grayscale\(1\)/g)||[]).length;
  console.log('无通道灰度图标:',gray);
  // 抽查抖音/YouTube/京东
  const seg=h.split('class="platform-card"');
  const find=n=>seg.find(s=>s.includes('>'+n)<0&&s.includes(n));
  console.log('抖音有图标:', /douyin\.png|iVBOR/.test(h));
  console.log('京东首字块:', /京东/.test(h));
  console.log('BAD:', /undefined|NaN|\[object/.test(h));
},400);
