const { chromium } = require('playwright');
const auditFn = require('./_audit_js.js');
const BASE = 'https://lenscabin.com';

(async () => {
  const b = await chromium.launch();
  const ctx = await b.newContext({ viewport: { width: 1440, height: 1100 }, ignoreHTTPSErrors: true });
  const p = await ctx.newPage();

  await p.goto(BASE + '/merchant/login', { waitUntil: 'domcontentloaded' });
  await p.fill('input[name="username"]', 'admin');
  await p.fill('input[name="password"]', 'admin123');
  await p.keyboard.press('Enter');
  await p.waitForTimeout(4000);

  const resp = await p.goto(BASE + '/merchant/ai/pipeline', { waitUntil: 'domcontentloaded' });
  await p.waitForTimeout(1200);
  console.log('HTTP status:', resp.status(), '| url:', p.url());

  const hero = await p.evaluate(() => {
    const leader = document.querySelector('.leader-node');
    const trunk = document.querySelector('.org-trunk');
    const cs = leader ? getComputedStyle(leader) : null;
    return {
      leaderFound: !!leader,
      leaderBorder: cs ? cs.borderColor : null,
      leaderGradient: cs ? cs.backgroundImage : null,
      trunkColor: trunk ? getComputedStyle(trunk).backgroundColor : null,
      purpleLeft: (document.documentElement.innerHTML.match(/#7c3aed/g) || []).length,
      accentTokens: (document.documentElement.innerHTML.match(/var\(--accent\)/g) || []).length,
    };
  });
  console.log('\n--- served page facts ---');
  console.log(JSON.stringify(hero, null, 2));

  for (const theme of ['light', 'dark']) {
    await p.evaluate(t => {
      if (t === 'dark') document.documentElement.setAttribute('data-theme', 'dark');
      else document.documentElement.removeAttribute('data-theme');
    }, theme);
    await p.waitForTimeout(400);
    const r = await p.evaluate(auditFn);
    const items = (r.items || []).sort((a, b) => a.cr - b.cr);
    console.log(`\n--- production contrast, theme=${theme}: ${items.length} below 3.0:1`);
    items.slice(0, 8).forEach(i =>
      console.log(`   ${i.cr.toFixed(2)} fg=${i.fg} bg=${i.bg} size=${i.size} "${String(i.text).slice(0, 30)}"`));
    if (!items.length) console.log('   clean');
  }

  const errs = [];
  p.on('pageerror', e => errs.push(e.message));
  await p.waitForTimeout(300);
  console.log('\npage errors:', errs.length ? errs.slice(0, 5) : 'none');
  await b.close();
})();
