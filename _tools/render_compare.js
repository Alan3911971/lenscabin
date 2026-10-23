// 渲染对比：旧版(5f4ef0d~1) vs 新版(工作区)，逐页截图
const fs = require('fs');
const path = require('path');
const cp = require('child_process');
const { buildHtml } = require('./wxml2html');

const ROOT = path.resolve(__dirname, '..');
const MP = path.join(ROOT, 'lenscabin-miniapp');
const OUT = path.join(__dirname, 'out');
const BASE = '5f4ef0d~1';
if (!fs.existsSync(OUT)) fs.mkdirSync(OUT, { recursive: true });

function gitShow(rel) {
  try {
    return cp.execSync(`git show ${BASE}:lenscabin-miniapp/${rel}`, { cwd: ROOT, maxBuffer: 1 << 26, encoding: 'utf8' });
  } catch (e) { return null; }
}

const P = (name) => ({
  id: 'p' + Math.random().toString(36).slice(2, 7), brand: 'LensCabin', name, price: '428',
  originalPrice: '598', mainImage: '', tag: '推荐', colors: ['#1a1a1a', '#b8956a'], count: 246,
  image: '', desc: '经典款式，轻钛镜架', stock: 12
});

const MOCK = {
  'pages/index/index': {
    noticeText: '🎉 新用户首单 8 折，限时至 10 月 31 日',
    aiTryon: true, showRecommend: true, showNew: true, showHot: true,
    brands: ['Ray-Ban', 'MYKITA', 'Lindberg', 'Oakley', 'Essilor', 'Zeiss', '暴龙'],
    categories: [
      { id: 1, name: '光学镜架', count: 246 }, { id: 2, name: '太阳镜', count: 183 },
      { id: 3, name: '蓝光防护', count: 97 }, { id: 4, name: '儿童眼镜', count: 64 }
    ],
    recommendProducts: [P('飞行员款墨镜'), P('近视成镜配镜套餐A')],
    newProducts: [P('超轻钛架'), P('圆框复古')],
    hotProducts: [P('商务半框'), P('渐变色太阳镜')],
    features: [
      { icon: '🎯', title: 'AI 智能选镜', desc: '一张自拍即可匹配镜框' },
      { icon: '🚚', title: '48h 极速发货', desc: '正品保障，全国包邮' },
      { icon: '🔄', title: '30 天无忧退换', desc: '不影响二次销售可退' },
      { icon: '👓', title: '专业验光', desc: '线下门店一对一服务' }
    ],
    reviews: [
      { name: '王**', initial: 'W', text: '镜框很轻，戴着舒服，AI 试戴很准。', product: '飞行员款墨镜' },
      { name: '李**', initial: 'L', text: '发货很快，包装完好。', product: '超轻钛架' },
      { name: '张**', initial: 'Z', text: '客服耐心，复购第二次了。', product: '圆框复古' }
    ]
  },
  'pages/products/products': {
    searchValue: '', aiTryon: true, loading: false, activeCat: null, activeTab: 'all',
    showHot: true, showNew: true, showRecommend: true,
    categories: [{ id: 1, name: '光学镜架' }, { id: 2, name: '太阳镜' }, { id: 3, name: '蓝光防护' }],
    filtered: [P('飞行员款墨镜'), P('近视成镜配镜套餐A'), P('超轻钛架'), P('圆框复古')]
  },
  'pages/cart/cart': {
    items: [
      { id: 1, name: '飞行员款墨镜', price: '428', quantity: 1, mainImage: '', color: '金色', selected: true },
      { id: 2, name: '近视成镜配镜套餐A', price: '599', quantity: 2, mainImage: '', color: '银色', selected: true }
    ],
    allSelected: true, selectedCount: 2, total: '1626.00', recommendProducts: []
  },
  'pages/user/user': {
    userInfo: { nickname: 'LensCabin会员', avatar: '', memberLevel: '知遇会员', points: 580, balance: '0.00', couponCount: 3 },
    isLogin: true, showMemberCode: false, memberCode: 'LC0001',
    orderCounts: { unpaid: 1, unshipped: 2, unshipped_received: 0, completed: 5, refund: 0 },
    menus: [{ icon: '📍', title: '收货地址' }, { icon: '💬', title: '联系客服' }]
  },
  'pages/tryon/tryon': {
    photoUrl: null, photoBase64: null, analyzing: false, faceResult: null,
    frames: [], recommendationCount: 0, selectedFrame: null, submitted: {},
    submitting: false, resultImage: null, quota: null,
    showAILoading: false, directTryon: false, productId: null, productInfo: null,
    viewMode: 'face', selectedFrameProduct: null, currentStep: 1,
    tryonParams: { gender: '', age: 'adult', glassesType: 'myopia' },
    paramsConfirmed: false,
    genderOptions: [{ value: 'male', label: '男' }, { value: 'female', label: '女' }],
    ageOptions: [{ value: 'children', label: '儿童' }, { value: 'adult', label: '成人' }, { value: 'elder', label: '老人' }],
    typeOptions: [{ value: 'myopia', label: '近视镜' }, { value: 'sunglasses', label: '太阳镜' }, { value: 'swimming', label: '泳镜' }, { value: 'children', label: '儿童镜' }],
    showCamera: false, countdown: 0, isCounting: false,
    tryonScore: null, faceMatchScore: 0, styleMatchScore: 0, comfortScore: 0
  }
};

function ensureDir(p) { fs.mkdirSync(path.dirname(p), { recursive: true }); }

async function main() {
  const pages = Object.keys(MOCK);
  const { chromium } = require('playwright');
  let browser;
  try { browser = await chromium.launch(); }
  catch (e) { browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const ctx = await browser.newContext({ viewport: { width: 375, height: 812 }, deviceScaleFactor: 2 });
  const page = await ctx.newPage();

  const results = [];
  for (const p of pages) {
    const rel = p + '.wxml', relS = p + '.wxss';
    const newWxml = fs.readFileSync(path.join(MP, rel), 'utf8');
    const newWxss = fs.readFileSync(path.join(MP, relS), 'utf8');
    const oldWxml = gitShow(rel) || newWxml;
    const oldWxss = gitShow(relS) || newWxss;
    const appWxss = fs.readFileSync(path.join(MP, 'app.wxss'), 'utf8');

    const data = MOCK[p];
    for (const [ver, wxml, wxss] of [['old', oldWxml, oldWxss], ['new', newWxml, newWxss]]) {
      const html = buildHtml({ wxml, wxssList: [appWxss, wxss], data });
      const f = path.join(OUT, `${p.replace(/\//g, '_')}-${ver}.html`);
      ensureDir(f); fs.writeFileSync(f, html, 'utf8');
      await page.goto('file:///' + f.replace(/\\/g, '/'));
      await page.waitForTimeout(200);
      const png = path.join(OUT, `${p.replace(/\//g, '_')}-${ver}.png`);
      await page.screenshot({ path: png, fullPage: false });
      console.log('shot', path.basename(png));
    }
    // 样式差异统计
    const num = (s) => s.replace(/(-?\d*\.?\d+)rpx/g, (_, n) => `${(parseFloat(n) / 2).toFixed(3)}px`);
    const rules = (css) => {
      const m = {}; const src = css.replace(/\/\*[\s\S]*?\*\//g, '');
      const re = /([^{}]+)\{([^}]*)\}/g; let x;
      while ((x = re.exec(src))) {
        const sel = x[1].trim(); if (!sel || sel.startsWith('@')) continue;
        const decl = {};
        x[2].split(';').forEach(d => { const i = d.indexOf(':'); if (i > 0) decl[d.slice(0, i).trim()] = num(d.slice(i + 1).trim()); });
        m[sel] = decl;
      }
      return m;
    };
    const o = rules(oldWxss), n = rules(newWxss);
    let changed = 0, added = 0, removed = 0;
    const detail = [];
    for (const sel of new Set([...Object.keys(o), ...Object.keys(n)])) {
      if (!o[sel]) { added++; continue; }
      if (!n[sel]) { removed++; continue; }
      const props = new Set([...Object.keys(o[sel]), ...Object.keys(n[sel])]);
      for (const pr of props) {
        if ((o[sel][pr] || '') !== (n[sel][pr] || '')) {
          changed++;
          detail.push({ sel, prop: pr, old: o[sel][pr] || '—', ne: n[sel][pr] || '—' });
        }
      }
    }
    results.push({ page: p, changed, added, removed, detail });
    console.log(`${p}: 属性变更 ${changed} 处，新增规则 ${added}，删除规则 ${removed}`);
  }
  await browser.close();
  fs.writeFileSync(path.join(OUT, 'style-diff.json'), JSON.stringify(results, null, 2));
}

main().catch(e => { console.error(e); process.exit(1); });
