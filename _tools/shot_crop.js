const { chromium } = require('playwright');
const ROOT = 'D:/workspace-java/lenscabin-platform';
const file = process.argv[2];
const theme = process.argv[3] || 'light';
const sel = process.argv[4] || '.kpi-card';
const out = process.argv[5] || '_crop.png';
(async () => {
  let b;
  try { b = await chromium.launch(); }
  catch (e) { b = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const p = await b.newPage({ viewport: { width: 1700, height: 900 }, deviceScaleFactor: 2 });
  await p.goto('file://' + ROOT + '/' + file);
  await p.evaluate((th) => document.documentElement.setAttribute('data-theme', th), theme);
  await p.waitForTimeout(600);
  const box = await p.evaluate((s) => {
    const els = [...document.querySelectorAll(s)];
    if (!els.length) return null;
    const r = els[0].getBoundingClientRect();
    const last = els[els.length - 1].getBoundingClientRect();
    return { x: r.x - 8, y: r.y - 8, width: last.right - r.x + 16, height: r.height + 16, count: els.length };
  }, sel);
  console.log(JSON.stringify(box));
  if (box) await p.screenshot({ path: out, clip: { x: Math.max(0, box.x), y: Math.max(0, box.y), width: box.width, height: box.height } });
  await b.close();
})();
