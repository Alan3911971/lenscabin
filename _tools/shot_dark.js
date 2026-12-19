const { chromium } = require('playwright');
(async () => {
  let b;
  try { b = await chromium.launch(); }
  catch (e) { b = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const W = Number(process.env.W || 1600);
  const p = await b.newPage({ viewport: { width: W, height: 900 }, deviceScaleFactor: 2 });
  await p.goto('file:///D:/workspace-java/lenscabin-platform/_preview_admin_dark.html');
  await p.waitForTimeout(1000);
  await p.addStyleTag({ content: 'html,body{height:auto!important}.admin-wrapper{height:auto!important;overflow:visible!important}.admin-content{overflow:visible!important}.admin-sidebar{position:sticky!important;top:0;height:100vh}' });
  await p.waitForTimeout(300);
  const m = await p.evaluate(() => ({ sw: document.documentElement.scrollWidth, cw: document.documentElement.clientWidth, h: document.body.scrollHeight }));
  console.log('尺寸', JSON.stringify(m));
  await p.screenshot({ path: '_preview_admin_dark_full.png', fullPage: true });
  await p.screenshot({ path: '_preview_admin_dark_fold.png', fullPage: false });
  await b.close();
  console.log('done');
})();
