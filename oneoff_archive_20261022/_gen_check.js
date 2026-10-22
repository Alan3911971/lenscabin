// 从模板里抽出 plGenProcess 及其依赖，喂真实任务数据，验证渲染结果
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
  grabVar('PL_STEPS'), grabVar('PL_ST_COLOR'), grabVar('PL_ST_LABEL'),
  grabFn('plEsc'), grabFn('plShort'), grabFn('plOut'), grabFn('plSt'),
  grabFn('plFmtTime'), grabFn('plGenProcess')
].join('\n');

const PL_TASK = JSON.parse(fs.readFileSync('_probe_task.json', 'utf8'))[0];
const PL_STEP = 3;
const ctx = { PL_STEPS: null };
const fn = new Function('PL_TASK', 'PL_STEP', code + '\nreturn plGenProcess(PL_TASK);');
const html = fn(PL_TASK, PL_STEP);

console.log('=== 渲染长度 ===', html.length);
console.log('=== 是否含异常值 ===', /undefined|NaN|\[object/.test(html) ? '有!' : '无');
console.log('=== 关键内容检查 ===');
['生成过程', '步骤1 · 选题', '步骤5 · 发布建议', '查看产出', '查看指令', '成片生成']
  .forEach(k => console.log('  ' + k + ': ' + (html.indexOf(k) >= 0 ? 'OK' : '缺失')));
console.log('=== 前 900 字符（去标签后）===');
console.log(html.replace(/<[^>]+>/g, '|').replace(/\|+/g, '|').slice(0, 900));
