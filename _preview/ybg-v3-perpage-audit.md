# 青绿 v3 · 商家后台 162 页逐页对账表

> 由 `_tools/audit_ybg_v3_perpage.py` 只读扫描生成，逐页可核查。旧色残留已排除 `var(--x,#old)` 回退写法（那类由覆盖层令牌接管，实际渲染为青绿）。

## 汇总

- 模板总数：**162**
- 页面类型：full=161 / layout-master=1
- head 形态：layout=146 / selfskin=2 / standalone=14
- 覆盖层链路：direct=7 / inherited=146 / none=1 / selfskin=8
- 含**真写死**旧色的页：**0**（）
- 独立 `selfskin` 边界页：**8**
- 片段/骨架页（不可独立渲染）：**1**

## 逐页明细（162 行）

| # | 页面 | 类型 | head | 覆盖层 | 写死旧色 | 回退 | 主体(t/f/c/b/cv) | 字节 |
|---|------|------|------|--------|----------|------|------------------|------|
| 1 | `agent-workbench.html` | full | layout | inherited | — | 4 | 1/0/0/0/0 | 9519 |
| 2 | `ai/automation.html` | full | layout | inherited | — | 0 | 2/0/4/0/0 | 22861 |
| 3 | `ai/brand/onboarding.html` | full | standalone | direct | — | 0 | 0/0/9/0/0 | 27283 |
| 4 | `ai/brand/probe.html` | full | standalone | direct | — | 0 | 0/0/0/0/0 | 640 |
| 5 | `ai/chat.html` | full | layout | inherited | — | 0 | 0/0/0/0/0 | 14555 |
| 6 | `ai/config.html` | full | layout | inherited | — | 0 | 2/0/22/0/0 | 48531 |
| 7 | `ai/distribute.html` | full | layout | inherited | — | 0 | 1/0/3/0/0 | 69072 |
| 8 | `ai/draft-review.html` | full | layout | inherited | — | 0 | 0/0/7/4/0 | 13980 |
| 9 | `ai/draft-todo.html` | full | layout | inherited | — | 0 | 0/0/0/0/0 | 12761 |
| 10 | `ai/geo-diagnose.html` | full | layout | inherited | — | 0 | 1/0/4/0/0 | 13787 |
| 11 | `ai/geo-frag.html` | full | standalone | direct | — | 0 | 0/0/0/0/0 | 21101 |
| 12 | `ai/geo-inspect.html` | full | layout | inherited | — | 0 | 1/0/3/0/0 | 13275 |
| 13 | `ai/geo-knowledge.html` | full | layout | inherited | — | 0 | 0/0/3/0/0 | 7459 |
| 14 | `ai/geo-leads.html` | full | layout | inherited | — | 0 | 1/0/3/0/0 | 7018 |
| 15 | `ai/geo-overview.html` | full | layout | inherited | — | 0 | 0/0/6/0/0 | 12159 |
| 16 | `ai/geo-questions.html` | full | layout | inherited | — | 0 | 1/0/3/0/0 | 8489 |
| 17 | `ai/geo-sources.html` | full | layout | inherited | — | 0 | 1/0/3/0/0 | 10572 |
| 18 | `ai/launch.html` | full | layout | inherited | — | 0 | 2/0/8/0/0 | 15195 |
| 19 | `ai/member.html` | full | layout | inherited | — | 0 | 2/0/0/6/0 | 37630 |
| 20 | `ai/monitor.html` | full | layout | inherited | — | 0 | 3/0/11/0/2 | 34454 |
| 21 | `ai/pipeline.html` | full | layout | inherited | — | 0 | 0/0/1/1/0 | 389256 |
| 22 | `ai/release.html` | full | layout | inherited | — | 0 | 3/0/6/4/0 | 34950 |
| 23 | `ai/workbench.html` | full | layout | inherited | — | 0 | 0/0/0/1/0 | 95828 |
| 24 | `analytics.html` | full | layout | inherited | — | 0 | 3/0/43/3/1 | 17973 |
| 25 | `brands.html` | full | layout | inherited | — | 0 | 1/2/3/1/0 | 2549 |
| 26 | `categories.html` | full | layout | inherited | — | 0 | 1/1/3/1/0 | 2584 |
| 27 | `charges.html` | full | layout | inherited | — | 0 | 3/1/8/11/0 | 18594 |
| 28 | `comments.html` | full | layout | inherited | — | 0 | 1/3/3/4/0 | 19551 |
| 29 | `contents.html` | full | layout | inherited | — | 0 | 1/2/3/1/0 | 3036 |
| 30 | `coupons.html` | full | layout | inherited | — | 0 | 1/1/2/1/0 | 8373 |
| 31 | `customer-profile.html` | full | layout | inherited | — | 0 | 6/0/18/3/0 | 12792 |
| 32 | `customers.html` | full | layout | inherited | — | 0 | 2/2/10/9/0 | 48016 |
| 33 | `dashboard.html` | full | selfskin | selfskin | — | 0 | 7/0/72/1/0 | 93207 |
| 34 | `decorations.html` | full | layout | inherited | — | 0 | 0/1/9/1/0 | 14854 |
| 35 | `devices.html` | full | layout | inherited | — | 0 | 1/2/2/4/0 | 7839 |
| 36 | `dict-config.html` | full | layout | inherited | — | 4 | 0/0/1/0/0 | 9333 |
| 37 | `distributes.html` | full | layout | inherited | — | 0 | 1/2/3/1/0 | 2623 |
| 38 | `erp/agent.html` | full | layout | inherited | — | 0 | 0/0/14/5/0 | 6697 |
| 39 | `erp/analytics.html` | full | layout | inherited | — | 0 | 0/0/12/1/0 | 3895 |
| 40 | `erp/bom.html` | full | layout | inherited | — | 0 | 1/2/1/0/0 | 2638 |
| 41 | `erp/customer-detail.html` | full | layout | inherited | — | 0 | 1/1/4/0/0 | 3192 |
| 42 | `erp/customers.html` | full | layout | inherited | — | 0 | 1/1/3/1/0 | 2450 |
| 43 | `erp/finance.html` | full | layout | inherited | — | 0 | 1/0/14/1/0 | 3919 |
| 44 | `erp/inv-ops.html` | full | layout | inherited | — | 0 | 1/3/1/4/0 | 3502 |
| 45 | `erp/kanban.html` | full | layout | inherited | — | 0 | 0/0/5/2/0 | 4250 |
| 46 | `erp/material-detail.html` | full | layout | inherited | — | 0 | 1/1/4/1/0 | 4192 |
| 47 | `erp/material-tx.html` | full | layout | inherited | — | 0 | 1/0/3/1/0 | 1896 |
| 48 | `erp/materials.html` | full | layout | inherited | — | 0 | 1/3/3/2/0 | 11715 |
| 49 | `erp/orders.html` | full | layout | inherited | — | 0 | 1/5/3/6/0 | 5778 |
| 50 | `erp/outsource.html` | full | layout | inherited | — | 0 | 1/2/3/2/0 | 2775 |
| 51 | `erp/qc.html` | full | layout | inherited | — | 0 | 1/2/3/1/0 | 3979 |
| 52 | `erp/stagnant.html` | full | layout | inherited | — | 0 | 1/1/1/1/0 | 2352 |
| 53 | `erp/stocktake.html` | full | layout | inherited | — | 0 | 1/1/1/1/0 | 3132 |
| 54 | `erp/trace.html` | full | layout | inherited | — | 0 | 2/1/1/0/0 | 2970 |
| 55 | `erp/wages.html` | full | layout | inherited | — | 0 | 1/2/3/1/0 | 2262 |
| 56 | `erp/work-order-detail.html` | full | layout | inherited | — | 0 | 2/0/9/3/0 | 4061 |
| 57 | `erp/work-order-form.html` | full | layout | inherited | — | 0 | 0/1/3/0/0 | 2943 |
| 58 | `erp/work-orders.html` | full | layout | inherited | — | 0 | 1/1/1/4/0 | 2731 |
| 59 | `face-recommends.html` | full | layout | inherited | — | 0 | 1/2/3/1/0 | 2846 |
| 60 | `factory/bench.html` | full | standalone | selfskin | — | 0 | 0/0/1/0/0 | 8531 |
| 61 | `factory/bill-detail.html` | full | standalone | selfskin | — | 0 | 0/0/1/0/0 | 7121 |
| 62 | `factory/bill.html` | full | standalone | selfskin | — | 0 | 0/1/1/0/0 | 8238 |
| 63 | `factory/job-edit.html` | full | standalone | selfskin | — | 0 | 0/1/5/0/0 | 14025 |
| 64 | `factory/jobs.html` | full | standalone | selfskin | — | 0 | 0/8/1/0/0 | 12015 |
| 65 | `factory/login.html` | full | standalone | none | — | 0 | 0/1/0/0/0 | 2577 |
| 66 | `factory/shops.html` | full | standalone | selfskin | — | 0 | 0/4/2/0/0 | 12704 |
| 67 | `finance.html` | full | layout | inherited | — | 0 | 2/0/20/1/0 | 7994 |
| 68 | `fission-members.html` | full | layout | inherited | — | 1 | 1/1/2/2/0 | 6713 |
| 69 | `fission-orders.html` | full | layout | inherited | — | 0 | 1/1/3/4/0 | 6829 |
| 70 | `fission.html` | full | layout | inherited | — | 0 | 1/2/4/2/0 | 9585 |
| 71 | `flash-sale-orders.html` | full | layout | inherited | — | 0 | 1/1/3/4/0 | 6568 |
| 72 | `flash-sale.html` | full | layout | inherited | — | 0 | 1/1/1/1/0 | 4057 |
| 73 | `frame-form.html` | full | layout | inherited | — | 0 | 0/1/2/5/0 | 4070 |
| 74 | `group-buy-levels.html` | full | layout | inherited | — | 0 | 1/2/3/1/0 | 2767 |
| 75 | `group-buy-orders.html` | full | layout | inherited | — | 0 | 1/1/3/4/0 | 7193 |
| 76 | `group-buy.html` | full | layout | inherited | — | 0 | 1/1/1/2/0 | 4090 |
| 77 | `guide-orders.html` | full | layout | inherited | — | 0 | 3/1/12/19/0 | 59438 |
| 78 | `guide-report.html` | full | layout | inherited | — | 0 | 1/0/10/0/0 | 2286 |
| 79 | `guide-settlements.html` | full | layout | inherited | — | 0 | 1/0/2/1/0 | 1384 |
| 80 | `h5/store-staff-console.html` | full | standalone | direct | — | 0 | 0/0/0/0/0 | 20921 |
| 81 | `inbound-create.html` | full | layout | inherited | — | 0 | 1/1/3/0/0 | 9907 |
| 82 | `inbounds.html` | full | layout | inherited | — | 0 | 1/1/1/9/0 | 5377 |
| 83 | `inventory-logs.html` | full | layout | inherited | — | 0 | 1/1/1/5/0 | 4368 |
| 84 | `inventory-overview.html` | full | layout | inherited | — | 0 | 4/0/24/19/0 | 17517 |
| 85 | `inventory-product-detail.html` | full | layout | inherited | — | 0 | 2/0/9/19/0 | 8548 |
| 86 | `inventory.html` | full | layout | inherited | — | 0 | 1/1/4/5/0 | 6090 |
| 87 | `layout.html` | layout-master | standalone | direct | — | 0 | 0/0/1/2/0 | 37125 |
| 88 | `lens-form.html` | full | layout | inherited | — | 0 | 0/1/2/0/0 | 1874 |
| 89 | `login.html` | full | standalone | direct | — | 0 | 0/1/2/0/0 | 2984 |
| 90 | `logout.html` | full | layout | inherited | — | 0 | 0/0/0/0/0 | 1011 |
| 91 | `marketing/coupon-records.html` | full | layout | inherited | — | 0 | 1/1/1/4/0 | 3358 |
| 92 | `marketing/coupons.html` | full | layout | inherited | — | 0 | 1/3/1/11/0 | 13488 |
| 93 | `marketing/dashboard.html` | full | layout | inherited | — | 0 | 3/0/32/13/0 | 17260 |
| 94 | `marketing/first-order.html` | full | layout | inherited | — | 0 | 1/1/7/11/0 | 11225 |
| 95 | `marketing/flash-sales.html` | full | layout | inherited | — | 0 | 1/4/1/8/0 | 12623 |
| 96 | `marketing/group-buys.html` | full | layout | inherited | — | 0 | 1/4/1/6/0 | 14169 |
| 97 | `marketing/group-instances.html` | full | layout | inherited | — | 0 | 1/3/1/7/0 | 4758 |
| 98 | `media.html` | full | layout | inherited | — | 0 | 0/1/5/0/0 | 2256 |
| 99 | `merchant-board-fullscreen.html` | full | layout | inherited | — | 0 | 7/0/72/0/0 | 131306 |
| 100 | `merchant-dashboard.html` | full | layout | inherited | — | 0 | 1/0/23/2/0 | 10003 |
| 101 | `monitor.html` | full | layout | inherited | — | 0 | 1/0/17/3/0 | 20095 |
| 102 | `multi-discounts.html` | full | layout | inherited | — | 0 | 1/2/3/1/0 | 2372 |
| 103 | `optical-packages.html` | full | layout | inherited | — | 0 | 2/2/5/1/0 | 7616 |
| 104 | `order-detail.html` | full | layout | inherited | — | 0 | 1/3/17/19/0 | 45184 |
| 105 | `orders.html` | full | layout | inherited | — | 0 | 2/3/6/24/0 | 40060 |
| 106 | `outbound-create.html` | full | layout | inherited | — | 0 | 1/1/3/0/0 | 10029 |
| 107 | `outbounds.html` | full | layout | inherited | — | 0 | 1/1/1/11/0 | 5834 |
| 108 | `payments.html` | full | layout | inherited | — | 0 | 1/1/1/2/0 | 6622 |
| 109 | `platform-accounts.html` | full | layout | inherited | — | 0 | 1/0/2/0/0 | 57779 |
| 110 | `platform-shop.html` | full | layout | inherited | — | 0 | 0/0/1/1/0 | 5525 |
| 111 | `price-zones.html` | full | layout | inherited | — | 0 | 1/2/3/1/0 | 2482 |
| 112 | `proc-factories.html` | full | layout | inherited | — | 0 | 2/3/0/3/0 | 11126 |
| 113 | `processing.html` | full | layout | inherited | — | 0 | 2/2/11/6/0 | 33894 |
| 114 | `product-detail.html` | full | layout | inherited | — | 0 | 1/0/26/2/0 | 19160 |
| 115 | `product-form.html` | full | layout | inherited | — | 8 | 0/1/4/0/0 | 28657 |
| 116 | `production.html` | full | layout | inherited | — | 0 | 2/1/13/10/0 | 11323 |
| 117 | `products.html` | full | layout | inherited | — | 5 | 1/2/1/2/0 | 52681 |
| 118 | `profit-settlement-detail.html` | full | layout | inherited | — | 0 | 1/1/3/3/0 | 6900 |
| 119 | `profit-settlements.html` | full | layout | inherited | — | 0 | 1/2/8/2/0 | 7081 |
| 120 | `purchases.html` | full | layout | inherited | — | 0 | 1/0/3/2/0 | 2071 |
| 121 | `quota/store-pricing.html` | full | layout | inherited | — | 0 | 0/0/0/0/0 | 1034 |
| 122 | `quota/store-purchases.html` | full | layout | inherited | — | 0 | 0/0/0/0/0 | 1036 |
| 123 | `recharge.html` | full | layout | inherited | — | 0 | 0/2/6/0/0 | 11160 |
| 124 | `reconciliation.html` | full | layout | inherited | — | 0 | 0/0/10/0/0 | 2677 |
| 125 | `refund-detail.html` | full | layout | inherited | — | 0 | 0/3/18/13/0 | 10714 |
| 126 | `refunds.html` | full | layout | inherited | — | 0 | 1/2/2/18/0 | 13571 |
| 127 | `roles.html` | full | layout | inherited | — | 0 | 1/2/0/1/0 | 2067 |
| 128 | `settlements.html` | full | layout | inherited | — | 0 | 1/0/2/1/0 | 1488 |
| 129 | `shipping-zones.html` | full | layout | inherited | — | 0 | 1/2/3/1/0 | 3307 |
| 130 | `shop-templates.html` | full | layout | inherited | — | 0 | 1/2/3/1/0 | 2722 |
| 131 | `staff-form.html` | full | layout | inherited | — | 0 | 0/1/2/0/0 | 5806 |
| 132 | `staff-list.html` | full | layout | inherited | — | 0 | 1/3/0/2/0 | 5491 |
| 133 | `staff.html` | full | layout | inherited | — | 0 | 1/2/0/2/0 | 3686 |
| 134 | `stocktake-form.html` | full | layout | inherited | — | 0 | 1/1/3/0/0 | 9863 |
| 135 | `stocktakes.html` | full | layout | inherited | — | 0 | 1/2/1/6/0 | 4808 |
| 136 | `store-board-fullscreen.html` | full | layout | inherited | — | 0 | 7/0/72/0/0 | 128878 |
| 137 | `store-board-preview.html` | full | selfskin | selfskin | — | 0 | 7/0/72/1/0 | 93171 |
| 138 | `store-board.html` | full | layout | inherited | — | 0 | 3/3/24/4/0 | 10418 |
| 139 | `store-config.html` | full | layout | inherited | — | 0 | 1/2/13/1/0 | 27386 |
| 140 | `store-detail.html` | full | layout | inherited | — | 0 | 2/4/7/2/0 | 14115 |
| 141 | `store-purchase-outbound-new.html` | full | layout | inherited | — | 0 | 2/0/6/2/0 | 18252 |
| 142 | `store-purchase-payments-new.html` | full | layout | inherited | — | 0 | 2/0/4/6/0 | 21543 |
| 143 | `store-purchases-new.html` | full | layout | inherited | — | 0 | 2/0/4/1/0 | 21180 |
| 144 | `store-ranking.html` | full | layout | inherited | — | 0 | 1/0/10/3/0 | 6389 |
| 145 | `store-share.html` | full | layout | inherited | — | 0 | 6/6/38/19/0 | 19260 |
| 146 | `stores.html` | full | layout | inherited | — | 0 | 3/5/8/15/0 | 21532 |
| 147 | `sys-logs.html` | full | layout | inherited | — | 0 | 1/0/2/1/0 | 1470 |
| 148 | `test.html` | full | layout | inherited | — | 0 | 0/0/0/0/0 | 225 |
| 149 | `transfer-create.html` | full | layout | inherited | — | 0 | 0/1/3/0/0 | 8573 |
| 150 | `transfer-detail.html` | full | layout | inherited | — | 0 | 3/2/7/0/0 | 10907 |
| 151 | `transfers.html` | full | layout | inherited | — | 0 | 1/4/5/4/0 | 9653 |
| 152 | `tryon-media.html` | full | layout | inherited | — | 0 | 1/0/6/3/0 | 5366 |
| 153 | `tryon-sessions.html` | full | layout | inherited | — | 0 | 2/1/0/3/0 | 11670 |
| 154 | `tryon-stats.html` | full | layout | inherited | — | 0 | 1/0/15/0/0 | 2508 |
| 155 | `videos.html` | full | layout | inherited | — | 0 | 1/1/3/1/0 | 2507 |
| 156 | `voice-calls.html` | full | layout | inherited | — | 0 | 1/1/3/1/0 | 2465 |
| 157 | `warehouse-outbound-create.html` | full | layout | inherited | — | 0 | 0/1/3/0/0 | 7443 |
| 158 | `warehouse-outbound-detail.html` | full | layout | inherited | — | 0 | 3/1/7/0/0 | 10246 |
| 159 | `warehouse-outbound.html` | full | layout | inherited | — | 0 | 1/2/7/4/0 | 6947 |
| 160 | `wechat.html` | full | layout | inherited | — | 0 | 0/1/0/0/0 | 4817 |
| 161 | `withdrawals.html` | full | layout | inherited | — | 0 | 1/3/3/1/0 | 3034 |
| 162 | `wx-binding.html` | full | standalone | direct | — | 0 | 1/0/3/2/0 | 6735 |

## 真写死旧色逐处明细

（无）

## 独立皮肤 / 片段边界页

- `dashboard.html` head=selfskin coverage=selfskin（有意独立，需按各自皮肤核实，不硬套覆盖层）
- `factory/bench.html` head=standalone coverage=selfskin（有意独立，需按各自皮肤核实，不硬套覆盖层）
- `factory/bill-detail.html` head=standalone coverage=selfskin（有意独立，需按各自皮肤核实，不硬套覆盖层）
- `factory/bill.html` head=standalone coverage=selfskin（有意独立，需按各自皮肤核实，不硬套覆盖层）
- `factory/job-edit.html` head=standalone coverage=selfskin（有意独立，需按各自皮肤核实，不硬套覆盖层）
- `factory/jobs.html` head=standalone coverage=selfskin（有意独立，需按各自皮肤核实，不硬套覆盖层）
- `factory/shops.html` head=standalone coverage=selfskin（有意独立，需按各自皮肤核实，不硬套覆盖层）
- `store-board-preview.html` head=selfskin coverage=selfskin（有意独立，需按各自皮肤核实，不硬套覆盖层）
- `layout.html` kind=layout-master（fragment / 骨架，供其它页引用，不独立渲染）
