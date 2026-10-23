const { chromium } = require('playwright');
(async () => {
  let b;
  try { b = await chromium.launch(); }
  catch (e) { b = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const ctx = await b.newContext({ viewport: { width: 1600, height: 1000 }, deviceScaleFactor: 1.5, ignoreHTTPSErrors: true });
  const p = await ctx.newPage();
  p.on('console', m => { if (m.type() === 'error') console.log('CONSOLE_ERR:', m.text().slice(0,120)); });
  await p.goto('file:///D:/workspace-java/lenscabin-platform/_preview_orders_v2.html', { waitUntil: 'load', timeout: 60000 });
  await p.waitForTimeout(1500);
  for (const t of ['light', 'dark']) {
    await p.evaluate(th => document.documentElement.setAttribute('data-theme', th), t);
    await p.waitForTimeout(500);
    await p.screenshot({ path: `D:/workspace-java/lenscabin-platform/_orders_v2_${t}.png`, fullPage: false, timeout: 60000 });
    const info = await p.evaluate(() => {
      const g = (sel, prop) => { const e = document.querySelector(sel); return e ? getComputedStyle(e)[prop] : 'MISSING'; };
      return {
        head_h: document.querySelector('.pv2-head')?.getBoundingClientRect().height,
        stats_cols: getComputedStyle(document.querySelector('.pv2-stats')).gridTemplateColumns,
        panel_bg: g('.pv2-panel', 'backgroundColor'),
        th_bg: g('.pv2 .table thead th', 'backgroundColor'),
        th_fg: g('.pv2 .table thead th', 'color'),
        td_fg: g('.pv2 .table tbody td', 'color'),
        title_fs: g('.pv2-title', 'fontSize'),
        stat_val_fs: g('.pv2-stat-val', 'fontSize'),
      };
    });
    console.log(t, JSON.stringify(info));
  }
  await b.close();
})();
