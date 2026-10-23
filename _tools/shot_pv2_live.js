const { chromium } = require('playwright');
const PAGES = [
  ['https://lenscabin.com/merchant/orders', 'orders'],
  ['https://lenscabin.com/merchant/products', 'products'],
  ['https://lenscabin.com/merchant/erp/customers', 'erp_customers'],
  ['https://lenscabin.com/merchant/marketing/coupons', 'mk_coupons'],
];
(async () => {
  let b;
  try { b = await chromium.launch(); } catch (e) { b = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const ctx = await b.newContext({ viewport: { width: 1600, height: 1000 }, deviceScaleFactor: 1.25, ignoreHTTPSErrors: true });
  const p = await ctx.newPage();
  const errs = [];
  p.on('console', m => { if (m.type() === 'error') errs.push(m.text().slice(0, 80)); });
  await p.goto('https://lenscabin.com/merchant/login', { waitUntil: 'domcontentloaded' });
  await p.fill('input[name="username"]', 'admin');
  await p.fill('input[name="password"]', 'admin123');
  await p.keyboard.press('Enter');
  await p.waitForTimeout(4000);
  for (const [url, key] of PAGES) {
    await p.goto(url, { waitUntil: 'domcontentloaded', timeout: 60000 });
    await p.waitForTimeout(2000);
    const info = await p.evaluate(() => {
      const v2 = [...document.styleSheets].some(s => (s.href || '').includes('layout-v2'));
      const kpi = document.querySelectorAll('.pv2 .row:has(> [class*="col-"] .fs-4)').length;
      const head = document.querySelectorAll('.pv2-head').length;
      return { v2css: v2, kpiRows: kpi, pv2head: head };
    });
    console.log(key, JSON.stringify(info));
    await p.screenshot({ path: `D:/workspace-java/lenscabin-platform/_pv2_${key}_light.png`, timeout: 60000 });
  }
  // 夜间
  await p.goto('https://lenscabin.com/merchant/products', { waitUntil: 'domcontentloaded' });
  await p.waitForTimeout(1500);
  await p.evaluate(() => document.documentElement.setAttribute('data-theme', 'dark'));
  await p.waitForTimeout(600);
  await p.screenshot({ path: 'D:/workspace-java/lenscabin-platform/_pv2_products_dark.png', timeout: 60000 });
  console.log('CONSOLE_ERRORS:', errs.length);
  await b.close();
})();
