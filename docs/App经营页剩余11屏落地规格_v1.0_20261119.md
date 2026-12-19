# 店员端 App「经营」页剩余 11 屏 + `s-mkt` 演示条 · 落地规格 v1.0

> **来源**：software-architect 产出（纯只读实读源码，标 `文件:行号`），主理人裁掉两项越界建议后落盘。
> **落盘时间**：2026-11-19 15:10
> **基准 commit**：`d01ba1bb`（第一批三屏已接真实数据并双推 NAS + GitHub）
> **状态**：规格已定，可实施。标注「主理人裁决」处为本轮拍板结论。
> **⚠️ 本批禁止重跑 `_tools/split_app_pages.py`**（会注入未跟踪 WIP `split-src/pay-qr.html`），双份一致靠定向 `cp` 维护。

---

## 0. 现状三条实读结论

### ① 11 个占位屏不是「空 pane 等填」，是「目录被拦 + 深链静态横幅」

`_app_v2/split-src/biz.html` 中 11 屏全为 `<div class="scroll"><div class="scr-wip">功能开发中…</div></div>`（每屏占 3 行，全文件 `scr-wip` 33 处 = 11 屏 × 3 行）。

| 屏 id | biz.html 行号 |
|---|---|
| `s-mktflow` | 149 |
| `s-mktc` | 200 |
| `s-mktnew` | 208 |
| `s-mktaudit` | 216 |
| `s-mktpub` | 224 |
| `s-mktbuy` | 232 |
| `s-mktgap` | 240 |
| `s-box` | 248 |
| `s-boxdraw` | 256 |
| `s-deco` | 383 |
| `s-charge` | 484 |

（架构师原文按 `scr-wip` 块起始行给出 146/197/205/213/221/229/237/245/253/380/481；主理人以 `grep -n 'class="scr-wip"'` 实测得 149/200/208/216/224/232/240/248/256/383/484 —— **两套行号差 3 行（前者是屏起始行，后者是 `scr-wip` 所在行）**，实施时以 `grep -n` 实测为准。）

**两个拦截点都要改**：
- `page-biz.js` 的 `BATCH3` 名单含 11 屏 → `markAll()`（`:133-171`）给 `s-all` 目录入口打 `data-pending`，捕获阶段（`:209-222`）拦点击弹「第 N 批做，App 还没接」。
- 11 屏本体全部零 JS 渲染、零脚本监听 `screen:enter`；`s-mktnew/mktaudit/mktpub` 顶栏 `mnH1/mnNo/maH1/maNo/mpNo`（`:206/:214/:222`）也零 JS 消费。

### ② `s-mkt` 假数据是**真机真实暴露面**，不是死角

- `biz.html:112-145` 是 `s-mkt` 营销概览；`:117-120` 写死「这一屏是演示版式…都是写死的示例」；`:122-126` 写死「进行中 2 / 满 800 减 100 / 学生配镜套餐 ¥399」；`:128`「活动全流程 3」；`:133`「营销工具 10」。该屏零脚本渲染。
- **暴露路径**：`page-biz.js:89` 把 `mkt` 列在 BATCH3，`s-all` 入口会被置灰拦截 —— **但工作台 hub `biz.html:62` 的 `data-go="mkt"` 是 `.hub` 卡片、不在 `s-all` 内 ⇒ 不受 `markAll()` 影响，点进去直接看到假活动**。
- 实读确认写死假数据不在生产库：`lc_coupon/lc_flash_sale/lc_group_buy` 无「满 800 减 100」「学生配镜套餐 ¥399」这类记录。
- 写死计数与实际已不符：`:133` 写「营销工具 10」但该屏实际有 13 个 `.entry` ⇒ 数字早已过期。

### ③ 一处文档漂移（会让人找错文件）

`docs/App开发计划_基于预览稿_v1.md:28` 把 `mktflow` 归到 `ai.html`，但真源 `_app_v2/_nav_map.json:272-275`、`_app_v2/split/screens.js:4` 的 `NAV_SCREENS`、`biz.html` 实体屏三者一致都是 **`biz.html`**；`ai.html` 无 `s-mktflow` 实体屏。
⇒ **本批改动全部落在 `biz.html` 及其 `page-*.js`，不要去 `ai.html` 找 mktflow。** 文档债单独立项，本批不改文档。

---

## 1. 11 屏分档

判据：数据源是否齐备 / 是否需先定产品口径 / 是否需先补数据模型。

### 档 A｜数据源齐备，可照第一批模板直接接（4 屏）

| 屏 | 实体 / 表 | 仓储 | 现状端点 |
|---|---|---|---|
| `s-box` 开盲盒 | `BlindBox`(`lc_blind_box`)、`BlindBoxPrize`、`BlindBoxRecord` | `BlindBoxRepository:8-10`（`findByStoreIdOrderByCreatedAtDesc` / `findByStoreIdAndStatus` / `countByStoreIdAndStatus`）、`BlindBoxPrizeRepository:7-8`、`BlindBoxRecordRepository:7-10` | PC **零控制器**（`BlindBoxService.openBox()` 无 HTTP 出口）；App 零端点 |
| `s-deco` 店铺装修 | `StoreDecoration`(`lc_store_decoration`) | `StoreDecorationRepository:9-10` | PC `MerchantDecorationController:29-191`（GET `/merchant/decorations`；`:11-15 currentDecoration()` 优先 PUBLISHED 再回落全部）；写操作走 session |
| `s-charge` 知遇会员 | 无独立实体，是 **6 个子态聚合屏**（`data-zt`） | — | App 已有：`MerchantFissionAppApiController:43-266`（`/fission/withdraws` GET list/detail + POST pay/reject）、`MerchantAppFinanceController:90/176/244`、`MerchantAppBoardController:52`、`MerchantAppReadController:1121`（members） |
| `s-mktflow` AI 营销 | `AiMarketingSkill`(`lc_ai_marketing_skill`，**无 storeId**，全局技能表）、`AgentTask`(`agent_type='MARKETING'`) | `AiMarketingSkillRepository:9-12`（无按门店方法） | PC `MerchantAiMarketingController:406-430`（`JdbcTemplate` 查 `lc_agent_task WHERE store_id=? AND agent_type='MARKETING' LIMIT 20`）、`:433 channels` |

**实体字段实读**（实施时直接用）：
- `BlindBox`：`id / storeId / title / description / coverImage / status(DRAFT|ACTIVE|ENDED|CANCELLED) / startTime / endTime / minOrderAmount(BigDecimal) / maxOpenPerPerson(int) / createdAt / updatedAt`
- `BlindBoxPrize`：`id / blindBoxId / prizeType / prizeName / prizeValue(BigDecimal) / discountRate(BigDecimal) / totalQuantity(int,0=不限) / usedQuantity(int) / probability(BigDecimal) / dailyAmount(int,分) / totalDays(int) / status(ACTIVE|DISABLED|EXHAUSTED) / physicalProductId / createdAt`
- `BlindBoxRecord`：`id / blindBoxId / prizeId / memberId / storeId / orderId / prizeType / prizeName / prizeValue(BigDecimal) / discountRate(BigDecimal) / status(PENDING|CLAIMED|EXPIRED|USED) / consumedAmount(BigDecimal) / claimedAt / expiredAt / createdAt`
- `StoreDecoration`：`id / storeId / templateName / layoutConfig(JSON) / primaryColor / secondaryColor / backgroundColor / bannerImage / logoImage / homeModules(JSON) / status(DRAFT|PUBLISHED) / publishedAt / createdAt / updatedAt`
- `AiMarketingSkill`：`id / skillId / skillName / skillDescription / category / systemPrompt / inputParams / outputFormats / priority(int) / status(int) / createdAt` —— **无 storeId，不得按门店过滤、不得显示「本店 N 个技能」**

**`s-charge` 特别注意**：`biz.html:46/50-54` 工作台六格、`s-mkt:140`、`s-fin:273/278`、`s-all:445/453/458` 共 12 处 `data-go="charge" data-zt="members|settle|fission|withdraw|pay"`。`data-zt` 只出现在 `screens.js:7` 的 `EXTRA` 参数表（`paramsFrom():25-33` 会塞进 `screen:enter.detail.params.zt`），**全仓零 JS 读 `params.zt`** ⇒ 六个入口现在落到同一块静态横幅。

### 档 B｜数据源齐备但需先定「名称/范围」口径（1 屏）

`s-mkt` 营销概览 —— 三个第一批接口的 `runningCount` 已现成（`MerchantAppMarketingController:141/191/240`），`AppApi.coupons/flashSales/groupBuys` 已登记（`app-core.js:419-427`）。见 §4 选型。

### 档 C｜后端零流程模型，本批只能做「诚实空态 + 去电脑端真话」（4 屏）

| 屏 | 实读证据 | 本批做法 |
|---|---|---|
| `s-mktc` 活动中心 | 全仓**无统一活动主表**：`entity/` 下只有 `AgentWorkflow`（工作流，非活动）、`StorePromotion`(`lc_store_promotion`，mod-admin + DashboardService/StoreFrontService 用，与第一批三接口不同源)、`AiMarketingSkill`；`grep -rln "mktaudit\|mktpub\|活动审核\|活动发布\|五步向导\|活动中心" --include=*.java` = **0 命中** | C1 端点返回三类真实活动聚合 + 如实说明「完整流程在 PC」 |
| `s-mktnew` 新建活动 | PC 写是 `MerchantCouponController:34 /save`、`MerchantFlashSaleController:36 /save`、`MerchantGroupBuyController:36 /save`（session 鉴权），**App 端一个写都没有** | 不做写，只给「去电脑端」真话 |
| `s-mktaudit` 活动审核 | 全仓无审核状态机 / 审核表 | 不做写、不摆假待审列表 |
| `s-mktpub` 发布 | 无发布流水表 | 不做写 |

**「商业化整套不做」红线核查（架构师实读结论）**：
- 红线原文 `LensCabin全端设计文档.md:38`：「内容分发模块纯分发：生产→审核→发布→回流。商业化整套不做——点数/流量包/购买/充值/续费/额度等字样在分发语境禁用。平台只保留 6 个：抖/快/小红书/B站/头条号/视频号」。
- **对这 11 屏不直接相关**：它们是营销活动流程，不是内容分发的「审核→发布→回流」，也不涉及那 6 个平台；六个禁用字样在 `biz.html` 现有 markup 里一个都没有。
- **两处必须守住的边界**：
  - `s-mktpub` / `s-mktaudit` 文案**不得**写成「内容发布 / 分发审核」（踩内容分发语境），写「营销活动发布 / 活动审核」；
  - `s-charge` 是知遇会员 297 模式（红线 `:41` 明确的业务 A），**不是**点数/额度商业化；但**不得新造「充值」「额度」字样**（`s-charge` 顶栏 `:482` 是「收款流水」，安全）。

### 档 D｜第 4 批 C 端承接，本批只换批次说明（3 屏）

`docs/App开发计划_基于预览稿_v1.md:71` 原文：「**第 4 批（C 端承接 + 演示态）**：cact / cgroup / corder（锁库存 15 分钟）/ cpaid、**mktbuy 购买闭环、mktgap 还差什么、boxdraw 开盒瞬间**。**与 App 交付分开排期**——它们是营销活动的顾客承接端，营销活动没上线，做出来没人用。**触发条件：第 3 批营销功能上线后**。」
同文档 `:49`：「**预览稿自己标注的三处「接口未实装/只登记」：开盲盒（开奖接口未实装）…功能点亮必须等后端实装，不许做成假数据上线**」。

⇒ `s-mktbuy` / `s-mktgap` / `s-boxdraw` 本批**只把 `scr-wip` 换成如实的批次说明，不接数据、不造功能**（`s-boxdraw` 的开盒动画依赖 `BlindBoxService.openBox()` 无 HTTP 出口，做出来必是假动画）。

**档位汇总**：A=4（box/deco/charge/mktflow）、B=1（s-mkt）、C=4（mktc/mktnew/mktaudit/mktpub）、D=3（mktbuy/mktgap/boxdraw）= **12 处改动**（11 占位屏 + `s-mkt` 演示条）。

---

## 2. 后端接口清单（9 个只读 GET，零写）

**统一约定（照第一批 `MerchantAppMarketingController` 逐条沿用）**：
- 挂载 `/merchant/api/app/**`，由 `MerchantAppAuthInterceptor` 做 token 鉴权；
- `storeId` **只取** `MerchantAppContext.currentStoreId()`，null 直接抛，**绝不回落默认门店、绝不接受前端传 storeId**；
- 响应骨架复用 `ok()`：`{success, storeId, hasData, total, list[], generatedAt, truncated, emptyReason, scopeNote}`；失败用 `fail()` + `AppErrorText.safe(e, 屏名, 兜底)`；
- **`hasData:false` 必给空 list + 一句人话 `emptyReason`；不补 0、不编活动名/金额、不用设计稿数据**；
- 状态中文与 `running` **服务端算**，复用第一批的 `isLiveStatus/inWindow/running/statusCn/statusNote`，前端只显示；
- `BigDecimal` 原样输出、null 就是 null；`MAX_ROWS=200` + `truncated`；
- 权限一律 **`@RequireAppRole(MANAGER)`**（与经营页及第一批同档）；
- 403 由拦截器统一返回 `{success:false,code:403,message}`，前端原样贴、不预判角色；
- **全部 GET，零 POST/PUT/DELETE、零写表**。

> **主理人裁决**：第一批的 `isLiveStatus/inWindow/running/statusCn/statusNote` **必须抽成包内共享工具**（如 `AppMarketingStatus`），两个 Controller 共用同一份实现，**禁止复制粘贴** —— 口径唯一性是本项目的硬要求（第一批 `:46-48` 注释已明确此意图）。

| # | HTTP | 响应字段（除通用骨架） | 数据源 | 权限 | 写 |
|---|---|---|---|---|---|
| A1 | `GET /merchant/api/app/blind-boxes` | `list[]{id,title,description,coverImage,status,statusCn,startTime,endTime,minOrderAmount,maxOpenPerPerson,prizeCount,recordCount}`、`activeCount`、`total` | `BlindBoxRepo.findByStoreIdOrderByCreatedAtDesc` + `countByStoreIdAndStatus` + `BlindBoxPrizeRepo.findByBlindBoxId` + `BlindBoxRecordRepo.countByBlindBoxId` | MANAGER | 无 |
| A2 | `GET /merchant/api/app/blind-boxes/{id}/prizes` | `list[]{id,prizeType,prizeName,prizeValue,discountRate,totalQuantity,usedQuantity,probability,status}`、`boxId`、`boxTitle` | `BlindBoxRepo.findById` 后**校验 `box.storeId == 当前 storeId`**（跨店拒绝），`BlindBoxPrizeRepo.findByBlindBoxIdAndStatus` | MANAGER | 无 |
| A3 | `GET /merchant/api/app/blind-box-records` | `list[]{id,blindBoxId,prizeName,prizeType,prizeValue,status,consumedAmount,claimedAt,createdAt}`、`total` | `BlindBoxRecordRepo.findByStoreIdOrderByCreatedAtDesc` | MANAGER | 无 |
| A4 | `GET /merchant/api/app/decorations` | `list[]{id,templateName,primaryColor,secondaryColor,backgroundColor,bannerImage,logoImage,homeModules,status,publishedAt,createdAt}`、`currentId`（照 `MerchantDecorationController:11-15`：优先 PUBLISHED、否则最近一条、都没有给 `null`）、`publishedCount` | `StoreDecorationRepo.findByStoreIdOrderByCreatedAtDesc` + `findByStoreIdAndStatusOrderByCreatedAtDesc(storeId,"PUBLISHED")` | MANAGER | 无 |
| A5 | `GET /merchant/api/app/marketing/tasks` | `list[]{id,title,status,tokens,startedAt,completedAt,error}`、`total` | 照 `MerchantAiMarketingController:406-430` 口径：`lc_agent_task WHERE store_id=? AND agent_type='MARKETING' ORDER BY id DESC LIMIT 20`（**用命名参数 + currentStoreId，不用 session**） | MANAGER | 无 |
| A6 | `GET /merchant/api/app/marketing/skills` | `list[]{skillId,skillName,skillDescription,category,status,priority}`、`total`、**`scopeNote` 必须写明「平台级技能目录，非本店数据」** | `AiMarketingSkillRepo.findAllByOrderByCategoryAscPriorityAsc()`（**该表无 storeId ⇒ 不得按门店过滤**） | MANAGER | 无 |
| A7 | `GET /merchant/api/app/zy/overview` | `pendingWithdrawCount`、`pendingWithdrawAmount`、`today{…}`、`month{…}`、`hasFissionData`、`emptyReason` | `MerchantFissionAppApiController:70-97`（`list(status=PENDING)` 的 `pendingCount/pendingAmount`）+ `MerchantAppFinanceController:244 finance/overview` | MANAGER | 无 |
| B1 | `GET /merchant/api/app/marketing/overview` | 见 §4 | 三个主表 + 共享 status 工具 | MANAGER | 无 |
| C1 | `GET /merchant/api/app/marketing/activities` | `sections[]{kind,label,total,runningCount,list[]}`（kind = `COUPON/FLASH/GROUP`）、`instancePending`、`couponRecordUsed`、`emptyReason` | 复用第一批三个 `findByStoreIdOrderByCreatedAtDesc` + `GroupBuyInstanceRepo.findByStoreIdOrderByCreatedAtDesc` + `CouponRecordRepo.findByStoreIdAndClaimedAtDesc`。**口径照 `MerchantMarketingDashboardController:53-91`，只搬只读汇总** | MANAGER | 无 |

> **A7 字段注记（2026-11-19 QA 独立回归后修订）**：§2 表格中 A7 `/zy/overview` 所列 `today{…}/month{…}/hasFissionData` 为早期规划字段，源码与前端均未实现（QA 回归实测命中 0）。按 §7 裁决 #2，A7 实际只给「裂变会员与提现摘要」四个字段：`pendingWithdrawCount / pendingWithdrawAmount / memberCount / scopeNote`（源码 `MerchantAppBizController:440-470`，前端 `page-bizrest.js:421-423`，二者自洽）。收款流水、对账单、会员余额、储值走各自既有端点，A7 不重复造。本注记说明表格与实际实现的差异，非源码缺陷。

**`s-charge` 六子态不新建端点**：复用既有 `AppApi.fissionWithdraws`(`app-core.js:267`)/`fissionWithdraw`(`:268`)/`payments`(`:342`)/`settlements`(`:348`)/`financeOverview`(`:354`)/`boardStats`(`:376`)/`members`。

**路径防撞（已实读）**：`/merchant/api/app/` 下已有 `coupons/flash-sales/group-buys`（第一批）、`board/stats`、`payments/settlements/finance/*`、`fission/*`、`products*`、`members`、`todo` 等；上表 9 个路径全不冲突。

---

## 3. 前端改造点

### 3.1 `biz.html`（`split-src/` 与 `split/` 两份逐字同步）

11 个 `.scr-wip` 块 → 按档替换为容器，命名照第一批 `cpList/fsList/gbList` 风格：

| 屏 | 替换后容器 id | 顶栏/假按钮处置 |
|---|---|---|
| `s-mktflow` | `mfList` + `mfScope` | `:147 data-act="mf-rule"` **必须换掉**（`screens.js:110` WIP 表 `'mf-rule':1` 会弹「功能开发中，敬请期待」；规则模式无后端）⇒ 去掉或改静态文案 |
| `s-mktc` | `mcList` | `:198 data-go="mktnew"` 保留导航，点击给「去电脑端」真话 |
| `s-mktnew` | `mnList` | `:206 mnH1/mnNo` 不再写死，脚本按实际填 |
| `s-mktaudit` | `maList` | `:214 maH1/maNo` 同上 |
| `s-mktpub` | `mpList` | `:222 mpNo` 同上 |
| `s-mktbuy` | `mbList` | `:230` 保留（导航非假按钮） |
| `s-mktgap` | `mgList` | 同上 |
| `s-box` | `bxList` | `:246 data-bxact="pause"` **死按钮**（WIP 集合无 `bxact`、全仓零 JS 消费，点了完全没反应）⇒ 去掉或改真导航 |
| `s-boxdraw` | `bdList` | `:254 data-bxact="replay"` 同上，开盒动画无 HTTP 出口 ⇒ 去掉 |
| `s-deco` | `dcList` | `:381 dcCnt` 由脚本填真实 `total` |
| `s-charge` | `zyPane`（按 `params.zt` 分六段） | `:482`「收款流水」是既有真屏 `s-paylist`，保留 |

⚠️ `data-dct`（`s-all:429-432` 四个装修子入口 `tpl/page/media/conf`）**全仓零 JS 消费**，且 `StoreDecoration` 只有 `layoutConfig/homeModules` 一份 JSON、无四个独立数据源 ⇒ 本批**不实现四个子页签**，四入口统一落 `s-deco` 单屏并如实说明「只接了装修方案列表」。

⚠️ `s-mkt` 演示条（`:117-126`）整块删除；`:122 <em>2</em>`、`:128 <em>3</em>`、`:133 <em>10</em>` 改成 `<em id="mkRunN">—</em>` / `<em id="mkFlowN">—</em>` / `<em id="mkToolN">—</em>`，由脚本按真实 `runningCount` 与 DOM 内 `.entry` 数现算（照 `page-biz.js:110-129 syncCounts()` 的「不写死计数」规矩）。

### 3.2 新增 2 个脚本（`split-src/` 与 `split/` 各一份）

- **`page-mktrest.js`**：接管 `s-mkt / s-mktc / s-mktnew / s-mktaudit / s-mktpub / s-mktbuy / s-mktgap / s-mktflow` 共 8 屏（B1+C1+A5+A6）。
- **`page-bizrest.js`**：接管 `s-box / s-boxdraw / s-deco / s-charge` 共 4 屏（A1-A4、A7 + `params.zt` 路由）。

两者结构照 `page-mktops.js`：`CFG` 表（screen/box/api）、每屏独立状态、`shell()` 统一加载/失败/空态、`load()` 进屏无条件重拉、`foot()` 口径说明、`subNote()` 说明「只接了什么」。

每个脚本必须做到 6 点：
1. `AppToken.get()` 守卫（照 `page-mktops.js:33-37`）；
2. 监听 `screen:enter`（`:363-370`）；
3. 深链补一次（`:372-382`）；
4. **捕获阶段**拦「新建/审核/发布/暂停」类按钮换真话（`:339-347` 先例，注意 `s-mkt` 顶栏是 `data-go` 不是 `data-mknew`，需单独拦并 `stopPropagation`）；
5. 状态中文用服务端 `statusCn`、金额用 `F.money()`、null 显示「—」（`:62-64`）；
6. **不碰 `screens.js`**（它是生成产物且带手工 WIP 补丁）。

### 3.3 `app-core.js`

在 `AppApi` 里（`:419-427` 第一批三个方法之后）登记 9 个 GET，全部 `request('/merchant/api/app/...')`，每个上方照 `:411-418` 写注释（★只读 / ★MANAGER / ★空态口径 / ★服务端算状态）。**不改 `request()` 本体**（`:71-108`）。

### 3.4 `page-biz.js`

- `READY`（`:31-82`）：加**真正接了真数据**的 key：`mktflow / box / deco / charge / mktc / mkt`（6 个）。`mktnew / mktaudit / mktpub / mktbuy / mktgap / boxdraw` **留在 BATCH3** —— 它们只做诚实说明、没有真数据，标「第 3/4 批」比放行更诚实。
  ⇒ **判据是「是否接了真数据」而非「是否有脚本」**，必须在注释里写明理由，否则会出现「屏做完了却点不进去」的反向假象。
- `BATCH3`（`:88-95`）：同步删掉移入 READY 的 key，照 `:90-91` 处理 coupon/seckill/groupbuy 的先例。
- `markAll()` 的 `allnote` 文案（`:166-168`）已过期（没提第一批三屏），本批顺手补上。

### 3.5 双份同步（**本批最容易踩的坑**）

- 两个新 `page-*.js` 必须在 `split-src/` 与 `split/` **各放一份**，并在两份 `biz.html` 的 `<script>` 区（`:502-513` 末尾）**手工各加一行** `<script src="page-mktrest.js?v=…">` / `page-bizrest.js`。
- **不能靠 `EXTRA_SCRIPTS`**（`:110-112` 连第一批 `page-mktops.js` 都没登记），**更不能重跑 `split_app_pages.py`**。
- 交付前逐文件 `cmp -s split-src/X split/X` 校验 + `node --check` 两份 JS。
- 新脚本落地后 `split-src/` 会多 2 个未跟踪文件 —— **统一提交时必须纳入 git 跟踪**（与 `page-mktops.js` 同理），否则将来无法靠 `git ls-files` 分辨真源。
- **严禁把 `_app_v2/split-src/pay-qr.html` 纳入提交**（未跟踪 WIP + 重建污染源）。

---

## 4. `s-mkt` 演示条替换方案

### ✅ 选**服务端 overview**（方案乙），四条理由

1. **口径唯一性**：「进行中」判定 `running = isLiveStatus(status) && now ∈ [start,end]` 集中在第一批 `MerchantAppMarketingController:329-333`（注释明说「三个端点复用同一份写法，避免口径漂移」）。前端聚合要在 WebView 里重写一遍时间窗比较，还要自行处理「ACTIVE 但 endTime 已过 ⇒ 已过期、running=false」，**必然漂移**。
2. **跨三类字段不同构**：`Coupon` 用 `title`，`FlashSale/GroupBuy` 用 `productName`，金额语义也不同。服务端出统一 `list[]{kind,name,statusCn,statusNote,startTime,endTime,amountLabel}`，前端不用写三套映射。
3. **计数与导航联动**：`:122/:128/:133` 三个写死数都要改真值；服务端一次返回 `runningCount / flowCount / toolCount`。
4. **性能**：三个接口各 `MAX_ROWS=200`（`:69-70` 注释「门店现场 4G，一次拉全量表会把首屏拖死」）。为一屏概览并发拉三份各 200 行浪费且更慢；overview 只回 `running[]`（≤10 条）+ 计数。

### B1 接口规格

`GET /merchant/api/app/marketing/overview`，类级 `MANAGER`，零写，`storeId` 只取 `currentStoreId()`。

响应（除通用骨架）：
- `runningCount`（三类 `running()` 之和）
- `running[]{kind(COUPON/FLASH/GROUP), id, name, statusCn, statusNote, startTime, endTime, amountLabel}`（≤10 条，按 `startTime`/`createdAt` 排序）
- `byKind{coupon:{total,activeCount,runningCount}, flash:{…}, group:{…}}`（复用第一批 `:140-141/:191/:240` 现成汇总）
- `flowCount`、`toolCount`
- `emptyReason`（三类全空时一句「本店还没有配置任何营销活动 · 可在电脑端商家后台创建」）
- `scopeNote`（照 `:72-73`：「只显示当前登录门店的数据；新建、编辑与结束活动仍需到 PC 商家后台，App 这一屏只读」）

**`amountLabel` 口径**（三类不同字段，服务端统一成一句人话）：
- COUPON → 「满 ¥{minAmount} 减 ¥{amount}」；`minAmount=0` → 「无门槛 ¥{amount}」
- FLASH → 「¥{seckillPrice}（原价 ¥{originalPrice}）」
- GROUP → 「¥{groupPrice}（{groupSize} 人团，原价 ¥{originalPrice}）」

### 入口处置：**保留导航 + 真实计数，不收敛**

`biz.html:129-143` 与 `s-all:429-448` 是同一套功能清单，删入口会让「全部功能」目录与营销屏对不上（`page-biz.js:14-15` 明确「删了就不知道 App 还缺什么」）。但要做三件事：
- `:122/:128/:133` 的 `<em>` 由脚本填真值；
- 指向本批只做诚实说明的屏（`mktaudit/mktgap`）点击给真话（「活动审核在电脑端商家后台，App 这一屏只读」），不是「功能开发中，敬请期待」；
- 10 个工具按钮中指向占位屏的（`box`、`charge:fission`）按 `data-pending` 口径保留置灰与批次提示；指向已接真数据的（`coupon/seckill/groupbuy/discount/pricezone`）不放灰。

---

## 5. App 端写操作逐项论证（红线要求）

| 动作 | 本批是否做 | 依据 |
|---|---|---|
| 新建活动 | **不做** | 后端零活动主表；PC 写走 `MerchantSessionUtils`（session），App token 拿不到 |
| 活动审核 | **不做** | 全仓无审核状态机 / 审核表，grep 0 命中 |
| 活动发布 | **不做** | 无发布流水表；且红线 `:38` 的「发布」是内容分发语境，别混 |
| 结算 | **不做** | `MerchantAppFinanceController:176 settlements` 是 GET 只读；`biz.html:315-317` 已明写「对账单由平台按 `lc_settlement` 出，门店端不能改、不能补」 |
| 暂停盲盒 / 重播开盒 | **不做** | `BlindBoxService.openBox()` 无 HTTP 出口；`docs:49`「开奖接口未实装…不许做成假数据上线」；`data-bxact` 是死按钮 |
| 知遇会员提现打款 / 驳回 | **已有，归 `s-cash`，不挪** | `MerchantFissionAppApiController:161/266` 是既有真写、`@RequireAppRole(MANAGER)`、真发起微信商家转账；`page-cash.js` 已接真数据、`page-biz.js:63` 已在 READY。`biz.html:331-334` 已写清「钱是知遇会员的」「没有 openid 就发不出去」「驳回必须填原因」 |

**判据统一引 `MerchantAppDiscountController` 类注释 `:26-31`**：「给一个改了不生效的开关，比不给更糟（门店会以为活动已经在跑）」；`:44-49`「截图抓到写死『生效中』是假数据」「命中量没数据源返回 `null` 并附 reason，绝不用 0 冒充」。

⇒ **9 个新端点全部 GET、零 POST/PUT/DELETE、零写表**。所有「新建/审核/发布/暂停」入口保留导航但给「去电脑端」真话，不摆假表单、不摆假待审列表、不留点了没反应的按钮。

---

## 6. 分批顺序与依赖

```mermaid
graph TD
    P["P0 口径拍板（§7 1-6）"] --> B1["批 1 · 后端 9 端点<br/>A1-A7 + B1 + C1"]
    P --> B2["批 1' · 前端骨架<br/>biz.html 12 处容器 + 2 个 page-*.js<br/>+ app-core.js 9 方法 + 双份 cmp"]
    B1 --> B3["批 2 · 档 A 接线<br/>box / deco / mktflow / charge"]
    B2 --> B3
    B1 --> B4["批 2 · s-mkt 演示条替换"]
    B2 --> B4
    B3 --> B5["批 3 · 档 C 诚实空态<br/>mktc 聚合 + 3 流程屏真话"]
    B4 --> B5
    B5 --> B6["批 4 · page-biz.js READY/BATCH3 同步<br/>+ 目录计数复核 + 契约自检"]
    P --> D["档 D（mktbuy/mktgap/boxdraw）<br/>★等第 3 批营销上线，本批只换批次说明"]
```

**可并行**：批 1（后端）与批 1'（前端静态容器 + 脚本骨架）互不依赖。
**必须先定口径才能动**：批 3 的 `mktc` 命名、`s-charge` 六子态、`s-deco` 四子页签、档 D 是否砍、权限档是否放宽。
**串行硬依赖**：`s-mkt` 演示条替换等 `marketing/overview`；`READY/BATCH3` 同步必须放最后（先有真数据再放行入口）。

---

## 7. 风险与待决

### 已由主理人关闭的（架构师原列 9 项中的 7 项）

| # | 原待决 | 裁决 | 依据 |
|---|---|---|---|
| 1 | 档 D 是否砍出范围 | **不砍**，只换如实批次说明 | 砍掉会让「全部功能」目录凭空少项，与 `page-biz.js:14-15` 的「删了就不知道 App 还缺什么」冲突；文档 `:97` 从未拍板，不替用户假定 |
| 2 | `s-charge` 六子态各呈现什么 | **按架构师倾向采纳**：`withdraw`→`fissionWithdraws`、`pay`→`payments`、`settle`→`settlements`/`financeOverview`、`members`→`members`、`fission`→`boardStats` 裂变 KPI；每段只显示该子态真实有的数据，无数据的给 `hasData:false` + 人话原因 | 全部复用既有真端点，零新增写；符合「不造空壳页签」 |
| 3 | `s-mktc` 是否名实相符 | **改名「营销活动汇总」+ 副标题如实说明**，不补流程模型 | 补流程模型是另一个量级；屏名与内容不符比慢做更糟 |
| 4 | `s-deco` 四个子入口 | **统一落 `s-deco` 单屏**，副标题说明「只接了装修方案列表」 | 实体只有一份 JSON，无四个独立数据源 |
| 5 | 权限档是否放宽到 OPERATOR | **不放宽，一律 MANAGER** | 同一屏内接口档位不一致更糟；放宽属产品授权面变更，未经授权不动 |
| 6 | `StorePromotion` 与三张主表是否同源 | **C1 不碰 `lc_store_promotion`** | **生产实查：`lc_store_promotion` 0 行**，且第一批三接口已逐字说明主表/记录表/实例表区别；无数据无口径，按已验证的三张主表设计 |
| 7 | 生产只读实查数字 | **已由主理人 2026-11-19 15:05 复核** | 见下表 |

**生产只读复核结果（主理人亲查，store_id=1）**：

| 表 | 行数 | 含义 |
|---|---|---|
| `lc_coupon` | 3 | 券三屏显示真实条目 |
| `lc_flash_sale` | 1 | 秒杀显示真实条目 |
| `lc_group_buy` | 2 | 拼团显示真实条目（两条都是 DRAFT） |
| `lc_store_decoration` | 1 | **装修屏有真实数据** |
| `lc_blind_box` | **0** | **盲盒屏上线即真实空态**，必须显示 `emptyReason`，绝不能摆三条假奖品 |
| `lc_blind_box_prize` | 0 | 盲盒奖品为空 |
| `lc_blind_box_record` | 0 | 盲盒记录为空 |
| `lc_store_promotion` | **0** | 与三张主表不同源，确认 C1 不碰它 |
| `lc_agent_task`（`agent_type='MARKETING'`） | 38 | AI 营销任务有真实历史 |
| `lc_ai_marketing_skill` | 50 | **全局技能目录**，不得显示「本店 50 个技能」 |

### 仍需产品/用户拍板（不阻断本批主体，仅影响文案措辞）

| # | 待决 | 本批处理 |
|---|---|---|
| 8 | 三个死按钮/假按钮改成什么文案、跳去哪 | **主理人裁决**：`data-act="mf-rule"`（规则模式无后端）**去掉**；`data-bxact="pause"` / `data-bxact="replay"`（零 JS 消费 + 无 HTTP 出口）**去掉**；`s-mkt` 顶栏 `data-go="mktnew"` 保留导航但捕获阶段拦下给「去电脑端」真话。不新造能力 |
| 9 | 文档债：`docs/App开发计划_基于预览稿_v1.md:28` 的 `mktflow` 归属（ai.html vs biz.html）漂移、`:67` 第 3 批判据与零流程模型不一致 | **本批不改文档**（改文档会扩大爆炸半径），建议单独立项 |

---

## 8. 一句话结论

**11 屏不是「有个空 pane」，是「目录被拦 + 深链静态横幅 + 零脚本零接口」；真正能照第一批模板直接接的只有 4 屏（box/deco/charge/mktflow），`s-mkt` 演示条因工作台 hub `biz.html:62` 可直达而是真实暴露面、必须连假数据一起换；另有 4 屏（mktc/mktnew/mktaudit/mktpub）后端零流程模型、3 屏（mktbuy/mktgap/boxdraw）属第 4 批 C 端承接且开奖接口未实装 ⇒ 本批只能做「只读真数据 + 如实空态 + 去电脑端真话」，9 个新端点全部 GET、零写；`s-mkt` 选服务端 overview 而非前端聚合（口径唯一性 + 4G 首屏）。**
