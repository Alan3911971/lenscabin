#!/usr/bin/env node
/* 发版门禁 3f：金额单位确定性断言（2026-11-11）。
 * 判据：/api/v1/glasses 的 price 是「分」，retailPrice / marketPrice 是「元」。
 * 双端 tryon.js 曾对 price 直接 toFixed(0)，把 ¥358 显示成 ¥35800（放大 100 倍）。
 * 单位换算必须是纯函数 + 显式规则 + 可复跑断言，不能靠人肉看代码。
 * 退出码 0 = 通过；1 = 否决发版。
 */
const fs = require('fs');
const path = require('path');
const root = path.resolve(__dirname, '..');
const files = [
  'lenscabin-miniapp/pages/tryon/tryon.js',
  'douyin-miniapp/pages/tryon/tryon.js'
];

function extract(src, name) {
  const re = new RegExp('function\\s+' + name + '\\s*\\([^)]*\\)\\s*\\{[\\s\\S]*?\\n\\}');
  const m = src.match(re);
  if (!m) throw new Error('未找到纯函数 ' + name);
  return m[0];
}

function assertEq(actual, expected, label) {
  if (actual !== expected) {
    throw new Error(label + '：期望 ' + JSON.stringify(expected) + '，实得 ' + JSON.stringify(actual));
  }
}

let checked = 0;
try {
  for (const rel of files) {
    const src = fs.readFileSync(path.join(root, rel), 'utf8');
    const fen2yuan = new Function(extract(src, 'fen2yuan') + '; return fen2yuan;')();
    const yuanStr = new Function(extract(src, 'yuanStr') + '; return yuanStr;')();

    // 分 → 元（去尾零）
    assertEq(fen2yuan(35800), '358', rel + ' fen2yuan(35800)');
    assertEq(fen2yuan(28800), '288', rel + ' fen2yuan(28800)');
    assertEq(fen2yuan(1050), '10.5', rel + ' fen2yuan(1050)');
    assertEq(fen2yuan(0), '0', rel + ' fen2yuan(0)');
    // 元 → 原样（后端已为元，不得再除 100）
    assertEq(yuanStr(358.0), '358', rel + ' yuanStr(358.0)');
    assertEq(yuanStr('1280'), '1280', rel + ' yuanStr("1280")');

    // 防回归：API 分支不得再对 p.price 直接 toFixed(0)，且必须使用 fen2yuan
    if (/Number\(p\.price\)\.toFixed\(0\)/.test(src)) {
      throw new Error(rel + ' 仍存在 Number(p.price).toFixed(0)（金额放大 100 倍）');
    }
    if (!/fen2yuan\(p\.price\)/.test(src)) {
      throw new Error(rel + ' API 分支未使用 fen2yuan(p.price)');
    }
    checked += 8;
  }
  console.log('MONEY_OK files=' + files.length + ' assertions=' + checked);
  process.exit(0);
} catch (e) {
  console.log('MONEY_FAIL ' + e.message);
  process.exit(1);
}
