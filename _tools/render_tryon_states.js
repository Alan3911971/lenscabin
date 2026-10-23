// 渲染 tryon 页各业务状态（新版），定位「点 AI 试戴后哪一屏是空的」
const fs = require('fs');
const path = require('path');
const { buildHtml } = require('./wxml2html');

const ROOT = path.resolve(__dirname, '..');
const MP = path.join(ROOT, 'lenscabin-miniapp');
const OUT = path.join(__dirname, 'out', 'states');
fs.mkdirSync(OUT, { recursive: true });

const base = {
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
};
const PHOTO = 'data:image/svg+xml;utf8,' + encodeURIComponent(
  `<svg xmlns="http://www.w3.org/2000/svg" width="300" height="400"><rect width="300" height="400" fill="#cfc7bb"/><circle cx="150" cy="170" r="70" fill="#e8e0d4"/><rect x="60" y="300" width="180" height="100" rx="40" fill="#b9b0a3"/></svg>`);

const frames = [
  { id: 11, name: '星际飞行员', shape: '方形', score: 92, price: '468', image: '' },
  { id: 12, name: '复古圆框', shape: '圆润', score: 88, price: '398', image: '' },
  { id: 13, name: '轻盈钛架', shape: '方形', score: 85, price: '528', image: '' },
  { id: 14, name: '猫眼小框', shape: '猫眼', score: 81, price: '436', image: '' }
];

const STATES = {
  's1-初始': { ...base },
  's2-相机页': { ...base, showCamera: true, countdown: 5, isCounting: true },
  's3-分析中': {
    ...base, photoUrl: PHOTO, currentStep: 2, analyzing: true,
    tryonParams: { gender: 'female', age: 'adult', glassesType: 'myopia' }, paramsConfirmed: true
  },
  's4-脸型推荐': {
    ...base, photoUrl: PHOTO, currentStep: 3, analyzing: false,
    tryonParams: { gender: 'female', age: 'adult', glassesType: 'myopia' }, paramsConfirmed: true,
    faceResult: {
      faceShape: 'oval', faceName: '鹅蛋', recommendTypeShort: '方形镜框',
      advice: '鹅蛋脸比例均衡，方形镜框能增加面部线条感，避免过圆或过大的镜框。',
      stars: '王嘉尔 / 倪妮 / 宋慧乔', hotData: '本周 1,286 人试戴了方形镜框',
      styleTip: '搭配金属细边更显清爽'
    },
    frames, recommendationCount: frames.length
  },
  's5-试戴中': {
    ...base, photoUrl: PHOTO, currentStep: 3, submitting: true, selectedFrame: 11,
    tryonParams: { gender: 'female', age: 'adult', glassesType: 'myopia' }, paramsConfirmed: true,
    faceResult: {
      faceShape: 'oval', faceName: '鹅蛋', recommendTypeShort: '方形镜框',
      advice: '鹅蛋脸比例均衡，方形镜框能增加面部线条感。',
      stars: '王嘉尔 / 倪妮', hotData: '本周 1,286 人试戴', styleTip: '金属细边更清爽'
    },
    frames, recommendationCount: frames.length
  },
  's6-出图评分': {
    ...base, photoUrl: PHOTO, currentStep: 3, resultImage: PHOTO, selectedFrame: 11,
    tryonParams: { gender: 'female', age: 'adult', glassesType: 'myopia' }, paramsConfirmed: true,
    faceResult: {
      faceShape: 'oval', faceName: '鹅蛋', recommendTypeShort: '方形镜框',
      advice: '鹅蛋脸比例均衡，方形镜框能增加面部线条感。',
      stars: '王嘉尔 / 倪妮', hotData: '本周 1,286 人试戴', styleTip: '金属细边更清爽'
    },
    frames, recommendationCount: frames.length,
    tryonScore: 89, faceMatchScore: 92, styleMatchScore: 87, comfortScore: 88
  },
  's7-全局加载': { ...base, showAILoading: true, photoUrl: PHOTO, currentStep: 3 }
};

async function main() {
  const wxml = fs.readFileSync(path.join(MP, 'pages/tryon/tryon.wxml'), 'utf8');
  const wxss = fs.readFileSync(path.join(MP, 'pages/tryon/tryon.wxss'), 'utf8');
  const appWxss = fs.readFileSync(path.join(MP, 'app.wxss'), 'utf8');
  const { chromium } = require('playwright');
  let browser;
  try { browser = await chromium.launch(); }
  catch (e) { browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const ctx = await browser.newContext({ viewport: { width: 375, height: 812 }, deviceScaleFactor: 2 });
  const page = await ctx.newPage();
  page.on('console', m => console.log('  [console]', m.type(), m.text()));

  for (const [name, data] of Object.entries(STATES)) {
    const html = buildHtml({ wxml, wxssList: [appWxss, wxss], data });
    const f = path.join(OUT, `${name}.html`);
    fs.writeFileSync(f, html, 'utf8');
    await page.goto('file:///' + f.replace(/\\/g, '/'));
    await page.waitForTimeout(200);
    await page.screenshot({ path: path.join(OUT, `${name}.png`) });
    // 量一下可视区里有多少可见元素
    const info = await page.evaluate(() => {
      const out = { scrollH: document.body.scrollHeight, visible: 0, big: [] };
      const vw = innerWidth, vh = innerHeight;
      document.querySelectorAll('div,span,img').forEach(el => {
        const r = el.getBoundingClientRect();
        if (r.width > 30 && r.height > 12 && r.top < vh && r.bottom > 0) {
          out.visible++;
          if (r.height > 60) out.big.push({ cls: (el.className || '').toString().slice(0, 40), w: Math.round(r.width), h: Math.round(r.height) });
        }
      });
      return out;
    });
    console.log(`${name}: 内容高 ${info.scrollH}px, 可见块 ${info.visible}, 大块 ${JSON.stringify(info.big.slice(0, 5))}`);
  }
  await browser.close();
}
main().catch(e => { console.error(e); process.exit(1); });
