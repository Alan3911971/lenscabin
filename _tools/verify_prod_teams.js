/* 生产真登录验收：团队合并结果 + 全站 GEO 导航入口 + 昼/夜对比度 */
const { chromium } = require('playwright');
const auditFn = require('./_audit_js.js');

const BASE = 'https://lenscabin.com';
const PAGES = [
  ['pipeline', '/merchant/ai/pipeline'],
  ['monitor', '/merchant/ai/monitor'],
  ['member', '/merchant/ai/member'],
  ['automation', '/merchant/ai/automation'],
  ['config', '/merchant/ai/config'],
  ['distribute', '/merchant/ai/distribute'],
  ['launch', '/merchant/ai/launch'],
  ['workbench', '/merchant/ai/workbench'],
  ['geo-home', '/merchant/ai/geo'],
];

(async () => {
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 1200 } });
  const page = await ctx.newPage();
  const errs = [];

  // 登录
  await page.goto(BASE + '/merchant/login', { waitUntil: 'domcontentloaded' });
  await page.fill('input[name="username"], #username', 'admin').catch(() => {});
  await page.fill('input[name="password"], #password', 'admin123').catch(() => {});
  const logged = await page.evaluate(async () => {
    const fd = new FormData();
    const u = document.querySelector('input[name="username"]') || document.querySelector('#username');
    const p = document.querySelector('input[name="password"]') || document.querySelector('#password');
    if (!u || !p) return 'no-form';
    u.value = 'admin'; p.value = 'admin123';
    const r = await fetch('/merchant/login', { method: 'POST', body: new URLSearchParams({ username: 'admin', password: 'admin123' }), redirect: 'follow' });
    return r.status + ' ' + r.url;
  });
  console.log('login:', logged);

  console.log('\n===== 各页面 GEO 导航入口 =====');
  for (const [name, url] of PAGES) {
    const resp = await page.goto(BASE + url, { waitUntil: 'domcontentloaded' });
    await page.waitForTimeout(500);
    if (name === 'geo-home') { console.log(`  ${name.padEnd(12)} HTTP ${resp.status()}  (GEO 落地页本身)`); continue; }
    const r = await page.evaluate(() => {
      const nodes = [...document.querySelectorAll('[href*="/merchant/ai/geo"], [onclick*="/merchant/ai/geo"]')];
      return nodes.map(n => ({
        tag: n.tagName.toLowerCase(),
        text: (n.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 12),
        color: getComputedStyle(n).color,
      }));
    });
    console.log(`  ${name.padEnd(12)} HTTP ${resp.status()}  GEO入口=${r.length}  ${r.length ? JSON.stringify(r[0]) : '❌ 缺失'}`);
  }

  // 详细检查 pipeline 组织架构
  console.log('\n===== pipeline 组织架构 =====');
  await page.goto(BASE + '/merchant/ai/pipeline', { waitUntil: 'domcontentloaded' });
  await page.waitForTimeout(800);
  const info = await page.evaluate(() => ({
    cards: [...document.querySelectorAll('.team-card')].map(c => (c.querySelector('.team-name') || {}).textContent),
    leaderBorder: getComputedStyle(document.querySelector('.leader-node')).borderColor,
    purple: (document.body.innerHTML.match(/#7c3aed/g) || []).length,
    teamWord: (document.querySelector('#tab-workbench').innerText.match(/团队/g) || []).length,
  }));
  console.log('  卡片数:', info.cards.length);
  console.log('  名单:', JSON.stringify(info.cards, null, 0));
  console.log('  「团队」字样:', info.teamWord, '| 紫色残留:', info.purple, '| 总指挥边框:', info.leaderBorder);

  // 昼/夜对比度
  for (const theme of ['light', 'dark']) {
    await page.evaluate(t => document.documentElement.setAttribute('data-theme', t), theme);
    await page.waitForTimeout(400);
    const res = await page.evaluate(auditFn);
    const failing = (res.items || []).filter(x => x && x.c < 3.0);
    console.log(`  theme=${theme}: 审计文本节点 ${(res.items || []).length}，低对比 ${failing.length} 项` +
      (failing.length ? '\n     ' + JSON.stringify(failing.slice(0, 6)) : ''));
  }

  await browser.close();
})();
