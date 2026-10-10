// 合并前保留性校验：基线里的 DOM id / onclick 函数名，改造版一个都不能丢
const fs = require('fs');
const base = fs.readFileSync('_distribute_baseline_20261009.html', 'utf8');
const newH = fs.readFileSync('_distribute_new.html', 'utf8');

function ids(s) {
  const set = new Set();
  const re = /\sid="([^"]+)"/g;
  let m;
  while ((m = re.exec(s))) set.add(m[1]);
  return set;
}
function fns(s) {
  const set = new Set();
  let m;
  const re1 = /on(?:click|change|input|keyup|submit)="([A-Za-z_$][\w$]*)\s*\(/g;
  while ((m = re1.exec(s))) set.add(m[1]);
  const re2 = /on(?:click|change|input|keyup|submit)='([A-Za-z_$][\w$]*)\s*\(/g;
  while ((m = re2.exec(s))) set.add(m[1]);
  return set;
}
function defs(s) {
  const set = new Set();
  let m;
  const re = /function\s+([A-Za-z_$][\w$]*)\s*\(/g;
  while ((m = re.exec(s))) set.add(m[1]);
  const re2 = /(?:var|let|const)\s+([A-Za-z_$][\w$]*)\s*=\s*function/g;
  while ((m = re2.exec(s))) set.add(m[1]);
  return set;
}

const bi = ids(base), ni = ids(newH);
const bf = fns(base), nf = fns(newH);
const bd = defs(base), nd = defs(newH);

const missId = [...bi].filter(x => !ni.has(x));
const missFn = [...bf].filter(x => !nf.has(x));
const missDef = [...bd].filter(x => !nd.has(x));

console.log('基线 DOM id:', bi.size, '| 改造版:', ni.size, '| 丢失:', missId.length, missId.join(',') || '(无)');
console.log('基线 onclick 函数:', bf.size, '| 改造版:', nf.size, '| 丢失:', missFn.length, missFn.join(',') || '(无)');
console.log('基线 function 定义:', bd.size, '| 改造版:', nd.size, '| 丢失:', missDef.length, missDef.join(',') || '(无)');

// 改造版里 onclick 引用但未定义的函数
const undef = [...nf].filter(x => !nd.has(x));
console.log('改造版引用但未定义:', undef.length, undef.join(',') || '(无)');

// 行数/字节
console.log('基线字节:', base.length, '| 改造版字节:', newH.length);
console.log('RETAIN_OK:', missId.length === 0 && missDef.length === 0);
