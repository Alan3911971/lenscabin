// 提取模板内联 JS 并做语法校验（node --check）
const fs = require('fs');
const { execSync } = require('child_process');
const files = process.argv.slice(2);
let bad = 0;
for (const f of files) {
  const html = fs.readFileSync(f, 'utf8');
  const re = /<script(?![^>]*\ssrc=)[^>]*>([\s\S]*?)<\/script>/g;
  let m, i = 0;
  const parts = [];
  while ((m = re.exec(html))) { parts.push(m[1]); }
  const js = parts.join('\n;\n');
  try {
    new (require('vm').Script)(js, { filename: f });
    console.log('OK  ', f, '| script 块', parts.length, '| JS 字符', js.length);
  } catch (e) {
    bad++;
    console.log('FAIL', f, '\n', e.stack ? e.stack.split('\n').slice(0, 6).join('\n') : e.message);
  }
}
console.log(bad === 0 ? 'ALL_PASS' : 'HAS_FAIL:' + bad);
