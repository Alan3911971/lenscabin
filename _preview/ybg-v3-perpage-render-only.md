# 青绿 v3 · 162 页「逐页」真实渲染验收

> 由 `_tools/verify_ybg_v3_all_pages.py` 生成：每页一份 file:// 自包含快照，
> 逐个用无头 Edge 真实渲染并读 `getComputedStyle`。真源 JSON 同目录。

## 汇总

- 验收页面：**10**
- 类别：**A**=8 / **B**=2
  - A = layout 页（注入 layout::head/sidebar/header，真实 7 层 CSS）
  - B = 独立 head 且 link theme.css（保留自身 head）
  - C = 独立皮肤（自带 :root，按各自皮肤渲染，不硬套覆盖层）
  - C-master = layout.html 骨架母版
- 结论：PASS=10
- FAIL/异常页：**0**

## 判定口径

- A/B 页：`theme-ybg-v3.css` 与 `design-ybg-v3.css` 必须都加载、
  `--accent` computed = `#0E7A6B`、全页 computed 无旧红金 / 深 navy 残留。
- C 页：保留自有主色，仅要求清除 v3 废弃的旧红金；深 navy 属自有主题如实记录。
- 全页注入 `data-theme="dark"`，验证夜间不回退旧红系（与昼一致）。

## 逐页结果（10 行）

| # | 页面 | 类别 | 结论 | --accent | body 底 | 覆盖层 | 设计层 | 旧色残留 | 说明 |
|---|------|------|------|----------|---------|--------|--------|----------|------|
| 1 | `agent-workbench.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 2 | `ai/automation.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 3 | `ai/brand/onboarding.html` | B | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 4 | `ai/brand/probe.html` | B | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 5 | `ai/chat.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 6 | `ai/config.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 7 | `ai/distribute.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 8 | `ai/draft-review.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 9 | `ai/draft-todo.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 10 | `ai/geo-diagnose.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
