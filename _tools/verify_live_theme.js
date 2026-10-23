const { chromium } = require('playwright');
const OUT = 'D:/workspace-java/lenscabin-platform/';

async function launch() {
  try { return await chromium.launch(); }
  catch (e) { return await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
}

async function setTheme(p, t) {
  await p.evaluate((th) => {
    if (window.LCTheme) window.LCTheme.set(th);
    else document.documentElement.setAttribute('data-theme', th);
  }, t);
  await p.waitForTimeout(650);
}

async function probe(p) {
  return p.evaluate(() => {
    const bg = (sel) => { const el = document.querySelector(sel); return el ? getComputedStyle(el).backgroundColor : null; };
    const col = (sel) => { const el = document.querySelector(sel); return el ? getComputedStyle(el).color : null; };
    return {
      attr: document.documentElement.getAttribute('data-theme'),
      body: getComputedStyle(document.body).backgroundColor,
      card: bg('.card'),
      sidebar: bg('.sidebar'),
      header: bg('.admin-header'),
      bodyText: getComputedStyle(document.body).color,
      tableHead: bg('thead th') || bg('.table thead th'),
      tableHeadText: col('thead th'),
      btnLabel: document.querySelector('.lc-theme-btn') ? document.querySelector('.lc-theme-btn').innerText.trim() : null,
      themeBtnCount: document.querySelectorAll('.lc-theme-btn').length,
    };
  });
}

(async () => {
  const b = await launch();
  const out = {};

  // ---------- 商家后台：真实登录 ----------
  const ctx = await b.newContext({ viewport: { width: 1680, height: 950 }, deviceScaleFactor: 2, ignoreHTTPSErrors: true });
  const p = await ctx.newPage();
  const errs = [];
  p.on('console', m => { if (m.type() === 'error') errs.push(m.text().slice(0, 140)); });
  p.on('pageerror', e => errs.push('PAGEERROR ' + String(e).slice(0, 140)));

  await p.goto('https://lenscabin.com/merchant/login', { waitUntil: 'domcontentloaded' });
  await p.fill('input[name="username"]', 'admin');
  await p.fill('input[name="password"]', 'admin123');
  await p.keyboard.press('Enter');
  await p.waitForTimeout(4000);
  out.merchant_login_url = p.url();

  for (const page of [
    { path: '/merchant/customers', tag: 'customers' },
    { path: '/merchant/coupons',   tag: 'coupons' },
  ]) {
    await p.goto('https://lenscabin.com' + page.path, { waitUntil: 'domcontentloaded' });
    await p.waitForTimeout(1100);
    for (const t of ['light', 'dark']) {
      await setTheme(p, t);
      out[`merchant_${page.tag}_${t}`] = await probe(p);
      await p.screenshot({ path: `${OUT}_live_merchant-${page.tag}-${t}.png` });
    }
  }
  out.merchant_console_errors = errs.slice(0, 6);
  await ctx.close();

  // ---------- SaaS 后台：登录页（内部页需专用账号） ----------
  const ctx2 = await b.newContext({ viewport: { width: 1560, height: 950 }, deviceScaleFactor: 2, ignoreHTTPSErrors: true });
  const p2 = await ctx2.newPage();
  const errs2 = [];
  p2.on('console', m => { if (m.type() === 'error') errs2.push(m.text().slice(0, 140)); });
  await p2.goto('https://saas.lenscabin.com/admin/login', { waitUntil: 'domcontentloaded' });
  await p2.waitForTimeout(800);
  for (const t of ['light', 'dark']) {
    await setTheme(p2, t);
    out[`saas_login_${t}`] = await probe(p2);
    await p2.screenshot({ path: `${OUT}_live_saas-login-${t}.png` });
  }
  out.saas_console_errors = errs2.slice(0, 6);
  await ctx2.close();

  await b.close();
  console.log(JSON.stringify(out, null, 1));
})();
