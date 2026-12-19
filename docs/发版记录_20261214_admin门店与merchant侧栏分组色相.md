# 发版记录 · 2026-12-14 admin 门店后台 + merchant 商家后台 侧栏分组色相

## 一、审批与范围

- 用户指令：「按这个菜单设计，改门店后台和商家后台」+ 选择「两个都要改」「色相 + 结构重组」（2026-12-14 08:44），**审批人：用户本人**。
- 窗口：**破例发布**。2026-12-14 周一 09:30 落在 §10.2「工作日 09:00–11:00 业务高峰禁止发布时段」。
  门禁首次执行 `GATE_EXIT=1`，唯一 FAIL 即该条（单测、金额断言、生产现状、回滚点、服务基线全部 PASS）。
  门禁的 `APPROVED=1` 只覆盖「窗口外」，**不能覆盖「禁止时段」**（硬红线，设计如此）。
  已就此询问用户，用户选择「**现在就发（破例）**」→ 按书面授权破例，并做如下留痕：
  - 门禁脚本新增 `ALLOW_PEAK=1` 豁免开关（**默认 0**，仅在书面授权时显式开启），输出 WARN 记录破例事实；
  - 本次发布内容为**纯前端 CSS + Thymeleaf 模板**，无 Java 改动、无 JPA 字段、无库变更，风险可控；
  - 双份 jar 备份 + 自动回滚机制照旧生效。
- 范围：**admin（8089）+ merchant（8090）两个服务**。api 未改动。

## 二、背景

平台后台（admin 的 SAAS 角色）已在 2026-12-13 完成「6 组可折叠 + 分组色相」改造，
用户要求把这套**菜单设计语言**推广到另外两个后台：

| 后台 | 改造前 | 改造后 |
|---|---|---|
| 平台后台 admin (SAAS) | 6 组 `menu-group[data-group]` + 色相 | 不动（本次回归测试锁死） |
| 门店后台 admin (门店角色) | 12 个扁平 `sidebar-section-title` 分区，无折叠无色相 | **9 个可折叠色相组**（8 组 + 1 独立入口） |
| 商家后台 merchant | 3 层 `sb-v2-section` + 10 个折叠组，无色相 | **10 组各配色相**（结构不变，只加色相层） |

## 三、改动清单

### 3.1 门店后台（mod-admin）

- `templates/admin/layout.html`：门店角色分支的 12 个扁平分区 **重组为 9 个 `menu-group[data-group="store-*"]`**，
  每组含 `menu-toggle`（组头）+ `menu-body`（条目）；「控制数据大屏」保持独立可点，不套折叠组。
  12 个分区归并为 8 个组：

  | 组 | 包含原分区 | 色相 |
  |---|---|---|
  | store-trade | 交易管理 | 蓝 `#1D6FB8` |
  | store-guide | 门店导购管理 | 紫 `#6B4BB8` |
  | store-goods | 商品管理 | 青 `#0E7C86` |
  | store-shop | 工厂店装修 + 内容管理 + 种草短视频 | 琥珀 `#B07A16` |
  | store-marketing | 营销 | 玫瑰 `#B03A62` |
  | store-finance | 财务管理 | 天蓝 `#0E7490` |
  | store-agent | 数字员工中心 + 触达管理 | 靛蓝 `#4C51BF` |
  | store-system | 系统设置 + 物流运费 | 石板 `#5A6B78` |

- `static/admin/saas-menu-v2.css`：新增第 10 节「门店后台侧栏：分组色相」，
  结构规则 + 8 组色相（浅色 + 夜间两套）。
- **折叠能力复用既有脚本**：admin 折叠脚本按 `.admin-sidebar .menu-group` 全选 + `data-group` 记状态，
  门店组天然获得折叠（当前页所在组强制展开），**脚本零改动**。

### 3.2 商家后台（mod-merchant）

- `templates/merchant/layout.html`：10 个折叠组加 `data-group="mch-*"` 标识。
  **折叠脚本与既有 `.open` 机制零改动**，只加标识。

  | 组 | 名称 | 色相 |
  |---|---|---|
  | mch-trade | 交易履约 | 蓝 `#1D6FB8` |
  | mch-growth | 客户增长 | 紫 `#6B4BB8` |
  | mch-goods | 商品供应链 | 青 `#0E7C86` |
  | mch-finance | 财务结算 | 琥珀 `#B07A16` |
  | mch-store | 门店组织 | 玫瑰 `#B03A62` |
  | mch-ai | AI 内容自动化 | 靛蓝 `#4C51BF` |
  | mch-purchase | 采购与额度 | 天蓝 `#0E7490` |
  | mch-erp | 生产 ERP | 石板 `#5A6B78` |
  | mch-decor | 工厂店装修 | 绿 `#2F7D4F` |
  | mch-system | 系统设置 | 棕 `#8A5A16` |

- 新增 `static/merchant/sidebar-v2-hue.css`：分组色相层（新建独立文件，不污染既有样式）。
- `templates/merchant/layout.html` head 引入该文件（排在 `sidebar-v2-fix.css` 之后，需覆盖既有配色），
  缓存戳 `v=20261214a`。

> **重要发现**：商家后台是「昼/夜统一浅色」设计 —— `theme-ybg-v3.css` 第 35 行把 `:root` 与
> `html[data-theme="dark"]` 指向同一套青绿令牌（`--sidebar-bg: #FFFFFF`），侧栏恒为白底，
> **不存在夜间模式**。故 merchant 色相层只写一套规则，不做夜间映射（避免留下永不生效的死规则）。
> 该结论已写进回归测试断言。

## 四、验证

| 项 | 结果 |
|---|---|
| 门店模板完整性 | 与备份逐段比对：href 47/47、th:if 2/2、badge 7/7、菜单文案 47/47、菜单图标 47/47 —— **差异全为「无」** |
| 商家模板完整性 | href 88/88、th:href 88/88、th:if 10/10、菜单文案 97/97、图标 109/109 —— **差异全为「无」**；折叠脚本逐字一致 |
| 对比度（浅色） | 门店 8 组：标题 5.01–7.89、激活 6.63–9.02、菜单项 7.04–7.16；商家 10 组：标题 5.43–8.48、激活 7.01–9.54、菜单项 7.57–7.75 —— **全部达 WCAG AA(4.5)** |
| 对比度（夜间，仅 admin 门店） | 标题 4.65–6.18 —— 全部达 AA |
| 真机渲染 | 无头 Edge 实测两个侧栏：门店 8 组彩色块 + 箭头贴标题 + 可点条目；商家 10 组组色标题 + 左侧色条 + 组色图标 + 子标题跟随组色 |
| 新增回归测试 | `StoreSidebarHueTest`（4 例，admin）+ `MerchantSidebarHueTest`（5 例，merchant），纯静态断言不起 Spring —— **EXIT=0 全通过** |

### 回归测试锁死的内容
- 门店 8 组都有 `data-group` 且都在 CSS 有浅色+夜间两套定义
- 商家 10 组都有 `data-group` 且 CSS 有对应定义
- **`sidebar-v2-hue.css` 必须被 layout 加载，且排在 `sidebar-v2-fix.css` 之后**（漏加载 = 改了不生效）
- **merchant 色相层不得出现夜间选择器**（昼/夜统一浅色，加了也是死规则）
- 平台 6 组 `data-group` 未被门店改造误伤
- 两侧菜单项数量下限（门店 ≥45、商家 ≥60）

## 五、发版执行与验收

（待填）

## 六、遗留说明

- 商家后台的「固定快捷」区（运营大屏/经营分析/门店业绩排行/AI 工作台 等单条快捷项）**未配色**——
  它们本就是无分组的单条入口，与平台后台「控制台」单列同构，保持原样。
- 小程序体验版未重传、GitHub 推送仍失败（最新提交只在 NAS）——与本次无关。


## 五、发版执行

### 5.1 admin（8089）

| 项 | 值 |
|---|---|
| 新 jar sha256 | `685b7210147719d2f8b4bb882dda10076b74423cf1f87a54a93a9e679a00bf89` |
| 生产旧 jar sha256 | `ba31f1b20c617e926197508a62caa5f89d532b98f2a312356a6366ff85006386`（08:38 部署） |
| 门禁 | 第 1 次 `GATE_EXIT=1`（仅 §10.2 禁止时段一条 FAIL，其余 19 项全 PASS）；第 2 次带 `ALLOW_PEAK=1` → **GATE_EXIT=0**，`tests=543 reports=60 bad=0 new=0` |
| 部署 | `RESULT=admin PASS`、`VERDICT=ALL_PASS`、无回滚，TS=`20261214_094655`，LIVE_SHA 与本地一致，ACTIVE=active、health/login 200、LOG_ERR=0 |
| 回滚点 | `/opt/lenscabin/mod-admin.jar.bak.20261214_094655`（双份） |

### 5.2 merchant（8090）

| 项 | 值 |
|---|---|
| 新 jar sha256 | `be3b1277786b08f46e4bf2aeea86fabb82195a266a09cf0f6949dc3cb18d235e` |
| 门禁 | **GATE_EXIT=0**，`tests=543 reports=60 bad=0 new=0`，金额断言 16/16 |
| 部署 | `RESULT=merchant PASS`、`VERDICT=ALL_PASS`、无回滚，TS=`20261214_100339`，LIVE_SHA 与本地一致，ACTIVE=active、health/login 200、LOG_ERR=0 |
| 回滚点 | `/opt/lenscabin/mod-merchant.jar.bak.20261214_100339`（双份） |

> 门禁脚本新增 `ALLOW_PEAK` 豁免开关（默认 0）——**破例是留痕的、可审计的**，而不是偷偷改判断条件。
> 每次使用时门禁输出 WARN 记录破例事实。

## 六、发版后验收

| 项 | 结果 |
|---|---|
| 生产 jar 内核对 | admin 门店组 8 个 + 门店色 2 处；merchant 组 10 个 + 色相 CSS 10 组定义 |
| 生产 CSS 字节 | admin `saas-menu-v2.css` = `c7e471a1...`、merchant `sidebar-v2-hue.css` = `16999ae4...` —— **均与本地源码 sha256 完全一致** |
| 生产真机渲染（admin 门店 · 浅色） | 8 组全部命中：store-trade `rgb(29,111,184)`/`rgb(240,245,250)`/`rgb(23,87,140)`、store-guide `rgb(107,75,184)`/…、store-goods `rgb(14,124,134)`/…、store-shop `rgb(176,122,22)`/…、store-marketing `rgb(176,58,98)`/…、store-finance `rgb(14,116,144)`/…、store-agent `rgb(76,81,191)`/…、store-system `rgb(90,107,120)`/…；按钮背景均 `rgba(0,0,0,0)` 透明 |
| 生产真机渲染（admin 门店 · 夜间） | 8 组亮色全部命中（`rgb(116,184,240)`/`rgb(180,155,240)`/`rgb(79,208,220)`/`rgb(240,185,92)`/`rgb(240,140,176)`/`rgb(103,199,224)`/`rgb(160,165,245)`/`rgb(175,192,204)`），块底透出深绿 |
| 生产真机渲染（merchant） | 10 组全部命中（`rgb(29,111,184)`/`rgb(107,75,184)`/`rgb(14,124,134)`/`rgb(176,122,22)`/`rgb(176,58,98)`/`rgb(76,81,191)`/`rgb(14,116,144)`/`rgb(90,107,120)`/`rgb(47,125,79)`/`rgb(138,90,22)`） |
| 服务状态 | admin active / NRestarts=0、merchant active / NRestarts=0、api active；近 5 分钟错误 0 |
| 外网入口 | `/admin/login` 200、`/merchant/login` 200、`lenscabin.com` 200、`/api/v1/products` 200 |

日志：`_tools/_build_hue_final_20261214.log`、`_tools/_gate_admin_hue2_20261214.log`、`_tools/_gate_merchant_hue_20261214.log`、
`_tools/_deploy_admin_hue_20261214.log`、`_tools/_deploy_merchant_hue_20261214.log`

> 验证边界：登录态页面的真实观感建议人工扫一眼；本次已通过生产 CSS 真机计算样式探针证明色相规则全部命中。


---

# 追加发版：2026-12-14 merchant 侧栏色相「部分页面没生效」修复

## 一、报障与根因

用户反馈：商家后台「运营大屏」侧栏**有色相**（截图确认，彩色左边条清晰可见），
但点进「AI 工作台」**侧栏又变回黑白**（无色条、标题纯黑）。

**根因**：与 2026-12-13 admin 那次「122 页漏 `saas-menu-v2.css`」**完全是同一类问题**，
只是这次发生在 merchant：

- merchant 共 **227 个页面**，分两类 head：
  - 66 个用 `<head th:replace="~{layout :: head(~{::title})}">` → **自带 layout 的完整 CSS 链**（含本次新加的 `sidebar-v2-hue.css`）→ 正常
  - **161 个各自手写 head** → **全部漏引 `sidebar-v2-hue.css`** → 侧栏退回黑白
- 于是同一后台出现「两套观感」：用 fragment 的页有色相，手写 head 的页没色相。

**我的流程疏漏**：上一轮加 `sidebar-v2-hue.css` 时，只改了 layout 的 head fragment，
**没有把「merchant 有一半页面自己写 head」这件事查清楚**——这跟 admin 那次是同一个盲区，
我只在 admin 侧补齐，忘了 merchant 也有一半页面手写 head。

## 二、修复

- `_preview/_design/_fix_merchant_head_hue.py`：给 **161 个手写 head 的页面**补一条
  `<link ... sidebar-v2-hue.css(v='20261214a')}>`。
- **二进制读写**（`read_bytes`/`write_bytes`）：Python 文本模式会把 LF 行尾统一成 CRLF，
  导致 161 个文件全量 diff、行尾符被改。第一版就是这么写的，已回滚重做。
- **逐字节校验**：每页仅新增 1 行 link，其余内容与备份**完全一致**（含行尾符）——161/161 通过，异常 0。

## 三、验证

| 项 | 结果 |
|---|---|
| 模板完整性 | 161 页逐字节比对：**仅新增一条 link，其余完全一致** —— 异常 0 |
| 生产真机渲染（AI 工作台式探针） | 10 组色相全部命中（`rgb(29,111,184)`/`rgb(107,75,184)`/`rgb(14,124,134)`/`rgb(176,122,22)`/`rgb(176,58,98)`/`rgb(76,81,191)`/`rgb(14,116,144)`/`rgb(90,107,120)`/`rgb(47,125,79)`/`rgb(138,90,22)`） |
| admin 侧复查 | 所有用共享侧栏的页面 **0 页漏引** `saas-menu-v2.css` —— admin 无需再发 |
| 新增回归断言 | 两个模块各加一条「**所有用侧栏的页面都必须能取到色相 CSS**」，admin 5 例 + merchant 6 例 —— `EXIT=0` 全通过 |

### 回归断言锁死的内容（防止同类问题再发生）
- layout 的 head fragment 必须加载色相 CSS
- 所有用 `layout :: sidebar` 的页面：
  - 用 `layout :: head(` fragment 的 → 跳过（fragment 自带全链）
  - 手写 head 的 → **必须自己引用色相 CSS**，否则测试红
- 断言扫**源码目录**而非 classpath：`target/classes` 里残留着 12 月 6–8 日已删除页面的旧副本，
  扫它们会误报（源码里已无这些页面，jar 也不会打进去）。
- 判断「是否用 fragment」要检查**整个 `<head>` 块**——`layout :: head(...)` 写在 `<head>` 的
  `th:replace` **属性**里，不在 head 的内容里。

## 四、发版执行

| 项 | 值 |
|---|---|
| 新 jar sha256 | `d0f645e620ef16906199261de01682bb5c58f5c63f7316661e5cf9fb34c42e04` |
| 生产旧 jar sha256 | `be3b1277786b08f46e4bf2aeea86fabb82195a266a09cf0f6949dc3cb18d235e`（10:03 部署） |
| 门禁 | **GATE_EXIT=0**，`tests=545 reports=60 bad=0 new=0`（比上轮多 2 条 = 新增的两个「侧栏页面必须能取到色相 CSS」断言），金额断言 16/16。**本次未用 ALLOW_PEAK**（12:30 不在禁止时段） |
| 部署 | `RESULT=merchant PASS`、`VERDICT=ALL_PASS`、无回滚，TS=`20261214_124922`，LIVE_SHA 与本地一致，ACTIVE=active、health/login 200、LOG_ERR=0 |
| 回滚点 | `/opt/lenscabin/mod-merchant.jar.bak.20261214_124922`（双份） |

### 发版后验收

| 项 | 结果 |
|---|---|
| 生产 jar 内模板 | **162 个模板全部含 `sidebar-v2-hue.css` 引用**（161 手写 head 页 + layout）；抽样 `ai/workbench`、`ai/pipeline`、`analytics`、`brands` 各 1 处 |
| 生产 CSS 字节 | `sidebar-v2-hue.css` = `16999ae4...` —— **与本地源码 sha256 完全一致** |
| 服务状态 | merchant active、NRestarts=0、错误 0；admin active 未受影响 |
| 外网入口 | `/merchant/login` 200、hue CSS 200、`/admin/login` 200 |

日志：`_tools/_build_merchant_huelink_20261214.log`、`_tools/_gate_merchant_huelink_20261214.log`、
`_tools/_deploy_merchant_huelink_20261214.log`、`_tools/_test_hue6_20261214.log`

> **admin 无需再发**：复查确认 admin 所有用共享侧栏的页面 0 页漏引 `saas-menu-v2.css`，
> 本轮 admin 只有测试类改动（不进 jar 内容）。


---

# 追加发版：2026-12-14 merchant 侧栏「AI 工作台」入口去重与改名

## 一、报障

用户截图指出：商家后台侧栏里 **「固定快捷」区有一个「AI 工作台」**，
而 **「AI 内容自动化」组内的「AI 数字员工中心」** 指向的是同一个页面
（两者 href 都是 `/merchant/ai/workbench`）—— 同一后台两个入口指向同一页，观感重复。

用户要求：**删掉上面的「AI 工作台」，把下面的「AI 数字员工中心」改名为「AI 工作台」**。

## 二、改动清单

| 文件 | 改动 |
|---|---|
| `templates/merchant/layout.html` | ① 删除「固定快捷」区的「AI 工作台」整块（5 行）；② 组内首项「AI 数字员工中心」→「AI 工作台」；③ 组头 `menu-home` 的 tooltip「进入 AI 数字员工中心」→「进入 AI 工作台」 |
| `templates/merchant/ai/workbench.html` | 页面 H1 / `<title>` / 面包屑 / 两处注释 共 5 处「AI 数字员工中心」→「AI 工作台」 |
| `templates/merchant/ai/pipeline.html` | `<title>` 与 `<h1>`「AI 数字员工中心」→「内容创作流水线」（该页在侧栏就叫「内容创作流水线」，原名是旧遗留） |

**未改动**：`ai/automation.html`、`ai/config.html` 里「AI 数字员工中心 · XX页」只是源码注释，不影响用户可见文案；
`ai/pipeline.html` 里的 JS 注释亦未动。

## 三、验证

| 项 | 结果 |
|---|---|
| 模板完整性 | 三个文件用 unified diff 逐行核对：**仅上述改动，零副作用**（diff 输出只有 3 个 hunk） |
| 行尾保持 | 二进制读写（`read_bytes`/`write_bytes`），layout 的 **CRLF 541 处保持不变**、workbench 的 LF 1750 处保持不变、pipeline 的 CRLF 保持不变 |
| 侧栏结构（JS 探针实测） | 固定快捷区：运营大屏 / 经营分析 / 门店业绩排行 —— **「AI 工作台」已不在**；业务域 8 个组：AI 内容自动化 组的组内首项 = **「AI 工作台」** |
| 链接唯一性 | 全侧栏指向 `ai/workbench` 的链接只剩 2 个：组头 `menu-home`（class 非 `nav-link`）+ 组内 `nav-link`「AI 工作台」 |
| 高亮行为 | 高亮脚本按 `group.querySelectorAll("a.nav-link")` 选最长前缀 → 组头的 `menu-home` **不参与高亮**，故停在 AI 工作台页时只有组内首项高亮，**不会双重高亮** |

## 四、发版执行

| 项 | 值 |
|---|---|
| 新 jar sha256 | `0de537b3231fd45f394f0fe774286dc823274b3db43c3dad7355db1797bc5374` |
| 生产旧 jar sha256 | `d0f645e620ef16906199261de01682bb5c58f5c63f7316661e5cf9fb34c42e04`（12:49 部署） |
| 门禁 | **GATE_EXIT=0**，`tests=545 reports=60 bad=0 new=0`，金额断言 16/16。**未用 ALLOW_PEAK**（13:30 不在禁止时段） |
| 部署 | `RESULT=merchant PASS`、`VERDICT=ALL_PASS`、无回滚，TS=`20261214_133034`，LIVE_SHA 与本地一致，ACTIVE=active、health/login 200、LOG_ERR=0 |
| 回滚点 | `/opt/lenscabin/mod-merchant.jar.bak.20261214_133034`（双份） |

### 发版后验收（生产 jar 内实测）

| 项 | 结果 |
|---|---|
| workbench 页 | `<h1>AI 工作台` ✅ |
| pipeline 页 | `<title>内容创作流水线` ✅ |
| layout 里「AI 工作台」 | **2 处**（组头 tooltip + 组内首项）—— 固定快捷里的那份已删 ✅ |
| layout 里「AI 数字员工中心」残留 | **0** ✅ |
| 固定快捷里的 `nav-link-top` 指向 ai/workbench | **0** ✅ |
| 服务状态 | merchant active、NRestarts=0、错误 0；`/merchant/ai/workbench` 返回 302（未登录跳登录，正常） |

日志：`_tools/_build_merchant_ai_rename_20261214.log`、`_tools/_gate_merchant_ai_rename_20261214.log`、
`_tools/_deploy_merchant_ai_rename_20261214.log`

## 五、遗留说明

- 模板目录里存在**大量 `.bak` 遗留文件**（admin 9 个、merchant 1 个等），它们会被打进 jar 增大体积。
  与本次改动无关，未处理 —— 需要清理的话请告知。
