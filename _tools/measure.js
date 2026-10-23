// 在渲染出的页面上实测关键元素的计算样式（旧 vs 新）
const path = require('path');
const { chromium } = require('playwright');

const OUT = path.join(__dirname, 'out');

const TARGETS = {
  'pages_index_index': {
    '页面宽度(body)': 'body',
    'hero 高度': '.hero-swiper',
    'hero 圆角': '.hero-swiper',
    'hero 标题字号': '.hero-title',
    '分区标题字号': '.section-title',
    '商品卡圆角': '.product-card',
    '商品卡阴影': '.product-card',
    '商品卡边框': '.product-card',
    '商品图容器高度': '.product-image',
    '商品网格列宽': '.products-grid',
    '试戴按钮高度': '.action-btn.tryon',
    '知遇卡圆角': '.nd-banner'
  },
  'pages_user_user': {
    '页面宽度(body)': 'body',
    '头像尺寸': '.avatar-btn, .avatar-ph, .user-avatar',
    '会员卡圆角': '.zhiyu-card, .member-card, .ucard',
    '订单图标区': '.order-nav, .order-grid, .onav',
    '菜单行高': '.menu-item, .cell, .mrow'
  },
  'pages_products_products': {
    '页面宽度(body)': 'body',
    '筛选栏': '.filter-bar, .tabs2, .sortbar',
    '商品卡圆角': '.product-card',
    '网格': '.products-grid, .plist'
  },
  'pages_cart_cart': {
    '页面宽度(body)': 'body',
    '商品卡圆角': '.cart-item, .citem',
    '结算栏': '.checkout-bar, .bottom-bar, .settle'
  }
};

const PROPS = ['width', 'height', 'borderRadius', 'boxShadow', 'borderWidth', 'fontSize', 'fontWeight', 'gridTemplateColumns', 'backgroundColor'];

(async () => {
  const { chromium } = require('playwright');
  let browser;
  try { browser = await chromium.launch(); }
  catch (e) { browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const ctx = await browser.newContext({ viewport: { width: 375, height: 812 } });
  const page = await ctx.newPage();

  const rows = [];
  for (const [key, targets] of Object.entries(TARGETS)) {
    const res = {};
    for (const ver of ['old', 'new']) {
      const f = path.join(OUT, `${key}-${ver}.html`);
      await page.goto('file:///' + f.replace(/\\/g, '/'));
      await page.waitForTimeout(120);
      res[ver] = await page.evaluate(({ targets, PROPS }) => {
        const out = {};
        out['__body_scrollWidth'] = document.body.scrollWidth;
        for (const [label, sel] of Object.entries(targets)) {
          const el = document.querySelector(sel);
          if (!el) { out[label] = null; continue; }
          const cs = getComputedStyle(el);
          const o = { sel };
          for (const p of PROPS) o[p] = cs[p];
          o.rect = { w: Math.round(el.getBoundingClientRect().width), h: Math.round(el.getBoundingClientRect().height) };
          out[label] = o;
        }
        return out;
      }, { targets, PROPS });
    }
    rows.push([key, res]);
  }
  await browser.close();

  // 输出可读报告
  let md = '';
  for (const [key, res] of rows) {
    md += `\n## ${key}\n`;
    md += `body 实际内容宽度：旧 ${res.old.__body_scrollWidth} / 新 ${res.new.__body_scrollWidth}\n\n`;
    md += '| 元素 | 属性 | 旧 | 新 |\n|---|---|---|---|\n';
    for (const label of Object.keys(res.new)) {
      if (label.startsWith('__')) continue;
      const a = res.old[label], b = res.new[label];
      if (!a || !b) { md += `| ${label} | (未找到) | ${a ? '有' : '—'} | ${b ? '有' : '—'} |\n`; continue; }
      for (const p of ['rect', ...PROPS]) {
        const va = p === 'rect' ? `${a.rect.w}×${a.rect.h}` : a[p];
        const vb = p === 'rect' ? `${b.rect.w}×${b.rect.h}` : b[p];
        if (va === vb) continue;
        md += `| ${label} | ${p === 'rect' ? '尺寸' : p} | ${va} | ${vb} |\n`;
      }
    }
  }
  require('fs').writeFileSync(path.join(OUT, 'measure.md'), md, 'utf8');
  console.log(md);
})().catch(e => { console.error(e); process.exit(1); });
