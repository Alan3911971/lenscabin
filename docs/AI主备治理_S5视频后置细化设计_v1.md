# AI 主备治理 S5 视频后置细化设计（主备块隔离 · 提交时刻决策 · 在途不迁移 · 不发探测 · 本期不新增扣账）

- **文档状态**：只读设计稿（本期不写业务代码、不改库、零 DDL；S5 阶段落地细化，供评审后编码）
- **上游主稿**：`docs/AI试戴视频文本分线配置与去兜底隔离方案_v1.md` v1.5.1；**前置稿**：S1 地基、S2 试戴显式化、S3 试戴 Governor、S4 文本收敛
- **版本**：S5-v1.0　**编写日期**：2026-11-02
- **一句话定位**：视频线**后置**——先把主/备两块配置与 key 彻底拆开、把“决策点放在提交任务时、已提交任务不随主备回切迁移”讲清楚；`VideoGovernor` 复用 S3 决策内核但只在**提交前**选块；**建任务即消耗，不发计费探测；本期不新增视频扣账、不写 `QuotaConsumption`**；备块未取得真实 model/key 前保持 `enabled=false`（主稿 §2.2、§5.4、§8 S5、§8.2）。
- **硬约束**：零 DDL、复用 `lc_saas_config`；视频 bean 仅存在于 8090（本地核实，跨进程风险≈0）；旧 `ai.video.*` 只读兜底**主块**、绝不作为备块来源；两块 key 独立且不得复用试戴/文本 key；轮询阶段不做“换块重提在途任务”。

---

## 0. 定位、边界与验收标准

### 0.1 做什么 / 不做什么

| S5 动作 | 做 | 不做（留 S6 / 本期外） |
|---|---|---|
| 配置隔离 | `VideoConfigSource`：主 `zhiyun.video.*` + 备 `volc.video.*`（含 `query_url`）；旧 `ai.video.*` 只读兜底主块 | 旧键不得承载备块；不新建配置表（主稿 §8.2） |
| 提交决策 | `VideoGovernor`（复用 S3 内核）在**提交任务前**选块；提交失败且属 eligible 类才由备提交**新任务** | 不对已提交任务做迁移/重绑；不在轮询阶段切换块 |
| 任务归属 | 记录任务提交块/model（本期文本留痕 + 事件；结构化列留 S6，见 D12） | 不新增实体列、不改 `ContentPipeline` 表结构 |
| 错误分类 | 提交阶段接入 S1 六类；区分“提交失败可换块”与“轮询临时不可用继续等” | 不把轮询 429/5xx 误判为提交失败而换块 |
| 账本 | 沿用现状：仅流水线/任务状态持久化；本期**不新增**门店额度扣减、不写 `lc_quota_consumption` | 不臆造视频计费单位；扣账规则转产前决策（D10，主稿 §9.B 第 6 项） |
| 探测 | `probeIntervalSeconds=0`：不发建任务型探测 | 不做轻量视频探测（建任务即产生成本，主稿 §8.2） |
| 备块 | 给出启用前置条件；未实测前 `volc.video.enabled=false` | 不用代码默认值冒充线上可用备块（主稿 §2.4、§9.B 第 3 项） |

### 0.2 S5 完成标准（DoD）

1. 主/备两块各自持有 `api_url/query_url/model/api_key/timeout/enabled`；保存时跨块 key 去重（复用 S1 `KeyDedupGuard`），重复 key 被拒。
2. 治理决策只发生在 `submitGeneration` 之前；`video.standby.enabled=false`（默认）恒走主块、无备提交分支。
3. 任务一旦提交拿到 `providerTaskId`，其轮询始终使用提交块的 `query_url/key`；主恢复/状态回切不改变在途任务（主稿 §5.4、§6.5 第 2 条）。
4. 提交阶段仅 `UPSTREAM_UNAVAILABLE`/`RATE_LIMITED`（+可选 `AUTH_FAIL`）可触发备提交；`CONFIG_ERROR`/`FUND_EXHAUSTED`/缺 key 不换块、不替付。
5. 轮询阶段 429/5xx 保持等待（沿用现状合理行为）；401/403 判死并落 `lastError`；轮询异常不触发跨块重提。
6. 本期不产生新的额度扣减代码路径；不写 `QuotaConsumption`；历史/现状任务台账不受影响。
7. 不发任何视频探测请求；日志可证明无探测调用。
8. 备块 `enabled=true` 前必须通过真实提交/查询实测与 key 去重；否则保持关闭。

### 0.3 与主稿 / 前置稿对应

| 本稿 | 依据 |
|---|---|
| §1 现状取证 | 主稿 §2.2、§3.3、§5.4、§9.A 第 2/3 项；真实类见本稿 §1 |
| §2 组件 | 主稿 §5.1、§5.4；S1 §2 配置源、S3 §2 决策内核 |
| §3 配置/键 | 主稿 §3.3、§3.5、§3.6、§6.3 第 3 条、§2.4 |
| §4 决策时机/不迁移 | 主稿 §5.4、§6.2 第 2 条、§6.5 第 2 条、§2.2 |
| §5 错误矩阵 | 主稿 §6.4、§5.4；S1 §1、S3 §4 |
| §6 账本/留痕 | 主稿 §2.2 账本现状、§9.A 第 3 项、§9.B 第 6 项；`ContentPipeline` 实体实测 |
| §7–§8 灰度/用例 | 主稿 §7、§8 S5、§8.2、§6.1 |

---

## 1. 现状取证（本地已核实；符号定位，行号会漂移）

### 1.1 进程与调用链（本地 Grep / pom 核实）

- `VideoGenerationService`（`mod-ai-agent` `com.lenscabin.ai.service`）；`mod-ai-agent` 仅被 `mod-merchant`(8090) 直接依赖 → **视频 bean 只在 8090 装配**，8081/8089 无视频调用（主稿 §9.A 第 2 项，跨进程一致性风险≈0，比文本线简单）。
- 唯一业务调用方：`ContentPipelineService`（`mod-ai-agent` `...agent.marketing`）；关键方法：
  - `triggerVideoGeneration(pipeline)`：组装 prompt/参考图 → `isConfigured()` 检查 → `submitGeneration(...)` → 写 `videoTaskId/videoStatus=GENERATING/status=VIDEO_GENERATING`；
  - `pollVideoStatus(taskId)`：仅 `videoStatus=GENERATING && videoTaskId!=null` 时 `pollGeneration(taskId)`；SUCCESS 转存、FAILED 落错、QUEUED/RUNNING 保持；
  - `retryVideo(taskId)`：`GENERATING` 禁止重提；清空 `videoStatus/videoUrl/videoTaskId` 后重新 `triggerVideoGeneration`（手动重提，新提交可走当时选中块）。
- 注意区分：`ContentPipelineService` 步骤级 AI 文本调用（约 L933，3 次 10/20/30s 重试，作用于 `ModelRouterService` 文本步骤）**不是**视频提交重试，S5 不改动该文本步骤逻辑（归 S4 范围）。

### 1.2 `VideoGenerationService` 现状事实

| 项 | 现状（代码符号） |
|---|---|
| 代码默认提交端点 | `DEFAULT_API_URL=https://ark.cn-beijing.volces.com/api/v3/contents/generations/tasks`（方舟原生任务接口） |
| 代码默认 model | `DEFAULT_MODEL=doubao-seedance-1-0-pro-250528` |
| 旧配置键 | `ai.video.api_url` / `ai.video.query_url` / `ai.video.model` / `ai.video.api_key` / `ai.video.timeout`（`getConfigValue` → 代码默认；异常被吞为 warn 后回默认） |
| 默认超时 | `DEFAULT_TIMEOUT_SECONDS=60`；连接超时 30s |
| 查询端点特性 | 智云网关仅放行 `POST /v1/videos/generations`，`GET` 同前缀 401；查询须走另一路径；`getQueryUrl()` 优先显式 `ai.video.query_url`，否则 `translateToQueryUrl(apiUrl)` 纯函数翻译（`/v1/videos/generations`、`/v1/contents/generations` → `/api/v3/contents/generations/tasks`）；历史坑 #170：提交成功却查不到状态 |
| 提交方法 | `submitGeneration(prompt, imageUrls, duration, ratio)`；无 key → `RuntimeException("视频生成未配置：请在SaaS后台配置 ai.video.api_key")`；`statusCode>=300` → `RuntimeException("视频生成任务提交失败: HTTP <code> - <body摘要>")`；响应无 `taskId` → `RuntimeException("视频生成任务提交响应无taskId")`；`catch(RuntimeException)` 重抛、`catch(Exception)` 包成 `RuntimeException("提交视频生成任务异常: ...")`；**无错误六类、无换块** |
| 提交参数现状 | `ContentPipelineService` 调用处硬编码 `duration=10`、`ratio="9:16"`（D11） |
| 轮询方法 | `pollGeneration(taskId)`：401/403 当场 `failed(...)`（鉴权/查询路径错误不重试）；`429 || code>=500` 返回 `queued(...)` 让任务继续等；状态解析兼容智云 `output.task_status` 与方舟顶层 `status`；`catch(Exception)` 返回失败结果 |
| 结果对象 | `VideoGenResult{status: QUEUED/RUNNING/SUCCESS/FAILED, videoUrl, error}`；无块/model/errorClass 字段 |
| 转存 | `persistVideo(remoteUrl, storeId)` 下载远端签名视频（约 24h 过期）到本地静态目录，10 分钟下载超时；失败降级保留原 URL |
| 配置判定 | `isConfigured()` 仅判断 key 非空，不区分主/备、不校验 url/model/query_url |

### 1.3 账本与持久化现状（本地核实）

- **无额度扣减**：全仓视频相关代码无 `deduct/Quota/QuotaConsumption` 调用；`ContentPipelineService` 只 `pipelineRepository.save(pipeline)`；`aiPublishTaskRepository.save` 是发布台账，不是额度账（主稿 §9.A 第 3 项）。
- `ContentPipeline` 实体（`mod-common`）视频相关字段：`videoTaskId`、`videoStatus`（默认 NONE）、`videoUrl`、`lastError`、`retryCount`；**没有 provider/block/model 列**；通用文本字段 `lastError` 可追加 `[VG] ...` 前缀信息（现状提交失败/轮询失败已用 `[VG]` 前缀）。
- 现状 `lastError` 已承载提交/轮询失败摘要，但不含“命中哪个块、哪个 model”。

### 1.4 代码默认值 ≠ 线上值（主稿 §2.4）

- 代码默认是方舟 `contents/generations/tasks` + `seedance-1-0-pro`；主稿记录的**生产主块现值**为智云 `aigw.../v1/videos/generations` + `doubao-seedance-2-0-mini-260615`、独立视频 key。**线上真值以 `lc_saas_config` 现值核查为准（9.B-1/9.B-3）**；S5 设计不把代码默认当成线上主块，也不据此点亮备块。

### 1.5 现状问题清单（S5 要消除/约束）

1. 单一 `ai.video.*` 承载一切，主备无法分块、一把 key 复用两端点的旧做法废弃（主稿 §2.2 末）；
2. 提交失败笼统 `RuntimeException`，无六类、无可降级判定、无备提交；
3. 无“任务绑定提交块”的显式模型，查询端点/key 与块的对应关系隐含在全局配置里；
4. 块/model 命中无结构化留痕；
5. duration/ratio 硬编码；
6. 轮询与提交的错误语义混在一起，需要明确“轮询临时错误不换块”；
7. 存在把视频也纳入额度扣账的诱惑，但本期条件不足（单位/表归属未定，D10），不得提前写扣账代码。

---

## 2. 目标组件设计

### 2.1 组件与建议落点（`mod-ai-agent`；决策内核复用 `mod-common`，对齐 S3 §2.1）

| 组件（建议） | 职责 | 依赖 / 边界 |
|---|---|---|
| `VideoConfigSource` | 读取主 `zhiyun.video.*`、备 `volc.video.*`；旧 `ai.video.*` **只读兜底主块**；输出不可变 `VideoArchive{role,archiveKey,submitUrl,queryUrl,model,apiKey,timeout,enabled}`；短缓存（主稿 §5.7，建议 30s） | 复用 S1 `BlockConfigSource` 口径；不发 HTTP、不回写旧键 |
| `VideoArchive`（值对象） | 提交端点 + **查询端点分离** + model/key/timeout/enabled；`ready()` = enabled 且 必填齐全且通过 key 去重 | 主/备两个实例，字段不混 |
| `VideoSubmitter` | 按 `VideoArchive` 执行提交；产出 `VideoSubmission{providerTaskId, archiveKey, model, errorClass, httpStatus}`；解析 taskId；不含状态治理、不记账 | 替换现状 `VideoGenerationService` 内“直接读全局配置提交”的耦合；轮询器另见 §4.3 |
| `VideoPoller` | 按“任务绑定 archive”取 `queryUrl/key` 查询；沿用 401/403 判死、429/5xx 继续等；产出带 errorClass 的轮询结果 | 不在轮询中选择块、不提交新任务 |
| `VideoGovernor`（复用 S3 `LineGovernor`） | **仅提交前** `route()` 选主/备；`onSubmitResult` 计数；`enabled=false` 恒主；提供 `manualRevertPrimary/forcePrimary/status` | 只决策；不拼 HTTP、不记账；状态内存（8090 单实例） |
| 任务—块绑定表（内存，非数据库表） | `providerTaskId → archiveKey/model`；供轮询取端点；进程内 `ConcurrentHashMap`，重启清空（§4.3 限制与 D12） | 不新增 JPA 实体/列；重启后退化策略见 §4.3 |

依赖方向：`ContentPipelineService → VideoGovernor.route → VideoSubmitter(选中块)`；`pollVideoStatus → VideoPoller(绑定块)`；`VideoConfigSource` 只读共享；`VideoSubmitter/Poller` 不持有 Governor、不自行切换（主稿 §5.1）。

### 2.2 提交编排（纯主默认；治理启用后小步切换）

```
triggerVideoGeneration(pipeline)
 ① 预检：本地流水线状态校验；isConfigured 语义升级为“主块 ready?”（缺主块配置→CONFIG_ERROR，落 lastError，不发请求）
 ② archive = videoGovernor.routeForSubmit()  // enabled=false 恒主
 ③ submission = videoSubmitter.submit(archive, prompt, imageUrls, duration, ratio)
 ④ onSubmitResult(archive, success, errorClass)：Governor 计数/状态；绑定表登记 taskId→archive
 ⑤ 成功：写 videoTaskId/videoStatus=GENERATING；块/model 文本留痕（§6.2）
 ⑥ 失败 eligible 且 Governor 判定可备：备块提交一次新任务（单请求最多主→备一次，主稿 §6.2 第 2 条）；
     非 eligible：不换块，落 lastError + 错误类事件
```

- 一次业务提交最多产生“主提交失败 → 备提交一次”；不主→备→主循环；备提交成功同样只登记一个 `providerTaskId`。
- 提交阶段不调用轮询逻辑；不预创建任务做探测（§0.1）。

---

## 3. 配置模型、逻辑键与校验（零 DDL）

### 3.1 逻辑键 ↔ 存储映射（`lc_saas_config`；主稿 §3.3/§3.6）

| 块 | 建议新键 | 旧键（只读、仅兜底主块） | 默认/门禁 |
|---|---|---|---|
| 主 `zhiyun.video.*` | `zhiyun.video.{enabled,api_url,query_url,model,api_key,timeout}` | `ai.video.api_url/query_url/model/api_key/timeout` | 主块 enabled；值以库现值为准（§9.B 第 1/3 项）；旧键不承载备块 |
| 备 `volc.video.*` | `volc.video.{enabled,api_url,query_url,model,api_key,timeout}` | 无（新建键位） | **`enabled=false`**；真实 model/key/query_url 实测前保持关（D13） |
| 治理参数 | `video.standby.{enabled,primary,block,faildownThreshold,minStandbySeconds,probeIntervalSeconds,probeSuccessStreak,authFailDegrade,forcePrimary}`（与 S3 同构，主稿 §3.1） | 无 | `enabled=false`、`probeIntervalSeconds=0`（视频不探测） |

取值优先级：库新键 → 旧兼容键（仅主块）→ 代码常量默认（主稿 §2.4）；旧键命中只读、不回写。

### 3.2 提交端点与查询端点必须成对配置

1. 每块 `api_url`（POST 提交）与 `query_url`（GET 查询）独立；不得假设“提交 URL + /{id}”即可查询（智云网关 GET 401，§1.2 坑 #170）；
2. 备块若启用，必须显式提供其 `query_url`；不能复用主块翻译规则去猜备块查询路径；
3. `query_url` 缺失且无显式值时，该块 `ready()=false`（而非静默回退主块查询端点）。

### 3.3 块级校验（复用 S1，视频适用项）

- 主块 `enabled=true` 必填齐全；备块仅 `enabled=true` 时强制必填（主稿 §3.5 第 1 条）；
- key 去重：`volc.video.api_key ≠ zhiyun.video.api_key`，且不得等于试戴 `zhiyun.tryon`/`volc.tryon.ark`、文本 `text.omniroute`/`volc.text.omniroute` 的明文 key（主稿 §6.3 第 1、3 条）；重复保存被拒并指明块名；
- `probeIntervalSeconds` 视频恒为 0/不启用调度；`forcePrimary` 仅对可用性提交失败生效，对欠费无效；
- 不提供“无 key 返回模拟视频/模拟 taskId”的路径（主稿 §3.5 第 7 条：禁止无 key/无配置返回模拟结果）；
- model 为视频模型标识（与文本组合名白名单是两套体系，互不套用；视频 model 真值待 §9.B 第 3 项核实后点亮）。

---

## 4. 决策时机、在途不迁移与轮询边界（视频线核心差异）

### 4.1 决策只在提交时刻

- Governor 的 `route()` 仅服务于“本次新任务提交给哪块”；`onSubmitResult` 更新的是“提交成败计数”；
- 回切（FAILBACK）只改变**后续新任务**的提交块；已 `GENERATING` 的任务不受影响（主稿 §5.4、§6.5 第 2 条）。

### 4.2 在途任务不迁移

1. 提交成功即把 `providerTaskId` 绑定到提交块；轮询用该绑定块的 `queryUrl/key`；
2. 主恢复、Governor 转 PRIMARY、`forcePrimary` 切换，都不触发：把在途任务改派到另一块、用另一块 key 重查、或删除原 taskId 重提；
3. 只有任务终态（SUCCESS/FAILED）后，`retryVideo`（手动）才清空绑定并以**当时选中块**重新提交；自动流程不做在途迁移。

### 4.3 任务—块绑定的实现约束（零 DDL，D12）

- 进程内绑定表（`ConcurrentHashMap<providerTaskId, Binding{archiveKey,model,queryUrl,apiKeyRef}>`）；8090 单实例、风险≈0（§1.1）；
- **重启限制**：绑定表清空后，未完成任务无法还原提交块。本期退化策略：
  1. 启动后对 `GENERATING` 任务先按主块 `queryUrl` 查询；
  2. 若 401/403 或查询无结果，不自动换块，置“待人工确认”并在 `lastError` 提示，由管理员 `retryVideo` 手动重提（避免用错 key 反复打供应商）；
  3. 结构化持久化绑定（新增字段/独立小表）明确列为 **S6 转产前评估项（D12）**，本期不建表、不加列。
- 安全要求：绑定表内存中不向日志打印完整 key；事件与 `lastError` 只记块 id/model。

### 4.4 轮询错误语义（不跨块）

| 轮询信号 | 现状 | S5 规范 |
|---|---|---|
| 401/403 | 当场 failed | 保持判死；errorClass=AUTH_FAIL/CONFIG_ERROR；落 `lastError`；**不触发备提交、不换查询块**；告警检查该绑定块 key/query_url |
| 429 / 5xx | 继续等待（queued） | 保持等待语义；计“轮询抖动”观测计数，不进提交失败 `faildownCount`；不消耗备提交 |
| 网络/超时 | catch 仅 warn | 归类 UPSTREAM_UNAVAILABLE，维持 GENERATING 下轮再查；不换块 |
| 上游任务 FAILED（业务失败状态） | failed 落错 | 不自动改派；提示手动 retryVideo |
| SUCCESS | persistVideo 转存 | 绑定块/model 随成功留痕；转存失败保留远端 URL 的降级逻辑保留 |

### 4.5 不发探测

- `probeIntervalSeconds=0`；不发送任何只为“看主块是否活着”的建任务/查询请求（建任务即计费，主稿 §8.2、§2.2）；
- 回切证据来自**新提交任务的成功**（与试戴 D4 同类取舍：低流量可能停留备，手动回主兜底）；不伪造成功计数。

---

## 5. 错误分类矩阵（提交阶段 / 轮询阶段分离；对齐主稿 §6.4、S3 §4）

### 5.1 提交阶段（Governor 决策区）

| ErrorClass | 提交信号 | 是否可备提交 | 计数/状态 | 说明 |
|---|---|---|---|---|
| `UPSTREAM_UNAVAILABLE` | 提交连接失败/超时/5xx | **是**（达 `faildownThreshold` 后；单任务内主→备一次） | `faildownCount++`；达阈 DEGRADED_STANDBY | 轮询抖动不计入此桶 |
| `RATE_LIMITED` | 提交 429 | **是**（一次短退避仍 429） | eligible；不计欠费 | 不与欠费混淆 |
| `AUTH_FAIL` | 提交 401/403 | **默认否**（`authFailDegrade=false`） | 默认只告警不切；true 且备 ready 才条件降级 | key 失效优先告警修 key，避免打备 |
| `CONFIG_ERROR` | 提交 404/400/model 非法/缺 url/model/缺 key/无 query_url | 否 | 不计数、不换块、告警修配置 | 旧“未配置仅 warn 跳过”升级为显式结构化失败 + 事件 |
| `FUND_EXHAUSTED` | 提交返回余额/quota exceeded | **否（永不跨钱包替付）** | `fundExhaustedCount`；不进 faildown；`forcePrimary` 对其无效 | 主备独立钱包，不替付费（主稿 §6.4 第 5 条） |
| `LOCAL_QUOTA_EXHAUSTED` | 本期无门店视频额度预检（D10 未定） | 本期不适用；保留类别位 | 不产生外部提交 | 扣账规则确定后再接本地预检 |

### 5.2 轮询阶段（非决策区，§4.4）

- 不参与提交 `faildownCount`、不触发备块、不改变 Governor 提交路由；
- 401/403 只与绑定块配置健康相关；429/5xx 是临时等待；失败原因写入 `lastError` 与观测事件；
- 轮询结果不写 `FUND_EXHAUSTED` 计数（供应商提交阶段欠费才计）。

### 5.3 主备都不可用的提交结果

- 主提交非 eligible 失败，或主备提交均失败 → 流水线 `videoStatus=FAILED`、`status=COMPLETED`、`lastError` 带两块 errorClass 摘要；不产生半成品 taskId 绑定混乱；本期无额度可退（§6.1）。

---

## 6. 账本口径与留痕（本期不新增扣账；D10 转产前决策）

### 6.1 本期账本边界

1. **不写 `lc_quota_consumption`**（无 `QUOTA_TYPE=VIDEO` 新值、不新增表列）；不调用 `deductBalanceAtomic/refundBalanceAtomic`；
2. 保留 `ContentPipeline` 状态机与 `pipelineRepository.save`、发布台账 `AiPublishTaskRepository`；
3. 是否按“次数/视频时长（秒）”“任务数”纳入门店配额、归属哪张表，由 **D10** 在转产前结合供应商真实计费单位（按任务/按秒/按分辨率）决策；S6 再评估，本期不预埋扣账代码（主稿 §9.B 第 6 项、§8.2）。

### 6.2 零 DDL 留痕方案（D12）

| 信息 | 落点 | 约束 |
|---|---|---|
| 提交块（primary/standby + archiveKey）、model、提交时间、errorClass | `lastError`/事件文本前缀 `[VG] archive=..;model=..;result=..`；S1 治理事件（提交/轮询/DEGRADED） | 不打印 key；文本长度受 `lastError` 既有列宽约束，只记关键三元组，详情进事件日志 |
| 在途 taskId ↔ 绑定块 | 进程内绑定表（§4.3） | 非持久；重启退化 + 手动重提 |
| 提交成功/失败次数、状态机 | Governor 内存计数 + 事件；不新建状态表 | 重启清零，8090 单实例可接受 |
| 结构化块/model 字段 | **留 S6 评估**；本期不加列 | 保持零 DDL；若转产前必须按块对账，再单独提 DDL 评审 |

### 6.3 与试戴/文本账本隔离

- 试戴 `QuotaConsumption(TRYON)`、文本 `MODEL` 流水不受视频改造影响；视频不借用这两类账本写入；
- 事件 `agentType`/来源标签区分视频（如 `source=VIDEO_PIPELINE` 仅事件层，不改 `QuotaConsumption.source` 枚举写入）。

---

## 7. 后台、灰度与回退

### 7.1 后台（复用既有 `lc_saas_config` 管理面）

- 视频分区：主 `zhiyun.video`、备 `volc.video` 两块，各含提交/查询端点、model、key（掩码）、timeout、enabled；治理参数折叠、默认纯主；
- 只读展示：当前提交路由状态、提交失败/欠费计数、最近提交事件、备块 ready 判定（必填/key 去重/实测标记）；
- 不提供“探测主块”按钮；手动动作仅限：`forcePrimary`、手动回主、`retryVideo`（业务侧已有，语义对齐 §4.2）。

### 7.2 灰度顺序（默认纯主、备块长期可关）

1. **V0 配置收敛**：主块迁移到 `zhiyun.video.*`、旧 `ai.video.*` 只读兜底；提交/轮询改用 `VideoConfigSource`；行为与现状对齐；`enabled=false`；
2. **V1 错误分类**：提交阶段接入 S1 分类器；`lastError`/事件带 errorClass；仍恒主；不换块；
3. **V2 绑定与留痕**：提交登记进程绑定表；块/model 文本留痕；轮询按绑定块取端点；修复“全局配置隐含绑定”；
4. **V3 Governor 观测**：`VideoGovernor` 装配但 `video.standby.enabled=false`，只计数与事件、路由恒主；
5. **V4 备块实测**：取得 `volc.video` 真实 `api_url/query_url/model/api_key`，测试环境完成提交+轮询+转存闭环、key 去重通过（D13）；
6. **V5 小流量备提交**：`enabled=true`、`authFailDegrade=false`、`probeIntervalSeconds=0`；仅 eligible 提交失败才备提交；观测阈值；未达条件可长期停在 V0–V3（符合后置定位）。

### 7.3 回退（均可逆、无库变更）

| 触发 | 操作 | 效果 |
|---|---|---|
| 治理异常 | `video.standby.enabled=false`；备块 `enabled=false` | 恒主提交；在途任务不受影响 |
| 主块配置问题 | 修正主块 `zhiyun.video.*`；`forcePrimary` 仅锁可用性提交路由；不用于欠费 | 不产生备替付 |
| 绑定表异常/重启 | 退化到 §4.3 策略，手动 `retryVideo` | 不写脏状态、不新建表 |
| 配置收敛回归 | 旧 `ai.video.*` 只读兜底保留；实现层门面可回退；`.bak` 备份 | 历史流水线/发布台账不变 |

---

## 8. 验证用例（设计清单；对齐主稿 §6.2/§6.4/§6.5）

| # | 场景 | 期望 |
|---|---|---|
| 1 | `video.standby.enabled=false` | 恒主提交；无备提交；Governor 不改变路由 |
| 2 | 主/备 key 相同、或视频 key 等于试戴/文本 key | 保存被拒并指明块名（S1 去重） |
| 3 | 备块 `enabled=true` 但缺 `query_url`/model/key | `ready()=false`；不参与备提交、告警 |
| 4 | 主提交 404/400/缺 key | `CONFIG_ERROR`；不换块、不计数、结构化失败落 `lastError` |
| 5 | 主提交超时/5xx 连续达阈 | `faildownCount` 推进；达阈后续新任务备提交；单任务主→备最多一次 |
| 6 | 主提交 429（短退避仍失败） | `RATE_LIMITED` eligible；不误判欠费 |
| 7 | 主提交 401/403（默认） | `AUTH_FAIL` 不降级；告警查 key；不打备 |
| 8 | 主提交返回欠费/quota exceeded | `FUND_EXHAUSTED`；不替付、不进 faildown；forcePrimary 不重试欠费主 |
| 9 | 任务 GENERATING 期间 Governor 回切主 | 在途 taskId 仍按原绑定块轮询，不迁移、不改 key |
| 10 | 轮询 429/5xx | 保持 GENERATING、继续等；不触发备提交、不进 faildownCount |
| 11 | 轮询 401/403 | failed 落 `lastError`；不自动换块；提示检查绑定块配置 |
| 12 | 备提交成功 | 登记备块绑定与留痕；不写视频额度流水；状态进入 GENERATING |
| 13 | 主备提交均失败 | 聚合两块 errorClass；videoStatus=FAILED；无悬空绑定 |
| 14 | 全程无探测请求 | 日志无额外建任务/轮询探测；`probeIntervalSeconds=0` |
| 15 | 进程重启后 GENERATING 任务 | 退化策略生效：先主块查询、异常转人工 retryVideo；不静默用错 key |
| 16 | `retryVideo` 在 GENERATING | 拒绝；终态后清空绑定并以当前选中块重提 |
| 17 | 代码 Grep | 无视频扣账/无 QuotaConsumption 写入；无在途任务迁移逻辑；无火山外的额外对话客户端 |
| 18 | 旧 `ai.video.*` 读取 | 仅兜底主块；不被当作备块来源；读取不回写 |

---

## 9. 复用边界、风险、决策点与编码前检查单

### 9.1 与前序稿复用

| 前序产出 | S5 复用 |
|---|---|
| S1 分类器/配置源/去重/只读事件 | 提交阶段错误类；`VideoConfigSource` 同构；key 去重；观测事件 |
| S3 `LineGovernor` 内核 | `VideoGovernor` 复用状态/计数/双门；差异点=决策在提交、轮询不参与、不探测、单进程 |
| S4 文本错误重试边界 | 提交可重试类限定一次短退避；与轮询等待语义分开 |
| 主稿 §6.5 第 2 条（视频端到端） | 主提交失败由备提交新任务；主恢复后新任务回主；轮询不迁移（本稿 §4） |

### 9.2 待拍板决策点

- **D10（扣账）**：视频是否纳入门店额度扣减、单位（任务数/时长秒数/分辨率档位）、表归属与预扣时机；转产前决策，本期不写扣账（主稿 §9.B 第 6 项、§8.2）。
- **D11（参数化）**：`duration=10`、`ratio="9:16"` 硬编码是否提升为块默认值/任务入参；建议不阻塞主备改造，二期按需参数化。
- **D12（结构化留痕）**：任务级 `archive/model` 是否需要持久结构化字段；本期进程绑定表 + 文本留痕，结构化列留 S6 评审，坚持本期零 DDL。
- **D13（备块启用前置）**：`volc.video` 真实提交端点、查询端点、model、独立 key 的实测闭环与可用性；未完成前 `enabled=false`；备块 model 真值不沿用代码默认 `seedance-1-0-pro` 臆断（9.B-3）。

### 9.3 主要风险与对策

| 风险 | 对策 |
|---|---|
| 在途任务重启后绑定丢失、查错端点/key | §4.3 退化 + 人工 retryVideo；D12 结构化持久化留 S6；禁止静默猜错端点 |
| 把轮询临时错误当成提交失败而盲目备提交、产生双倍成本 | §5.2 轮询不进决策；轮询 429/5xx 仅等待；事件分桶 |
| 建探测任务造成计费 | `probeIntervalSeconds=0` + 用例 14 日志核查；不写探测调度 |
| 提前写视频扣账、单位未定导致错账 | §6.1 明确本期不写；D10 拍板后再做，且需 DDL/表评审 |
| 一把 key 复用于主备/跨线 | §3.3 key 去重；旧单键做法废弃、旧键只兜底主块 |
| 代码默认方舟值被误当线上主块 | §1.4 以库现值为准；主块迁移需 §9.B 第 1 项核查后进行 |
| Governor 被接入轮询路径导致状态污染 | 依赖方向约束 + Grep 检查：Governor 方法仅被提交路径调用 |

### 9.4 本期不做

- ✗ 不新增视频额度扣减/`QuotaConsumption(VIDEO)`/表列；✗ 不发计费探测；✗ 不迁移在途任务；✗ 不持久化治理状态与绑定表；
- ✗ 不把 `ai.video.*` 用作备块；✗ 不在未实测时点亮 `volc.video.enabled`；✗ 不改文本步骤级重试（归 S4）；
- ✗ 不引入 Redis/熔断框架；✗ 不为视频新建独立服务类替换既有 `VideoGenerationService` 的转存能力（`persistVideo` 保留复用）。

### 9.5 编码前检查单（评审通过后使用）

1. 先确认 D10（不扣账边界）、D13（备块实测前置）；D11/D12 可作为二期备注不阻塞。
2. 执行主稿 §2.4 / §9.B 第 1 项现值核查 SQL：归类主块现值，确认现有视频 key 是否与试戴/文本混用；旧键只读映射核对。
3. 复用 S1/S3 已落地组件；编译命令沿用 `mvn -pl mod-saas-core,mod-admin,mod-ai-agent -am compile`；改动前 `.bak` 备份；只 `git add -- 指定文件`、禁 `git add -A`。
4. 实施顺序对齐 §7.2 V0→V3（收敛/分类/绑定/观测）先行，V4/V5（备块实测与小流量）在 D13 满足后才进入；每步可经 `enabled=false` 回纯主。
5. 验收 Grep：提交路径才允许调用 `VideoGovernor.route`；`pollGeneration/pollVideoStatus` 不引用 Governor；无新增扣账调用；无模拟 taskId；备块默认关。
