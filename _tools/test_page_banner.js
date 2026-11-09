#!/usr/bin/env node
/**
 * test_page_banner.js —— 静态屏横幅的静态校验（不起浏览器、不执行页面脚本）
 *
 * 守的是什么：split/ 里 64 屏，只有 17 屏的内容是真数据（由 page-*.js 在 screen:enter 渲染），
 * 其余 47 屏 HTML 是预览稿原样搬来的写死数字。这 47 屏必须自己说出来 —— 否则店员会拿
 * 「GEO 提及率 41%」「扣费 ¥0.86」去汇报、拿假流水去对账。
 *
 * 最重要的一条断言（第 6 项）：**无横幅的屏集合 == page-biz.js 的 READY 白名单**。
 * 它把「生成期名单」和「目录白名单」两处真源钉在一起 —— 以后谁接了真数据忘了删横幅，
 * 或者谁把静态屏偷偷加进 READY，这里立刻红。
 *
 * 用法：node _tools/test_page_banner.js
 */
'use strict';

const fs = require('fs');
const path = require('path');

const ROOT = path.resolve(__dirname, '..');
const SPLIT = path.join(ROOT, '_app_v2/split');
const BIZJS = path.join(ROOT, '_app_v2/split-src/page-biz.js');

let pass = 0, fail = 0;
const fails = [];

function check(name, cond, detail) {
  if (cond) { pass++; return; }
  fail++;
  fails.push(name + (detail ? '\n      → ' + String(detail).slice(0, 400) : ''));
}

/* ---------- 取屏块：从 <div class="screen"...id="s-X"> 到配平的 </div> ---------- */
function screens(html) {
  const out = [];
  const open = /<div class="screen[^"]*" id="(s-[\w-]+)">/g;
  let m;
  while ((m = open.exec(html))) {
    const sid = m[1];
    const start = m.index + m[0].length;
    let depth = 1, i = start;
    const tag = /<div\b|<\/div>/g;
    tag.lastIndex = start;
    let t;
    while ((t = tag.exec(html))) {
      depth += t[0] === '</div>' ? -1 : 1;
      if (depth === 0) { i = t.index; break; }
    }
    out.push({ id: sid, body: html.slice(start, i) });
  }
  return out;
}

const files = fs.readdirSync(SPLIT).filter(f => f.endsWith('.html')).sort();
const all = [];        // {file, id, body}
for (const f of files) {
  const html = fs.readFileSync(path.join(SPLIT, f), 'utf8');
  for (const s of screens(html)) all.push({ file: f, ...s });
}

/* ---------- 1. 屏总数 64 ---------- */
check('共 64 屏（nav_map 对账口径）', all.length === 64, `实际 ${all.length}`);

/* ---------- 2. 横幅覆盖 36 屏（快照：每接完一屏减一，必须与 READY 白名单同步）
 * 2026-11-09 更新：s-revcust / s-recdetail 接真数据（37 有横幅 / 27 无横幅）。
 * 2026-11-09 二次更新：s-discount 接真数据（36 有横幅 / 28 无横幅）。
 * 本次一并修正此前未跟改的漂移：erp/scan/paylist/bills/fin/rec/staff 早已进 READY，
 * 快照却还停在 47/17 —— 快照类断言不做自动推导，靠这条注释提醒「接完一屏改一次」。 */
const withBar = all.filter(s => s.body.includes('class="dgbar"'));
const withoutBar = all.filter(s => !s.body.includes('class="dgbar"'));
check('36 屏有横幅', withBar.length === 36, `实际 ${withBar.length}`);
check('28 屏无横幅（真数据）', withoutBar.length === 28, `实际 ${withoutBar.length}`);

/* ---------- 3. 每屏最多一条横幅 ---------- */
for (const s of withBar) {
  const n = (s.body.match(/class="dgbar"/g) || []).length;
  check(`${s.id} 横幅唯一`, n === 1, `${n} 条`);
}

/* ---------- 4. 位置：topbar 之后、scroll 之前 ---------- */
for (const s of withBar) {
  const barAt = s.body.indexOf('class="dgbar"');
  const topbarEnd = s.body.indexOf('</div>');            // topbar 内无嵌套 div，第一个闭合即 topbar 结束
  const scrollAt = s.body.indexOf('<div class="scroll"');
  check(`${s.id} 横幅在 topbar 之后`, barAt > topbarEnd && topbarEnd > 0,
    `bar=${barAt} topbarEnd=${topbarEnd}`);
  check(`${s.id} 横幅在 scroll 之前`, scrollAt === -1 || barAt < scrollAt,
    `bar=${barAt} scroll=${scrollAt}`);
}

/* ---------- 5. 文案：B 端说批次与电脑端，C 端说未开放且不提批次 ---------- */
const C_SET = new Set(['s-cact', 's-cgroup', 's-corder', 's-cpaid']);
for (const s of withBar) {
  const isC = C_SET.has(s.id);
  const batch = /data-batch="(\d)"/.exec(s.body);
  check(`${s.id} 有 data-batch`, !!batch, s.body.slice(0, 120));
  if (!batch) continue;
  if (isC) {
    check(`${s.id} C 端批次=4`, batch[1] === '4', batch[1]);
    check(`${s.id} C 端文案是「未开放」`, s.body.includes('未开放'), s.body.slice(0, 200));
    check(`${s.id} C 端不提「第 N 批」`, !s.body.includes('批上线'), '');
    check(`${s.id} C 端不提电脑端后台`, !s.body.includes('电脑端'), '');
    check(`${s.id} C 端声明价格非真实`, s.body.includes('非真实数据'), '');
  } else {
    check(`${s.id} B 端批次 2/3`, batch[1] === '2' || batch[1] === '3', batch[1]);
    check(`${s.id} B 端文案有「第 N 批上线」`,
      s.body.includes(`第 ${batch[1]} 批上线`), s.body.slice(0, 200));
    check(`${s.id} B 端说明不能用于对账`, s.body.includes('不能用于对账'), '');
    check(`${s.id} B 端给出出路（电脑端）`, s.body.includes('电脑端'), '');
  }
  // 文案长度护栏：390px 屏上横幅若撑到三行（≈70px），用户会直接无视它，等于没标。
  const em = /<em>([\s\S]*?)<\/em>/.exec(s.body);
  check(`${s.id} 横幅文案存在`, !!em, '');
  if (em) {
    const len = em[1].replace(/<[^>]+>/g, '').trim().length;
    check(`${s.id} 横幅文案 ≤ 26 字（不撑三行）`, len <= 26, `实际 ${len} 字`);
  }
}

/* ---------- 6. 核心不变式：无横幅的屏 == READY 白名单 ---------- */
const biz = fs.readFileSync(BIZJS, 'utf8');
const readyBlock = /var READY = \{([\s\S]*?)\};/.exec(biz);
check('能解析 page-biz.js 的 READY', !!readyBlock, '正则未命中，检查 READY 定义格式');
const readyKeys = new Set();
if (readyBlock) {
  for (const m of readyBlock[1].matchAll(/([\w-]+)\s*:\s*1/g)) readyKeys.add(m[1]);
}
const noBarKeys = new Set(withoutBar.map(s => s.id.replace(/^s-/, '')));
check('READY 键数 == 无横幅屏数', readyKeys.size === noBarKeys.size,
  `READY=${readyKeys.size} 无横幅=${noBarKeys.size}`);

const shouldNotBeReady = [...noBarKeys].filter(k => !readyKeys.has(k));
check('无横幅的屏都在 READY 里（接了数据就加白名单）',
  shouldNotBeReady.length === 0, '缺: ' + shouldNotBeReady.join(', '));

const shouldHaveBar = [...readyKeys].filter(k => !noBarKeys.has(k));
check('READY 里的屏都没有横幅（白名单里不该有静态屏）',
  shouldHaveBar.length === 0, '多: ' + shouldHaveBar.join(', '));

/* ---------- 7. 已被推翻的假数据屏必须仍在名单里 ---------- */
// s-ai 那屏写着 GEO 提及率 41% / 推荐率 23% / 扣费 ¥0.86 —— 是最容易被当成真数据的一屏
// 2026-11-09：s-bizana 已接真数据（/board/stats）→ 移出本名单
for (const id of ['s-ai', 's-airoster', 's-aiconf', 's-biz']) {
  check(`${id} 必须带横幅（含写死的经营/数字员工指标）`,
    withBar.some(s => s.id === id), '缺少横幅');
}
// s-aipick 是 AI 开单唯一入口、且无金额类假数字 ⇒ 故意不标，不能因为「统一规则」把它堵死
check('s-aipick 故意不标横幅（AI 开单入口）',
  !withBar.some(s => s.id === 's-aipick'), '不该有横幅');

/* ---------- 8. 样式类存在 ---------- */
const css = fs.readFileSync(path.join(SPLIT, 'app-split.css'), 'utf8');
for (const cls of ['.dgbar ', '.dgbar b', '.dgbar .dgbt', '.dgbar em']) {
  check(`样式 ${cls.trim()} 存在`, css.includes(cls), '未找到');
}

/* ---------- 输出 ---------- */
console.log(`\n横幅覆盖：${withBar.length} 屏标注 / ${withoutBar.length} 屏真数据\n`);
if (fail) {
  console.log(`✗ ${pass} 通过，${fail} 失败\n`);
  for (const f of fails) console.log('  ✗ ' + f);
  process.exit(1);
}
console.log(`✓ 全部 ${pass} 条断言通过`);
