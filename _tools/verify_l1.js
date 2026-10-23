/**
 * L1 验证：注入 layout-v2.css + 只加 pv2 类（不动 DOM），
 * 看 300+ 页在真实生产数据下的版式变化，并统计选择器命中。
 */
const { chromium } = require('playwright');
const fs = require('fs');

const CSS = fs.readFileSync('D:/workspace-java/lenscabin-platform/mod-merchant/src/main/resources/static/merchant/layout-v2.css', 'utf8');

const PAGES = [
  { url: 'https://lenscabin.com/merchant/products',   key: 'm_products' },
  { url: 'https://lenscabin.com/merchant/customers',  key: 'm_customers' },
  { url: 'https://lenscabin.com/merchant/coupons',    key: 'm_coupons' },
  { url: 'https://lenscabin.com/merchant/orders',     key: 'm_orders' },
];

(async () => {
  let b;
  try { b = await chromium.launch(); }
  catch (e) { b = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const ctx = await b.newContext({ viewport: { width: 1600, height: 1000 }, deviceScaleFactor: 1.25, ignoreHTTPSErrors: true });
  const p = await ctx.newPage();
  const errs = [];
  p.on('console', m => { if (m.type() === 'error') errs.push(m.text().slice(0, 80)); });

  await p.goto('https://lenscabin.com/merchant/login', { waitUntil: 'domcontentloaded', timeout: 60000 });
  await p.fill('input[name="username"]', 'admin');
  await p.fill('input[name="password"]', 'admin123');
  await p.keyboard.press('Enter');
  await p.waitForTimeout(4000);

  for (const pg of PAGES) {
    await p.goto(pg.url, { waitUntil: 'domcontentloaded', timeout: 60000 });
    await p.waitForTimeout(1800);

    // 改造前
    await p.screenshot({ path: `D:/workspace-java/lenscabin-platform/_l1_${pg.key}_before.png`, timeout: 60000 });

    // 注入 + 仅加类
    await p.addStyleTag({ content: CSS });
    const hit = await p.evaluate(() => {
      const c = document.querySelector('.merchant-content, .admin-content');
      if (c) c.classList.add('pv2');
      return {
        kpiRows: document.querySelectorAll('.pv2 .row:has(> [class*="col-"] .fs-4)').length,
        kpiCells: document.querySelectorAll('.pv2 .row:has(> [class*="col-"] .fs-4) > [class*="col-"]').length,
        tableCards: document.querySelectorAll('.pv2 .card:has(> .card-body > .table-responsive)').length,
        cards: document.querySelectorAll('.pv2 .card').length,
        pager: document.querySelectorAll('.pv2 .pagination').length,
      };
    });
    console.log(pg.key, JSON.stringify(hit));

    await p.waitForTimeout(600);
    await p.screenshot({ path: `D:/workspace-java/lenscabin-platform/_l1_${pg.key}_after.png`, timeout: 60000 });
  }

  // 夜幕版：只截 orders
  await p.goto('https://lenscabin.com/merchant/orders', { waitUntil: 'domcontentloaded' });
  await p.waitForTimeout(1500);
  await p.addStyleTag({ content: CSS });
  await p.evaluate(() => {
    document.querySelector('.merchant-content')?.classList.add('pv2');
    document.documentElement.setAttribute('data-theme', 'dark');
  });
  await p.waitForTimeout(600);
  await p.screenshot({ path: 'D:/workspace-java/lenscabin-platform/_l1_m_orders_dark.png', timeout: 60000 });

  console.log('CONSOLE_ERRORS:', errs.length);
  await b.close();
})();
