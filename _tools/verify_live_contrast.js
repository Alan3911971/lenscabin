const { chromium } = require('playwright');

function lum(rgb) {
  const ch = (c) => { c /= 255; return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4); };
  const [r, g, b] = rgb.map(ch);
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}
function ratio(a, b) {
  const la = lum(a), lb = lum(b);
  const hi = Math.max(la, lb), lo = Math.min(la, lb);
  return (hi + 0.05) / (lo + 0.05);
}
function parseColor(s) {
  const m = String(s).match(/rgba?\(([\d.]+),\s*([\d.]+),\s*([\d.]+)/);
  return m ? [Number(m[1]), Number(m[2]), Number(m[3])] : null;
}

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
  await p.waitForTimeout(1200);

  const rows = [];
  for (const t of ['light', 'dark']) {
    await p.evaluate((th) => window.LCTheme ? window.LCTheme.set(th) : document.documentElement.setAttribute('data-theme', th), t);
    await p.waitForTimeout(700);
    const got = await p.evaluate(() => {
      const g = (sel, prop) => { const el = document.querySelector(sel); return el ? getComputedStyle(el)[prop] : null; };
      const th = document.querySelector('thead th');
      const thBg = (() => {
        // 表头背景可能挂在 th 或 tr 上，向上找第一个非透明
        let el = th;
        while (el) {
          const c = getComputedStyle(el).backgroundColor;
          if (c && c !== 'rgba(0, 0, 0, 0)') return c;
          el = el.parentElement;
        }
        return null;
      })();
      return {
        theme: document.documentElement.getAttribute('data-theme'),
        headFg: g('thead th', 'color'), headBg: thBg,
        btnFg: g('.btn-primary', 'color'), btnBg: g('.btn-primary', 'backgroundColor'),
        cellFg: g('tbody td', 'color'), bodyBg: getComputedStyle(document.body).backgroundColor,
        cardBg: (() => { const el = document.querySelector('.card'); return el ? getComputedStyle(el).backgroundColor : null; })(),
      };
    });
    rows.push(got);
  }
  await b.close();

  console.log('=== 线上实测对比度（渲染后取值，非读 CSS 源） ===');
  let fails = 0;
  for (const r of rows) {
    const checks = [
      ['表头文字/表头底', r.headFg, r.headBg, 4.5],
      ['主按钮字/按钮底', r.btnFg, r.btnBg, 4.5],
      ['单元格字/卡片底', r.cellFg, r.cardBg, 4.5],
    ];
    console.log(`\n[${r.theme}]  body=${r.bodyBg}  card=${r.cardBg}`);
    for (const [name, fg, bg, need] of checks) {
      const a = parseColor(fg), c = parseColor(bg);
      if (!a || !c) { console.log(`  ${name}: 取不到颜色 (fg=${fg} bg=${bg})`); fails++; continue; }
      const v = ratio(a, c);
      const ok = v >= need;
      if (!ok) fails++;
      console.log(`  ${name.padEnd(16)} ${fg} on ${bg} = ${v.toFixed(2)}:1 (需 ${need}) ${ok ? 'OK' : 'FAIL'}`);
    }
  }
  console.log(`\n结论：${fails === 0 ? '全部达标' : fails + ' 项不达标'}`);
  process.exit(fails === 0 ? 0 : 1);
})();
