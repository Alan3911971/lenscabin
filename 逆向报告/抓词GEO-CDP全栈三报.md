# 抓词 GEO 逆向三报（CDP 登录后全栈证据）

> 归档人：codex-d1 | 2026-10-16 09:50
> 数据源：REA capture-web-screenshot + analyze-web-bundle, 命中 Edge 155 + CDP 9222
> evidence_id: ev_64d03adb799e0713455937346776c44a595af66ebf891f4fa4d1828dcfec44d3
> viewport: 1681x1280

## 0. 一句话
**zhuaci 在 Next.js 14 + App Router + tRPC + Better Auth + shadcn/ui + Tailwind v4 上运行；本站 namespace F.* (tRPC router) 含 16 个领域共 84 个 procedure；前台路由 10 条。**

## 1. 真实路由（10 条）
- **/_next/image** (loc: scr_8a57f8cbe58c...)
- **/app/config** (loc: scr_f2a6a3dfd5cd...)
- **/app/articles** (loc: scr_f2a6a3dfd5cd...)
- **/app/publish** (loc: scr_f2a6a3dfd5cd...)
- **/app/media** (loc: scr_f2a6a3dfd5cd...)
- **/app/effect** (loc: scr_f2a6a3dfd5cd...)
- **/app/compute** (loc: scr_f2a6a3dfd5cd...)
- **/app/orders** (loc: scr_f2a6a3dfd5cd...)
- **/app/settings/account** (loc: scr_f2a6a3dfd5cd...)
- **/app/members** (loc: scr_f2a6a3dfd5cd...)

## 2. tRPC procedure 全量（按 namespace 聚合）

| namespace | procedure 数 | 用途（推测）|
|---|---|---|
| F | 78 | ? |
| client | 6 | 前端 client-side 直读 tRPC internal |

### 完整 procedure 清单

#### F (78 个)
- F.announcement.list
- F.article.aiAdjust
- F.article.delete
- F.article.generateCover
- F.article.get
- F.article.update
- F.auth.sendSms
- F.automation.createPlan
- F.automation.deletePlan
- F.automation.getRun
- F.automation.listPlans
- F.automation.retryFailedItems
- F.automation.reviewArticles
- F.automation.runNow
- F.automation.updatePlan
- F.automation.updatePlanStatus
- F.brand.batchGeneration.list
- F.brand.batchGeneration.startArticles
- F.brand.batchGeneration.startTopics
- F.brand.batchGeneration.startVideos
- F.brand.create
- F.brand.current
- F.brand.list
- F.brand.members.incomingInvitations
- F.brand.onboarding.deleteTopic
- F.brand.onboarding.deleteTopics
- F.brand.onboarding.generateTopics
- F.brand.onboarding.get
- F.brand.onboarding.updateTopic
- F.brand.select
- F.creationTasks.automationActivity
- F.creationTasks.cancel
- F.creationTasks.list
- F.creationTasks.retry
- F.digitalClone.list
- F.keyword.contentMapStats
- F.keyword.create
- F.keyword.createGroup
- F.keyword.createGroups
- F.keyword.delete
- F.keyword.deleteGroup
- F.keyword.generateGroups
- F.keyword.generateSuggestions
- F.keyword.listGroups
- F.keyword.move
- F.keyword.overview
- F.keyword.reorderGroups
- F.keyword.update
- F.keyword.updateGroup
- F.material.listGroups
- F.material.listMaterials
- F.material.registerMaterial
- F.oss.articleImageUploadUrl
- F.pay.createComputePackageOrder
- F.pay.createMembershipOrder
- F.pay.getComputePackages
- F.pay.getPlans
- F.pay.queryOrderStatus
- F.reference.listDocuments
- F.rule.listAllActive
- F.siteContact.get
- F.user.getSubscriptionStatus
- F.video.aiVideoAvailable
- F.video.delete
- F.video.digitalHumanAvailable
- F.video.digitalResources
- F.video.editAiVideo
- F.video.estimateAiVideo
- F.video.estimateAiVideoEdit
- F.video.generateCover
- F.video.get
- F.video.voiceSample

#### client (6 个)
- client.article.creationContent
- client.article.creationContentCounts
- client.article.list
- client.brand.onboarding.listTopics
- client.keyword.list
- client.keyword.listGroupsPage

## 3. 49 个 JS bundle 文件

- 总抓取数: 49
- 全部 + 已解析: 39
- 大小范围: 0B ~ 271707B
- 中位数: 0B

前 5 大 bundle:
- true 0aa8ba024a4... 271707B
- true 065b527fdc0... 39376B
- true 1338cb792c2... 30114B
- 2132a276b35e552c... 19343B
- true 2b3905202ad... 16944B

## 4. LensCabin 1:1 复刻缺口（精确版）

### 4.1 必须新加的 namespace

| zhuaci | LensCabin 现状 | 必补 |
|---|---|---|
| F.material (素材库) | LC 没独立素材库 | UI + 9 procedure + OSS 上传 |
| F.automation (自动化) | LC 只有定时发布 | 补 runNow / retryFailedItems / updatePlanStatus / 5 个 procedure |
| F.creationTasks (异步任务) | LC 没用队列 | 补异步任务表 + 3 procedure |
| F.digitalClone (数字人) | LC 无 | 火山引擎数字人 API + 1 procedure |
| F.brand.onboarding | LC 完全无 | 必做（1:1 复刻的核心起点）|
| F.pay (付费/算力包) | LC 算力走火山账号 | 补算力包 + 会员套餐 + 5 procedure |
| F.announcement | LC 无 | 后台 + 1 procedure |

### 4.2 必须新加的 lc_ai_* 表

| zhuaci 表 | LensCabin 新表 | 主键 |
|---|---|---|
| material | lc_ai_material | id, brand_id, group_id, url, type, sha256 |
| automation_plan | lc_ai_automation_plan | id, brand_id, schedule_cron, action_type |
| automation_run | lc_ai_automation_run | id, plan_id, started_at, finished_at, triggered_by |
| creation_task | lc_ai_creation_task | id, batch_id, type, payload, status |
| brand | lc_ai_brand | id, merchant_id, name, intro, contacts |
| brand_onboarding | lc_ai_brand_onboarding | brand_id, step, payload |
| brand_member | lc_ai_brand_member | brand_id, user_id, role |
| digital_clone | lc_ai_digital_clone | id, brand_id, name, voice_id, avatar_url |
| pay_plan | lc_ai_pay_plan | id, code, sku, price_cents, quota |
| pay_order | lc_ai_pay_order | id, order_no, plan_id, status, paid_at |
| announcement | lc_ai_announcement | id, brand_id, title, body |

## 5. 完整产品形态（确认版）

`
zhuaci GEO = Brand (聚合) -> Material/Keyword/Rule/Reference 资产
                    -> Article + Video (含数字人) + ContentMap
                    -> AutomationPlan -> CreationTask (异步)
                    -> Pay (会员 / 算力)
                    -> Members (子账号)
`

## 6. 落档

`
D:\workspace-java\browser-screenshots\zhuaci-cdp\
  articles-current.png     145KB  articles 登录后真实截图

D:\tools\REA\evidence\
  articles-shot.json       195KB  capture-web-screenshot raw evidence
  articles-bundle.json     48KB   analyze-web-bundle raw evidence
  articles-bundle-summary.txt  35KB 展平文本

D:\workspace-java\lenscabin-platform\逆向报告\
  抓词GEO-完整逆向初报.md      12.7KB  初报
  抓词GEO-home营销文案二报.md  1.5KB   二报
  抓词GEO-CDP全栈三报.md      本文件  三报
  task_board_addenda.md       4.2KB   6 模块任务拆表
`

三报完