const { chromium } = require('playwright');
const path = require('path');
const auditFn = require('./_audit_js.js');

(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 1440, height: 1200 } });
  await page.goto('file:///' + path.resolve('D:/workspace-java/lenscabin-platform/_tools/_pv_pipeline.html'),
                  { waitUntil: 'domcontentloaded' });
  await page.waitForTimeout(500);

  const tabs = await page.$$eval('[id^="tab-"]', els => els.map(e => e.id));
  console.log('tabs found:', tabs.join(', '));

  let grand = 0;
  for (const theme of ['light', 'dark']) {
    await page.evaluate(t => document.documentElement.setAttribute('data-theme', t), theme);
    console.log(`\n########## theme=${theme} ##########`);
    for (const tab of tabs) {
      // show one tab at a time
      await page.evaluate(id => {
        document.querySelectorAll('[id^="tab-"]').forEach(e => {
          e.style.display = (e.id === id) ? 'block' : 'none';
        });
      }, tab);
      await page.waitForTimeout(200);
      const res = await page.evaluate(auditFn);
      const items = (res.items || []).sort((a, b) => a.cr - b.cr);
      grand += items.length;
      if (items.length) {
        console.log(`  [${tab}] ${items.length} below 3.0:1`);
        items.slice(0, 6).forEach(i =>
          console.log(`     ${i.cr.toFixed(2)}  fg=${i.fg} bg=${i.bg} size=${i.size} "${String(i.text).slice(0, 30)}"`));
      } else {
        console.log(`  [${tab}] clean`);
      }
    }
  }
  console.log(`\nTOTAL below 3.0:1 across all tabs & themes: ${grand}`);
  await browser.close();
})();
