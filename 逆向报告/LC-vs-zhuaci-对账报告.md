# LC vs zhuaci 对账报告

归档: codex-d1 | 2026-10-16 10:20

## A. 现状摸清

LC 模板 6 个 (pipeline/monitor/config/automation/member/distribute) + launch, side nav 7 项完全对位 zhuaci 7 route.

Endpoint 已知 ~28 个，zhuaci 84 个; 覆盖率约 33%.


## B. namespace gap


| 维度 | zhuaci | LC 已知 | gap |
|---|---|---|---|
| F.material | 9 endpoint | 3 | 6 |
| F.keyword | 14 | ? part of 16 in AiCenterController | 待 grep |
| F.video | 10 | MerchantVideoController 有视频但无数字人 | 差数字人 1 个 |
| F.rule | 1 | 0 | 1 |
| F.reference | 1 | 0 | 1 |
| F.oss | 1 | 1(可能) | 0 |
| F.automation | 7 | 6 | 1 (runNow/retryFailedItems) |
| F.creationTasks | 3 | 0 | 3 |
| F.article | 7 | 在 AiCenter | OK |
| F.brand | 10 | 3 | 7 (含 onboarding 5 步) |
| F.digitalClone | 1 | 0 | 1 |
| F.pay | 5 | 3 | 2 (套餐/算力包模型) |
| F.user | 2 | 0 | LC 用商户体系可省 |
| F.auth | 1 | 0 | LC 用账号密码可省 |
| F.siteContact | 1 | 0 | 1 |
| F.announcement | 1 | 0 | 1 |
| client.* | 6 | in AiCenter | 部分 |

## C. namespace 全量清单


### F (72)

- `F.announcement.list`
- `F.article.aiAdjust`
- `F.article.delete`
- `F.article.generateCover`
- `F.article.get`
- `F.article.update`
- `F.auth.sendSms`
- `F.automation.createPlan`
- `F.automation.deletePlan`
- `F.automation.getRun`
- `F.automation.listPlans`
- `F.automation.retryFailedItems`
- `F.automation.reviewArticles`
- `F.automation.runNow`
- `F.automation.updatePlan`
- `F.automation.updatePlanStatus`
- `F.brand.batchGeneration.list`
- `F.brand.batchGeneration.startArticles`
- `F.brand.batchGeneration.startTopics`
- `F.brand.batchGeneration.startVideos`
- `F.brand.create`
- `F.brand.current`
- `F.brand.list`
- `F.brand.members.incomingInvitations`
- `F.brand.onboarding.deleteTopic`
- `F.brand.onboarding.deleteTopics`
- `F.brand.onboarding.generateTopics`
- `F.brand.onboarding.get`
- `F.brand.onboarding.updateTopic`
- `F.brand.select`
- `F.creationTasks.automationActivity`
- `F.creationTasks.cancel`
- `F.creationTasks.list`
- `F.creationTasks.retry`
- `F.digitalClone.list`
- `F.keyword.contentMapStats`
- `F.keyword.create`
- `F.keyword.createGroup`
- `F.keyword.createGroups`
- `F.keyword.delete`
- `F.keyword.deleteGroup`
- `F.keyword.generateGroups`
- `F.keyword.generateSuggestions`
- `F.keyword.listGroups`
- `F.keyword.move`
- `F.keyword.overview`
- `F.keyword.reorderGroups`
- `F.keyword.update`
- `F.keyword.updateGroup`
- `F.material.listGroups`
- `F.material.listMaterials`
- `F.material.registerMaterial`
- `F.oss.articleImageUploadUrl`
- `F.pay.createComputePackageOrder`
- `F.pay.createMembershipOrder`
- `F.pay.getComputePackages`
- `F.pay.getPlans`
- `F.pay.queryOrderStatus`
- `F.reference.listDocuments`
- `F.rule.listAllActive`
- `F.siteContact.get`
- `F.user.getSubscriptionStatus`
- `F.video.aiVideoAvailable`
- `F.video.delete`
- `F.video.digitalHumanAvailable`
- `F.video.digitalResources`
- `F.video.editAiVideo`
- `F.video.estimateAiVideo`
- `F.video.estimateAiVideoEdit`
- `F.video.generateCover`
- `F.video.get`
- `F.video.voiceSample`

### client (6)

- `client.article.creationContent`
- `client.article.creationContentCounts`
- `client.article.list`
- `client.brand.onboarding.listTopics`
- `client.keyword.list`
- `client.keyword.listGroupsPage`


## D. 实施优先级


### P0 - 必补
1. F.brand.onboarding 5 步引导
2. F.material 补 6 endpoint
3. F.automation 补 runNow + retryFailedItems
4. F.digitalClone + 火山引擎数字人 API
5. F.creationTasks 异步任务表 + endpoint

### P1 - 应该补
1. F.pay 算力包
2. F.announcement 公告
3. monitor.html 补全 effect (当前 GEO 占主)
4. distribute.html 多平台 adapter 实现

### P2 - 暂缓
1. F.user 个人订阅 - LC 不需要
2. F.auth.sendSms - LC 用密码


## E. 立即可动手
1. F.brand.onboarding 5 步静态预览 HTML (复用 shadcn)
2. F.material 6 endpoint controller 补 mapping
3. F.automation retry + runNow 按钮
4. 数字人 API stub

## F. 落档
```
D:\workspace-java\lenscabin-platform\逆向报告\
  LC-vs-zhuaci-对账报告.md  本文件
```

对账完