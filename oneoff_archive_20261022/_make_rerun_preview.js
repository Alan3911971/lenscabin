// 生成「一键重跑失败步骤」静态预览页：旧版（线上 16:45 部署版）vs 新版（含重跑按钮）
const fs = require('fs');
const { execSync } = require('child_process');

const CUR = 'mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html';
const OLD_PATH = '_tmp_head_pipeline.html';
execSync('git show HEAD:' + CUR + ' > ' + OLD_PATH, { stdio: 'inherit' });

function build(src) {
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
  function grabVarOpt(name) {
    try { return grabVar(name); } catch (e) { return ''; }
  }
  return [
    grabVar('PL_STEPS'), grabVar('PL_ST_COLOR'), grabVar('PL_ST_LABEL'), grabVarOpt('PL_RERUNNING'),
    grabFn('plEsc'), grabFn('plShort'), grabFn('plOut'), grabFn('plSt'), grabFn('plFmtTime'),
    grabFn('plProcessBar'), grabFn('plGenProcess')
  ].join('\n');
}

const TASK = {
  taskId: 'CPFAILDEMO', status: 'FAILED', currentStep: 1,
  step1Input: '为近视镜门店生成选题', step1Output: '1. 近视镜怎么选\n2. 防蓝光是不是智商税', step1Status: 'APPROVED',
  step2Output: '', step2Status: 'FAILED',
  step3Output: '', step3Status: 'PENDING', step4Status: 'PENDING', step5Status: 'PENDING',
  retryCount: 2, lastError: '步骤2（爆款标题）失败：调用AI超时：Read timed out',
  createdAt: '2026-10-09T10:00:00', updatedAt: '2026-10-09T10:05:12',
  videoStatus: 'NONE', publishStatus: 'DRAFT'
};

function render(src) {
  const code = build(src);
  const fn = new Function('PL_TASK', 'PL_STEP', code + '\nreturn { bar: plProcessBar(PL_TASK), gen: plGenProcess(PL_TASK) };');
  return fn(TASK, 2);
}

const oldR = render(fs.readFileSync(OLD_PATH, 'utf8'));
const newR = render(fs.readFileSync(CUR, 'utf8'));

const page = `<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="UTF-8"><title>失败一键重跑 - 改动预览</title>
<style>
body{font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;background:#f1f5f9;margin:0;padding:24px;color:#0f172a;}
h1{font-size:20px;margin:0 0 6px;}
.tip{font-size:13px;color:#475569;margin-bottom:20px;line-height:1.7;}
.cols{display:flex;gap:20px;flex-wrap:wrap;}
.col{flex:1;min-width:420px;background:#fff;border-radius:12px;padding:18px;box-shadow:0 1px 3px rgba(0,0,0,.08);}
.col h2{font-size:15px;margin:0 0 4px;}
.col .sub{font-size:12px;color:#64748b;margin-bottom:14px;}
.badge{display:inline-block;font-size:11px;padding:2px 8px;border-radius:5px;margin-bottom:12px;}
.b-old{background:#f1f5f9;color:#64748b;}
.b-new{background:#dcfce7;color:#15803d;}
.box{border:1px dashed #cbd5e1;border-radius:8px;padding:12px;margin-bottom:14px;background:#fff;}
.lbl{font-size:11px;color:#94a3b8;margin-bottom:8px;}
.note{margin-top:18px;background:#fffbeb;border-left:3px solid #f59e0b;padding:12px 14px;font-size:13px;line-height:1.8;border-radius:6px;}
</style></head><body>
<h1>失败步骤一键重跑 —— 改动预览（未部署）</h1>
<div class="tip">模拟一条「步骤2 爆款标题 生成失败」的任务。左侧是当前线上 16:45 部署版，右侧是新增改动后。<br>改动只在失败场景出现红色重跑按钮，正常任务界面完全不变。</div>
<div class="cols">
  <div class="col"><h2>当前线上（16:45 版）</h2><div class="sub">失败了只能看错误信息，没有重跑入口</div>
    <span class="badge b-old">改前</span>
    <div class="box"><div class="lbl">操作过程（五步条）</div>${oldR.bar}</div>
    <div class="box"><div class="lbl">生成过程（时间线）</div>${oldR.gen}</div>
  </div>
  <div class="col"><h2>新增一键重跑后</h2><div class="sub">失败步骤行 + 最近失败块 各加一个红色按钮</div>
    <span class="badge b-new">改后</span>
    <div class="box"><div class="lbl">操作过程（五步条）</div>${newR.bar}</div>
    <div class="box"><div class="lbl">生成过程（时间线）</div>${newR.gen}</div>
  </div>
</div>
<div class="note"><b>按钮行为</b>：点「🔄 重跑这一步 / 重跑失败步骤」→ 调 <code>POST /merchant/api/ai/pipeline/{taskId}/regenerate</code> 带 <code>{step:n}</code>，后端已有该接口，会清空该步及后续步骤后重新生成，成功后自动刷新列表。<br>
<b>防抖</b>：执行中按钮再点会提示「正在重跑中」，失败时也会解除，不会卡死。<br>
<b>不动的东西</b>：后端接口零改动（regenerate 已存在）、正常/成功任务界面零变化，他人代码（删除微信账号、视频播放等）未触碰。</div>
</body></html>`;

fs.writeFileSync('_preview_rerun.html', page, 'utf8');
console.log('预览已生成: _preview_rerun.html');
console.log('旧版渲染长度', oldR.gen.length, '新版', newR.gen.length);
console.log('旧版无按钮:', oldR.gen.indexOf('重跑') < 0 ? 'OK' : '异常');
console.log('新版有按钮:', newR.gen.indexOf('重跑') >= 0 ? 'OK' : '缺失');
