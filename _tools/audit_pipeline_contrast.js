const { chromium } = require('playwright');
const path = require('path');
const auditFn = require('./_audit_js.js');

(async () => {
  const url = 'file:///' + path.resolve('D:/workspace-java/lenscabin-platform/_tools/_pv_pipeline.html');
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } });
  await page.goto(url, { waitUntil: 'domcontentloaded' });
  await page.waitForTimeout(400);

  for (const theme of ['light', 'dark']) {
    await page.evaluate(t => document.documentElement.setAttribute('data-theme', t), theme);
    await page.waitForTimeout(300);
    const res = await page.evaluate(auditFn);
    const items = (res.items || []).filter(i => typeof i.cr === 'number' && isFinite(i.cr));
    const bad = items.filter(i => i.cr < 4.5).sort((a, b) => a.cr - b.cr);
    console.log(`\n===== theme=${theme}: ${items.length} text node(s) below 3.0:1 =====`);
    bad.slice(0, 25).forEach(i => {
      console.log(`  ${i.cr.toFixed(2)}  fg=${i.fg}  bg=${i.bg}  size=${i.size}  "${String(i.text).slice(0, 34)}"`);
    });
    if (bad.length === 0) console.log('  none — all text meets WCAG AA');
  }
  await browser.close();
})();
