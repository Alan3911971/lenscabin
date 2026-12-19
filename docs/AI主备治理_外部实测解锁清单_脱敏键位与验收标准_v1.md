# AI 主备治理 · 外部实测解锁清单（脱敏键位 + 验收标准）v1

- **用途**：汇总必须靠**真实后台/真实凭证/真实上游响应**才能定稿的事项（D7、D13、P3 候选点亮、D17/口径样本采集）。本地代码与 SQL 无法替代外部实测；本清单只给**键名、模型类别候选、通过判据与保持关闭条件**，供用户本人在后台配合实测。
- **红线**：①本清单与仓库**不记录任何密钥明文/账号 token**，只写键名与模型 code 占位；②助手不代填密钥、不代点保存/切换/删除；③任一项未达验收，对应块保持 `enabled=false`/纯主运行，不得用代码默认值臆断点亮；④实测结果回填到文末记录表，执行人=用户本人。
- **版本**：v1.0　**编写日期**：2026-11-03

---

## 通用前置

- 配置写入表 `lc_saas_config`（键名见各节）；secret 类键在后台以掩码框展示，保存回写走既有 secret 同步逻辑（7 词并集，见 `ConfigUpsertPolicy` / `config-row.html`）。
- 每项实测都要留下可审计证据：时间、键名、**模型 code（非密钥）**、上游返回 code/状态、任务或请求标识、耗时、是否出图/出片；错误样本要区分「欠费」与「限流 429」（见 D 节）。
- 所有「不通过」默认动作：维持现状纯主、不切换、不跨块、不扣费。

## A. D7 · 文本 OmniRoute 组合名白名单（当前阻塞项）

**待核配置键（键名级，不含值）**

| 键名 | 现状默认 / 说明 |
|---|---|
| `ai.omniroute.api_url` | 默认 `http://lingdie.com:20128/v1/chat/completions`；须确认生产可达与最终 URL |
| `ai.omniroute.model` | 主默认候选 `high-availability`；`priority-fallback`、`auto` 是否为有效组合名待核；**禁止直接填厂商原生 code** |
| `ai.omniroute.api_key` | 密钥值仅存于配置库/后台，本清单不记录 |
| `ai.omniroute.timeout` | 默认 60s；记录生效值即可 |

**实测步骤与通过判据**

1. 用 `high-availability` 各发起 1 次无 storeId 文本调用与 1 次带 storeId 调用，确认返回非空、无鉴权错误、返回 usage 可解析；
2. 对 `priority-fallback`、`auto` 各做最小一次调用：记录是否被网关接受、返回质量、计费/计费说明（`reasoning_tokens` 是否额外计费待核）；
3. **白名单通过标准**：网关稳定接受、错误响应中明确「未知模型/组合」语义；形成「组合名 → 是否保留 → 计费说明」三列结论；
4. **不通过处理**：`high-availability` 作为唯一主默认；无效组合不进入白名单；其余维持自由文本不校验的现状不得改为「先放行再说」。
5. 代码门禁：将来白名单以运行时校验为准，非法组合名/厂商 code 拒绝保存（本期未实现，见阶段 2）。

## B. D13 · 视频 `volc.video` 备块点亮门禁（默认 `enabled=false`）

**待核配置键（键名级，不含值）**

| 键名 | 说明 / 已知事实 |
|---|---|
| `ai.video.api_url` | 提交端点（submitGeneration 用 POST） |
| `ai.video.query_url` | 查询端点（pollGeneration 用 GET）；现状路径翻译：`/v1/videos/generations`、`/v1/contents/generations` → `/api/v3/contents/generations/tasks`；**智云同前缀 GET 历史上返回 401，须独立核实查询可达性** |
| `ai.video.model` | 代码默认方舟值不等于线上可用备块；真实 model code 须实测后登记 |
| `ai.video.api_key` | 独立 key；须与主块 key 去重（不得复用同一凭据充当两块） |
| `ai.video.timeout` | 轮询等待上限；记录生效值 |

**闭环验收（缺一不可，否则保持关闭）**

1. **提交**：`submitGeneration(prompt, imageUrls, duration, ratio)` 成功返回任务标识；
2. **轮询**：`pollGeneration` 能在 `429/5xx` 继续等待、`401/403` 当场判死的现有逻辑下拿到终态成功；
3. **转存**：`persistVideo` 成功落盘非空 mp4（<1024B 回退远端签名 URL 的旧逻辑要确认不被误判为成功）；
4. **凭证独立性**：备块使用独立 key、独立余额/计费主体，不与主块共用；
5. **参数现状**：调用方 `ContentPipelineService` 硬编码 `duration=10`、`ratio="9:16"`；D11 本期不参数化，实测沿用该参数。
6. **不通过处理**：`enabled=false`、纯主运行；不得用代码默认 model 臆断点亮（决策清单 D13 门禁）。

## C. P3 · 试戴候选模型梯队点亮（智云内部升降级，`verified` 门禁）

**事实边界**：候选分「图像试戴」与「视频」两类，不可混用；截图仅提供类别线索，**具体 model code、双图参考支持度、出图质量须实测**；未实测一律 `verified=false`、`CandidateModel.isUsable()=false`，不可选。

| 候选域 | 类别线索（非最终 code） | 关键配置位置（键名级） |
|---|---|---|
| 智云图像试戴候选 | seedream 系列、Qwen image 系列、Wan2.6-Image 等「输出图片」类 | `geo.provider.list` JSON 内 `models[]`；`zyApiKey`、`zyModel`（密钥值不入档） |
| 火山 Ark 图像候选 | 经 `ark_api_key`/`ark_model` 的图像生成模型 | `huoshan.ark_api_key`、`huoshan.ark_model`（值不入档） |
| 视频候选（勿混入试戴梯队） | Wan 系列等视频生成模型 | 归 D13 视频线，不进试戴 `CandidateLadder` |

**点亮判据（每个候选单独记录）**

1. 支持真实试戴输入（人像 + 镜框图双参考，或现状要求的参考组合）；
2. 成功返回可用结果、记录 requestId/耗时/失败码；
3. 计费与额度主体明确（属哪个钱包域，禁止跨钱包替付）；
4. 满足 `enabled=true && verified=true` 才进入 `CandidateLadder.firstUsable()`；同 provider 内按 order 升降级，跨 provider 不混入（`CandidateLadder` 已强制）。
5. **不通过处理**：保留为未 verified 占位，不参与选路。

## D. 阈值与口径样本采集（服务 D17 校准 + 限流/欠费拆分阶段 1）

**采集字段（只采错误上下文，不采密钥值）**

- 来源线（试戴 CV / Ark / 智云 / 文本 / 视频）、stage、时间、上游 HTTP 状态码或业务 code、错误文案片段（脱敏）、归类建议（欠费 / 限流429 / 超时 / 5xx / 401 / 404 / 其他）、当时是否触发换号或重试、结果。
- 重点采集两类易混样本：①真欠费（余额/额度耗尽）的状态码与文案；②真限流（429/rate limit/too many requests）的状态码与文案。
- 样本量参考：`faildownThreshold=2`、`minStandbySeconds=180`、`probeSuccessStreak=3` 为开发初值（`TryonGovernorDefaults`）；样本不足不调参（D17），至少覆盖一个完整业务高峰窗口再评审。

## 实测记录表（用户实测后回填；值栏只写模型 code/结论，不写密钥）

| 编号 | 决策项 | 实测日期 | 模型/组合 code（非密钥） | 闭环是否通过 | 归类结论 | 执行人 | 备注/外部核实编号 |
|---|---|---|---|---|---|---|---|
| A1 | D7 high-availability |  |  | ☐通过 ☐不通过 |  |  |  |
| A2 | D7 priority-fallback |  |  | ☐通过 ☐不通过 |  |  |  |
| A3 | D7 auto |  |  | ☐通过 ☐不通过 |  |  |  |
| B1 | D13 提交端点 |  |  | ☐通过 ☐不通过 |  |  |  |
| B2 | D13 查询端点 |  |  | ☐通过 ☐不通过 |  |  |  |
| B3 | D13 转存闭环 |  |  | ☐通过 ☐不通过 |  |  |  |
| B4 | D13 独立 key 去重 |  |  | ☐通过 ☐不通过 |  |  |  |
| C1 | 智云候选① |  |  | ☐通过 ☐不通过 |  |  |  |
| C2 | 智云候选② |  |  | ☐通过 ☐不通过 |  |  |  |
| D1 | 欠费样本（状态码+文案类别） |  | — | ☐已采 ☐不足 |  |  |  |
| D2 | 限流429样本（状态码+文案类别） |  | — | ☐已采 ☐不足 |  |  |  |

## 与代码门禁的对应

- 实测未完成前：`TryonCallCoordinator.conservativeDefault()` 恒走主、欠费拒绝、跨钱包不替付；备块 `enabled=false`；候选 `verified=false`；视频不扣账（D10 provisional）。
- 实测通过后：按决策清单 §3 顺序逐项转正式结论，再进入阶段 2 接线与阶段 3 灰度；任何上线/保存/切换动作由用户本人执行或单独授权。
