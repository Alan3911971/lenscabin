const { chromium } = require('playwright');
(async () => {
  let b;
  try { b = await chromium.launch(); }
  catch (e) { b = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const p = await b.newPage({ viewport: { width: 1440, height: 900 } });
  await p.goto('file:///D:/workspace-java/lenscabin-platform/_preview_admin_dark.html');
  await p.waitForTimeout(900);
  const out = await p.evaluate(() => {
    const res = [];
    document.querySelectorAll('*').forEach(el => {
      const r = el.getBoundingClientRect();
      if (r.right > 1441 && r.width > 40) {
        res.push({ cls: (el.className || el.tagName).toString().slice(0, 46), right: Math.round(r.right), w: Math.round(r.width) });
      }
    });
    return res.slice(0, 12);
  });
  console.log(JSON.stringify(out, null, 1));
  await b.close();
})();
