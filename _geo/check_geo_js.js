// 校验 GEO 模板内联 <script> 的 JS 语法（不含 thymeleaf 表达式）
const fs = require('fs');
const vm = require('vm');
const files = process.argv.slice(2);
let bad = 0;
for (const f of files) {
    const html = fs.readFileSync(f, 'utf8');
    const re = /<script[^>]*>([\s\S]*?)<\/script>/gi;
    let m, idx = 0, count = 0;
    while ((m = re.exec(html)) !== null) {
        const js = m[1];
        // 跳过空脚本
        if (!js.trim()) continue;
        count++;
        try {
            new vm.Script(js, { filename: f + '#script' + (++idx) });
        } catch (e) {
            bad++;
            console.log('SYNTAX ERROR in ' + f + ' script#' + idx + ': ' + e.message);
        }
    }
    console.log((bad ? 'FAIL' : 'OK  ') + '  ' + f + '  (' + count + ' scripts)');
}
process.exit(bad ? 1 : 0);
