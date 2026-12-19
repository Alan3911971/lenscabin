const { chromium } = require('playwright');
const path = require('path');
const ROOT = 'D:/workspace-java/lenscabin-platform';

const TARGETS = [
  { file: '_preview_admin_dark.html', out: 'preview_merchant', w: 1700 },
  { file: '_preview_saas_dark.html',  out: 'preview_saas',     w: 1560 },
];

(async () => {
  let b;
  try { b = await chromium.launch(); }
  catch (e) { b = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }

  for (const t of TARGETS) {
    for (const theme of ['light', 'dark']) {
      const p = await b.newPage({ viewport: { width: t.w, height: 900 }, deviceScaleFactor: 2 });
      await p.addInitScript((th) => {
        try { localStorage.setItem('lc.admin.theme', th); } catch (e) {}
        document.addEventListener('DOMContentLoaded', () => {
          document.documentElement.setAttribute('data-theme', th);
        });
      }, theme);
      await p.goto('file://' + ROOT + '/' + t.file);
      await p.evaluate((th) => document.documentElement.setAttribute('data-theme', th), theme);
      await p.waitForTimeout(700);
      // 让整页展开（原布局是固定高度 + 内部滚动）
      await p.addStyleTag({ content: 'html,body{height:auto!important;overflow-x:hidden!important}' +
        '.admin-wrapper{height:auto!important;overflow:visible!important}' +
        '.admin-content,.admin-main,.content{overflow:visible!important}' +
        '.admin-sidebar{position:sticky!important;top:0;height:100vh;align-self:flex-start}' });
      await p.waitForTimeout(350);

      const info = await p.evaluate(() => {
        const cs = (sel) => {
          const el = document.querySelector(sel);
          return el ? getComputedStyle(el).backgroundColor : null;
        };
        return {
          attr: document.documentElement.getAttribute('data-theme'),
          body: getComputedStyle(document.body).backgroundColor,
          card: cs('.card, .stat-card, .kpi-card'),
          sidebar: cs('.admin-sidebar'),
          header: cs('.admin-header'),
          w: document.documentElement.scrollWidth,
          h: document.body.scrollHeight
        };
      });
      console.log(t.out, theme, JSON.stringify(info));
      await p.screenshot({ path: `${t.out}-${theme}.png`, fullPage: true });
      await p.close();
    }
  }
  await b.close();
  console.log('done');
})();
