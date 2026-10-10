# 抓词 GEO · 发布模块（/app/publish）逆向开发规格

> 采集时间：2026-10-08
> 采集方式：① 真实浏览器登录逐模块操作 ② 抓取前端 bundle 静态逆向（拿到字段名与 API）
> 目的：完整还原功能清单与使用流程，支撑自研复刻

> ## ⛔ 采纳范围声明（2026-10-08 用户确认）
>
> 本文档是**逆向记录**，记录的是抓词/蚁小二"有什么"，**不代表我们都要做**。以下内容**明确不采纳**：
>
> 1. **商业化整套** —— 不采纳，本文档不记录
> 2. **本地客户端发布** —— WebSocket 30020~30030 + IndexedDB 断点续传那套
> 3. **60+ 平台全量覆盖** —— 只做实际在用的 6 个（抖音/快手/小红书/B站/头条号/视频号）
> 4. **爬虫授权通道** `accountType: 0` —— 合规风险高，不做
>
> **要的是纯内容分发能力**：生产 → 审核 → 多平台发布 → 数据回流。
> 落地方案见 `生成流水线升级方案-对标蚁小二.md`（其第六节为完整不采纳清单）。

---

## 〇、一句话结论（先看这个）

**抓词的发布功能不是自己做的，是 iframe 集成了第三方产品「蚁小二」**（`https://www.yixiaoer.cn/web`，自我介绍是"全平台自媒体运营工具"）。

证据链：

1. 发布页 SSR 的 RSC payload 里明文写着 `iframeBaseUrl":"https://www.yixiaoer.cn/web"`
2. 三个 Tab 的主体内容全部渲染在独立 iframe 中
3. 页面上"客户端下载"指向 `https://www.lapi.cc/#account-tool`，蚁小二的本地客户端包名前缀是 `yixiaoer_client_*`
4. 前端 bundle 里的业务 API（`/taskSets`、`/platform-accounts`、`/social/*`）与蚁小二完全一致

**这意味着**：逆向它的成本远低于想象——它的完整前端 bundle 是公开可下载的，字段名、状态机、表单结构是明文。

---

## 一、集成架构

```
┌─────────────────────────────────────────────────────────┐
│  抓词 GEO 主站 (Next.js, www.zhuaci.com)                  │
│  /app/publish 容器页                                      │
│   ├─ 顶部 Tab：发布记录 / 账号管理 / 数据概览              │
│   ├─ Tab 内容区 = <iframe src="https://www.yixiaoer.cn/web/...">  │
│   │      ↑ postMessage 双向通信（TabsState、theme、凭证）  │
└─────────────────────────────────────────────────────────┘
                    ↕ 本地 WebSocket :30020~30030
┌─────────────────────────────────────────────────────────┐
│  本地客户端（蚁小二客户端 / lapi 客户端）                  │
│  职责：本机发布（模拟真人浏览器）、本机授权（扫码登录）    │
│  通信：本地端口探测 + ClientId + token                    │
└─────────────────────────────────────────────────────────┘
```

**关键交互细节**
- iframe 切 Tab 时不销毁，而是保留 tab（点"新增发布"会新开一个名为「发布任务 N」的 iframe，可关闭）
- 主站负责：**登录鉴权与 iframe 凭证下发**
- iframe 负责：**全部发布业务**（账号、任务、数据）
- 本地客户端负责：**本机模式下的真实发布动作**

---

## 二、功能全景

### 2.1 发布记录

| 项 | 内容 |
|---|---|
| 子 Tab | 发布记录 / 草稿箱 / 待审核 |
| 列表查询参数 | `userIds`（发布人）、`time`、`taskSetStatus`、`publishType`、`keyWords`、`size` |
| 筛选下拉 | 全部发布人、全部作品类型、全部发布状态、全部发布模式 |
| 视图 | 宫格 / 列表 / 日历（日历用 `/v2/taskSets/calendar/tasks` 与 `week-tasks`） |
| 操作 | 搜索（作品描述或任务标题）、批量操作、导出、新增发布 |
| 单条操作 | 重发布（失败账号）、编辑、删除、取消、`/tasks/{id}/status` 轮询状态 |
| 列表字段 | `taskSetId`、`desc`、`coverUrl`、`taskSetStatus`、`platforms[]`、`publishType`、`createdAt`、`userId`、`nickName`、`isAppContent`、`isDraft`、`isCloudTaskSet` |

### 2.2 账号管理

| 项 | 内容 |
|---|---|
| 子 Tab | 账号管理 / 分组管理 |
| 平台清单 | 60+（抖音、快手、视频号、小红书、B站、百家号、头条号、微博、知乎、企鹅号、搜狐号、一点号、大鱼号、网易号、爱奇艺、腾讯微视、公众号、京东、得物、CSDN、简书、喜马拉雅、淘宝光合、小红书商家号/私信版、懂车号、易车号、车家号、AcFun、皮皮虾、多多视频、美拍、快传号、雪球号、蜂网、豆瓣、快传号 …；海外：TikTok / YouTube / Facebook / Instagram） |
| 同平台双通道 | 快手 / 快手-Open、B站 / B站-Open、微信公众号 / 微信公众号-Open |
| 账号属性 | 平台、账号名称、备注、**负责人**、**运营人**、分组、状态 |
| 操作 | 授权账号、添加账号、批量操作、批量冻结、批量改负责人、批量改运营人、宫格/列表视图、搜索 |
| 分组 | 分组管理、**仅看共享**开关、分享链接（`/platform-accounts/share-links`） |
| 其他账号 | 非标准平台账号走 `/platform-accounts/other-accounts` |

### 2.3 数据概览

| 子 Tab | 内容 |
|---|---|
| 仪表盘 | 6 指标：发布数、新增粉丝、新增播放(阅读)、新增评论、新增点赞、新增收藏；面积图 + 环比 |
| 账号数据 | 按账号维度的明细 |
| 作品数据 | 按作品（发布任务）维度 |
| 排行榜 | 排名 / 平台 / 上周期 / 本周期 / 环比差异 / 环比百分比 |
| 负责人数据 | 按负责人（成员）汇总，`/platform-accounts/principal/overview`、`ranking`、`export` |

周期：近 30 日 / 自定义。另有「数据推送」「常见问题」入口。

---

## 三、数据模型（由 API 与字段名反推）

### 3.1 TaskSet（任务集，一次「发布」的顶层对象）

```jsonc
{
  "id": "任务集ID",
  "desc": "作品描述/标题",
  "coverUrl": "封面",
  "taskSetStatus": "draft | Pending | Publishing | Allsuccessful | Allfailed | Partialsuccessful",
  "publishType": "video | image_text | article | wechat_mp",
  "platforms": ["抖音", "快手"],
  "createdAt": 1760000000000,
  "userId": "发布人ID",
  "nickName": "发布人昵称",
  "isAppContent": false,
  "isDraft": true,
  "publishChannel": "cloud | local",     // 派生字段 isCloudTaskSet
  "isIntervalPublish": false,            // 间隔发布
  "hasTimedPublish": false               // 是否含定时
}
```

**状态机**

```
draft（草稿箱）
  └─提交─→ Pending（待发布）
            ├─到点/立即─→ Publishing（发布中）
            │               ├─全部成功─→ Allsuccessful
            │               ├─全部失败─→ Allfailed
            │               └─部分成功─→ Partialsuccessful
            └─撤回/取消─→ 取消（taskStatus==="cancel"）
```

### 3.2 Task（子任务 = 任务集 × 账号）

- 一个任务集下挂 N 个 Task，**每个账号一条**
- 字段：`taskStatus`（含 `cancel`）、`stageStatus`（含 `FAIL`）、`isTimed`、`visibleType`（1=存草稿箱）、`pubType`（0=草稿）

### 3.3 publishArgs（发布表单，三层结构 —— 最核心的设计）

```
GET /taskSets/{id}/publishForm  →  publishArgs
{
  "commonForm":   { title, brief, tags[], cover, video, platforms[], isOriginal, timing, categories, location },
  "platformForms": { 平台A: {...}, 平台B: {...} },     // 按平台差异
  "accountForms": [ { platformAccountId, formData:{...} }, ... ]  // 按账号差异
}
```

**平台差异化字段全集**（源码里的白名单 Set）：

| 字段 | 说明 |
|---|---|
| 分类 / 类型 | 平台内容分类 |
| 标签 / tags | 话题标签 |
| 创作声明 / 原创声明 / 内容声明 | 三选一，直译 `isOriginal` |
| 头条首发 | 头条特有 |
| 位置 / location | 地理标签 |
| 谁可以看 / 谁可见 | 可见范围 |
| 音乐 | 视频配乐 |
| 定时发布 / timing | 定时时间 |
| 同意转发 | 平台协议开关 |
| 同意生成摘要 | 平台协议开关 |
| 发布到平台草稿箱 | 不直接发出，落到第三方草稿箱 |

这些字段在 UI 上做了**同义归一化**（`位置`、`创建声明`、`谁可见` 等不同叫法会映射到同一组件），这是复刻时最值得抄的一点。

### 3.4 PlatformAccount（平台账号）

- `accountId`、`nickName`、平台、`accountType`（**0=爬虫，1/2=开放平台**）、`groupId`（分组）、`principalId`（负责人）、`operatorId`（运营人）、`shareLink`
- 这就是「`-Open` 后缀」的真相：**普通通道 = 爬虫（cookie/登录态）授权；Open 通道 = 官方开放平台 OAuth 授权**

### 3.5 Team / Member

- 成员列表 `GET /members?size&page&statuses`
- 批量冻结 `PUT /members/batch-freeze {userIds, isFreeze}`
- 批量设负责人 `PUT /platform-accounts/batch/principal {accountIds, memberId}`
- 批量设运营人 `PUT /platform-accounts/batch-operator {accountIds, memberIds[], type}`
- **发布审核开关** `GET/PUT /teams/my/publish-review-settings`（开了才有"待审核" Tab）

---

## 四、完整使用流程（SOP）

### 4.1 首次开通（一次性）

```
1. 进入 /app/publish
2. 授权至少一个真实平台账号
3. （可选）下载并安装本地客户端 —— 仅本机发布/本机授权需要（我们不采纳，见顶部声明）
```

> 抓词原版的付费开通流程我们不做，直接从授权账号开始。

### 4.2 日常发布（标准流程）

```
1. 发布记录 → ＋新增发布
2. 「选择发布类型」弹窗，四选一：
     视频发布(38平台) / 图文发布(14) / 文章发布(21) / 公众号
3. 「选择账号」弹窗
   - 左：平台列表（可按平台筛选）
   - 中：分组（可开「仅看共享」只看分享给我的）
   - 右：账号勾选，支持搜索账号名/备注
   - 底部显示「已选择 N 个账号」→ 确认添加
4. 填写发布表单（三层）
   - 公共：标题、简介/正文、封面图、视频/素材、是否原创、定时时间、分类、位置
   - 按平台：分类、标签、原创声明、可见范围、音乐、头条首发…
   - 按账号：允许覆盖单账号的值
5. 选发布模式
   - 云发布：服务端分片上传 + 服务端代发
   - 本机发布：本地客户端模拟浏览器，需客户端在线
6. 选发布时机：立即发布 / 定时发布（日历可看排期）
7. 选择去处：直接发布 / 存入平台草稿箱
8. 提交 → POST /taskSets/v2
   - 若团队开了发布审核 → 进「待审核」，由管理员 reviewPublishTaskSet 放行
   - 否则 → Pending，到点 Publishing → 结果回写
9. 轮询 /tasks/{id}/status 拿进度
10. 结果：全部成功 / 部分成功 / 全部失败
    - 失败账号可单独「重新发布」（failedOnly=true，只重投 stageStatus=FAIL 的）
11. 数据回收：数据概览 → 仪表盘/作品数据/排行榜看播放、粉丝、互动
```

### 4.3 异常处理流程

| 场景 | 系统行为 |
|---|---|
| 平台账号掉线/授权失效 | Task 置 `stageStatus=FAIL`，可对该账号单独重发（需重新授权） |
| 触发平台二次验证 | `/v2/publish-verifications/{id}/sms-code` 发验证码 → `submit {verifyType, credential, clientId}` → 支持 `cancel` |
| 本地客户端未启动 | 错误码 `CLIENT_NOT_CONNECTED` / `PORT_NOT_FOUND`（端口 30020~30030 未响应） |
| 本机发布中断 | 上下文存 IndexedDB，可恢复；视频文件丢失 → `LOCAL_VIDEO_RECOVERY_FILE_MISSING` |
| 上传超时 | `UPLOAD_RECOVERY_TIMEOUT`（1 小时超时上限） |
| 淘宝光合 Session 过期 | 专门提示「点击账号进入创作者后台更新账号状态」 |

---

## 五、API 清单（按模块，全部逆向自 bundle）

**任务**
```
POST   /taskSets                    创建（旧版）
POST   /taskSets/v2                 创建（当前版本）
PUT    /taskSets/drafts             存草稿
GET    /taskSets                    列表
GET    /taskSets/{id}/publishForm   取发布表单
GET    /v2/tasks/{id}/publishForm
GET    /v2/taskSets
GET    /v2/taskSets/calendar/tasks         日历视图
GET    /v2/taskSets/calendar/week-tasks    周视图
GET    /taskSets/rpas               RPA 本机发布任务
POST   /taskSets/batch              批量
POST   /tasks/browser-publish       本机浏览器发布 {publishType}
GET    /tasks/{id}/status           单任务状态
POST   /tasks/{id}/cancel           取消
DELETE /tasks/{id}/publish          删除
GET    /tasks/export                导出
POST   /contents/url-parse          文章链接解析
POST   /storages/articles           正文存草稿
GET    /storages/articles/{id}
GET    /link-preview/title          链接标题预览
```

**账号**
```
GET  /platform-accounts/metadata/platforms     平台元数据
GET  /platform-accounts/pre-account-info       授权前信息
GET  /platform-accounts/overviews-v2           概览
GET  /platform-accounts/overviews/export
GET  /platform-accounts/overviews/summary
GET  /platform-accounts/share-links            分享链接
GET  /platform-accounts/other-accounts         其他账号
PUT  /platform-accounts/batch                  批量修改
PUT  /platform-accounts/batch-freeze           批量冻结
PUT  /platform-accounts/batch-operator         批量运营人
PUT  /platform-accounts/batch/principal        批量负责人
GET  /platform-accounts/cloud/window-commands  云窗口指令
GET  /v2/platform/accounts | /frozen | /stats
```

**发布核验**
```
GET  /v2/publish-verifications/pending
GET  /v2/publish-verifications/summary
POST /v2/publish-verifications/{id}/sms-code
POST /v2/publish-verifications/{id}/submit
POST /v2/publish-verifications/{id}/cancel
```

**数据**
```
GET /contents/overviews | /overviews/summary | /contents/report
GET /overview/home | /home/trends | /trends/new-data | /trends/publish | /trends/publish-streak
GET /overview/incremental
GET /platform-accounts/principal/overview | /ranking | /export
```

**团队 / 成员 / 设置**
```
GET/PUT /teams/my/publish-review-settings      发布审核开关
GET/PUT /teams/my/settings | /invoice-settings
GET     /members | /members/max-account-count | PUT /members/batch-freeze
PUT     /member-groups/sort/order
GET     /operation-log/export                  操作日志
```

**上传（云发布）**
```
POST /storages/cloud-publish/multipart/init
GET  /storages/cloud-publish/multipart/part-url
POST /storages/cloud-publish/multipart/parts
POST /storages/cloud-publish/multipart/complete | /abort
GET  /storages/{bucket}/access-url?fileKey&channel
GET  /storages/cloud-publish/video-proxy?fileKey      视频代理播放
GET  /storages/{bucket}/video-snapshot?fileKey&timeMs 视频截图做封面
```

**蚁小二完整版还有但抓词白标未开放**（值得留意，说明这套产品还能做什么）
```
/social/*                        私信与评论运营：评论列表/回复/点赞/标记已读、
                                 自动回复规则、欢迎语、话术库、私信会话与未读数、
                                 拉取监测账号（pull/watch-accounts）
/digital-humans/*                数字人视频（口播、素材播报、真人/虚拟人、声音训练）
/seedance/*                      Seedance AI 视频（余额、套餐、任务）
/business-agent/runs             商业智能体
/copywriting/generate            文案生成
/xiaohongshu-article/generate    小红书文章生成 + 模板
/topics/groups                   选题分组
/storages/articles               稿件库
/users/ai-settings               AI 模型与 API Key 配置（deepseek-v3.2、doubao-seed 等）
```

---

## 六、六个关键设计，复刻时必抄

1. **三层表单（commonForm / platformForms / accountForms）**
   一份内容适配多平台：公共字段填一次，平台差异填一遍，**账号级别还能再覆盖**。这是多平台分发产品最核心的抽象，直接决定了能不能真的"一键分发 N 平台"。

2. **字段同义归一化平台**
   把 `位置/定时发布/声明/创作声明/原创声明/类型/谁可以看/谁可见` 等不同平台的叫法映射到同一套受控组件，新平台接入只需加映射，不加 UI 分支。

3. **账号双通道（爬虫 / 开放平台）**
   `accountType: 0=爬虫, 1|2=开放平台`。没有官方 API 的平台走 cookie 爬虫通道（即 `-Open` 之外的那个），有 API 的走 OAuth。**这才是能覆盖 60+ 平台的根本原因**。

4. **失败粒度到账号 + 定向重投**
   一个任务集下每个账号独立 Task、独立状态。失败只重投 `stageStatus=FAIL` 的账号（`?failedOnly=true`），不影响已成功的。

5. **云发布 vs 本机发布双通道**
   云发布：服务端 multipart 上传 + 服务端代发。本机：本地客户端 WebSocket（端口 30020~30030）+ 真实浏览器模拟，断点续传上下文存 IndexedDB。**两条路互为兜底**（本机通道我们不采纳）。

---

## 七、落地到 LensCabin 的建议

### 7.1 别做什么

- **不要复刻 60 平台**。眼镜门店的真实需求是微信生态 + 抖音/小红书本地号，先做 4~6 个：微信公众号、视频号、朋友圈、小红书、抖音、微博。
- **不要上本地客户端**。抓词/蚁小二用客户端是被没有官方 API 逼出来的；门店场景装客户端是灾难。我们优先走官方开放平台 + 微信生态能力，够不到的才考虑人工/Semi-auto。

### 7.2 建议的数据表（对齐现有 `lc_` 命名）

```sql
-- 分发任务集：一次发布行为
lc_distribute_taskset (id, store_id, title, brief, cover_url, publish_type,
                       task_set_status, publish_channel, created_by, created_at)

-- 子任务：任务集 × 渠道账号，状态粒度到这里
lc_distribute_task (id, taskset_id, channel_account_id, task_status, stage_status,
                    publish_time, fail_reason, third_url, created_at)

-- 渠道账号（对应 platform-accounts）
lc_channel_account (id, store_id, platform, account_name, account_type,
                    principal_id, operator_id, group_id, auth_status, auth_expire_at)

-- 渠道表单差异：对应 platformForms / accountForms
lc_channel_form_field (id, task_id, platform, field_key, field_value)

-- 已有：lc_staff_wx_binding（团队/员工绑定）
```

对齐现有工作：我们正在做的「微信营销 Agent 团队绑定员工」用的 `lc_staff_wx_binding`（`wx_appid=TEAM:wechat`），本质上就是这套模型里的 **`lc_channel_account` + 负责人/运营人** 的简化版，方向是对的，建议顺势把表结构往这套模型靠。

### 7.3 分三期做

| 期 | 目标 | 内容 |
|---|---|---|
| 一期 | 打通一条链路 | 渠道账号授权 + 单任务发布 + 状态回流（先支持公众号/视频号/小红书） |
| 二期 | 多平台分发 | 引入三层表单（commonForm/platformForms/accountForms）+ 失败账号定向重投 + 定时/日历排期 |
| 三期 | 数据回流 | 数据概览 6 指标 + 排行榜 + 审核流开关 |

### 7.4 立刻能抄的两个小东西

1. **日历排期视图**：门店是按周规划朋友圈/公众号节奏的，日历比列表好用得多。
2. **发布审核开关**（`publish-review-settings`）：连锁门店总部管账号、门店管内容，审核开关是刚需。

---

## 八、复现方法与素材位置

```bash
# 1) 取到 iframe 真实地址（需登录态）
curl -b "<session>" https://www.zhuaci.com/app/publish | grep iframeBaseUrl
# → https://www.yixiaoer.cn/web

# 2) 抓容器页自身的 chunk（Tab 定义、iframe 通信）
curl "https://www.zhuaci.com/_next/static/chunks/app/app/%28protected%29/publish/page-eda36dc995472990.js"

# 3) 抓蚁小二前端 bundle（4.3MB，全部业务逻辑在这里）
curl "https://www.yixiaoer.cn/web/assets/index-vGO4Yq33.js"
```

> 版本号会随发布变动，重新抓一遍入口 HTML 即可拿到最新的 hashed 文件名。
>
> 本次登录账号：18652915025（项目历史分析脚本中留存）。

---

## 九、未覆盖 / 待补

- 真实发布链路未实测：**无任何已授权账号**，第 4.2 节第 3 步之后无法走通。要验证需先授权至少一个真实平台账号。
- 蚁小二 bundle 中 `/social/*`、`/digital-humans/*` 等模块是否会被抓词后续开放，未知。
