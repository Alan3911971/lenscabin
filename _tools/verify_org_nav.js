const { chromium } = require('playwright');
const path = require('path');

(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 1440, height: 1300 } });
  const errs = [];
  page.on('pageerror', e => errs.push('PAGEERROR: ' + e.message));
  page.on('console', m => { if (m.type() === 'error' && !/ERR_FAILED|CORS|Failed to load resource/.test(m.text())) errs.push('CONSOLE: ' + m.text()); });

  await page.goto('file:///' + path.resolve('D:/workspace-java/lenscabin-platform/_tools/_pv_pipeline.html'),
                  { waitUntil: 'domcontentloaded' });
  await page.waitForTimeout(600);

  const data = await page.evaluate(() => {
    const groups = [...document.querySelectorAll('.org-group')].map(g => ({
      tag: g.querySelector('.org-group-tag')?.textContent.trim(),
      teams: [...g.querySelectorAll('.team-card')].map(c => ({
        name: c.querySelector('.team-name')?.textContent.trim(),
        desc: c.querySelector('.team-desc')?.textContent.trim(),
        foot: c.querySelector('.team-foot')?.textContent.trim().slice(0, 40),
      }))
    }));
    const org = document.querySelector('.org');
    const box = org ? org.getBoundingClientRect() : null;
    // 竖排导航里的 GEO 项
    const navGeo = [...document.querySelectorAll('div[onclick*="/merchant/ai/geo"]')].map(e => ({
      text: e.textContent.trim(), hasJump: !!e.getAttribute('onclick')
    }));
    const leaderBorder = (() => {
      const el = document.querySelector('.leader-node');
      return el ? getComputedStyle(el).borderColor : null;
    })();
    const connector = (() => {
      const el = document.querySelector('.org-trunk');
      return el ? getComputedStyle(el).backgroundColor : null;
    })();
    return {
      groups,
      orgBox: box ? { w: Math.round(box.width), h: Math.round(box.height) } : null,
      navGeo, leaderBorder, connector,
      totalCards: document.querySelectorAll('.team-card').length,
      teamWordLeft: (document.body.innerText.match(/团队/g) || []).length,
    };
  });

  console.log('组织架构尺寸:', JSON.stringify(data.orgBox));
  console.log('总卡片数:', data.totalCards);
  console.log('总指挥边框:', data.leaderBorder, '| 连接线:', data.connector);
  console.log('GEO 导航项:', JSON.stringify(data.navGeo));
  console.log('正文「团队」出现次数:', data.teamWordLeft);
  for (const g of data.groups) {
    console.log('\n### ' + g.tag);
    g.teams.forEach(t => console.log('   - ' + t.name + '  |  ' + t.desc + '  |  ' + t.foot));
  }
  console.log('\n控制台错误:', errs.length ? errs.slice(0, 8) : '无');
  await browser.close();
})();
