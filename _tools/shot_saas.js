const { chromium } = require('playwright');
(async () => {
  let b;
  try { b = await chromium.launch(); }
  catch (e) { b = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const p = await b.newPage({ viewport: { width: 1500, height: 900 }, deviceScaleFactor: 2 });
  await p.goto('file:///D:/workspace-java/lenscabin-platform/_preview_saas_dark.html');
  await p.waitForTimeout(1200);
  const m = await p.evaluate(() => ({
    bg: getComputedStyle(document.body).backgroundColor,
    sidebar: getComputedStyle(document.querySelector('.admin-sidebar')).backgroundColor,
    header: getComputedStyle(document.querySelector('.admin-header')).backgroundColor,
    card: getComputedStyle(document.querySelector('.card')).backgroundColor,
    w: document.documentElement.scrollWidth,
    h: document.body.scrollHeight
  }));
  console.log(JSON.stringify(m, null, 1));
  await p.screenshot({ path: '_preview_saas_dark.png', fullPage: true });
  await b.close();
})();
