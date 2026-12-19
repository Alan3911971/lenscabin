# 列表页标准块改造台账

标准：Hero 页头 → 指标卡（pv2-stats / so-metrics）→ 规范筛选区（pv2-panel pv2-filters）→ 宽松表格 → 「详情 + ⋯更多」操作列（row-* / so-*）。

## ★ 真实口径（2026-12-18 复核；勿再用「grep 片段调用数」冒充覆盖率）

分母必须是「含表格页」，且要分四类单独看：

| 模块 | 模板总数 | 含表格页 | 有指标卡 | 走共享片段 | 用标准操作列 | 死「详情」按钮 |
|---|---|---|---|---|---|---|
| merchant | 162 | 107 | 87 | 75 | 75 | **0（12-18 已清零）** |
| admin | 169 | 107 | 87 | 85 | 75 | **0（12-18 已清零）** |

- 指标卡 87/87：其中 12 页是手写 `<div class="pv2-stats">`，未走共享片段，结构各写各的
- 操作列 75/107：其余 32 页是纯业务动作页（无详情页），12-18 起统一按钮**外观**，不硬套「详情 + ⋯更多」
- 死「详情」按钮：12-17 遗留 99 处（merchant 54 + admin 45）→ 12-18 全部处理

## 12-18 修复内容

### ① 99 处假「详情」按钮清零
- 根因：无详情页的页却复用 `.row-act.is-primary` 渲染成「👁详情」主按钮 —— 看着能点，实际是 `<span>`，点了没反应
- 修法：**有详情/编辑路由的 9 页** → 改真 `<a href>`；**无详情页的 90 处** → 改 `.row-readonly` / `.so-readonly` 只读标识（虚线灰底 + 锁图标 +「只读」）；2 处 `alert('查看详情开发中')` 一并清掉
- 新增 CSS `.row-readonly`（merchant/list-standard.css）、`.so-readonly`（admin/list-standard.css）
- 新增回归测试 `ListRowActionTestabilityTest`（4 条）

### ② 更多菜单 JS 上公共层
- 根因：`openRowMoreMenu` 只定义在 `merchant/orders.html`，`openSoMenu` 只定义在 `admin/store/orders/list.html`；共享片段里写死的 `onclick='openRowMoreMenu(this)'` 在用片段的页面上是**未定义函数**
- 修法：新增 `static/{merchant,admin}/list-standard.js`（`LCMore.open/close/bind`：定位、溢出翻转、外部关闭、ESC、resize）；共享片段改 `onclick='LCMore.open(this, lcRowMoreItems(rowId, this))'`，**页面未提供 `lcRowMoreItems` 就不渲染 ⋯ 按钮**（宁可没有，也不要点了没反应）
- `merchant/orders.html` 的 `openRowMoreMenu` → `lcRowMoreItems`（只提供菜单项，定位交给公共层）
- `admin/store/orders/list.html` 静态菜单保留（`#soMoreMenu` + `.is-open`），定位由 `absolute` 改 `fixed`（避开表格 overflow 裁剪），坐标去掉 scroll 偏移

### ③ 32 页操作列统一按钮规格
- 行内 `btn btn-sm btn-outline-*` → `.row-act` / `.so-act`，保留全部 `th:*`、`onclick`、`title`、`js-*` 钩子类

### ④ 12 页手写指标卡（结构未统一，指标契约未走 ListStats）
merchant：customers / monitor / orders / payments / processing / products / refunds / store-detail / store-purchase-outbound-new / store-purchase-payments-new / store-purchases-new / tryon-sessions
admin：dashboard / store/orders/list

## 已知遗留（非本次改动）
- `AdminAuthInterceptor` 末尾默认拒绝：`/admin/orders`、`/admin/call-logs`、`/admin/quota-purchases`、`/admin/quota-tryon` 等未入白名单路径对任何角色均 403
- `/admin/quota-tryon`、`/admin/quota-purchases`、`/admin/voice` 因上述拦截器 403，验收时无法直接打开（改造本身已完成，需先补白名单）

### ③-2 手写 head 的 55 页漏引公共静态资源（12-18 验收时发现，已修）
- admin 46 页 + merchant 9 页是**手写 `<head>`**（不走 layout 片段），
  用了 `.so-act` / `.row-act` / `.so-readonly` 等标准类名，**却没引 `list-standard.css`**
  → 按钮完全没有样式，看着像"没改造过"。这是"按钮看起来不对"的又一根因。
- 修法：统一补引 `list-standard.css` + `list-standard.js`（排在 `saas-ops-v2.css` /
  `theme-switch.js` 之后），并把 CSS 版本戳从 `20261217a` 统一升到 `20261218a`
- 新增回归测试 `ListStandardAssetLinkTest`（2 条）：凡用标准类名的页面必须能取到
  公共 CSS 与 JS（走 layout 片段的除外，共享片段文件除外）

## 发版与验收（2026-12-18 01:35）

- merchant：jar `f6746505b4cdd4de`，门禁 tests=607 bad=0 new=0，01:28 部署，备份
  `/opt/lenscabin/mod-merchant.jar.bak.20261218_012827`；验收 16 个代表页全 200、`</html>` 完整、
  `pv2-stats` / `pv2-panel pv2-filters` / `row-actions` 命中，日志零 ERROR。
- admin：jar `c8239d8098c568ec`，门禁 tests=607 bad=0 new=0，01:55 部署，备份
  `/opt/lenscabin/mod-admin.jar.bak.20261218_015547`；验收 27 个代表页全 200、`</html>` 完整，
  `so-metrics` / `pv2-stats` / `row-actions` 命中，日志零 ERROR。此前服务器上一直是旧包
  `b4b74174c80a1b95`（23:53 只发了 merchant，admin 新包从未上线）。
- 两服务终检：active、NRestarts=0、发版后 ERROR 0。
- 回归测试新增：`MerchantListStandardFragmentTest`、`AdminListStandardFragmentTest`、
  `HeadFragmentResolutionTest`（真实渲染整页，锁死 head 片段签名/前缀冲突/`th:if`+`th:replace` 优先级问题）。
- 已知遗留（非本次改动）：`AdminAuthInterceptor` 默认拒绝，`/admin/orders`、`/admin/call-logs`、
  `/admin/quota-purchases`、`/admin/quota-tryon` 等未入白名单路径对任何角色均 403。


## merchant 未处理清单（30）

多为 AI 工作台 / 大屏 / 详情页 / 表单页 / 独立设计体系页面，不适用列表页标准块：

- `agent-workbench.html`
- `dashboard.html`
- `merchant-board-fullscreen.html`
- `merchant-dashboard.html`
- `order-detail.html`
- `outbound-create.html`
- `stocktake-form.html`
- `store-board-fullscreen.html`
- `store-board-preview.html`
- `transfer-detail.html`
- `warehouse-outbound-detail.html`
- `ai/automation.html`
- `ai/config.html`
- `ai/distribute.html`
- `ai/geo-diagnose.html`
- `ai/geo-inspect.html`
- `ai/geo-leads.html`
- `ai/geo-questions.html`
- `ai/geo-sources.html`
- `ai/launch.html`
- `ai/member.html`
- `ai/monitor.html`
- `ai/release.html`
- `erp/customer-detail.html`
- `erp/material-detail.html`
- `erp/stocktake.html`
- `erp/trace.html`
- `erp/work-order-detail.html`
- `marketing/dashboard.html`
- `marketing/first-order.html`

## admin 未处理清单（18）

多为 AI 工作台 / 大屏 / 详情页 / 表单页 / 独立设计体系页面，不适用列表页标准块：

- `purchase-record-factory-detail.html`
- `purchase-record-store-detail.html`
- `store/customer-detail.html`
- `store/inventory.html`
- `store/notify-templates.html`
- `store/refund-reviewers.html`
- `store/report.html`
- `store/tryon-device-detail.html`
- `store/guide/detail.html`
- `store/guide-report/detail.html`
- `store/members/detail.html`
- `store/pos/create.html`
- `store/prescription/detail.html`
- `store/prescription/form.html`
- `store/purchase/create.html`
- `store/purchase/detail.html`
- `store/quota/dashboard.html`
- `store/quota/purchase.html`
