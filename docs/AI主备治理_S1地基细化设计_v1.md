# AI 主备治理 S1 地基细化设计（错误分类器 · 块配置模型 · key 去重 · 只读可观测 · 现值核查 · 试戴基线）

- **文档状态**：只读设计稿（本期不写业务代码、不改库、零 DDL；本文是主稿 S1 阶段的落地细化，供评审后再进入编码）
- **上游主稿**：`docs/AI试戴视频文本分线配置与去兜底隔离方案_v1.md` v1.5.1（下文简称“主稿”，引用用主稿章节号）
- **版本**：S1-v1.0　**编写日期**：2026-11-02
- **一句话定位**：S1 只做“分得清（错误六类）、读得到（块配置模型）、查得出（key 不串）、看得见（只读埋点/面板）、核得实（现值核查）、站得稳（单一试戴基线）”；**不做任何自动切换、不引入 Governor 状态机**（Governor 属 S3）。
- **硬约束**：无新增表/列；不新建 Redis/熔断框架；不改 `lc_saas_config` 结构；S1 编码成果可整体关闭（不读新键即回退旧读取），不产生外呼成本（不发主动探测）。

---

## 0. S1 范围、边界与验收标准

### 0.1 做什么 / 不做什么

| S1 交付物 | 做 | 不做（留给后续阶段） |
|---|---|---|
| ① 错误六类分类器 `UpstreamErrorClassifier` | 统一定义 `ErrorClass`、输入/输出契约、判定规则与单测矩阵；业务代码在 S2 起逐步采纳 | 不实现 429 退避定时器、不实现降级计数状态机、不直接切备 |
| ② 块配置模型 `BlockConfigSource` | 定义块标识、键名规范、取值优先级（新键→旧键→常量）、短 TTL 缓存、结构校验 | 不拆 HTTP client（S2/S4/S5）；不实现 Governor 选路（S3） |
| ③ 跨块 key 去重 `KeyDedupGuard` | 保存时规范化比对、冲突定位到块/字段；启动只读告警 | 不自动改写旧键、不自动迁移既有现值 |
| ④ 只读可观测 | 最小调用事件埋点 + 内存错误计数 + 后台**只读**视图（配置现值掩码、错误类分布、最近事件） | 不输出 `PRIMARY/DEGRADED` 状态、不做切换按钮、不落状态表 |
| ⑤ 线上现值核查 | 只读 SQL + 归类模板 + key 重复值排查思路；结论回填主稿 §9.B-1 | 不在无连接情况下臆测现值；不执行任何 UPDATE/DELETE |
| ⑥ 试戴固定基线 | 只点亮 1 个 verified 基线候选，其余占位关闭；统一错误出口 | 不做多模型梯队运行时执行（S2）、不接备块（S3） |

### 0.2 S1 完成标准（DoD，供编码阶段逐项勾选）

1. `ErrorClass` 六类与主稿 §0.5 完全一致；分类器纯逻辑单测全绿（§1.4 矩阵）。
2. `BlockConfigSource` 按“库新键 → 旧兼容键 → 代码常量”取值；缺主块/缺 key 时不返回模拟值，给出结构化缺失错误（主稿 §1.9）。
3. `KeyDedupGuard` 对启用块内 bearer key 重复给出拒绝并指明冲突块；空值/旧键兼容期不误报。
4. 后台只读视图可展示：块、enabled、key 掩码（仅末 4 位）、model、配置来源、近段错误类计数、最近一条事件摘要；页面无“启用主备/切换主备”动作。
5. 只读 SQL 与归类模板就位；待真实库连接后按 §5 回填，不伪造结果。
6. 编译通过（主稿 §6.1 命令）；Grep 确认 S1 新增代码不含 `switch/degrade/routeToStandby` 等切换语义调用。
7. 关闭条件可达成：配置不读新键时，现有旧读取行为不变；S1 新增组件可整体摘除而不影响启动。

### 0.3 与主稿章节对应

| 本文 | 主稿依据 |
|---|---|
| §1 错误分类器 | 主稿 §0.5、§1.7、§5.2-1、§6.4 |
| §2 块配置模型 | 主稿 §2.4、§3.1、§3.2.1、§3.5、§3.6 |
| §3 key 去重 | 主稿 §1.1、§3.5（第2/5项） |
| §4 只读可观测 | 主稿 §3.1 展示项、§1.8、§7（事件落日志） |
| §5 现值核查 | 主稿 §2.4、§9.B-1 |
| §6 试戴基线 | 主稿 §3.2.1、§4.1、§8 S1 |
| §7 落点约束 | 主稿 §5.1、§5.6、附录 A |

---

## 1. 交付物①：错误分类器 `UpstreamErrorClassifier`

> 目标：把“HTTP 状态码 + 响应体片段 + 异常类型 + 调用阶段”统一映射为六类 `ErrorClass`，并输出“是否可降级、计入哪个计数桶、日志级别、是否需人工复核”等派生决策位；**分类器本身无状态、不决定切换**。

### 1.1 输入契约 `ClassifyInput`（设计字段）

| 字段 | 类型 | 含义 | 备注 |
|---|---|---|---|
| `line` | enum `TRYON/VIDEO/TEXT` | 业务线 | 与主稿三线一致；`VISION` 不调用本分类器 |
| `phase` | enum `PRECHECK/SUBMIT/POLL/CHAT/CALL` | 调用阶段 | `PRECHECK`=门店本地额度预检；`SUBMIT`=视频提交；`POLL`=视频轮询；`CALL/CHAT`=同步出图/对话 |
| `httpStatus` | Integer（可空） | HTTP 状态码 | 异常未拿到响应时为空 |
| `bodySnippet` | String（截断 ≤512 字符，去换行） | 响应体片段 | 仅用于关键词匹配，不落库、不完整记录 |
| `exceptionType` | String（简单类名） | 抛出异常类型 | 如 `SocketTimeoutException`、`ConnectTimeoutException` |
| `timeoutFlag` | boolean | 是否超时/读超时 | 调用方显式标注 |
| `localQuotaExhausted` | boolean | 门店本地额度预检是否未过 | 为 true 时直接走 `LOCAL_QUOTA_EXHAUSTED`，且不得再发外部请求 |
| `modelCode` / `blockId` | String | 用于日志溯源 | 不参与分类判定 |

### 1.2 输出契约 `ClassifiedError`

| 字段 | 取值/类型 | 说明 |
|---|---|---|
| `errorClass` | `ErrorClass` 六类之一 | 见 §1.3 |
| `bucket` | enum `FAILDOWN` / `FUND` / `NONE` | `FAILDOWN`=后续 Governor 可计入主失败；`FUND`=欠费独立桶；`NONE`=不计数（配置错/本地额度/待复核） |
| `degradeEligible` | boolean | **仅为建议位**：是否属于“可用性类、可被降级”的错误；S1 不消费，S3 Governor 结合 `authFailDegrade` 开关再决策 |
| `retryable` | boolean | 是否值得同块内短重试（如 429、瞬时 5xx）；退避执行留给 S2/S3 |
| `reviewFlag` | boolean | 是否无法可靠归类、需人工看日志复核（保守置 true，不直接计数） |
| `logLevel` | `INFO/WARN/ERROR` | 推荐日志级别 |
| `userMessageKey` | String 枚举键 | 终端文案类型，禁止把错误细节/key 抛给用户 |
| `evidence` | String | 截断后的证据摘要（状态码 + 命中关键词，不含密钥），供日志使用 |

### 1.3 判定规则（优先级自上而下，先命中先定；与主稿 §0.5 对齐）

| 顺序 | 命中条件（满足任一即归该类） | `ErrorClass` | bucket | degradeEligible | retryable | logLevel | userMessageKey |
|---|---|---|---|---|---|---|---|
| P0 | `localQuotaExhausted=true`（预检阶段，无外部请求） | `LOCAL_QUOTA_EXHAUSTED` | NONE | false | false | WARN | `LOCAL_QUOTA_HINT`（提示门店/商家充值，B 端可见） |
| P1 | `bodySnippet` 命中欠费词：`余额不足 / 账户余额 / insufficient balance / insufficient fund / quota exceeded / 额度不足 / out of credit`（无论状态码；429 仅在**不含**欠费词时归 RATE） | `FUND_EXHAUSTED` | FUND | false | false | ERROR（预留管理员告警） | `UPSTREAM_BUSY`（终端脱敏“服务繁忙稍后重试”，不暴露余额/钱包） |
| P2 | `httpStatus∈{401,403}` 且 P1 未命中 | `AUTH_FAIL` | NONE（条件候选） | 条件 true（由 `authFailDegrade` 开关 + 备块自检决定，S1 不定） | false | WARN | `UPSTREAM_BUSY`（不暴露凭证问题） |
| P3 | `httpStatus∈{400,404,422}` 或命中 `invalid parameter / model not found / model code not exist / unsupported model / 404 model` 等配置语义词 | `CONFIG_ERROR` | NONE | false | false | ERROR | `CONFIG_FAIL_HINT`（内部排障，面向管理员；不重试、不切备） |
| P4 | `httpStatus=429` 且无欠费词 | `RATE_LIMITED` | FAILDOWN | true（先退避一次仍 429 才计；S1 仅给建议位） | true | WARN | `UPSTREAM_BUSY` |
| P5 | `httpStatus∈{500,502,503,504}` 或 `timeoutFlag=true` 或异常为连接/读超时、`UnknownHostException`、`SSLException`、连接被重置等网络层异常；或已发请求但响应体为空且非 2xx | `UPSTREAM_UNAVAILABLE` | FAILDOWN | true | true | WARN | `UPSTREAM_BUSY` |
| P6 | 以上均不命中（无状态码、无关键词的笼统 `RuntimeException` 等） | `UPSTREAM_UNAVAILABLE`（保守暂归） | NONE | false（S1 不计入；待补规则后再开放） | false | ERROR | `UPSTREAM_BUSY` |

补充细则：

1. **429 与欠费区分**：先查欠费关键词再看 429；禁止把限流当欠费，也禁止把 `quota exceeded` 当限流反复重试（主稿 §6.4-2/5）。
2. **视频提交 vs 轮询**（主稿 §9.A-4）：提交阶段 `SUBMIT` 拿到 401/403 归 `AUTH_FAIL`、5xx/超时归 `UPSTREAM_UNAVAILABLE`；轮询阶段 `POLL` 的 401/403 按现状判死并归 `AUTH_FAIL`，429/5xx 继续等待时不改判为失败、只记 WARN 事件。
3. **未识别异常保守化**：P6 归 `NONE` 桶 + `reviewFlag=true`，避免笼统异常被误计入降级；规则库随实测扩充。
4. **分类器不看金额、不看钱包名**；钱包/余额展示与告警是后台治理面的事，分类器只输出类别。
5. **成功路径**：`httpStatus=2xx` 且业务成功 → 不产生 `ClassifiedError`；由调用方在成功时记录成功事件（§4）。

### 1.4 单测用例矩阵（编码阶段逐条实现；先于任何切换逻辑）

| # | 输入要点 | 期望 errorClass | bucket | degradeEligible | reviewFlag |
|---|---|---|---|---|---|
| 1 | PRECHECK：本地次数=0 | LOCAL_QUOTA_EXHAUSTED | NONE | false | false |
| 2 | 400 + body “invalid parameter” | CONFIG_ERROR | NONE | false | false |
| 3 | 404 + model code 不存在 | CONFIG_ERROR | NONE | false | false |
| 4 | 401，无欠费词 | AUTH_FAIL | NONE | 条件位输出 true 建议 | false |
| 5 | 403 + body 无欠费词 | AUTH_FAIL | NONE | 条件位 true 建议 | false |
| 6 | 429 + body 无欠费词 | RATE_LIMITED | FAILDOWN | true | false |
| 7 | 429 + body “insufficient balance” | FUND_EXHAUSTED | FUND | false | false |
| 8 | 200 + body “余额不足”（业务级欠费，HTTP 200 但失败） | FUND_EXHAUSTED | FUND | false | false |
| 9 | 500 空响应 | UPSTREAM_UNAVAILABLE | FAILDOWN | true | false |
| 10 | 502/503/504 各一例 | UPSTREAM_UNAVAILABLE | FAILDOWN | true | false |
| 11 | read timeout（timeoutFlag） | UPSTREAM_UNAVAILABLE | FAILDOWN | true | false |
| 12 | UnknownHostException | UPSTREAM_UNAVAILABLE | FAILDOWN | true | false |
| 13 | 视频 POLL 阶段 401 | AUTH_FAIL | NONE | 条件位 true 建议 | false |
| 14 | 视频 POLL 阶段 429（继续等待，不记失败桶） | RATE_LIMITED | NONE（POLL 不写 FAILDOWN） | false | false |
| 15 | 视频提交笼统 `RuntimeException(“提交失败: HTTP 500”)` 能解析出 500 | UPSTREAM_UNAVAILABLE | FAILDOWN | true | false |
| 16 | 视频提交笼统异常且无状态码/无关键词 | UPSTREAM_UNAVAILABLE（P6） | NONE | false | true |
| 17 | body 含 “quota exceeded” | FUND_EXHAUSTED | FUND | false | false |
| 18 | 超时但 body 同时含欠费词：以 P1 优先归 FUND | FUND_EXHAUSTED | FUND | false | false |
| 19 | 2xx + 业务成功：不生成错误对象（调用方记成功事件） | —（无错误） | — | — | — |
| 20 | 缺 key（配置缺失，发生在请求构造前） | 不归外部六类；归配置缺失错误（§2.5），bucket=NONE | NONE | false | false |

> 说明：#14 体现“轮询等待类信号不进入主失败计数”；#18 体现欠费词优先级最高；#16/#20 体现保守不计数。

### 1.5 落点建议（详见 §7）

- `ErrorClass`（枚举）、`ClassifiedError`、`ClassifyInput`、`UpstreamErrorClassifier`（纯静态/无状态方法）置于 `mod-common`，便于试戴（saas-core）与视频（mod-ai-agent）共用；不依赖任何 HTTP 客户端与 Spring 状态。

---

## 2. 交付物②：块配置模型 `BlockConfigSource`

### 2.1 块标识模型

- 维度：`line ∈ {tryon, video, text}` × `role ∈ {primary, standby}` × 可选子块（试戴备内 `ark` / `cv`；文本档案；视觉辅助 `vision` 游离在外、不接治理）。
- 稳定标识 `BlockId`（建议 record/枚举值对象）：`line + role + subBlock`；展示名仅供后台，不参与取值。
- 视觉辅助 `volc.vision.*` 只建模为独立配置块，**不进入主备治理映射**（主稿 §0 决策第1条、§2.3）。

### 2.2 逻辑块 ↔ 存储键清单（展开主稿 §3.6；全部复用 `lc_saas_config`，零 DDL）

| 逻辑块 | 新键（建议） | 类型/取值 | 必填条件 | 代码常量兜底 | 旧键只读兼容 |
|---|---|---|---|---|---|
| 试戴主梯队 | `zhiyun.tryon.models` | JSON 数组（schema 见 §2.4） | 主块启用时必填且 ≥1 个 verified | 无（不硬编码多候选） | `geo.provider.list`、`geo.provider.active` |
| 试戴备 ARK | `volc.tryon.ark.enabled` | bool，默认 false | 备启用才校验其余字段 | false | — |
| | `volc.tryon.ark.api_url` | URL | enabled=true 时必填 | `https://ark.cn-beijing.volces.com/api/v3/images/generations` | — |
| | `volc.tryon.ark.model` | 模型 code | enabled=true 时必填 | 现状默认 `doubao-seedream-3-0-t2i-250415`（仅兜底，不直接采用为线上值，主稿 §2.4） | `huoshan.ark_model` |
| | `volc.tryon.ark.api_key` | 密钥，bearer | enabled=true 时必填且通过去重校验 | 无有效常量即视为未配置 | `huoshan.ark_api_key` |
| | `volc.tryon.ark.timeout` | ms，整数 ≥1000 | 可选，默认建议 30000 | 现状超时值 | — |
| 试戴备 CV（默认关） | `volc.tryon.cv.enabled` | bool，默认 false | 默认关，无需必填 | false | `lc_volc_account(accountType=CV)`（表只读映射，不改表结构） |
| | `volc.tryon.cv.access_key/secret_key/region/req_key` | 字符串 | enabled=true 时整组必填 | 无 | 同上旧表映射 |
| 视频主 | `zhiyun.video.enabled` | bool，默认 true（生产现值承接） | 主块启用必填 | true | `ai.video.enabled`（如有） |
| | `zhiyun.video.api_url` / `.query_url` / `.model` / `.api_key` / `.timeout` | 字符串/整数 | enabled=true 必填、key 通过去重 | 现状 `ai.video.*` 仅作只读兜底，线上值以库为准 | `ai.video.api_url`、`ai.video.query_url`、`ai.video.model`、`ai.video.api_key` |
| 视频备 | `volc.video.enabled` | bool，默认 **false** | false 即未配置不报错 | false | 无 |
| | `volc.video.api_url/query_url/model/api_key/timeout` | 同上 | enabled=true 才校验；未取得真实值保持 false | 无有效值即 disabled | 无 |
| 文本主档案 | `text.omniroute.enabled` | bool，默认 true | 主档案启用必填 | true | `ai.omniroute.enabled`（如有） |
| | `text.omniroute.api_url` | URL | 必填 | `ModelRouterService` 默认 URL 仅兜底 | `ai.omniroute.api_url`、`ai.api_url`（旧） |
| | `text.omniroute.model` | **组合名**，命中白名单（§2.6） | 必填、禁止厂商 code | `high-availability`（仅兜底） | `ai.omniroute.model` |
| | `text.omniroute.api_key` / `.timeout` | 密钥/整数 | 必填、去重校验 | — | `ai.omniroute.api_key` |
| 文本备档案 | `volc.text.omniroute.enabled` | bool，默认 false | false 不校验 | false | 无 |
| | `volc.text.omniroute.api_url/model(组合名)/api_key/timeout` | 同上 | enabled=true 才校验；后端仍走 OmniRoute，非火山原生对话（主稿 §2.3） | — | 无 |
| 视觉辅助 | `volc.vision.enabled/api_key/model` | bool/字符串 | 可选；独立于主备 | 现状 `FaceAnalyzerService` 默认仅作兜底 | `huoshan.ark_vision_model` |
| 治理参数（**S1 只定义键与默认值，不被运行逻辑读取**；Governor 属 S3） | `{tryon|video|text}.standby.enabled` | bool，默认 **false** | — | false | 无 |
| | 同名前缀 `.primary` / `.block` | 块 id | — | `primary=zhiyun`、`.block=volc` | 无 |
| | `.faildownThreshold` | int，默认 2 | ≥1 | 2 | 无 |
| | `.minStandbySeconds` | int，默认 180 | ≥0 | 180 | 无 |
| | `.probeIntervalSeconds` | int，默认 0（试戴/视频被动；文本待计费核实） | ≥0 | 0 | 无 |
| | `.probeSuccessStreak` | int，默认 3 | ≥1 | 3 | 无 |
| | `.authFailDegrade` | bool，默认 false | — | false | 无 |
| | `.forcePrimary` | bool，默认 false | — | false | 无 |

> 治理键在 S1 的处理：仅纳入“键定义、默认值、结构校验与后台只读展示”，`BlockConfigSource` 不对 `standby.*` 产生选路行为；避免在 S1 提前引入状态机（对应主稿 §8 S1 不接自动切换）。

### 2.3 取值优先级、加载与缓存

1. 优先级：**`lc_saas_config` 新键 → 旧兼容键 → 代码常量默认**；任一层命中即停；旧键仅只读、不回写（主稿 §2.4）。
2. 缓存：块配置读取走短 TTL 内存缓存（建议 30s，主稿 §5.7）；后台保存成功后主动失效相关块缓存；不缓存密钥明文到日志/前端，前端只收掩码。
3. 启动校验（不阻断启动、只 WARN + 面板标黄，除主块缺失给出 ERROR 级启动告警）：
   - 主块 `enabled=true` 但关键字段（url/model/key）缺失 → 结构化缺失结果，业务侧不得用模拟值顶替（§2.5）。
   - 备块 `enabled=true` 但字段缺失 → 降级视为 disabled 并告警，不允许“半配置备块”参与后续阶段。
4. 取值解析由 `BlockConfigSource` 统一提供，业务 Service 不直接散落 `@Value`/直读 `SaasConfigRepository`；复用现有 `SaasConfigService`（`com.lenscabin.saas.service`）作为唯一持久化读取入口。

### 2.4 智云试戴候选 JSON schema（`zhiyun.tryon.models`）

数组元素字段约束：

| 字段 | 类型 | 约束/规则 |
|---|---|---|
| `rank` | int ≥1 | 块内唯一、不重复；小者优先（S1/S2 只作声明，执行排序在 S2） |
| `enabled` | bool | 是否允许被加载；`enabled=true 且 verified=false` 时**占位不执行**（主稿 §3.5 第3项） |
| `verified` | bool | 必须实测成功样例后方可置 true；S1 基线仅 rank1 可 true（§6） |
| `name` | string | 展示名，**禁止直接当作 `code` 提交给上游** |
| `code` | string | verified=true 时非空；为真实 API model code；保存时做非空与长度校验，真伪靠实测 |
| `apiKey` | string | 该候选独立密钥；进入 bearer 去重范围（§3）；未配置则该候选不可用 |
| `mode` | enum `EDIT/T2I` | 试戴必须 `EDIT`（双图参考）；疑似纯 T2I（如候选 9）不得进入 EDIT 链路 |
| `multiImage` | bool | EDIT 链路要求 true；false 且 mode=EDIT 时校验告警 |
| `size` | string（可选） | 支持规格；未知不阻断、记录待补 |
| `note` | string（可选） | 实测结论/备注 |

校验规则：rank 唯一；`enabled && !verified` 不报错但标记“占位”；`verified=true` 但 code 为空 → 保存拒绝；mode=EDIT 但 multiImage≠true → 拒绝保存并提示实测。

### 2.5 无 key / 缺配置行为（失败不模拟，主稿 §1.9）

- 任一启用块缺必填字段：返回结构化“块配置缺失”结果（`blockId/missingFields/configSource`），不调用上游、不返回 mock 成功、不使用兜底模拟响应。
- 终端统一走 `CONFIG_MISSING_HINT`（内部排障信息记日志，用户侧不暴露字段名/key）。
- 禁止保留/新增 `forceSimulate`、`simulateResult`、`simulateTryon` 之类模拟开关（主稿 §5.6；`AiAgentService` 模拟路径 S4 删除，S1 先在文档与校验层禁止新增同类路径）。

### 2.6 文本组合名白名单校验（S1 先固化规则，全集待核实）

- `text.omniroute.model`、`volc.text.omniroute.model` 只接受组合名枚举初值 `high-availability / priority-fallback / auto`（完整全集按网关核实维护，主稿 §9.B-5）；命中 `doubao-*`、`qwen-*`、`seedream-*` 等厂商 code 形态 → 保存拒绝。
- 白名单以配置/枚举常量维护，S1 不依赖网关在线拉取；后台以下拉呈现（主稿 §3.4）。

---

## 3. 交付物③：跨块 key 去重 `KeyDedupGuard`

### 3.1 规范化与分组

1. 规范化：`trim()` 去除首尾空白；统一不做大小写折叠（密钥大小写敏感）；空串与纯空白视为“未配置”，不参与冲突比较。
2. 比较分组（不同类型密钥**不跨组**比较，避免 AK/SK 与 Bearer token 误报）：
   - **Bearer/API Key 组 G1**：`volc.tryon.ark.api_key`、`zhiyun.video.api_key`、`volc.video.api_key`、`text.omniroute.api_key`、`volc.text.omniroute.api_key`、`zhiyun.tryon.models[*].apiKey`。
   - **AK/SK 组 G2**：`volc.tryon.cv.access_key`（组内唯一）、`volc.tryon.cv.secret_key`（组内唯一）；G2 不与 G1 互比。
3. 比较对象为规范化后的密文明文（仅服务端内存比较，不入库、不回显、不写日志）。

### 3.2 冲突判定矩阵

| 比较对 | S1 策略 |
|---|---|
| 主块 key ↔ 同线备块 key（试戴 ARK / 视频 / 两文本档案） | 重复即拒绝保存，指明“主备不得共用凭证” |
| 试戴块 ↔ 视频块 ↔ 文本块（跨线 G1） | 重复即拒绝，避免一把 key 通调三线（用户硬约束） |
| 智云候选之间 `apiKey` | 默认拒绝重复（候选独立额度，主稿 §3.2.1）；如后续确需同 key 多模型，须显式白名单开关，S1 默认不开 |
| ARK Bearer ↔ CV AK/SK | 不比较（类型不同）；但 CV 内 AK 与 SK 各自组内唯一 |
| 视觉 `volc.vision.api_key` | 独立辅助凭证；不与治理块比较，仅做非空校验 |

### 3.3 校验时机与结果形态

1. **保存时强校验**（后台写配置前事务内）：命中冲突 → 拒绝写入，返回冲突块 id、字段名、对比位（不回显对方 key 明文，仅提示“与 xxx 的 api_key 相同”）。
2. **启动/加载时只读告警**：发现存量旧键跨块同值 → WARN 日志 + 面板“待治理”标记，不阻断启动、不自动改写；旧 `ai.video.*` 等兼容键在迁移完成前豁免强拒绝（只提示），避免开发期阻断。
3. `enabled=false` 的块不参与冲突集合（未启用备块空值/占位不报错）。

---

## 4. 交付物④：只读可观测（只看、不切换）

### 4.1 最小调用事件埋点 `AICallEvent`（设计字段）

| 字段 | 说明 |
|---|---|
| `ts` | 时间戳 |
| `line` / `phase` / `blockId` / `role` | 调用定位（role 在 S1 仅记录“实际配置块”，不输出 PRIMARY/DEGRADED 决策） |
| `modelCode` | 实际使用模型 code 或组合名 |
| `outcome` | `SUCCESS / FAIL` |
| `errorClass` / `bucket` / `degradeEligible` / `retryable` | 来自 §1.2 输出 |
| `latencyMs` | 耗时 |
| `configSource` | `NEW_KEY / LEGACY_KEY / CODE_DEFAULT`（识别现值来源，支撑 §5 核查） |
| `storeId`（可选） | 门店归属，用于试戴/文本按店聚合 |
| `evidence` | 截断证据摘要；**严禁写入 key、Authorization、完整请求体** |

> S1 只记录事实事件与计数，不产出“是否切换到备”的状态；状态机字段留 S3。

### 4.2 内存计数（不建表）

- `counts[line][blockId][errorClass]`、`counts[line][blockId][SUCCESS/FAIL]`；`lastErrorAt / lastSucceedAt / lastErrorCode`。
- 进程内聚合（开发期内存，主稿 §9.A-6）；重启清零属预期；文本线跨进程一致性问题不在 S1 解决（§9.B-6）。
- 同时把 `AICallEvent` 以结构化日志输出（JSON 行或结构化 key=value），便于事后 grep/接入后续告警，日志不落密钥。

### 4.3 后台只读视图字段（无操作按钮）

| 视图区 | 列/字段 |
|---|---|
| 块清单 | 线、块 id、role、enabled、配置来源、model、key 掩码（前 2 + 末 4，中间 `****`）、必填缺失标记 |
| 错误概览 | 每块近段 SUCCESS/FAIL、六类计数分布（仅计数与占比，无“降级状态”字样）、最近 ERROR 时间 |
| 最近事件 | 时间、线/块、outcome、errorClass、latencyMs、evidence 摘要、configSource；分页只读 |
| 现值溯源 | 命中的是新键/旧键/常量，支撑主稿 §9.B-1 核查回填 |

禁止在 S1 页面出现：启用/停用主备切换、一键切备、状态灰度开关等写操作；`standby.enabled` 等治理键在 S1 以只读形式展示默认值，不可编辑（编辑入口随 S3 开启）。

### 4.4 与 S3 状态面板的边界

- S1：配置视图 + 错误/事件事实统计。
- S3：在其之上叠加 `PRIMARY/DEGRADED_STANDBY`、`faildownCount`/`fundExhaustedCount`、DEGRADED/FAILBACK 时间与“手动回主”按钮。
- 两层共用 §4.1 事件 schema，避免 S1 输出被推翻重做。

---

## 5. 交付物⑤：线上现值核查（只读；无库连接不臆造结果）

### 5.1 只读 SQL（在具备只读账号的环境执行；禁止任何写操作）

全量相关键（主稿 §2.4）：

```sql
SELECT config_key, config_value
FROM lc_saas_config
WHERE config_key LIKE 'ai.%'        OR config_key LIKE 'geo.provider%'
   OR config_key LIKE 'huoshan.%'   OR config_key LIKE 'zhiyun.%'
   OR config_key LIKE 'volc.%'     OR config_key LIKE 'text.%'
   OR config_key LIKE 'video.%'
ORDER BY config_key;
```

逐块存在性/空值排查（确认哪些新键尚不存在、哪些旧键仍承载现值）：

```sql
SELECT config_key,
       CASE WHEN config_value IS NULL OR TRIM(config_value)='' THEN 'EMPTY' ELSE 'SET' END AS state
FROM lc_saas_config
WHERE config_key IN (
  'zhiyun.tryon.models',
  'volc.tryon.ark.enabled','volc.tryon.ark.api_url','volc.tryon.ark.model','volc.tryon.ark.api_key',
  'volc.tryon.cv.enabled',
  'zhiyun.video.enabled','zhiyun.video.api_url','zhiyun.video.query_url','zhiyun.video.model','zhiyun.video.api_key',
  'volc.video.enabled',
  'text.omniroute.enabled','text.omniroute.api_url','text.omniroute.model','text.omniroute.api_key',
  'volc.text.omniroute.enabled',
  'volc.vision.enabled','volc.vision.api_key','volc.vision.model'
)
ORDER BY config_key;
```

重复凭证只读排查（G1 bearer/api_key；旧 `huoshan.ark_api_key` 一并纳入对照）：

```sql
SELECT config_value,
       COUNT(*) AS ref_cnt,
       GROUP_CONCAT(config_key ORDER BY config_key SEPARATOR ' | ') AS keys_involved
FROM lc_saas_config
WHERE config_value IS NOT NULL AND TRIM(config_value) <> ''
  AND ( config_key LIKE '%.api_key'
        OR config_key = 'huoshan.ark_api_key'
        OR config_key LIKE '%.access_key'
        OR config_key LIKE '%.secret_key' )
GROUP BY config_value
HAVING COUNT(*) > 1
ORDER BY ref_cnt DESC;
```

> `zhiyun.tryon.models` JSON 内的候选 `apiKey` 无法被上表直接覆盖；导出该键 JSON 后在本地离线比对每个候选 key 是否与其他块重复，比对过程不打印明文结果到提交物。

### 5.2 现值归类回填模板（执行后逐行填，回填到主稿 §9.B-1）

| 逻辑块 | 期望新键 | 线上命中键（含旧键） | 值摘要（长度/掩码，不填明文） | 归类（主/备/孤儿/纯旧键/缺失） | 发现问题 | 建议动作（S1/S2/S3/S4/S5） |
|---|---|---|---|---|---|---|
| 试戴主梯队 | `zhiyun.tryon.models` | | | | | |
| 试戴备 ARK | `volc.tryon.ark.*` | | | | | |
| 视频主 | `zhiyun.video.*` | | | | | |
| 视频备 | `volc.video.*` | | | | | |
| 文本主档案 | `text.omniroute.*` | | | | | |
| 文本备档案 | `volc.text.omniroute.*` | | | | | |
| 视觉辅助 | `volc.vision.*` | | | | | |

### 5.3 核查判读规则

1. 生产视频现值归属 `zhiyun.video`（主稿 §9.B-1）；若仍挂在 `ai.video.*` 单键下，记录为“旧键承载主块”，S5 前不拆分备块。
2. 重复值 SQL 命中即说明存在跨块/跨线共用 key，按 §3.2 标记为待治理，S1 只记录不自动改。
3. 备块（视频备、文本备档案、CV、ARK 备）无真实值 → 保持 `enabled=false`，不允许填占位 key 点亮。
4. 文本线上 `model` 现值若是厂商 code 而非组合名 → 列入 S4 收敛项（主稿 §9.B-5），S1 不改造调用。

---

## 6. 交付物⑥：试戴固定基线（S1 单一 verified 候选）

1. 基线候选：`rank=1`、`name=Doubao-seedream-4.5`、`mode=EDIT`、`multiImage=true`、`enabled=true`、`verified=true`；其余 8 个候选在 S1 置 `enabled=false / verified=false` 占位（实测一个再开放一个，主稿 §8.2）。
2. 基线要求：一个真实双图出图样例、成功命中 `SUCCESS` 事件、错误路径能被 §1 分类器覆盖（超时/429/欠费/404 各至少一个演练用例，可用假响应单测，不主动打真实计费端点）。
3. S1 不实现“主失败自动走 rank2”；梯队降级执行在 S2；备块（ARK/CV）启用在 S3。
4. 基线期间智云之外不设试戴备调用；旧自动换号/余额轮换代码不在 S1 删除（删除属 S2，主稿 §5.6），但 S1 的配置模型与校验不再给其提供新入口。

---

## 7. S1 代码落点与依赖约束（设计建议，本期不编码）

### 7.1 建议新增位置（按真实包结构）

| 建议组件 | 建议位置 | 职责 |
|---|---|---|
| `ErrorClass` / `ClassifiedError` / `ClassifyInput` / `UpstreamErrorClassifier` | `mod-common` 新子包 `com.lenscabin.common.ai.error` | 纯枚举 + 纯逻辑判定；无 Spring、无 HTTP 客户端依赖；JUnit 单测 |
| `BlockId`、块配置 POJO、`BlockConfigSource`、`BlockConfigValidator`、`KeyDedupGuard` | `mod-saas-core` 新子包 `com.lenscabin.saas.config.blocks` | 经 `SaasConfigService` 读取；优先级解析；TTL 缓存；结构与 key 校验 |
| `AICallEvent`、内存计数器、事件日志助手 | `mod-common`（事件定义）+ `com.lenscabin.saas.service`（埋点接入） | 事件 schema 共享；业务侧只调用 `record(...)` |
| 后台只读视图（Thymeleaf 片段/接口） | `mod-admin`（SaaS 后台）只读展示；保存强校验在写配置接口内调用 `KeyDedupGuard` | 无切换写动作 |

既有可复用：`com.lenscabin.common.entity.SaasConfig`、`com.lenscabin.common.repository.SaasConfigRepository`、`com.lenscabin.saas.service.SaasConfigService`；不新增 entity/repository/表。

### 7.2 S1 不触碰 / 延后改造清单

- 不新建 `PrimaryStandbyGovernor`（S3）；不实现状态机、防抖、回切。
- 不拆 `ZhiyunImageClient`/`VolcArkImageClient`、不删 `checkAndSwitchAccountIfNeeded` 等旧符号（S2，主稿 §5.6）。
- 不改 `AiAgentService`（含其模拟返回与记账差异，S4）；不在 S1 统一文本双源。
- 不在 `VideoGenerationService`（`com.lenscabin.ai.service`，mod-ai-agent）接配置源（S5）；S1 仅在文档层定义视频块模型。
- 不发任何计费型探测；不新增 Redis、熔断依赖。

### 7.3 依赖方向（单向、禁止反向）

```
业务 Controller / 业务 Service（saas-core、mod-ai-agent）
        │ 依赖
        ▼
BlockConfigSource / AICallEvent（配置与埋点，saas-core/common）
        │ 依赖
        ▼
UpstreamErrorClassifier（common.ai.error，纯逻辑）
```

- `common.ai.error` 不得依赖 `saas-core`、`mod-ai-agent`、HTTP client；
- 配置层不得直接调用业务 Service；
- 业务 Service 不得绕过 `BlockConfigSource` 自行拼 key/url（S1 先约束试戴与文本主读取，视频在 S5 对齐）。

---

## 8. S1 不做清单与风险依赖

### 8.1 明确不做（对齐主稿 §8.2）

- ✗ 自动主备切换、failback、防抖状态机；✗ Redis/Resilience4j；✗ 新建 `lc_ai_model_provider/lc_ai_model_route` 等表；
- ✗ 9 候选一次性点亮；✗ 计费型主动探测；✗ 欠费自动跨钱包；✗ 无真实凭证点亮备块；✗ 火山原生对话客户端。

### 8.2 S1 依赖外部输入项（未满足时相关组件保持 disabled/占位，不阻塞 S1 其他部分）

| 依赖 | 来源 | 未就绪时 S1 处理 |
|---|---|---|
| 线上 `lc_saas_config` 现值 | 只读库连接（主稿 §9.B-1） | §5 模板保留、不填值；配置源以“缺主块告警 + 旧键只读兜底”保守运行 |
| 智云候选真实 code/独立 key/双图能力 | 平台实测（§9.B-3） | 仅 rank1 基线；其余 enabled=false |
| 文本轻探测是否计费 | 网关核实（§9.B-4） | `probeIntervalSeconds=0`，S1 不读治理键 |
| 组合名全集 | 网关核实（§9.B-5） | 白名单仅初值三项，拒绝厂商 code |
| 跨进程共享状态 | 生产前决策（§9.B-6） | S1 内存计数，不承诺跨进程一致 |

### 8.3 主要风险与对策

| 风险 | S1 对策 |
|---|---|
| 笼统异常被误计为可用性失败 | P6 归 NONE + reviewFlag；S1 计数不驱动切换，误判不外溢 |
| 429 与欠费混淆 | 关键词优先于状态码的判定顺序 + 单测 #7/#8/#18 |
| 配置缺失被模拟值掩盖 | §2.5 结构化缺失错误 + 校验拒绝模拟路径 |
| 存量旧键同值触发强拒绝阻断开发期 | 启动只读告警、保存强校验区分“新块强校验 / 旧键迁移期提示”（§3.3） |
| S1 越界提前做状态机 | §0.1/§4.4/§7.2 三处声明边界；DoD 第 6 条 Grep 验证无切换语义 |

---

## 9. S1 → 后续阶段接口预留（保证地基不被推翻）

| S1 产物 | 被谁消费 | 消费方式 |
|---|---|---|
| `ClassifiedError`（bucket/degradeEligible/retryable） | S2 调用方重试决策；S3 `Governor.onResult` | `bucket=FAILDOWN` 才允许进入 `faildownCount`；`FUND` 进入 `fundExhaustedCount`；`NONE` 不计数 |
| `BlockConfigSource`（取值优先级/缓存/校验） | S2 试戴 client、S4 `TextConfigSource`、S5 `VideoConfigSource` | 统一 `resolve(line,role,field)`，业务层不重复实现优先级与缓存 |
| `KeyDedupGuard` | 后台保存接口（含 S2/S4/S5 新增块表单） | 保存前复用同一比对分组与结果结构 |
| `AICallEvent` schema + 内存计数 | S3 状态面板、S6 告警/对账 | 直接扩展 `state`/`since` 字段，不改事件主结构 |
| 试戴基线与候选 schema | S2 梯队执行、S3 备块接入 | rank 排序、verified 门禁沿用，运行时行为后加 |
| 只读 SQL/归类模板 | S6 对账与上线核查 | 从“开发核查”平滑转为“上线验收 checklist” |

---

## 附：S1 编码前检查单（评审通过后使用）

1. 本文与主稿 v1.5.1 口径逐条复核（六类名称、默认阈值、默认纯主、零 DDL、不模拟）。
2. 确认本任务仍处开发阶段、无生产写库要求；若需触碰 `lc_saas_config` 写入，先单独评审备份方案（仓库纪律：先备份、改后编译、生产操作需确认）。
3. 编码任务拆分建议顺序：①common 分类器 + 单测 → ②配置模型与校验（含去重）→ ③事件埋点与只读视图 → ④基线收敛与现值核查模板落地；每步可独立编译回退。
