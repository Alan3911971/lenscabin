// 生成新旧对照报告（HTML + 一张长图）
const fs = require('fs');
const path = require('path');
const OUT = path.join(__dirname, 'out');

const PAGES = [
  ['pages/index/index', '首页'],
  ['pages/user/user', '我的'],
  ['pages/products/products', '商品'],
  ['pages/cart/cart', '购物车']
];
const ALL = JSON.parse(fs.readFileSync(path.join(OUT, 'all-pages-diff.json'), 'utf8'));
const MEASURE = fs.readFileSync(path.join(OUT, 'measure.md'), 'utf8');

function pageRows() {
  return ALL.map(r => r.status
    ? `<tr><td>${r.page}</td><td colspan="4">新增页（本版新建）</td></tr>`
    : `<tr><td>${r.page}</td><td class="n">${r.changedProps}</td><td>${r.newRules}</td><td>${r.goneRules}</td><td>${r.wxmlLines}</td></tr>`
  ).join('');
}

const html = `<!DOCTYPE html><html lang="zh-CN"><head><meta charset="utf-8">
<title>小程序视觉重设计 · 落地对照</title>
<style>
  *{box-sizing:border-box}
  body{margin:0;padding:40px 32px 60px;background:#f4f2ee;color:#1a1a1a;
       font-family:-apple-system,"PingFang SC","Microsoft YaHei",sans-serif;}
  h1{font-size:28px;margin:0 0 6px;letter-spacing:.5px}
  .sub{color:#6b6862;font-size:14px;margin-bottom:28px}
  h2{font-size:19px;margin:36px 0 14px;padding-left:10px;border-left:4px solid #b3322a}
  .row{display:grid;grid-template-columns:1fr 1fr;gap:20px}
  .pair{display:flex;gap:10px}
  .col{background:#fff;border-radius:16px;padding:14px;box-shadow:0 2px 6px rgba(26,26,26,.05),0 12px 30px rgba(26,26,26,.06)}
  .cap{font-size:13px;font-weight:700;margin-bottom:10px;color:#6b6862;letter-spacing:.5px}
  .cap b{color:#1a1a1a}
  .shot{display:block;width:340px;border-radius:10px;border:1px solid #e5e2db}
  table{border-collapse:collapse;width:100%;background:#fff;border-radius:14px;overflow:hidden;
        box-shadow:0 2px 6px rgba(26,26,26,.05);font-size:13px}
  th,td{padding:9px 12px;text-align:left;border-bottom:1px solid #f0ede7}
  th{background:#faf9f7;font-weight:700;color:#57564f;font-size:12px;letter-spacing:.3px}
  td.n{font-weight:700;color:#b3322a}
  .kv{font-size:13.5px;line-height:2}
  .kv code{background:#faf9f7;padding:1px 6px;border-radius:5px;font-family:ui-monospace,Consolas,monospace;font-size:12.5px}
  .old{color:#8a877f}
  .new{color:#b3322a;font-weight:700}
  .note{background:#fff;border-left:4px solid #c9a35f;padding:14px 16px;border-radius:0 12px 12px 0;font-size:13.5px;line-height:1.9}
</style></head><body>
<h1>小程序视觉重设计 · 落地对照</h1>
<div class="sub">旧版 = 提交 5f4ef0d 之前 · 新版 = 当前工作区 · 渲染口径：真实 wxml + 真实 wxss，375×812，rpx÷2 换算</div>

<h2>一、四个主页面 · 左右对照</h2>
<div class="row">
${PAGES.map(([p, name]) => `
  <div class="col">
    <div class="cap"><b>${name}</b>　左：旧版　右：新版</div>
    <div class="pair">
      <div><div class="cap" style="margin:0 0 6px">旧</div>
        <img class="shot" style="width:238px" src="${p.replace(/\//g, '_')}-old.png"></div>
      <div><div class="cap" style="margin:0 0 6px">新</div>
        <img class="shot" style="width:238px" src="${p.replace(/\//g, '_')}-new.png"></div>
    </div>
  </div>`).join('')}
</div>

<h2>二、首页实测（浏览器计算样式，非估算）</h2>
<table>
<tr><th>元素</th><th>属性</th><th>旧版</th><th>新版</th></tr>
<tr><td>hero 轮播</td><td>尺寸 / 圆角</td><td class="old">375×280px，直角</td><td class="new">343×170px，16px 圆角、左右内缩 16px、底色 #ece9e3</td></tr>
<tr><td>hero 标题</td><td>字号 / 字重</td><td class="old">28px / 700</td><td class="new">17px / 650</td></tr>
<tr><td>分区标题</td><td>字号 / 字重</td><td class="old">20px / 600</td><td class="new">17px / 650</td></tr>
<tr><td>商品卡</td><td>圆角 / 边框 / 阴影</td><td class="old">8px / 1px 灰边框 / 无阴影</td><td class="new">14px / 无边框 / 双层阴影（0 1px 2px + 0 6px 18px）</td></tr>
<tr><td>商品图容器</td><td>高 / 底色</td><td class="old">225px / #f0ede8</td><td class="new">172.5px / 渐变 白→米</td></tr>
<tr><td>「AI 试戴」按钮</td><td>高 / 圆角 / 字号</td><td class="old">26px / 4px / 12px</td><td class="new">34px / 10px / 10.5px</td></tr>
<tr><td>知遇会员卡</td><td>高 / 圆角 / 底色</td><td class="old">147px / 10px / 深蓝紫渐变</td><td class="new">93px / 16px / 纯黑 #1a1a1a</td></tr>
<tr><td>整页高度</td><td>总高</td><td class="old">3665px</td><td class="new">2959px（短 706px）</td></tr>
</table>

<h2>三、我的页实测</h2>
<table>
<tr><th>元素</th><th>属性</th><th>旧版</th><th>新版</th></tr>
<tr><td>会员卡</td><td>高 / 圆角 / 底色</td><td class="old">321×103px / 10px / 金色渐变（阴影 rgba(184,144,46,.3)）</td><td class="new">313×84px / 14px / 纯黑 #1a1a1a + 中性阴影</td></tr>
<tr><td>功能菜单行</td><td>行高 / 分割线</td><td class="old">53px / 保留 1px 分割线</td><td class="new">44px / 去掉分割线</td></tr>
<tr><td>头像</td><td>尺寸</td><td class="old">60×60px</td><td class="new">58×58px</td></tr>
</table>

<h2>四、全站 24 页改动量</h2>
<table>
<tr><th>页面</th><th>wxss 属性变更</th><th>新增规则</th><th>移除规则</th><th>wxml 改动行</th></tr>
${pageRows()}
</table>
<div class="note" style="margin-top:18px">
说明：<b>属性变更＝同一选择器下取值被改写</b>；<b>新增/移除规则＝整条选择器被替换</b>（类名重构的页面会出现「属性变更少、增删多」，如 orders／cart／order-detail 是选择器整体换代，不是没换）。
</div>

</body></html>`;

const f = path.join(OUT, 'compare.html');
fs.writeFileSync(f, html, 'utf8');

(async () => {
  const { chromium } = require('playwright');
  let browser;
  try { browser = await chromium.launch(); }
  catch (e) { browser = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const ctx = await browser.newContext({ viewport: { width: 1180, height: 1200 }, deviceScaleFactor: 2 });
  const page = await ctx.newPage();
  await page.goto('file:///' + f.replace(/\\/g, '/'));
  await page.waitForTimeout(500);
  await page.screenshot({ path: path.join(OUT, 'compare.png'), fullPage: true });
  await browser.close();
  console.log('report ok');
})();
