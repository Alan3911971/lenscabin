const fs=require('fs');
const html=fs.readFileSync('_preview_distribute.html','utf8');
const js=html.match(/<script>([\s\S]*?)<\/script>/)[1];
const els={};
function el(id){ if(!els[id]) els[id]={id,innerHTML:'',textContent:'',value:'',style:{},classList:{add(){},remove(){}},querySelectorAll:()=>[],appendChild(){},remove(){}}; return els[id]; }
global.window={__ICON_DATA:{}};
global.document={getElementById:el,querySelectorAll:()=>[],querySelector:()=>null,createElement:()=>({style:{},innerHTML:'',firstChild:{appendChild(){}},appendChild(){},classList:{add(){},remove(){}},remove(){}}),body:{appendChild(){}}};
global.location={href:'',search:''};
global.setTimeout=(f,t)=>f();
eval(js);
setTimeout(()=>{
  const P=DS_PA_PLATFORMS;
  console.log('平台总数:', P.length, '| 已接入:', P.filter(p=>p[3]).length, '| 待接入:', P.filter(p=>!p[3]).length);
  console.log('账号记录:', DS_PA_LIST.length, '| ACTIVE 已绑:', Object.keys(DS_PA_ACC).length);
  const h=els['platGrid'].innerHTML;
  console.log('渲染卡片:', (h.match(/class="platform-card"/g)||[]).length);
  console.log('分组标题:', (h.match(/grid-column:1\/-1;display:flex/g)||[]).length);
  console.log('已登录徽章:', (h.match(/已登录·保持中/g)||[]).length);
  console.log('过期徽章:', (h.match(/登录态过期/g)||[]).length);
  console.log('未绑定徽章:', (h.match(/>未绑定</g)||[]).length);
  console.log('绑定账号按钮:', (h.match(/绑定账号/g)||[]).length);
  console.log('重新扫码:', (h.match(/重新扫码/g)||[]).length, '| 解绑:', (h.match(/解绑/g)||[]).length);
  console.log('内联图标 img:', (h.match(/<img src="data:image\//g)||[]).length, '| 首字色块:', (h.match(/class="p-icon" style="background:/g)||[]).length);
  console.log('BAD:', /undefined|NaN|\[object/.test(h));
  // 台账表格图标
  const tb=els['taskTbody'].innerHTML;
  console.log('台账行数:', (tb.match(/<tr>/g)||[]).length, '| 台账含文件名漏出:', /\.png|\.svg/.test(tb));
},50);
