// 重新走正规流程的预览页：当前线上 19:03 版（判定漏判，按钮不显示）vs 修复版（plIsStuck，按钮显示）
// 数据 = 生产真实任务 CP886FEDCF（已还原为 deleted=1/FAILED/步骤全 PENDING/lastError 空 的原始状态）
const fs = require('fs');
const { execSync } = require('child_process');

const CUR = 'mod-merchant/src/main/resources/templates/merchant/ai/pipeline.html';
const ONLINE = '_tmp_online_1903.html';
execSync('git show 85b6575:' + CUR + ' > ' + ONLINE, { stdio: 'inherit' });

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
  function opt(fn) { try { return fn(); } catch (e) { return ''; } }
  return [
    grabVar('PL_STEPS'), grabVar('PL_ST_COLOR'), grabVar('PL_ST_LABEL'),
    opt(() => grabVar('PL_RERUNNING')),
    grabFn('plEsc'), grabFn('plShort'), grabFn('plOut'), grabFn('plSt'), grabFn('plFmtTime'),
    opt(() => grabFn('plIsStuck')), opt(() => grabFn('plFailedStep')), opt(() => grabFn('plRerun')),
    grabFn('plProcessBar'), grabFn('plGenProcess'), grabFn('renderContents')
  ].join('\n');
}

// 生产真实任务 CP886FEDCF（还原后的原始状态，逐字段取自 lc_ai_content_pipeline）
const TASK = {
  taskId: 'CP886FEDCF', status: 'FAILED', currentStep: 2,
  step1Input: '为眼镜门店生成选题',
  step1Output: '**选题1｜眼镜行业内幕揭秘**\n\n内容方向：科普眼镜行业价格构成，揭示线下门店高溢价的真相，建立工厂直销的信任感。内容框架：①验光设备成本②镜片镜架加价链路③门店运营成本④工厂直销省去哪几环。适合平台：小红书/抖音。传播亮点：用"眼镜刺客"话题引发共鸣，戳中消费者痛点。',
  step1Status: 'AUTO_APPROVED',
  step2Input: '请根据以下内容选题，生成5个高点击率爆款标题，标题要吸引眼球、包含关键词、符合平台风格。直接输出标题列表，不要提问。注意：每个标题不超过25字，整体控制在200字以内。',
  step2Output: '', step2Status: 'PENDING',
  step3Output: '', step3Status: 'PENDING', step4Status: 'PENDING', step5Status: 'PENDING',
  retryCount: 0, lastError: '',
  createdAt: '2026-09-18 12:00:34', updatedAt: '2026-10-09 16:11:49',
  videoStatus: 'NONE', publishStatus: 'DRAFT'
};

function render(src) {
  const code = build(src);
  const fn = new Function('PL_TASK', 'PL_STEP', 'document', code + `
    var __box = { innerHTML: '' };
    document.getElementById = function () { return __box; };
    renderContents();
    return { bar: plProcessBar(PL_TASK), gen: plGenProcess(PL_TASK), content: __box.innerHTML };
  `);
  return fn(TASK, 2, {});
}

const onl = render(fs.readFileSync(ONLINE, 'utf8'));
const fix = render(fs.readFileSync(CUR, 'utf8'));

console.log('线上版 生成过程', onl.gen.length, '含"重跑":', onl.gen.indexOf('重跑') >= 0);
console.log('修复版 生成过程', fix.gen.length, '含"重跑":', fix.gen.indexOf('重跑') >= 0);
console.log('线上版 内容列  ', onl.content.length, '含"重跑":', onl.content.indexOf('重跑') >= 0);
console.log('修复版 内容列  ', fix.content.length, '含"重跑":', fix.content.indexOf('重跑') >= 0);

const page = `<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="UTF-8"><title>重跑按钮判定修复 - 预览（未部署）</title>
<style>
body{font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;background:#f1f5f9;margin:0;padding:24px;color:#0f172a;}
h1{font-size:20px;margin:0 0 6px;}
.tip{font-size:13px;color:#475569;margin-bottom:8px;line-height:1.7;}
.data{background:#fff;border-radius:10px;padding:12px 14px;font-size:12px;color:#334155;line-height:1.9;margin-bottom:18px;border:1px solid #e2e8f0;}
.data code{background:#f1f5f9;padding:1px 6px;border-radius:4px;}
.cols{display:flex;gap:20px;flex-wrap:wrap;}
.col{flex:1;min-width:430px;background:#fff;border-radius:12px;padding:18px;box-shadow:0 1px 3px rgba(0,0,0,.08);}
.col h2{font-size:15px;margin:0 0 4px;}
.col .sub{font-size:12px;color:#64748b;margin-bottom:14px;}
.badge{display:inline-block;font-size:11px;padding:2px 8px;border-radius:5px;margin-bottom:12px;}
.b-old{background:#fee2e2;color:#b91c1c;}
.b-new{background:#dcfce7;color:#15803d;}
.box{border:1px dashed #cbd5e1;border-radius:8px;padding:12px;margin-bottom:14px;background:#fff;}
.lbl{font-size:11px;color:#94a3b8;margin-bottom:8px;}
.note{margin-top:18px;background:#fffbeb;border-left:3px solid #f59e0b;padding:12px 14px;font-size:13px;line-height:1.8;border-radius:6px;}
.warn{margin-top:14px;background:#fef2f2;border-left:3px solid #ef4444;padding:12px 14px;font-size:13px;line-height:1.8;border-radius:6px;}
</style></head><body>
<h1>失败步骤重跑按钮 —— 判定修复预览（未部署，等你确认）</h1>
<div class="tip">上一轮我未经二次授权就部署了这版修复，已被回滚。现在按正规流程重新走：先看预览，你点头我再编译部署。</div>
<div class="data">
<b>渲染用的数据 = 生产真实任务 <code>CP886FEDCF</code>（已从演示污染中还原为原始状态）</b><br>
<code>status=FAILED</code> · <code>currentStep=2</code> · <code>step1=AUTO_APPROVED</code> · <code>step2/3/4/5=PENDING</code> · <code>retryCount=0</code> · <code>lastError=（空）</code><br>
<b>这条数据的要害</b>：任务整体是 FAILED，但<mark>没有哪一步的状态是 FAILED</mark>、<mark>last_error 也是空的</mark>——老失败任务就是长这样。
</div>
<div class="cols">
  <div class="col"><h2>当前线上（19:03 版，回滚后的状态）</h2><div class="sub">判定写的是「步骤状态 === FAILED」，在这条真实数据上永远不成立</div>
    <span class="badge b-old">改前 · 按钮不出现</span>
    <div class="box"><div class="lbl">操作过程（五步条）</div>${onl.bar}</div>
    <div class="box"><div class="lbl">内容列（含失败块）</div>${onl.content}</div>
    <div class="box"><div class="lbl">生成过程（时间线）</div>${onl.gen}</div>
  </div>
  <div class="col"><h2>修复后（plIsStuck 综合判定）</h2><div class="sub">status FAILED / 任一步骤 FAILED / lastError 非空，三者取或</div>
    <span class="badge b-new">改后 · 按钮出现</span>
    <div class="box"><div class="lbl">操作过程（五步条）</div>${fix.bar}</div>
    <div class="box"><div class="lbl">内容列（含失败块）</div>${fix.content}</div>
    <div class="box"><div class="lbl">生成过程（时间线）</div>${fix.gen}</div>
  </div>
</div>
<div class="note"><b>改了什么</b>：新增 <code>plIsStuck(t)</code>（三个条件取或）与 <code>plFailedStep(t)</code>（首个 FAILED → 首个 PENDING → <code>currentStep+1</code>），只影响"失败任务要不要显示重跑按钮"这一件事。<br>
<b>没改什么</b>：后端接口零改动（还是复用已有的 <code>POST /{taskId}/regenerate {step:n}</code>）、正常/成功任务界面零变化、他人代码（删除微信账号 ×2、wxWsPath ×2、plVideoBox ×3）没碰。</div>
<div class="warn"><b>这轮我没做到的</b>：浏览器逐个点测仍未做（自动化守护进程还是卡死，我这次也没去换端口重启它）。所以这版只经过「内联 JS node --check + 真实数据渲染校验」两层，<b>真实点击需要你在生产上点一下确认</b>。</div>
</body></html>`;

fs.writeFileSync('_preview_rerun2.html', page, 'utf8');
console.log('预览已生成: _preview_rerun2.html', page.length, '字符');
