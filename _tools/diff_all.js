// 全 24 页样式变更统计（旧 5f4ef0d~1 vs 当前工作区）
const fs = require('fs');
const path = require('path');
const cp = require('child_process');

const ROOT = path.resolve(__dirname, '..');
const MP = path.join(ROOT, 'lenscabin-miniapp');
const BASE = '5f4ef0d~1';

const num = (s) => s.replace(/(-?\d*\.?\d+)rpx/g, (_, n) => `${(parseFloat(n) / 2).toFixed(3)}px`);
function rules(css) {
  const m = {}; const src = css.replace(/\/\*[\s\S]*?\*\//g, '');
  const re = /([^{}]+)\{([^}]*)\}/g; let x;
  while ((x = re.exec(src))) {
    const sel = x[1].trim(); if (!sel || sel.startsWith('@')) continue;
    const decl = {};
    x[2].split(';').forEach(d => { const i = d.indexOf(':'); if (i > 0) decl[d.slice(0, i).trim()] = num(d.slice(i + 1).trim()); });
    m[sel] = Object.assign(m[sel] || {}, decl);
  }
  return m;
}
function gitShow(rel) {
  try { return cp.execSync(`git show ${BASE}:lenscabin-miniapp/${rel}`, { cwd: ROOT, maxBuffer: 1 << 26, encoding: 'utf8' }); }
  catch (e) { return null; }
}

const pages = JSON.parse(fs.readFileSync(path.join(MP, 'app.json'), 'utf8')).pages;
const rows = [];
for (const p of pages) {
  const newCss = fs.readFileSync(path.join(MP, p + '.wxss'), 'utf8');
  const oldCss = gitShow(p + '.wxss');
  if (!oldCss) { rows.push({ page: p, status: '新增页' }); continue; }
  const o = rules(oldCss), n = rules(newCss);
  let changedProps = 0, newRules = 0, goneRules = 0;
  const top = {};
  for (const sel of new Set([...Object.keys(o), ...Object.keys(n)])) {
    if (!o[sel]) { newRules++; continue; }
    if (!n[sel]) { goneRules++; continue; }
    for (const pr of new Set([...Object.keys(o[sel]), ...Object.keys(n[sel])])) {
      if ((o[sel][pr] || '') !== (n[sel][pr] || '')) {
        changedProps++;
        top[pr] = (top[pr] || 0) + 1;
      }
    }
  }
  const topProps = Object.entries(top).sort((a, b) => b[1] - a[1]).slice(0, 4).map(([k, v]) => `${k}(${v})`).join(' ');
  const newWxml = fs.readFileSync(path.join(MP, p + '.wxml'), 'utf8');
  const oldWxml = gitShow(p + '.wxml') || '';
  const wxmlDiff = cp.execSync(`git diff --numstat ${BASE} -- lenscabin-miniapp/${p}.wxml`, { cwd: ROOT, encoding: 'utf8' }).trim();
  const dl = wxmlDiff ? wxmlDiff.split(/\s+/).slice(0, 2).map(Number).reduce((a, b) => a + b, 0) : 0;
  rows.push({ page: p, changedProps, newRules, goneRules, wxmlLines: dl, topProps });
}
fs.writeFileSync(path.join(__dirname, 'out', 'all-pages-diff.json'), JSON.stringify(rows, null, 2));
let md = '| 页面 | wxss 属性变更 | 新增规则 | 移除规则 | wxml 改动行 | 主要变更属性 |\n|---|---|---|---|---|---|\n';
for (const r of rows) {
  if (r.status) { md += `| ${r.page} | — | — | — | — | ${r.status} |\n`; continue; }
  md += `| ${r.page} | ${r.changedProps} | ${r.newRules} | ${r.goneRules} | ${r.wxmlLines} | ${r.topProps} |\n`;
}
fs.writeFileSync(path.join(__dirname, 'out', 'all-pages-diff.md'), md, 'utf8');
console.log(md);
