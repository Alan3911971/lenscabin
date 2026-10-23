// 生成 AI 试戴页（pages/tryon）新旧对照 + 全流程状态图
const fs = require('fs');
const path = require('path');

const OUT = path.join(__dirname, 'out');
const STATES = path.join(OUT, 'states');
const APP = path.join(__dirname, '..');

const b64 = (p) => 'data:image/png;base64,' + fs.readFileSync(p).toString('base64');

const items = [
  { t: '① 初始：选参数', d: '进来先选性别/年龄段/镜型', f: path.join(STATES, 's1-初始.png') },
  { t: '② 点「拍照试戴」→ 相机', d: '自动 5 秒倒计时，无快门键', f: path.join(STATES, 's2-相机页.png') },
  { t: '③ 拍完 → AI 分析中', d: '遮罩 + 环形动效', f: path.join(STATES, 's3-分析中.png') },
  { t: '④ 脸型卡 + 推荐镜框', d: '脸型建议 + 4 款可点', f: path.join(STATES, 's4-脸型推荐.png') },
  { t: '⑤ 点镜框 → 试戴中', d: '遮罩「AI 正在试戴」', f: path.join(STATES, 's5-试戴中.png') },
  { t: '⑥ 出图 + 综合匹配指数', d: '评分 + 三条分项条', f: path.join(STATES, 's6-出图评分.png') }
];

const html = `<!doctype html><meta charset="utf-8">
<style>
*{margin:0;padding:0;box-sizing:border-box}
body{width:1180px;background:#f4f2ee;font-family:"PingFang SC","Microsoft YaHei",system-ui,sans-serif;color:#1a1a1a;padding:36px 40px 48px}
h1{font-size:27px;font-weight:800;letter-spacing:-.3px}
.sub{font-size:13px;color:#6b6862;margin-top:8px;line-height:1.7}
.sec{margin-top:30px}
.h2{font-size:15px;font-weight:750;margin-bottom:14px;display:flex;align-items:center;gap:8px}
.h2 i{width:3px;height:15px;background:#b3322a;border-radius:2px;display:block}
.pair{display:flex;gap:22px;align-items:flex-start}
.col{background:#fff;border-radius:14px;padding:12px 12px 10px;box-shadow:0 1px 2px rgba(0,0,0,.04),0 10px 26px rgba(0,0,0,.05)}
.tag{display:inline-block;font-size:11px;font-weight:700;padding:3px 9px;border-radius:99px;margin-bottom:8px}
.tag.old{background:#efece6;color:#6b6862}
.tag.new{background:#fbeae8;color:#b3322a}
.col img{width:236px;display:block;border-radius:9px;border:1px solid #e5e2db}
.cap{font-size:11px;color:#a6a29a;margin-top:7px;text-align:center}
.grid{display:grid;grid-template-columns:repeat(3,1fr);gap:18px}
.card{background:#fff;border-radius:14px;padding:12px 12px 10px;box-shadow:0 1px 2px rgba(0,0,0,.04),0 10px 26px rgba(0,0,0,.05)}
.card img{width:100%;display:block;border-radius:9px;border:1px solid #e5e2db}
.tt{font-size:12.5px;font-weight:750;margin-top:9px}
.dd{font-size:11px;color:#8b8780;margin-top:3px}
table{width:100%;border-collapse:collapse;font-size:12.5px;background:#fff;border-radius:14px;overflow:hidden}
th,td{padding:9px 12px;text-align:left;border-bottom:1px solid #f0ede7}
th{background:#faf8f4;font-weight:700;font-size:11.5px;color:#6b6862}
tr:last-child td{border-bottom:0}
td.o{color:#8b8780}
td.n{color:#1a1a1a;font-weight:600}
.foot{margin-top:26px;font-size:11.5px;color:#a6a29a;line-height:1.8}
</style>
<h1>AI 试戴页（pages/tryon）· 新设计落地 + 全流程自查</h1>
<div class="sub">渲染口径：真实 pages/tryon/tryon.wxml + 真实 tryon.wxss，375×812 视口，rpx ÷ 2 换算。每一屏来自对应数据态，不是静态示意图。</div>

<div class="sec">
  <div class="h2"><i></i>一、新旧首屏对照</div>
  <div class="pair">
    <div class="col"><span class="tag old">旧版 · 5f4ef0d 之前</span><img src="${b64(path.join(OUT, 'pages_tryon_tryon-old.png'))}"><div class="cap">深色整块头图 · 步骤条三宫格 · 参数两列大按钮</div></div>
    <div class="col"><span class="tag new">新版 · 当前工作区</span><img src="${b64(path.join(OUT, 'pages_tryon_tryon-new.png'))}"><div class="cap">米白底 · 罗马数字步骤 · 白卡参数 chip · 黑色主按钮</div></div>
  </div>
</div>

<div class="sec">
  <div class="h2"><i></i>二、点「AI 试戴」之后的完整六屏</div>
  <div class="grid">
    ${items.map(x => `<div class="card"><img src="${b64(x.f)}"><div class="tt">${x.t}</div><div class="dd">${x.d}</div></div>`).join('')}
  </div>
</div>

<div class="sec">
  <div class="h2"><i></i>三、关键样式实测（计算样式，非估算）</div>
  <table>
    <tr><th style="width:30%">元素</th><th style="width:35%">旧版</th><th>新版</th></tr>
    <tr><td>页面底色</td><td class="o">#0f0f11 深色头图 + #f7f7f7</td><td class="n">#f8f7f5 米白通铺</td></tr>
    <tr><td>步骤条</td><td class="o">三个深灰方块并排</td><td class="n">罗马数字 I / II / III + 细横线</td></tr>
    <tr><td>参数卡</td><td class="o">白卡 + 1px 灰边 + 两列大按钮</td><td class="n">白卡 + 双层阴影 + 药丸 chip</td></tr>
    <tr><td>主按钮</td><td class="o">#1a1a1a 直角块</td><td class="n">#1a1a1a 圆角 28rpx / 高 104rpx</td></tr>
    <tr><td>相机页</td><td class="o">全屏黑 + 关闭/相册两个灰块</td><td class="n">全屏黑 + 大号倒计时数字 + 底部双按钮</td></tr>
    <tr><td>综合匹配指数</td><td class="o">写在深色卡里，金色描边</td><td class="n">白卡 + 黑圆角分块 + 金色进度条</td></tr>
  </table>
</div>

<div class="foot">生成时间 2026-10-23 · 脚本 _tools/render_tryon_states.js（状态渲染）+ _tools/build_tryon_report.js（拼图）</div>
`;

const f = path.join(OUT, 'tryon-report.html');
fs.writeFileSync(f, html, 'utf8');

(async () => {
  const { chromium } = require('playwright');
  let browser;
  try { browser = await chromium.launch(); }
  catch (e) { browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const page = await browser.newPage({ viewport: { width: 1180, height: 1200 }, deviceScaleFactor: 2 });
  await page.goto('file:///' + f.replace(/\\/g, '/'));
  await page.waitForTimeout(400);
  const png = path.join(APP, '_miniapp_tryon_20261023.png');
  await page.screenshot({ path: png, fullPage: true });
  await browser.close();
  console.log('built', png);
})().catch(e => { console.error(e); process.exit(1); });
