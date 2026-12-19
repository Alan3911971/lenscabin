const { chromium } = require('playwright');
const fs = require('fs');

const GROUPS = [
  { title: '商户后台', light: 'preview_merchant-light.png', dark: 'preview_merchant-dark.png' },
  { title: 'SaaS 平台后台', light: 'preview_saas-light.png', dark: 'preview_saas-dark.png' },
];

const b64 = (f) => 'data:image/png;base64,' + fs.readFileSync(f).toString('base64');

const html = `<!DOCTYPE html><html><head><meta charset="utf-8">
<link href="https://fonts.googleapis.com/css2?family=Inter:wght@400;500;600;700&family=Noto+Sans+SC:wght@400;500;700&display=swap" rel="stylesheet">
<style>
*{box-sizing:border-box;margin:0;padding:0}
body{width:1600px;background:#f7f8fa;font-family:'Inter','Noto Sans SC',sans-serif;color:#16181d;padding:44px 48px 40px}
.hd{display:flex;align-items:baseline;gap:16px;margin-bottom:6px}
h1{font-size:27px;font-weight:700;letter-spacing:-.5px}
.chip{font-size:12.5px;color:#5b6270;border:1px solid #dfe3ea;background:#fff;border-radius:999px;padding:4px 12px}
.sub{font-size:13.5px;color:#6b7280;margin-bottom:30px}
.grp{margin-bottom:34px}
.gtitle{font-size:15px;font-weight:650;margin-bottom:12px;display:flex;align-items:center;gap:10px}
.gtitle .bar{width:4px;height:15px;border-radius:2px;background:#b3322a}
.gtitle .hint{font-size:12px;color:#8b929e;font-weight:400}
.row{display:grid;grid-template-columns:1fr 1fr;gap:20px}
.pane{background:#fff;border:1px solid #e3e6ec;border-radius:14px;overflow:hidden}
.pane.dark{background:#16181d;border-color:#2a3039}
.ptitle{display:flex;align-items:center;justify-content:space-between;padding:10px 14px;font-size:12.5px;font-weight:600;color:#5b6270;border-bottom:1px solid #eef0f4}
.pane.dark .ptitle{color:#a0a6af;border-bottom-color:#22262e}
.ptitle .tag{font-weight:500;font-size:11.5px;color:#8b929e}
.shot{width:100%;height:430px;object-fit:cover;object-position:top left;display:block}
.foot{margin-top:30px;border-top:1px solid #e3e6ec;padding-top:18px;display:grid;grid-template-columns:repeat(3,1fr);gap:22px}
.fitem .k{font-size:12px;color:#8b929e;letter-spacing:.4px;margin-bottom:4px}
.fitem .v{font-size:13.5px;color:#2c313b;line-height:1.6}
.sw{display:inline-flex;gap:6px;align-items:center}
.dot{width:11px;height:11px;border-radius:3px;display:inline-block}
</style></head><body>
<div class="hd"><h1>LensCabin 后台 · 双主题</h1>
<span class="chip">同一套组件 · 两套色板</span></div>
<p class="sub">色值全部走 CSS 变量，切换只换 token，不改任何 class 与 DOM。默认按本地时间自动切换，右上角可手动锁定。</p>
${GROUPS.map(g => `
<div class="grp">
  <div class="gtitle"><span class="bar"></span>${g.title}<span class="hint">左：白天 08:00-18:00 · 右：夜间 18:00-08:00</span></div>
  <div class="row">
    <div class="pane"><div class="ptitle"><span>☀ 白天</span><span class="tag">底 #f5f6f8 · 面 #ffffff · 强调 #b3322a</span></div>
      <img class="shot" src="${b64(g.light)}"></div>
    <div class="pane dark"><div class="ptitle"><span>☾ 夜间</span><span class="tag">底 #0d0e10 · 面 #16181d · 强调 #e8503f</span></div>
      <img class="shot" src="${b64(g.dark)}"></div>
  </div>
</div>`).join('')}
<div class="foot">
  <div class="fitem"><div class="k">切换规则</div><div class="v">07:00–18:59 白天，其余夜间；跨时段每 10 分钟自动复查。</div></div>
  <div class="fitem"><div class="k">手动覆盖</div><div class="v">点右上角按钮循环「自动 → 白天 → 夜间」，选择存在本机，优先于时间。</div></div>
  <div class="fitem"><div class="k">适用范围</div><div class="v">商户后台 145 页 + SaaS 后台 167 页；3 个自包含深色大屏页保持原样。</div></div>
</div>
</body></html>`;

(async () => {
  fs.writeFileSync('_tools/out/theme_report.html', html, 'utf8');
  let b;
  try { b = await chromium.launch(); }
  catch (e) { b = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const p = await b.newPage({ viewport: { width: 1600, height: 1200 }, deviceScaleFactor: 1.5 });
  await p.goto('file:///D:/workspace-java/lenscabin-platform/_tools/out/theme_report.html');
  await p.waitForTimeout(1500);
  const h = await p.evaluate(() => document.body.scrollHeight);
  console.log('报告高度', h);
  await p.screenshot({ path: '_admin_theme_daynight_20261023.png', fullPage: true });
  await b.close();
  console.log('done');
})();
