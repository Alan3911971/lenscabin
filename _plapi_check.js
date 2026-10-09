/* 行为验证：从 pipeline.html 抽出真实的 plApi 函数，用 stub 跑三种响应场景。
   目的：确认「会话失效返回登录页 HTML」时给出可读提示、不再报 Unexpected token '<'。 */
const fs = require('fs');

const src = fs.readFileSync('mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html', 'utf8');
const start = src.indexOf('function plApi(');
if (start < 0) { console.error('找不到 plApi'); process.exit(1); }
let i = src.indexOf('{', start), depth = 0, end = -1;
for (; i < src.length; i++) {
  if (src[i] === '{') depth++;
  else if (src[i] === '}') { depth--; if (depth === 0) { end = i + 1; break; } }
}
const code = src.slice(start, end);
console.log('抽出 plApi 代码长度:', code.length, '字符\n');

function run(name, resp, expect) {
  const toasts = [], nav = [], timers = [];
  const sandbox = {
    showToast: (m) => toasts.push(m),
    location: { href: '', indexOf: () => -1 },
    setTimeout: (fn, ms) => timers.push({ fn, ms }),
    fetch: () => Promise.resolve(resp),
    console,
  };
  sandbox.location.href = 'https://lenscabin.com/merchant/ai/pipeline';
  const fn = new Function('showToast', 'setTimeout', 'fetch', 'location', code + '\n return plApi;');
  const plApi = fn(sandbox.showToast, sandbox.setTimeout, sandbox.fetch, sandbox.location);
  return new Promise((resolve) => {
    let data = undefined, erred = undefined;
    plApi('GET', '/x', null, (d) => { data = d; }, (j) => { erred = j; });
    setTimeout(() => {
      console.log('— ' + name);
      console.log('   toast:', JSON.stringify(toasts));
      console.log('   回调 data:', JSON.stringify(data));
      console.log('   跳转计时器:', timers.length ? (timers[0].ms + 'ms -> location.href=' + (timers[0].fn(), sandbox.location.href)) : '(无)');
      const ok = expect({ toasts, data, nav: sandbox.location.href, timers });
      console.log('   结果:', ok ? 'PASS' : 'FAIL');
      console.log();
      resolve(ok);
    }, 30);
  });
}

const htmlResp = {
  url: 'https://lenscabin.com/merchant/login',
  headers: { get: () => 'text/html;charset=UTF-8' },
  json: () => Promise.reject(new SyntaxError("Unexpected token '<', \"<!DOCTYPE \"... is not valid JSON")),
};
const jsonOk = {
  url: 'https://lenscabin.com/merchant/api/ai/pipeline/list',
  headers: { get: () => 'application/json' },
  json: () => Promise.resolve({ success: true, data: [1, 2, 3] }),
};
const jsonErr = {
  url: 'https://lenscabin.com/merchant/api/ai/pipeline/CP1/select',
  headers: { get: () => 'application/json' },
  json: () => Promise.resolve({ success: false, message: '当前不在选题选择阶段' }),
};

(async () => {
  const r1 = await run('会话失效：接口被重定向到登录页并返回 HTML', htmlResp,
    (o) => o.toasts.length === 1 && o.toasts[0].indexOf('登录已过期') >= 0 && o.nav.indexOf('/merchant/login') >= 0);
  const r2 = await run('正常 JSON 成功', jsonOk, (o) => JSON.stringify(o.data) === '[1,2,3]' && o.toasts.length === 0);
  const r3 = await run('业务失败 JSON（如选题阶段校验）', jsonErr,
    (o) => o.toasts.length === 1 && o.toasts[0].indexOf('选题') >= 0);
  console.log('总结果:', (r1 && r2 && r3) ? '全部 PASS' : '存在 FAIL');
})();
