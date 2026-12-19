// L2 第三批部署验收（规矩 156 第 3 段）：真实浏览器渲染后读 computedStyle
// 验证：样式真的被加载并命中（不是只有类名）
const { chromium } = require('playwright');

const THEME_KEY = 'lc.admin.theme';

async function launch() {
  try {
    return await chromium.launch({ args: ['--no-sandbox'] });
  } catch (e) {
    return await chromium.launch({
      executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
    });
  }
}

async function probe(page, sel, props) {
  return await page.evaluate(
    ([sel, props]) => {
      const el = document.querySelector(sel);
      if (!el) return null;
      const cs = getComputedStyle(el);
      const out = {};
      for (const p of props) out[p] = cs[p];
      out._text = (el.textContent || '').trim().slice(0, 40);
      return out;
    },
    [sel, props]
  );
}

async function run() {
  const b = await launch();
  const ctx = await b.newContext({ viewport: { width: 1680, height: 950 }, ignoreHTTPSErrors: true });
  const errs = [];
  const p = await ctx.newPage();
  p.on('console', (m) => { if (m.type() === 'error') errs.push(m.text().slice(0, 120)); });

  const report = [];

  // ---------- 商户后台 ----------
  await p.goto('https://lenscabin.com/merchant/login', { waitUntil: 'domcontentloaded' });
  await p.fill('input[name="username"]', 'admin');
  await p.fill('input[name="password"]', 'admin123');
  await p.keyboard.press('Enter');
  await p.waitForLoadState('networkidle');

  for (const [url, sels] of [
    ['https://lenscabin.com/merchant/orders', ['.pv2', '.pv2-head', '.pv2-stats', '.pv2-stat-val', '.pv2-panel', '.pv2-panel-hd']],
    ['https://lenscabin.com/merchant/products', ['.pv2-head', '.pv2-stats', '.pv2-panel']],
    ['https://lenscabin.com/merchant/recharge', ['.pv2-form', '.pv2-formfoot']],
    ['https://lenscabin.com/merchant/decorations', ['.pv2-form', '.pv2-formfoot']],
  ]) {
    await p.goto(url, { waitUntil: 'networkidle' });
    for (const s of sels) {
      const r = await probe(p, s, ['display', 'maxWidth', 'backgroundColor', 'color', 'gridTemplateColumns', 'padding']);
      report.push([`M ${url.split('/merchant/')[1]}`, s, r]);
    }
  }

  // 主题：昼 / 夜
  for (const mode of ['light', 'dark']) {
    await p.evaluate(([k, m]) => localStorage.setItem(k, m), [THEME_KEY, mode]);
    await p.goto('https://lenscabin.com/merchant/orders', { waitUntil: 'networkidle' });
    const t = await p.evaluate(() => ({
      theme: document.documentElement.getAttribute('data-theme'),
      body: getComputedStyle(document.body).backgroundColor,
      panel: document.querySelector('.pv2-panel') ? getComputedStyle(document.querySelector('.pv2-panel')).backgroundColor : null,
      head: document.querySelector('.pv2-panel-hd') ? getComputedStyle(document.querySelector('.pv2-panel-hd')).borderBottomColor : null,
    }));
    report.push([`M theme=${mode}`, 'html/body/panel', t]);
  }

  // ---------- SaaS 后台 ----------
  const p2 = await ctx.newPage();
  p2.on('console', (m) => { if (m.type() === 'error') errs.push('SaaS: ' + m.text().slice(0, 120)); });
  await p2.goto('https://saas.lenscabin.com/admin/login', { waitUntil: 'domcontentloaded' });
  await p2.fill('input[name="username"]', 'saas_admin');
  await p2.fill('input[name="password"]', 'admin123');
  await p2.keyboard.press('Enter');
  await p2.waitForLoadState('networkidle');

  for (const [url, sels] of [
    ['https://saas.lenscabin.com/admin/quota/recharge', ['.pv2-form', '.pv2-formfoot']],
    ['https://saas.lenscabin.com/admin/store/members/create', ['.pv2-form', '.pv2-formfoot']],
    ['https://saas.lenscabin.com/admin/users', ['.pv2', '.pv2-panel', '.pv2-panel-hd']],
  ]) {
    await p2.goto(url, { waitUntil: 'networkidle' });
    for (const s of sels) {
      const r = await probe(p2, s, ['display', 'maxWidth', 'backgroundColor', 'color', 'gridTemplateColumns', 'padding']);
      report.push([`A ${url.split('/admin/')[1]}`, s, r]);
    }
  }

  for (const mode of ['light', 'dark']) {
    await p2.evaluate(([k, m]) => localStorage.setItem(k, m), [THEME_KEY, mode]);
    await p2.goto('https://saas.lenscabin.com/admin/users', { waitUntil: 'networkidle' });
    const t = await p2.evaluate(() => ({
      theme: document.documentElement.getAttribute('data-theme'),
      body: getComputedStyle(document.body).backgroundColor,
      panel: document.querySelector('.pv2-panel') ? getComputedStyle(document.querySelector('.pv2-panel')).backgroundColor : null,
    }));
    report.push([`A theme=${mode}`, 'html/body/panel', t]);
  }

  console.log('=== computedStyle 验收 ===');
  for (const [where, sel, r] of report) {
    console.log(`${where.padEnd(28)} ${sel.padEnd(16)} ${r ? JSON.stringify(r) : '!! 元素不存在'}`);
  }
  console.log('=== console 错误 ===');
  console.log(errs.length ? errs.join('\n') : '无');
  await b.close();
}

run().catch((e) => { console.error('FATAL', e.message); process.exit(1); });
