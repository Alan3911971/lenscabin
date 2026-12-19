const { chromium } = require('playwright');
(async () => {
  let b;
  try { b = await chromium.launch(); }
  catch (e) { b = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const ctx = await b.newContext({ viewport: { width: 1680, height: 950 }, ignoreHTTPSErrors: true });
  const p = await ctx.newPage();
  await p.goto('https://lenscabin.com/merchant/login', { waitUntil: 'domcontentloaded' });
  await p.fill('input[name="username"]', 'admin');
  await p.fill('input[name="password"]', 'admin123');
  await p.keyboard.press('Enter');
  await p.waitForTimeout(4000);
  await p.goto('https://lenscabin.com/merchant/coupons', { waitUntil: 'domcontentloaded' });
  await p.waitForTimeout(1200);
  for (const t of ['light','dark']) {
    await p.evaluate((th) => window.LCTheme ? window.LCTheme.set(th) : document.documentElement.setAttribute('data-theme', th), t);
    await p.waitForTimeout(800);
    const bg = await p.evaluate(() => {
      const sb = document.querySelector('.admin-sidebar');
      const cs = getComputedStyle(sb);
      return { sb: cs.backgroundColor, text: getComputedStyle(sb.querySelector('.nav-link-top') || sb).color };
    });
    console.log(t, JSON.stringify(bg));
    await p.locator('.admin-sidebar').screenshot({ path: 'D:/workspace-java/lenscabin-platform/_sb_' + t + '.png', timeout: 60000 });
  }
  await b.close();
})();
