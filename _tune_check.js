// 从模板里抽出 plTuneBox 及其依赖，喂真实任务数据，验证二次调整面板渲染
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
  grabVar('PL_STEPS'), grabVar('PL_TUNE_QUICK'),
  grabFn('plEsc'), grabFn('plOut'), grabFn('plSt'),
  grabFn('plTuneBox')
].join('\n');

const tasks = JSON.parse(fs.readFileSync('_probe_task.json', 'utf8'));
const PL_TASK = tasks[0];
const PL_STEP = 3;
const fn = new Function('PL_TASK', 'PL_STEP', code + '\nreturn plTuneBox(PL_TASK);');
const html = fn(PL_TASK, PL_STEP);

console.log('=== 渲染长度 ===', html.length);
console.log('=== 是否含异常值 ===', /undefined|NaN|\[object/.test(html) ? '有!' : '无');
console.log('=== 关键元素检查 ===');
['二次调整', 'tunePanel', 'tuneIns', 'tuneDoc', 'plTuneSave()', 'plTuneRegen()',
 'plTuneToggle()', 'plTuneReset()', 'plTuneQuick(0)', '保存我的修改', '按指令重新生成', '还原为 AI 原文']
  .forEach(k => console.log('  ' + k + ': ' + (html.indexOf(k) >= 0 ? 'OK' : '缺失')));
console.log('=== 快捷指令条数 ===', (html.match(/plTuneQuick\(/g) || []).length);
// 正文窗口是否带真实内容
const m = html.match(/<textarea id="tuneDoc"[^>]*>([\s\S]*?)<\/textarea>/);
console.log('=== tuneDoc 预填内容长度 ===', m ? m[1].length : '未找到');
console.log('=== tuneDoc 前 120 字符 ===', m ? m[1].slice(0, 120) : '');
console.log('=== 去标签后前 400 字符 ===');
console.log(html.replace(/<[^>]+>/g, '|').replace(/\|+/g, '|').slice(0, 400));
