# AI 现状源码补核事实卡 · 文本重试/用量估算 · 视频轮询与参数现状

- **版本**：v1（2026-11 只读补核；零代码修改、零 DDL、不连库）
- **用途**：补主备治理设计链中此前未完整回读的两段实现细节；只固化**已核实源码事实**与对 S1/S4/S5 的只读影响判断，不替代 S 设计稿、不改变任何既有结论。
- **定位锚点**：行号随重构漂移，以“类名 + 方法名”为复核锚点；本文区间为读取时约值。
- **范围**：`ModelRouterService`（文本线尾部）、`VideoGenerationService`（视频线全量尾部）、`ContentPipelineService`（视频提交/轮询包装层）。

---

## 1. 文本线 ModelRouterService（mod-saas-core）补核

### 1.1 两条 HTTP 通道重试策略不一致（重要现状差异）

| 通道 | 方法（锚点） | 重试行为 | 退避 | 错误分类 |
|---|---|---|---|---|
| 纯文本 chat | `callOmniRouteApi(...)`（约 L342–378） | `maxAttempts=5`（首次 + 最多 4 次重试），`for` 循环 send | `waitMs = 2^attempt * 1000`：第 1 次失败 2s、第 2 次 4s、第 3 次 8s、第 4 次 16s；末次不 sleep | 循环内 `catch(Exception)` 统一处理：网络异常、HTTP 4xx、HTTP 5xx **不区分**，非 200 先 `throw new RuntimeException(...)` 再被捕获重试 |
| 多模态带图 | `callOmniRouteApiWithImages(...)`（约 L383–418） | **单次 send，无循环、无 sleep、无重试** | 无 | 非 200 直接 `throw RuntimeException`；200 才 `parseResponse` |

**事实要点**：
1. 现状把 `401 / 404 / 429 / 5xx / 网络超时` 混在同一异常分支；纯文本通道对所有非成功响应统一退避重试 5 轮，多模态通道一次失败即抛出。
2. 与 S1 §1.3 六类分类器目标的关系：现状不区分“可重试（超时/5xx/429）”与“不可重试（401 鉴权、404 资源/模型不存在、配置错误）”；S4 文本收敛应统一两条通道策略并按错误类决定是否重试，而非当前的“一刀切重试 / 一刀切不重试”。
3. 现状**重试仍在应用层同一 OmniRoute 档案内**，不存在跨供应商切换；重试 ≠ failover，需在评审时与“主备路由”概念区分。

### 1.2 Token 用量口径（计费依据）

- `parseResponse` → `extractUsageTokens(root)`：取 `usage.prompt_tokens + completion_tokens + reasoning_tokens`；推理模型的 `reasoning_tokens` 已计入，三者合计 >0 才返回，否则返回 `null`。
- 上游**未返回 usage** 或 JSON 解析失败 → `usageTokens = null`、`content` 兜底为原文、不阻断业务；调用方存在 `estimateTokens(result,input,systemPrompt)` 兜底：`max(1, (result.length + input.length + systemPrompt.length) / 4)`（约 L515–521）。
- 事实含义：现状 token 记账是“真实 usage 优先、缺失时字符数粗估（÷4）兜底”；粗估不区分中英文与模型分词，误差不可控，且未逐模型校准。该项属 S4 收敛 / D7 组合名落地后的观测优化，本期不重写计费引擎。

### 1.3 请求体与配置兜底

- 请求体 `buildRequestBody`：`model`、`messages`、`max_tokens`、`temperature=0.7`、`stream=false`；多模态 `content` 为 `[{type:text},{type:image_url}]` 数组。
- `getConfigValue(key,default)`：`configRepo` 为 null、查询异常、或值为 null/空串时，回退代码常量；`getTimeout()` 解析非数字回退 `DEFAULT_TIMEOUT_SECONDS=60`。
- 代码兜底常量（仅在库无值时生效，**不是线上现值**）：`DEFAULT_API_URL=http://lingdie.com:20128/v1/chat/completions`、`DEFAULT_MODEL=high-availability`、`DEFAULT_API_KEY=omniroute`。
- 内部异常类型：`QuotaInsufficientException`（预扣 0 行/额度不足）、`ModelCallException`（调用失败包装）。

### 1.4 记账与调用边界（复核确认）

- 预扣 `deductBalanceAtomic(storeId,maxTokens)`；成功按真实/估算 token 多退少补，失败全额退；成功写 `QuotaConsumption(quotaType=MODEL, source=AGENT, modelTokens, refId=taskId)`，并写 `lc_ai_call_log`。
- `chatCompletionNoQuota`：无 storeId 的内部调用，**不预扣、不退款、不写消耗流水**（归属口径 D6 待定；补核确认现状确无流水写入）。

---

## 2. 视频线 VideoGenerationService + ContentPipelineService 补核

### 2.1 依赖与零扣费（实证延续）

- 构造器 `VideoGenerationService(SaasConfigRepository configRepo)`（约 L80）：**只注入配置仓库，无任何额度仓库**；类内无 deduct/refund、无 `lc_quota_consumption` 写入。
- 配置键：`ai.video.api_url`、`ai.video.query_url`、`ai.video.model`、`ai.video.api_key`、`ai.video.timeout`；`isConfigured()` 仅按 key 是否非空判定，**不发连通性/计费探测**（与 S5“零探测”目标一致，可保留）。

### 2.2 提交参数现状：duration / ratio 硬编码（D11 现状依据）

- 方法签名 `submitGeneration(String prompt, List<String> imageUrls, int duration, String ratio)`；请求体 `body.put("duration", duration)`、`body.put("ratio", ratio)`（约 L197–198）。
- **唯一调用点** `ContentPipelineService.triggerVideoGeneration`（约 L191）：`submitGeneration(videoPrompt, imageUrls, 10, "9:16")`——时长 10 秒、竖屏 9:16 **硬编码**，无配置来源、无按模型/业务可选。
- 影响：D11（duration/ratio 参数化）现状证据成立；参数化应走块配置（主块 `zhiyun.video.*`），不得在调用方散落字面量；本期仍不因此引入扣账（D10 边界不变）。

### 2.3 查询端点解析（提交与查询分离；已知网关坑）

- `getQueryUrl()`：显式 `ai.video.query_url` 优先；未配置则 `translateToQueryUrl(getApiUrl())` 做路径替换，映射对（约 L64–66）：
  - `/v1/videos/generations` → `/api/v3/contents/generations/tasks`
  - `/v1/contents/generations` → `/api/v3/contents/generations/tasks`
- 源码注释明确：智云网关只放行 POST 提交前缀，**GET 同一前缀返回 401**；状态查询须走独立查询路径。因此备块 `volc.video` 与主块均应显式配置 `query_url`，不能依赖提交 URL 臆测查询地址（对应 D13 实测前置）。

### 2.4 轮询判死 / 续等语义（与 S5“轮询区不换块”对照）

`pollGeneration(taskId)`（约 L245–331）现状规则：

| 响应 | 现状判定 | 结果对象 |
|---|---|---|
| HTTP 429 或 5xx | 对方临时不可用，**继续排队等待**，不判失败 | `queued(...)` |
| HTTP 401 / 403 | 当场判死，错误信息提示核查 `ai.video.api_key` 与 `ai.video.query_url` | `failed(...)` |
| 其他 HTTP ≥300 | 当场判死 | `failed(...)` |
| 网络/解析异常（catch） | 不抛穿，保持等待 | `queued("轮询异常，稍后重试")` |
| 状态 `succeeded/success/completed` 且取到 URL | 成功；URL 兼容 `content` 对象、`content` 数组、顶层 `video_url` 多形态 | `success(videoUrl)` |
| 状态 `failed/error` | 取 `error.message`，判失败 | `failed(err)` |
| `queued/running/processing/默认` | 保持进行中 | `queued(status)` |

**事实要点**：现状轮询**只更新本任务状态、不切换供应商、不跨块重试**——这与 S5“决策只在提交前、在途任务不迁移、轮询区不换块”的目标方向一致，属可保留行为；S5 要补的是“提交前主/备块选择 + 备块实测门禁”，而不是改造轮询循环去换通道。

### 2.5 流水线包装层状态机（ContentPipelineService）

- 状态字段：`videoStatus`（`GENERATING / SUCCESS / FAILED / null`）、`status`（`VIDEO_GENERATING / COMPLETED`）、`videoTaskId`、`videoUrl`、`lastError`。
- 未配置（`!isConfigured()`）：`videoStatus=FAILED`、`videoUrl=null`，但流水线 `status=COMPLETED`、保留文本/图文成果——**视频缺失不阻断内容主流程**（约 L181–188）。
- 提交阶段异常：`videoStatus=FAILED`、`status=COMPLETED`，`lastError` 追加 `[VG] 视频提交失败：...` 标签（约 L201–210）。
- 轮询包装 `pollVideoStatus`：仅 `GENERATING` 且有 taskId 才调用服务；成功先 `persistVideo` 转存再落库；失败追加 `[VG] 视频生成失败：...`；每次 `save(pipeline)`（约 L217–255）。
- `retryVideo`：`GENERATING` 中拒绝重提；否则清空 `videoStatus/videoUrl/videoTaskId` 后重新 `triggerVideoGeneration`（约 L260–272）。

### 2.6 本地转存 persistVideo（约 L342–383）

- 目标路径：`{uploadDir}/videos/{storeId}/{yyyyMMdd}/{uuid}.mp4`，对外前缀 `/merchant/ai-files/videos/...`；已是本地 URL 直接返回。
- 下载超时 `Duration.ofMinutes(10)`；文件 <1024B 视为异常过小，删除并回退远端 URL；任何异常（含下载非 2xx）**降级保留远端签名 URL**（火山 TOS 签名链接约 24 小时过期），不抛错阻断流水线。
- 事实含义：转存是“尽力持久化、失败降级”的非账务动作；不产生额度流水，也不应在本期为其绑定扣账逻辑（D10）。

---

## 3. 事实 → 设计稿/决策点影响对照（只读建议，不改动原稿）

| 补核事实 | 关联 S 稿 / 决策点 | 只读建议（供评审，不直接编码） |
|---|---|---|
| 纯文本 5 次退避重试、多模态无重试，且 4xx/5xx 不分桶 | S1 §1 错误分类器；S4 文本收敛；D7 | S4 统一两通道策略；401/404/配置错误不重试，超时/5xx/429 才退避；重试仅限同一档案 |
| usage 缺失时字符数 ÷4 粗估、无逐模型校准 | S4；D7；记账观测 | 先记录估算占比与偏差，组合名落地后再校准；本期不改预扣/退款主流程 |
| 视频 duration=10、ratio=9:16 硬编码 | D11；S5 §参数化 | 参数纳入主块配置；调用方不写字面量；默认值仅兜底 |
| 轮询 429/5xx 续等、401/403 判死、不换供应商 | S5；D13 | 保留轮询不换块；主/备选择前置到提交时刻；备块先实测再点亮 |
| 视频服务无额度仓库、不写消耗流水 | D10；S5 §6 | 维持本期不扣账；扣账单位/表归属待 D10 拍板后另立设计，不在 S5 夹带 |
| 未配置视频时流程仍 COMPLETED、失败原因打 `[VG]` 标签 | S6 可观测 §3 | 该标签模式可作为 S6 最小事件埋点的现状基础，扩展为六类错误计数 |
| 转存失败降级保留远端 URL、链接约 24h 过期 | S5；运维观测 | 记录“远端 URL 未转存成功”事件，纳入 S6 告警，不做自动重试扣账 |

---

## 3b. 试戴线注入链方法锚点补核（2026-11-03；源码只读、零改动）

### 3b.1 三条通道的注入来源与回落优先级

| 通道 | 注入方法（锚点） | 来源优先级（高 → 低） | 关键事实 |
|---|---|---|---|
| 智云 ZY | `VolcAccountService.applyZyBridge()` → `HuoshanTryonService.configureZy(apiKey,model)` | `geo.provider.active=="model_seller"` 且 `geo.provider.list`(JSON) `models[]` 中首个 `code` 含 `seedream` 且 `apiKey` 非空项；找不到 → `configureZy(null,null)` 清空 | URL `aigw.telecomjs.com/v1/images/generations` 与默认 `Doubao-seedream-4.5` 为类内常量、**URL 不可配**；只取 1 个模型、无有序梯队、无选择 UI；`active≠model_seller` 即清空 |
| 火山 ARK Bearer | `applyAccountConfig()` → `configureArk(arkKey,model)`；`HuoshanConfigLoader.init()` | DB `lc_volc_account` 激活账号 → env `VOLC_ARK_API_KEY` → yml `volcengine.ark-api-key/ark-model` → DB `huoshan.ark_api_key/ark_model` | 空 key 不覆盖；`huoshan.ark_endpoint` 仅 `initDefaultConfig` 预置、**全仓无读取方（死键）**，ARK URL 实为类内常量 |
| 火山 CV AK/SK | `applyAccountConfig()` CV 分支 → `configure(ak,sk,region)`；`HuoshanConfigLoader.init()` | DB 激活 CV 账号 → env `VOLC_ACCESS_KEY/VOLC_SECRET_KEY` → yml `volcengine.access-key/secret-key/region` → DB `huoshan.access_key/secret_key` | 异步签名提交 `CVSync2AsyncSubmitTask` + `pollResult` 轮询 2s×30 |

### 3b.2 启动期二选一互斥（纠正“顺序降级/主备并存”误读）

- `VolcAccountService.initActiveAccount()`：`active=model_seller` 时仅 `applyZyBridge()` 后直接 `return`，火山账号不应用；否则取激活火山账号 `applyAccountConfig()`，再 `applyZyBridge()`（此时清空智云）。
- 结论：启动态智云/火山**互斥注入**；运行时 `tryOn()` 按 `zyApiKey` / `arkApiKey` / CV 内存字段是否非空决定可走通道，**现状不存在“智云主、火山备、主恢复自动回切”**。
- 火山“余额 <5 元换号、≤3 次”是同一供应商账号池内换号，不是智云/火山供应商主备切换。
- 欠费语义现状：智云通道命中欠费/429/quota exceeded 不跨切火山、提示充值；方向与 S3“FUND_EXHAUSTED 不跨钱包”一致，但缺统一六类错误分桶与显式主备状态计数。

### 3b.3 旧文本旁线归属（避免与主计费链混同）

- `AiAgentService` 读 `ai.api_key`、`ai.api_url`；`MerchantAiConfigController` 展示 `ai.api_url`、读 `ai.api_key`、写 `ai.api_key`；主计费链 `ModelRouterService` **不读**这两个键。二者为并行旧旁线，是 S4 只读兼容/收敛对象，不计入主对话 token 计费主链。

### 3b.4 对设计稿的只读影响（建议，不直接编码）

| 补核事实 | 关联稿 / 决策 | 只读建议 |
|---|---|---|
| 智云 key/model 藏 `geo.provider.list` JSON、硬过滤 seedream、只取首个 | S2 §6 候选梯队；P2 后台 | 显式化后智云块独立于 `geo.*` 二选一开关，支持有序候选列表与真实 model code；`geo.*` 仅作兼容读取 |
| 启动期二选一、无主备并存/回切 | S3 Governor；D3 / D4 | Governor 状态机、primary/standby 与健康双门回切属新增能力，现状不具备；手动回主优先、自动回主按 S3 阈值 |
| ARK/CV 多级 env→yml→DB 静默回落 + 死键 `ark_endpoint` | S1 地基；S4 去回落 | 收敛为 DB 主备块单一来源，移除静默回落默认与死键；配置异常不落危险默认值 |
| 旧 `ai.api_*` 双轨并存 | S4 旧键兼容 | 只读保留、不回写；下线顺序按 S4 另议，不在本期删读取代码 |

### 3b.5 补充核实文件

- `mod-saas-core/.../service/VolcAccountService.java`（`applyAccountConfig` / `applyZyBridge` / `initActiveAccount`）
- `mod-saas-core/.../config/HuoshanConfigLoader.java`（`init` 回落优先级与 SIMULATION 告警）
- `mod-saas-core/.../service/HuoshanTryonService.java`（`configureZy` / `configureArk` / `tryOn` 通道判定）
- `mod-saas-core/.../service/AiAgentService.java`、`mod-merchant/.../controller/MerchantAiConfigController.java`（旧旁线读写）

---

## 4. 仍需外部实测、本卡无法替代（沿用只读核查包 §7）

1. 智云候选模型真实 model code、双图参考支持度、专属 key 与余额归属。
2. OmniRoute 组合名全集与 `high-availability` 实际路由的底层模型。
3. 视频主/备块真实提交与查询端点连通性、`query_url` 在各网关的可用性（D13）。
4. 供应商“余额不足/欠费”响应样本与 HTTP 状态映射（喂给错误分类器，不能由源码推断）。
5. 各通道真实计费口径（试戴次、token、视频任务/时长/分辨率），供 D2/D10 决策。

## 5. 核实文件清单

- `mod-saas-core/src/main/java/com/lenscabin/saas/service/ModelRouterService.java`
- `mod-ai-agent/src/main/java/com/lenscabin/ai/service/VideoGenerationService.java`
- `mod-ai-agent/src/main/java/com/lenscabin/ai/agent/marketing/ContentPipelineService.java`（视频提交/轮询/重试包装段）

> 边界：本卡不包含 S3 Governor、D14 跨进程状态、D17 阈值生产校准与蓝图 C（PG / 周期票 / 双账本）内容；与主稿、S1–S6、决策清单、只读核查包配套阅读，互不替代。
