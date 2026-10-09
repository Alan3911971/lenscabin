// 验证「一键重跑失败步骤」增量：渲染失败任务的生成过程 + 触发 plRerun 检查请求参数
const fs = require('fs');
const src = fs.readFileSync('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'utf8');

function grabFn(name) {
  const m = src.match(new RegExp('\\nfunction ' + name + '\\('));
  if (!m) throw new Error('missing fn ' + name);
  let i = src.indexOf('{', m.index), d = 0, k = i;
  for (; k < src.length; k++) {
    if (src[k] === '{') d++;
    else if (src[k] === '}') { d--; if (d === 0) break; }
  }
  return src.slice(m.index, k + 1);
}
function grabVar(name) {
  const m = src.match(new RegExp('\\nvar ' + name + '\\s*='));
  if (!m) throw new Error('missing var ' + name);
  const end = src.indexOf(';', m.index);
  return src.slice(m.index, end + 1);
}

const code = [
  grabVar('PL_STEPS'), grabVar('PL_ST_COLOR'), grabVar('PL_ST_LABEL'), grabVar('PL_RERUNNING'),
  grabFn('plEsc'), grabFn('plShort'), grabFn('plOut'), grabFn('plSt'),
  grabFn('plFmtTime'), grabFn('plGenProcess'), grabFn('plRerun'),
  grabFn('plIsStuck'), grabFn('plFailedStep')
].join('\n');

// 模拟一条「步骤2 生成失败」的任务
const TASK = {
  taskId: 'CPFAILDEMO', status: 'FAILED', currentStep: 1, current_step: 1,
  step1Input: '为近视镜门店生成选题', step1Output: '1. 近视镜怎么选\n2. 防蓝光是不是智商税', step1Status: 'APPROVED', step1ReviewNote: '',
  step2Output: '', step2Status: 'FAILED', step2Input: '',
  step3Output: '', step3Status: 'PENDING', step4Status: 'PENDING', step5Status: 'PENDING',
  retryCount: 2, lastError: '步骤2（爆款标题）失败：调用AI超时：Read timed out',
  createdAt: '2026-10-09T10:00:00', updatedAt: '2026-10-09T10:05:12',
  videoStatus: 'NONE', publishStatus: 'DRAFT'
};

let calls = [], toasts = [], loaded = 0;
const ctxFn = new Function('PL_TASK', 'PL_API', 'showToast', 'loadPipeline', 'plApi',
  code + '\nplRerun(2);\nreturn plGenProcess(PL_TASK);');

// 追加：真实老失败任务（status=FAILED 但步骤状态 PENDING、lastError 为空）
const REAL = {
  taskId: 'CP886FEDCF', status: 'FAILED', currentStep: 2,
  step1Input: '', step1Output: '选题1｜眼镜行业内幕揭秘：科普眼镜行业价格构成…', step1Status: 'AUTO_APPROVED',
  step2Output: '', step2Status: 'PENDING', step3Status: 'PENDING', step4Status: 'PENDING', step5Status: 'PENDING',
  retryCount: 0, lastError: '',
  createdAt: '2026-09-18T12:00:34', updatedAt: '2026-10-09T16:11:49',
  videoStatus: 'NONE', publishStatus: 'DRAFT'
};
const ctxFn2 = new Function('PL_TASK', 'PL_API', 'showToast', 'loadPipeline', 'plApi',
  code + '\nreturn { stuck: plIsStuck(PL_TASK), step: plFailedStep(PL_TASK), html: plGenProcess(PL_TASK) };');
const r2 = ctxFn2(REAL, '/x', m => toasts.push(m), () => loaded++,
  (method, url, body, cb, errCb) => calls.push({ method, url, body }));

const html = ctxFn(TASK, '/merchant/api/ai/pipeline',
  m => toasts.push(m),
  () => loaded++,
  (method, url, body, cb, errCb) => calls.push({ method, url, body, hasErrCb: typeof errCb === 'function' }));

console.log('=== 渲染长度 ===', html.length);
console.log('=== 是否含异常值 ===', /undefined|NaN|\[object/.test(html) ? '有!' : '无');
console.log('=== 按钮检查 ===');
[['步骤行重跑按钮', '🔄 重跑这一步'], ['失败块重跑按钮', '🔄 重跑失败步骤'], ['重跑提示', '重跑会覆盖该步内容并清空后续步骤']]
  .forEach(([label, key]) => console.log('  ' + label + ': ' + (html.indexOf(key) >= 0 ? 'OK' : '缺失')));
console.log('=== plRerun(2) 发出的请求 ===');
console.log(JSON.stringify(calls, null, 2));
console.log('=== toast ===', JSON.stringify(toasts));
console.log('=== 失败块纯文本 ===');
const i = html.indexOf('最近失败');
console.log(html.slice(i - 200, i + 420).replace(/<[^>]+>/g, '|').replace(/\|+/g, '|'));

console.log('\n=== 真实老失败任务 CP886FEDCF ===');
console.log('识别为卡住:', r2.stuck, '| 应重跑步骤:', r2.step);
console.log('步骤行按钮:', r2.html.indexOf('重跑这一步') >= 0 ? 'OK' : '缺失');
console.log('失败块按钮:', r2.html.indexOf('重跑步骤') >= 0 ? 'OK' : '缺失');
console.log('异常值:', /undefined|NaN|\[object/.test(r2.html) ? '有!' : '无');
const j = r2.html.indexOf('最近失败');
console.log('失败块文本:', r2.html.slice(j - 60, j + 380).replace(/<[^>]+>/g, '|').replace(/\|+/g, '|'));
