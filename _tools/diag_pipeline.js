const { chromium } = require('playwright');
const path = require('path');

(async () => {
  const url = 'file:///' + path.resolve('D:/workspace-java/lenscabin-platform/_tools/_pv_pipeline.html');
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } });
  await page.goto(url, { waitUntil: 'domcontentloaded' });
  await page.waitForTimeout(400);

  const info = await page.evaluate(() => {
    const cs = el => el ? getComputedStyle(el) : null;
    const box = el => { if (!el) return null; const r = el.getBoundingClientRect(); return { x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height) }; };
    const pick = (sel, props) => {
      const el = document.querySelector(sel);
      if (!el) return `${sel}: MISSING`;
      const s = cs(el);
      const out = {};
      props.forEach(p => out[p] = s[p]);
      return { sel, box: box(el), ...out };
    };
    const rootS = cs(document.documentElement);
    const vars = {};
    ['--surface','--surface-2','--text','--text-2','--text-3','--border','--bg','--accent','--accent-text']
      .forEach(v => vars[v] = rootS.getPropertyValue(v).trim() || '(UNDEFINED)');
    return {
      vars,
      docScrollW: document.documentElement.scrollWidth,
      docScrollH: document.documentElement.scrollHeight,
      items: [
        pick('.org', ['display']),
        pick('.leader-node', ['backgroundColor','backgroundImage','borderWidth','borderColor','borderRadius','padding','boxShadow']),
        pick('.leader-node .name', ['color','fontSize','fontWeight']),
        pick('.org-trunk', ['backgroundColor','width','height']),
        pick('.org-split-line', ['backgroundColor','width','height']),
        pick('.org-branch-trunk', ['backgroundColor','width','height']),
        pick('.org-group-wrap', ['display','gap','justifyContent']),
        pick('.team-grid', ['display','gridTemplateColumns','gap']),
        pick('.team-card', ['backgroundColor','borderWidth','borderColor','borderRadius','padding']),
        pick('.team-name', ['color','fontSize','fontWeight']),
        pick('.org-group-tag', ['backgroundColor','borderColor','color']),
      ],
      groupBoxes: [...document.querySelectorAll('.org-group')].map(box),
      cardBoxes: [...document.querySelectorAll('.team-card')].slice(0, 6).map(box),
    };
  });

  console.log(JSON.stringify(info, null, 2));
  await browser.close();
})();
