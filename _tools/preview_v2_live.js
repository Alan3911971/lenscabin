/**
 * 在生产真实页面上就地重排 DOM，验证 pv2 版式（不修改任何线上文件）
 * 用途：批量改造前确认视觉方向
 */
const { chromium } = require('playwright');
const fs = require('fs');

const CSS = fs.readFileSync('D:/workspace-java/lenscabin-platform/mod-merchant/src/main/resources/static/merchant/layout-v2.css', 'utf8');

const REBUILD = () => {
  const content = document.querySelector('.merchant-content');
  if (!content) return 'NO_CONTENT';
  content.classList.add('pv2');

  // ---------- 1. 抽 KPI ----------
  const kpiRow = Array.from(content.children).find(el => el.classList.contains('row') && el.querySelector('.fs-4'));
  const statsVals = [];
  if (kpiRow) {
    const stats = document.createElement('div');
    stats.className = 'pv2-stats';
    Array.from(kpiRow.children).forEach(col => {
      const body = col.querySelector('.card-body') || col;
      const divs = Array.from(body.children);
      const lbl = divs[0]?.textContent.trim() || '';
      const valEl = divs.find(d => (d.className || '').includes('fs-4')) || divs[1];
      const val = valEl ? valEl.textContent.trim() : '';
      statsVals.push([lbl, val]);
      const cell = document.createElement('div');
      cell.className = 'pv2-stat';
      const l = document.createElement('span');
      l.className = 'pv2-stat-lbl'; l.textContent = lbl;
      const v = document.createElement('span');
      v.className = 'pv2-stat-val' + (lbl.includes('额') ? ' is-accent' : '');
      v.textContent = val;
      cell.append(l, v);
      stats.appendChild(cell);
    });
    kpiRow.replaceWith(stats);
  }

  // ---------- 2. 页头 ----------
  const btns = Array.from(content.querySelectorAll('a.btn, button.btn'))
    .filter(b => /新增订单|导出|批量关闭/.test(b.textContent));
  const countEl = Array.from(content.querySelectorAll('span.small.text-muted'))
    .find(s => /共\s*\d+\s*条/.test(s.textContent));
  const countTxt = countEl ? countEl.textContent.trim() : '';

  const head = document.createElement('div');
  head.className = 'pv2-head';
  const titles = document.createElement('div');
  titles.className = 'pv2-head-titles';
  const h1 = document.createElement('h1');
  h1.className = 'pv2-title';
  h1.textContent = document.querySelector('.admin-header .page-title')?.textContent.trim() || '订单管理';
  const cnt = document.createElement('span');
  cnt.className = 'pv2-count'; cnt.textContent = countTxt;
  h1.appendChild(cnt);
  const sub = document.createElement('p');
  sub.className = 'pv2-sub';
  const g = k => (statsVals.find(x => x[0].includes(k)) || ['', '-'])[1];
  sub.innerHTML = `今日 <b>${g('今日订单')}</b> 单 · 本周 <b>${g('本周订单')}</b> 单 · 本月 <b>${g('本月订单')}</b> 单，本月销售额 <b>${g('本月销售额')}</b>`;
  titles.append(h1, sub);

  const acts = document.createElement('div');
  acts.className = 'pv2-head-actions';
  btns.forEach(b => { acts.appendChild(b.cloneNode(true)); });
  head.append(titles, acts);
  content.prepend(head);

  // ---------- 3. 筛选面板 ----------
  const forms = Array.from(content.querySelectorAll('form.row'));
  if (forms.length) {
    const card = forms[0].closest('.card');
    if (card) {
      const panel = document.createElement('div');
      panel.className = 'pv2-panel pv2-filters';
      const hd = document.createElement('div');
      hd.className = 'pv2-panel-hd';
      hd.innerHTML = '<span class="pv2-panel-title"><i class="fas fa-filter"></i>筛选条件</span>';
      const act = document.createElement('div');
      act.className = 'pv2-panel-actions';
      const reset = Array.from(card.querySelectorAll('a')).find(a => /重置/.test(a.textContent));
      if (reset) { const r = reset.cloneNode(true); r.className = 'btn btn-outline-secondary btn-sm'; act.appendChild(r); }
      hd.appendChild(act);
      const bd = document.createElement('div');
      bd.className = 'pv2-panel-bd';
      forms.forEach((f, i) => {
        if (i > 0) { const sep = document.createElement('div'); sep.className = 'pv2-form-sep'; bd.appendChild(sep); }
        f.classList.remove('mt-1');
        bd.appendChild(f);
      });
      panel.append(hd, bd);
      card.replaceWith(panel);
    }
  }

  // ---------- 4. 操作栏删除（按钮已进页头） ----------
  const opCard = Array.from(content.querySelectorAll('.card'))
    .find(c => c.querySelector('#batchCloseBtn') || (/新增订单/.test(c.textContent) && /导出/.test(c.textContent) && !c.querySelector('table')));
  if (opCard) opCard.remove();

  // ---------- 5. 表格面板 ----------
  const tableCard = Array.from(content.querySelectorAll('.card')).find(c => c.querySelector('table'));
  if (tableCard) {
    const panel = document.createElement('div');
    panel.className = 'pv2-panel';
    const hd = document.createElement('div');
    hd.className = 'pv2-panel-hd';
    hd.innerHTML = '<span class="pv2-panel-title"><i class="fas fa-list"></i>订单列表</span>';
    const meta = document.createElement('div');
    meta.className = 'pv2-panel-actions';
    meta.innerHTML = `<span class="pv2-panel-meta">${countTxt}</span>`;
    hd.appendChild(meta);
    const bd = document.createElement('div');
    bd.className = 'pv2-panel-bd is-flush';
    const resp = tableCard.querySelector('.table-responsive');
    bd.appendChild(resp || tableCard.querySelector('table'));
    panel.append(hd, bd);

    // 分页并入面板
    const pager = Array.from(content.children).find(el => el.querySelector && el.querySelector('.pagination'));
    if (pager) {
      pager.className = 'pv2-pager';
      panel.appendChild(pager);
    }
    tableCard.replaceWith(panel);
  }
  return 'OK';
};

(async () => {
  let b;
  try { b = await chromium.launch(); }
  catch (e) { b = await chromium.launch({ executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe' }); }
  const ctx = await b.newContext({ viewport: { width: 1600, height: 1000 }, deviceScaleFactor: 1.5, ignoreHTTPSErrors: true });
  const p = await ctx.newPage();
  const errs = [];
  p.on('console', m => { if (m.type() === 'error') errs.push(m.text().slice(0, 100)); });

  await p.goto('https://lenscabin.com/merchant/login', { waitUntil: 'domcontentloaded', timeout: 60000 });
  await p.fill('input[name="username"]', 'admin');
  await p.fill('input[name="password"]', 'admin123');
  await p.keyboard.press('Enter');
  await p.waitForTimeout(4000);
  await p.goto('https://lenscabin.com/merchant/orders', { waitUntil: 'domcontentloaded', timeout: 60000 });
  await p.waitForTimeout(2500);

  // 改造前截图
  for (const t of ['light', 'dark']) {
    await p.evaluate(th => document.documentElement.setAttribute('data-theme', th), t);
    await p.waitForTimeout(400);
    await p.screenshot({ path: `D:/workspace-java/lenscabin-platform/_ov2_before_${t}.png`, timeout: 60000 });
  }

  // 注入新样式 + 重排
  await p.addStyleTag({ content: CSS });
  const r = await p.evaluate(REBUILD);
  console.log('REBUILD:', r);
  await p.waitForTimeout(700);

  for (const t of ['light', 'dark']) {
    await p.evaluate(th => document.documentElement.setAttribute('data-theme', th), t);
    await p.waitForTimeout(500);
    await p.screenshot({ path: `D:/workspace-java/lenscabin-platform/_ov2_after_${t}.png`, timeout: 60000 });
    const info = await p.evaluate(() => {
      const g = (s, pr) => { const e = document.querySelector(s); return e ? getComputedStyle(e)[pr] : 'MISS'; };
      return {
        stats: getComputedStyle(document.querySelector('.pv2-stats')).gridTemplateColumns,
        statCount: document.querySelectorAll('.pv2-stat').length,
        panelBg: g('.pv2-panel', 'backgroundColor'),
        thBg: g('.pv2 .table thead th', 'backgroundColor'),
        thFg: g('.pv2 .table thead th', 'color'),
        panelW: document.querySelector('.pv2-panel')?.getBoundingClientRect().width,
        rows: document.querySelectorAll('.pv2 .table tbody tr').length,
      };
    });
    console.log(t, JSON.stringify(info));
  }
  console.log('CONSOLE_ERRORS:', errs.length);
  await b.close();
})();
