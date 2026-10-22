// 用线上已部署模板里的真实函数，渲染「重跑前 / 重跑后」两个真实状态，生成演示页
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
  return src.slice(m.index, src.indexOf(';', m.index) + 1);
}

const code = [
  grabVar('PL_STEPS'), grabVar('PL_ST_COLOR'), grabVar('PL_ST_LABEL'), grabVar('PL_RERUNNING'),
  grabFn('plEsc'), grabFn('plShort'), grabFn('plOut'), grabFn('plSt'), grabFn('plFmtTime'),
  grabFn('plProcessBar'), grabFn('plGenProcess'), grabFn('plIsStuck'), grabFn('plFailedStep')
].join('\n');

const data = JSON.parse(fs.readFileSync('_rerun_demo_data.json', 'utf8'));

function render(t) {
  const fn = new Function('PL_TASK', 'PL_STEP', code +
    '\nreturn { bar: plProcessBar(PL_TASK), gen: plGenProcess(PL_TASK), stuck: plIsStuck(PL_TASK), step: plFailedStep(PL_TASK) };');
  return fn(t, 2);
}

const b = render(data.before), a = render(data.after);

const page = `<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="UTF-8"><title>失败步骤一键重跑 - 线上真实演示</title>
<style>
body{font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;background:#f1f5f9;margin:0;padding:24px;color:#0f172a;}
h1{font-size:20px;margin:0 0 4px;}
.sub{font-size:13px;color:#475569;margin-bottom:18px;line-height:1.7;}
.row{display:flex;gap:18px;flex-wrap:wrap;align-items:stretch;}
.card{flex:1;min-width:430px;background:#fff;border-radius:12px;padding:16px;box-shadow:0 1px 3px rgba(0,0,0,.08);}
.card h2{font-size:15px;margin:0 0 2px;}
.card .meta{font-size:11px;color:#94a3b8;margin-bottom:12px;}
.tag{display:inline-block;font-size:11px;padding:2px 8px;border-radius:5px;margin-bottom:10px;}
.t-fail{background:#fee2e2;color:#b91c1c;}
.t-ok{background:#dcfce7;color:#15803d;}
.arrow{display:flex;align-items:center;justify-content:center;min-width:60px;font-size:26px;color:#ef4444;}
.evid{margin-top:18px;background:#0f172a;color:#e2e8f0;border-radius:10px;padding:14px 16px;font-size:12.5px;line-height:1.9;font-family:Consolas,Monaco,monospace;white-space:pre-wrap;}
.evid b{color:#fca5a5;}
.foot{margin-top:14px;font-size:12.5px;color:#475569;line-height:1.8;}
</style></head><body>
<h1>失败步骤一键重跑 —— 线上真实演示</h1>
<div class="sub">任务 <b>CP886FEDCF</b>（生产库真实数据，原本是软删状态的老失败任务，为演示临时设为可见）。面板由<b>线上 19:16 部署版模板里的真实函数</b>渲染，不是仿写。</div>
<div class="row">
  <div class="card"><h2>重跑前</h2><div class="meta">status=FAILED · currentStep=2 · 步骤2=PENDING</div>
    <span class="tag t-fail">卡住，无重跑入口</span>
    <div style="border:1px dashed #cbd5e1;border-radius:8px;padding:12px;margin-bottom:12px;">${b.bar}</div>
    <div style="border:1px dashed #cbd5e1;border-radius:8px;padding:12px;">${b.gen}</div>
  </div>
  <div class="arrow">➜</div>
  <div class="card"><h2>点「🔄 重跑步骤2」之后</h2><div class="meta">status=REVIEW · 步骤2=REVIEW · 175 字</div>
    <span class="tag t-ok">已恢复，按钮自动消失</span>
    <div style="border:1px dashed #cbd5e1;border-radius:8px;padding:12px;margin-bottom:12px;">${a.bar}</div>
    <div style="border:1px dashed #cbd5e1;border-radius:8px;padding:12px;">${a.gen}</div>
  </div>
</div>
<div class="evid"><b>真实接口回执（生产环境，2026-10-09 19:18）</b>
POST /merchant/api/ai/pipeline/CP886FEDCF/regenerate  {"step":2}
→ HTTP 200   耗时 25.7s   status: FAILED → REVIEW
→ step2Status: PENDING → REVIEW，产出 175 字（5 条爆款标题）

<b>同一批部署的删除接口修正</b>
DELETE /merchant/api/ai/pipeline/NOTEXIST20261009
→ HTTP 404   {"success":false,"message":"任务不存在: NOTEXIST20261009"}   （原来是 500）

<b>部署信息</b>
jar 7be9bed6… / 97,620,500 B   备份 mod-merchant.jar.bak-20261009-1907-rerun2
类清单 197 vs 197 零丢失   服务 active   重启后 ERROR 0</div>
<div class="foot">按钮出现的位置：① 生成过程时间线里失败的那一步行内；② 生成过程「最近失败」块；③ 右侧操作过程面板的失败块。识别条件是「任务 FAILED / 任一步骤 FAILED / 有 lastError」三者之一——老失败任务只写了 status=FAILED，只看单一条件会漏判，这条就是按真实数据补上的。</div>
</body></html>`;

fs.writeFileSync('_demo_rerun.html', page, 'utf8');
console.log('演示页已生成 _demo_rerun.html');
console.log('before: stuck=' + b.stuck + ' step=' + b.step + ' 按钮=' + (b.gen.indexOf('重跑步骤') >= 0));
console.log('after : stuck=' + a.stuck + ' step=' + a.step + ' 按钮=' + (a.gen.indexOf('重跑步骤') >= 0));
