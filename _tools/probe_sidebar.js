const { chromium } = require('playwright');

async function launch() {
  try { return await chromium.launch(); }
  catch (e) { return await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
}

(async () => {
  const b = await launch();
  const ctx = await b.newContext({ viewport: { width: 1680, height: 950 }, ignoreHTTPSErrors: true });
  const p = await ctx.newPage();
  await p.goto('https://lenscabin.com/merchant/login', { waitUntil: 'domcontentloaded' });
  await p.fill('input[name="username"]', 'admin');
  await p.fill('input[name="password"]', 'admin123');
  await p.keyboard.press('Enter');
  await p.waitForTimeout(4000);
  await p.goto('https://lenscabin.com/merchant/coupons', { waitUntil: 'domcontentloaded' });
  await p.waitForTimeout(1000);

  for (const t of ['light', 'dark']) {
    await p.evaluate((th) => window.LCTheme ? window.LCTheme.set(th) : document.documentElement.setAttribute('data-theme', th), t);
    await p.waitForTimeout(500);
    const d = await p.evaluate(() => {
      const sb = document.querySelector('.admin-sidebar');
      const root = document.documentElement;
      const cs = sb ? getComputedStyle(sb) : null;
      // 收集所有定义 --sidebar-bg 的规则
      const hits = [];
      for (const sheet of document.styleSheets) {
        let rules;
        try { rules = sheet.cssRules; } catch (e) { continue; }
        for (const r of rules) {
          if (!r.selectorText) continue;
          if (/sidebar-bg/.test(r.cssText)) {
            const m = r.cssText.match(/--sidebar-bg:\s*([^;]+)/);
            if (m) hits.push(r.selectorText.slice(0, 70) + ' => ' + m[1].trim() + '  [' + (sheet.href || 'inline').split('/').pop() + ']');
          }
        }
      }
      return {
        dataTheme: root.getAttribute('data-theme'),
        rootVar: getComputedStyle(root).getPropertyValue('--sidebar-bg').trim(),
        sbClass: sb ? sb.className : null,
        sbInline: sb ? (sb.getAttribute('style') || '') : null,
        sbBg: cs ? cs.backgroundColor : null,
        sbVarResolved: cs ? cs.getPropertyValue('--sidebar-bg').trim() : null,
        hits,
      };
    });
    console.log('---', t, '---');
    console.log(JSON.stringify(d, null, 1));
  }
  await b.close();
})();
