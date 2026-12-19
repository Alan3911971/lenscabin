const { chromium } = require('playwright');
const path = require('path');

const SELS = ['.team-icon', '.tm-avatar', '.team-status', '.org-group-tag .dot'];

(async () => {
  const browser = await chromium.launch();
  for (const [label, html] of [['BEFORE', '_tools/_pv_pipeline_before.html'], ['AFTER', '_tools/_pv_pipeline.html']]) {
    const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } });
    await page.goto('file:///' + path.resolve('D:/workspace-java/lenscabin-platform', html),
                    { waitUntil: 'domcontentloaded' });
    await page.waitForTimeout(400);
    const res = await page.evaluate(sels => {
      const out = {};
      for (const s of sels) {
        const set = new Set();
        document.querySelectorAll(s).forEach(el => {
          const cs = getComputedStyle(el);
          set.add(cs.backgroundColor + ' / ' + cs.color);
        });
        out[s] = [...set];
      }
      return out;
    }, SELS);
    console.log(`\n===== ${label} =====`);
    for (const s of SELS) console.log(`  ${s}: ${res[s].length} distinct colour(s)`);
    const all = new Set(SELS.flatMap(s => res[s]));
    console.log(`  TOTAL distinct across org chart: ${all.size}`);
    if (label === 'BEFORE') {
      console.log('  --- sample palette ---');
      [...all].slice(0, 14).forEach(c => console.log('    ', c));
    }
    await page.close();
  }
  await browser.close();
})();
