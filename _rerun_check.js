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
  grabFn('plFmtTime'), grabFn('plGenProcess'), grabFn('plRerun')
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
