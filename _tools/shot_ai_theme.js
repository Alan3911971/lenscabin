const { chromium } = require('playwright');
(async () => {
  let b;
  try { b = await chromium.launch(); } catch (e) { b = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const ctx = await b.newContext({ viewport: { width: 1500, height: 950 }, deviceScaleFactor: 1.2, ignoreHTTPSErrors: true });
  const p = await ctx.newPage();
  const errs = [];
  p.on('console', m => { if (m.type() === 'error') errs.push(m.text().slice(0, 70)); });
  await p.goto('https://lenscabin.com/merchant/login', { waitUntil: 'domcontentloaded' });
  await p.fill('input[name="username"]', 'admin');
  await p.fill('input[name="password"]', 'admin123');
  await p.keyboard.press('Enter');
  await p.waitForTimeout(4000);

  for (const [url, key] of [['https://lenscabin.com/merchant/ai/geo-overview','geo'], ['https://lenscabin.com/merchant/ai/automation','auto']]) {
    await p.goto(url, { waitUntil: 'domcontentloaded', timeout: 60000 });
    await p.waitForTimeout(2000);
    for (const t of ['light','dark']) {
      await p.evaluate(th => document.documentElement.setAttribute('data-theme', th), t);
      await p.waitForTimeout(500);
      await p.screenshot({ path: `D:/workspace-java/lenscabin-platform/_ai_${key}_${t}.png`, timeout: 60000 });
      const info = await p.evaluate(() => {
        const body = getComputedStyle(document.body);
        const card = document.querySelector('.card');
        const th = document.querySelector('th');
        return {
          bodyBg: body.backgroundColor, bodyColor: body.color,
          cardBg: card ? getComputedStyle(card).backgroundColor : 'NA',
          cardBorder: card ? getComputedStyle(card).borderColor : 'NA',
          thColor: th ? getComputedStyle(th).color : 'NA',
        };
      });
      console.log(key, t, JSON.stringify(info));
    }
  }
  console.log('CONSOLE_ERRORS:', errs.length);
  await b.close();
})();
