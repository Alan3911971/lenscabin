# 青绿 v3 · 162 页「逐页」真实渲染验收

> 由 `_tools/verify_ybg_v3_all_pages.py` 生成：每页一份 file:// 自包含快照，
> 逐个用无头 Edge 真实渲染并读 `getComputedStyle`。真源 JSON 同目录。

## 汇总

- 验收页面：**162**
- 类别：**A**=145 / **B**=6 / **C**=10 / **C-master**=1
  - A = layout 页（注入 layout::head/sidebar/header，真实 7 层 CSS）
  - B = 独立 head 且 link theme.css（保留自身 head）
  - C = 独立皮肤（自带 :root，按各自皮肤渲染，不硬套覆盖层）
  - C-master = layout.html 骨架母版
- 结论：PASS=151 / PASS-SELF=11
- FAIL/异常页：**0**

## 判定口径

- A/B 页：`theme-ybg-v3.css` 与 `design-ybg-v3.css` 必须都加载、
  `--accent` computed = `#0E7A6B`、全页 computed 无旧红金 / 深 navy 残留。
- C 页：保留自有主色，仅要求清除 v3 废弃的旧红金；深 navy 属自有主题如实记录。
- 全页注入 `data-theme="dark"`，验证夜间不回退旧红系（与昼一致）。

## 逐页结果（162 行）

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
| 11 | `ai/geo-frag.html` | B | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 12 | `ai/geo-inspect.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 13 | `ai/geo-knowledge.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 14 | `ai/geo-leads.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 15 | `ai/geo-overview.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 16 | `ai/geo-questions.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 17 | `ai/geo-sources.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 18 | `ai/launch.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 19 | `ai/member.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 20 | `ai/monitor.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 21 | `ai/pipeline.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 22 | `ai/release.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 23 | `ai/workbench.html` | A | PASS | #0E7A6B | rgb(5, 7, 10) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 24 | `analytics.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 25 | `brands.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 26 | `categories.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 27 | `charges.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 28 | `comments.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 29 | `contents.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 30 | `coupons.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 31 | `customer-profile.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 32 | `customers.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 33 | `dashboard.html` | C | PASS-SELF |  | rgba(0, 0, 0, 0) | NO | NO | 无 | 独立皮肤·自有主色- / 金#0E7A6B |
| 34 | `decorations.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 35 | `devices.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 36 | `dict-config.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 37 | `distributes.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 38 | `erp/agent.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 39 | `erp/analytics.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 40 | `erp/bom.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 41 | `erp/customer-detail.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 42 | `erp/customers.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 43 | `erp/finance.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 44 | `erp/inv-ops.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 45 | `erp/kanban.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 46 | `erp/material-detail.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 47 | `erp/material-tx.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 48 | `erp/materials.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 49 | `erp/orders.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 50 | `erp/outsource.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 51 | `erp/qc.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 52 | `erp/stagnant.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 53 | `erp/stocktake.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 54 | `erp/trace.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 55 | `erp/wages.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 56 | `erp/work-order-detail.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 57 | `erp/work-order-form.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 58 | `erp/work-orders.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 59 | `face-recommends.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 60 | `factory/bench.html` | C | PASS-SELF |  | rgb(241, 245, 244) | NO | NO | 无 | 独立皮肤·自有主色#0f766e |
| 61 | `factory/bill-detail.html` | C | PASS-SELF |  | rgb(241, 245, 244) | NO | NO | 无 | 独立皮肤·自有主色#0f766e |
| 62 | `factory/bill.html` | C | PASS-SELF |  | rgb(241, 245, 244) | NO | NO | 无 | 独立皮肤·自有主色#0f766e |
| 63 | `factory/job-edit.html` | C | PASS-SELF |  | rgb(241, 245, 244) | NO | NO | 无 | 独立皮肤·自有主色#0f766e |
| 64 | `factory/jobs.html` | C | PASS-SELF |  | rgb(241, 245, 244) | NO | NO | 无 | 独立皮肤·自有主色#0f766e |
| 65 | `factory/login.html` | C | PASS-SELF | #c8a96a | rgb(15, 118, 110) | NO | NO | 无 | 独立皮肤·自有主色#c8a96a |
| 66 | `factory/shops.html` | C | PASS-SELF |  | rgb(241, 245, 244) | NO | NO | 无 | 独立皮肤·自有主色#0f766e |
| 67 | `finance.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 68 | `fission-members.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 69 | `fission-orders.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 70 | `fission.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 71 | `flash-sale-orders.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 72 | `flash-sale.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 73 | `frame-form.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 74 | `group-buy-levels.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 75 | `group-buy-orders.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 76 | `group-buy.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 77 | `guide-orders.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 78 | `guide-report.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 79 | `guide-settlements.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 80 | `h5/store-staff-console.html` | B | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 81 | `inbound-create.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 82 | `inbounds.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 83 | `inventory-logs.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 84 | `inventory-overview.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 85 | `inventory-product-detail.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 86 | `inventory.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 87 | `layout.html` | C-master | PASS-SELF | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 独立皮肤·自有主色#0E7A6B |
| 88 | `lens-form.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 89 | `login.html` | B | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 90 | `logout.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 91 | `marketing/coupon-records.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 92 | `marketing/coupons.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 93 | `marketing/dashboard.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 94 | `marketing/first-order.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 95 | `marketing/flash-sales.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 96 | `marketing/group-buys.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 97 | `marketing/group-instances.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 98 | `media.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 99 | `merchant-board-fullscreen.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 100 | `merchant-dashboard.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 101 | `monitor.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 102 | `multi-discounts.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 103 | `optical-packages.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 104 | `order-detail.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 105 | `orders.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 106 | `outbound-create.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 107 | `outbounds.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 108 | `payments.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 109 | `platform-accounts.html` | A | PASS | #0E7A6B | rgb(248, 250, 252) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 110 | `platform-shop.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 111 | `price-zones.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 112 | `proc-factories.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 113 | `processing.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 114 | `product-detail.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 115 | `product-form.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 116 | `production.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 117 | `products.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 118 | `profit-settlement-detail.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 119 | `profit-settlements.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 120 | `purchases.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 121 | `quota/store-pricing.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 122 | `quota/store-purchases.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 123 | `recharge.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 124 | `reconciliation.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 125 | `refund-detail.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 126 | `refunds.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 127 | `roles.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 128 | `settlements.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 129 | `shipping-zones.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 130 | `shop-templates.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 131 | `staff-form.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 132 | `staff-list.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 133 | `staff.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 134 | `stocktake-form.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 135 | `stocktakes.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 136 | `store-board-fullscreen.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 137 | `store-board-preview.html` | C | PASS-SELF |  | rgba(0, 0, 0, 0) | NO | NO | 无 | 独立皮肤·自有主色- / 金#0E7A6B |
| 138 | `store-board.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 139 | `store-config.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 140 | `store-detail.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 141 | `store-purchase-outbound-new.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 142 | `store-purchase-payments-new.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 143 | `store-purchases-new.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 144 | `store-ranking.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 145 | `store-share.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 146 | `stores.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 147 | `sys-logs.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 148 | `test.html` | C | PASS-SELF |  | rgba(0, 0, 0, 0) | NO | NO | 无 | 独立皮肤·自有主色- |
| 149 | `transfer-create.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 150 | `transfer-detail.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 151 | `transfers.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 152 | `tryon-media.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 153 | `tryon-sessions.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 154 | `tryon-stats.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 155 | `videos.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 156 | `voice-calls.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 157 | `warehouse-outbound-create.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 158 | `warehouse-outbound-detail.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 159 | `warehouse-outbound.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 160 | `wechat.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 161 | `withdrawals.html` | A | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
| 162 | `wx-binding.html` | B | PASS | #0E7A6B | rgb(244, 247, 247) | YES | YES | 无 | 覆盖层+设计层OK/--accent=青绿/旧色0 |
