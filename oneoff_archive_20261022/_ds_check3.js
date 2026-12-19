const fs=require('fs');
const html=fs.readFileSync('_preview_distribute.html','utf8');
const js=html.match(/<script>([\s\S]*?)<\/script>/)[1];
const els={};
function el(id){ if(!els[id]) els[id]={id,innerHTML:'',textContent:'',value:'',style:{},classList:{add(){},remove(){}},querySelectorAll:()=>[],appendChild(){},remove(){}}; return els[id]; }
global.document={getElementById:el,querySelectorAll:()=>[],createElement:()=>({style:{},innerHTML:'',firstChild:{},appendChild(){},classList:{add(){},remove(){}}}),body:{appendChild(){}}};
global.location={href:'',search:''};
eval(js);
setTimeout(()=>{
  console.log('平台总数:', DS_PLATFORMS.length, '| 分组数:', DS_GROUPS.length);
  const v=DS_PLATFORMS.filter(p=>p.types.indexOf('video')>=0).length;
  const nc=DS_PLATFORMS.filter(p=>p.noChannel).length;
  const novid=DS_PLATFORMS.filter(p=>!p.noChannel && p.types.indexOf('video')<0);
  console.log('可发视频:', v, '| 无通道:', nc, '| 有通道但不可发视频:', novid.length, '=>', novid.map(p=>p.name).join(','));
  console.log('已实测:', DS_VERIFIED.join(','));
  const h=els['platGrid'].innerHTML;
  console.log('渲染卡片数:', (h.match(/class="platform-card"/g)||[]).length);
  console.log('分组标题数:', (h.match(/grid-column:1\/-1/g)||[]).length);
  console.log('无通道标签:', (h.match(/无通道<\/span>/g)||[]).length);
  console.log('不可发视频标签:', (h.match(/不可发视频<\/span>/g)||[]).length);
  console.log('已实测标记:', (h.match(/已实测/g)||[]).length);
  console.log('灰显卡片:', (h.match(/opacity:0\.62/g)||[]).length);
  openPlatCfg();
  const b=els['platCfgBox'].innerHTML;
  console.log('编辑弹窗平台区块:', (b.match(/id="accBox_/g)||[]).length, '(应=48-7=41)');
  console.log('弹窗分组标题:', (b.match(/font-weight:600;margin:/g)||[]).length);
  console.log('弹窗含无通道平台:', /美团|京东/.test(b));
  console.log('BAD:', /undefined|NaN|\[object/.test(h+b));
},400);
