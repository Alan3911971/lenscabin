# Dashboard V2 设计稿（待确认）

- 日期：2026-12-13
- 状态：**仅静态稿，未落地源码、未编译、未发版**
- 稿子：`_preview/_design/dashboard-v2-design.html`（自包含，顶部可切主题 / 切门店·SaaS 视图）
- 取证图：`_preview/_design/_qa_out/dash_v2_light.png`、`dash_v2_dark.png`
- 现状取证图：`_preview/_design/_qa_out/dashboard_current.png`

## 为什么要做

用户问「saas.lenscabin.com/admin/dashboard 怎么没按最新设计」。取证结论：
1. 生产 V2 资源正常：`saas-menu-v2.css` / `saas-ops-v2.css` 均 200，sha 与本地逐字节一致（`4c25019f`/`9fc624a1`），上一轮 admin 发版成功。
2. **那版设计稿从没覆盖 dashboard**：`saas-console-v2-preview.html` 只有菜单分组、列表页、配置页、色板四章，`stat-card`/`今日营收` 零命中。
3. dashboard 用的是旧 `.stat-card` 卡牌体系（admin.css），容器虽挂 `pv2` 标记但内部无一个 `pv2-*` 类，V2 样式零命中。属于设计稿自述的「154 页带 pv2 骨架，仅骨架无皮肤」。

## 稿子方案

用现有 V2 令牌和组件重排，**不新增颜色、不引入第二套设计语言**（与列表页/商家后台同源）：

| 区块 | 现状 | V2 稿 |
|---|---|---|
| 页头 | 无（直接进内容） | `pv2-head` + 标题 + 模式徽章 + 视图切换按钮 |
| 门店 4 指标 | `.stat-card` 横排卡牌 | `pv2-stats` / `pv2-stat`，标签上数值下，首张强调态 |
| SaaS 8 指标 | 两排 `.stat-card` | 两组 `pv2-stats`（各 4 张） |
| 订单/趋势/状态面板 | Bootstrap `card border-0 shadow-sm` | `pv2-panel` + 竖条标题 + meta |
| 待确认提示 | `alert alert-warning` | `pv2-notice`（警示语义、聚焦动作） |
| 商家列表 | Bootstrap card + table | `pv2-panel` + V2 表格层级 + 状态胶囊 |

## 落地方式（确认后才做）

- **不整页重写**：保留 `dashboard.html` 的 DOM 结构、id、JS 函数名和全部数据接口，只把 class 与容器按稿替换成 `pv2-*`；图表 canvas 原样保留。
- 双栏从 Bootstrap `row/col-lg-8/4` 改为 grid `2fr 1fr`：实测 V2 层里裸 `.row` 缺 Bootstrap 的 -15px 负 margin，`col-lg-8` 只算到 561px（应 924px），这是稿子渲染中真实发现并修正的问题。
- 少量新增样式（`pv2-notice`、`pv2-empty`、`pv2-mini-table`）写进 `saas-ops-v2.css`，同样带夜间映射，浅色不改既有规则。
- 缓存指纹 `saas-ops-v2.css?v=20261213b → c`。

## 验收口径（稿子已自测）

- 对比度：浅色 10/10、深色 10/10 全达 WCAG AA（最低 `th` 4.66、`meta` 4.66、`tagok` 4.66）。
- 语义色保留：在营绿 / 待审核琥珀 / 完成绿均按既有令牌，未被中性化。
- 双主题令牌映射正确，无「浅字落白底」。
- 待落地后补：1440/1040/375 三档无横向溢出、真点击视图切换、登录后生产 Cookie 验证。
