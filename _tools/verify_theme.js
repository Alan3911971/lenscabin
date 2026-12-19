const { chromium } = require('playwright');
const ROOT = 'D:/workspace-java/lenscabin-platform';
const CASES = [
  ['_preview_admin_dark.html', 1700, ['.card', '.kpi-card', '.table thead th', '.btn-primary', '.badge.bg-success', '.form-control', '.admin-sidebar', '.admin-header']],
  ['_preview_saas_dark.html', 1560, ['.card', '.stat-card', '.table thead th', '.btn-primary', '.badge-success', '.form-control', '.admin-sidebar', '.admin-header']],
];
const PROPS = ['backgroundColor', 'color', 'borderColor'];
(async () => {
  let b;
  try { b = await chromium.launch(); }
  catch (e) { b = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  for (const [file, w, sels] of CASES) {
    const res = {};
    for (const theme of ['light', 'dark']) {
      const p = await b.newPage({ viewport: { width: w, height: 900 } });
      await p.goto('file://' + ROOT + '/' + file, { waitUntil: 'domcontentloaded', timeout: 15000 });
      await p.evaluate((t) => document.documentElement.setAttribute('data-theme', t), theme);
      await p.waitForTimeout(500);
      res[theme] = await p.evaluate(([sels, props]) => {
        const out = {};
        for (const s of sels) {
          const el = document.querySelector(s);
          if (!el) { out[s] = null; continue; }
          const cs = getComputedStyle(el);
          out[s] = props.map((k) => cs[k]).join(' | ');
        }
        return out;
      }, [sels, PROPS]);
      await p.close();
    }
    console.log('\n### ' + file);
    for (const s of sels) {
      const same = res.light[s] === res.dark[s];
      console.log(`${same ? '=' : '≠'} ${s.padEnd(22)} 昼: ${String(res.light[s]).padEnd(52)} 夜: ${res.dark[s]}`);
    }
  }
  await b.close();
})();
