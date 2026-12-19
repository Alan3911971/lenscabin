# AI 主备治理 S4 文本收敛细化设计（统一配置源 · 组合名白名单 · 去模拟 · 统一记账 · 治理接线预留）

- **文档状态**：只读设计稿（本期不写业务代码、不改库、零 DDL；S4 阶段落地细化，供评审后编码）
- **上游主稿**：`docs/AI试戴视频文本分线配置与去兜底隔离方案_v1.md` v1.5.1；**前置稿**：S1 地基、S2 试戴显式化、S3 试戴 Governor
- **版本**：S4-v1.0　**编写日期**：2026-11-02
- **一句话定位**：S4 **前半先“收敛”**——消除 `ModelRouterService` 与 `AiAgentService` 两套文本客户端、删除模拟返回、统一 token 记账口径、落地组合名白名单与错误分类；**后半再“接治理”**——在收敛后的单一调用面预留并小步接入 `Governor(text)`。**收敛未完成前不挂切换**，避免主备只覆盖一路（主稿 §5.5、§8 S4、§8.1-2）。
- **硬约束**：零 DDL、复用 `lc_saas_config`；不做火山原生对话客户端（备档案仍是第二套 OmniRoute `chat/completions`，主稿 §2.3/§8.2）；`model` 只能是组合名、拒绝厂商 code；删除一切“无 key 返回模拟成功”路径（主稿 §3.5-7、§1.9）；文本线跨 8089/8090，开发期状态内存态、共享方案留 S6（主稿 §9.A-6、§9.B-6）。

---

## 0. 定位、边界与验收标准

### 0.1 做什么 / 不做什么

| S4 动作 | 做 | 不做（留 S5/S6 或本期外） |
|---|---|---|
| 配置收敛 | 统一 `TextConfigSource`：主 `text.omniroute.*` + 备 `volc.text.omniroute.*`；旧 `ai.omniroute.*`/`ai.model`/`ai.api_url` 只读兼容 | 不新建 `lc_ai_model_provider/lc_ai_model_route` 表（主稿 §8.2） |
| 调用收敛 | 统一 OpenAI 兼容 `chat/completions` 调用面（含历史消息、可选图片理解）；纯文本与多模态复用同一档案选择 | 不新增火山原生对话 HTTP client；不把视频任务并入文本线 |
| 记账收敛 | 统一预扣→多退少补（含 `reasoning_tokens`）→失败退款→MODEL 流水；补齐原 `AiAgentService` 漏账/虚估问题 | 不为无门店上下文的内部调用臆造扣账规则（决策 D6） |
| 组合名 | 白名单服务端校验、下拉来源；两档案可选不同组合名；拒绝厂商 code | 不硬编码全集；候选全集以网关实表为准（9.B-5） |
| 去模拟 | 删除 `forceSimulate/simulateResult` 与“缺 key 放行/占位成功”语义 | —— |
| 错误分类 | 接入 S1 `UpstreamErrorClassifier`；收敛过度重试与宽泛 catch；失败语义统一 | S4 收敛阶段不实现跨档案自动切换；切换由预留 Governor 小步启用 |
| 治理预留 | 复用 S3 `LineGovernor` 契约；备档案 enabled 默认 false；轻探测默认 0 | 不引入 Redis/熔断框架；不发计费轻探测直到 9.B-4 核实 |

### 0.2 S4 完成标准（DoD）

1. 生产代码不存在第二套直写 HTTP 的文本客户端；`AiAgentService` 要么并入统一 caller、要么为只委托的 `@Deprecated` 薄门面（决策 D9）。
2. `forceSimulate`、`simulateResult`、缺 key 返回占位成功的分支被删除；单测不再依赖模拟成功（主稿 §5.6）。
3. 任一文本调用的 `model` 经白名单校验；服务端保存/调用时厂商 code 被拒并指明原因（主稿 §6.3-2）。
4. 有 `storeId` 的对话/多模态调用走同一预扣、退款、补扣、MODEL 流水口径；流水 `remark` 可带 `archive/model/tokens`；`refId` 维持 `Long`，字符串 id 只进 remark（沿用 S2 实测结论）。
5. 错误统一经 S1 六类输出；不再对 401/404/欠费执行 5 次指数退避盲目重试。
6. `text.standby.enabled=false`（默认）时纯主档案；收敛完成前 Governor 不产生跨档案跳转；启用前备档案必须 `enabled=false` 直到实测（9.B-3）。
7. 跨块 key 去重生效：两文本档案 key 互不相同，且不与试戴/视频块 key 相同（复用 S1 `KeyDedupGuard`）。
8. 不新增表/列；旧键只读、不回写（主稿 §2.4、§3.6）。

### 0.3 与主稿 / 前置稿对应

| 本稿 | 依据 |
|---|---|
| §1 现状取证 | 主稿 §2.3、§5.5、§9.A-2/9.A-3；真实类见 §1 |
| §2 目标组件 | 主稿 §3.4、§5.1、§5.5；S1 §2 配置源、S3 §2 决策内核 |
| §3 配置与白名单 | 主稿 §3.4、§3.5-2/5、§3.6、§6.3-2 |
| §4 记账 | 主稿 §2.3 账本目标、§1.8、§9.A-3；`QuotaConsumption` 实体实测 |
| §5 去模拟与旧符号 | 主稿 §5.6、§1.9、§9.B-7 |
| §6 错误分类/重试 | 主稿 §6.4、§5.5；S1 §1、S3 §4 |
| §7 Governor(text) 预留 | 主稿 §3.1、§5.2、§5.5、§8 S4、§9.B-4/9.B-6 |
| §8–§9 后台/灰度/用例 | 主稿 §3.5、§7、§6.2/§6.5、§8.2 |

---

## 1. 现状取证（本地已核实；符号定位，行号会漂移）

### 1.1 两套文本客户端对照（事实表）

| 维度 | A：`ModelRouterService`（`mod-saas-core`） | B：`AiAgentService`（`mod-saas-core`） |
|---|---|---|
| 默认 URL | `http://lingdie.com:20128/v1/chat/completions`（`DEFAULT_API_URL`） | `http://192.168.31.228:20128/v1/chat/completions`（`DEFAULT_API_URL`） |
| 默认 `model` | `high-availability`（`DEFAULT_MODEL`） | `priority-fallback`（`DEFAULT_MODEL`） |
| 配置读取 | 旧键 `ai.omniroute.api_url/model/api_key/timeout`（`getConfigValue` → 默认） | 旧键 `ai.api_url`/`ai.model`/`ai.api_key` + 环境变量 `OPENAI_API_KEY/AI_API_KEY/AI_MODEL`；`@Autowired(required=false) setConfigRepo` |
| 默认 key | 常量 `"omniroute"` 占位 | 空则在“URL 非默认”时直接报缺 key；否则用 `NO_KEY_PLACEHOLDER="omniroute"` |
| 超时 | `DEFAULT_TIMEOUT_SECONDS=60`，请求级 timeout 来自配置 | `DEFAULT_TIMEOUT_SECONDS=60`；连接超时 ≤30s；请求 timeout=60s |
| 消息结构 | system + `List<ChatMessage> history` + user；支持 `chatCompletionWithImages`（多模态图片数组） | 仅 system + user 单轮；无 history、无图片入参 |
| 重试 | `callOmniRouteApi` 最多 **5 次**指数退避 2/4/8/16s；**对异常与全部非 200 一视同仁**（401/404/欠费也重试） | 无重试；`catch(Exception)` 后返回 `AgentResult(false,...,message)`，不抛、不分类 |
| 错误形态 | 非 200 `throw new RuntimeException("OmniRoute API HTTP ...")`；失败统一抛 `ModelCallException`；无六类分类 | `AgentResult.success=false` + 文本 error；无错误类、无计数 |
| 门店账本 | `ensureStoreQuotaRow` → `deductBalanceAtomic(storeId,maxTokens)`；成功按 `usageTokens` 多退少补（超额补扣）；失败全额退款；写 `QuotaConsumption(MODEL)` 与 `AiCallLog` | **无 storeId、无预扣、无退款、无 MODEL 流水**；`extractTokens` 找不到 `usage.total_tokens` 时回退固定 `1000L`（虚估） |
| usage 口径 | `prompt_tokens + completion_tokens + reasoning_tokens`；缺 usage 才字符 `/4` 估算 | 只找 `total_tokens`；缺省固定 1000；不识别 reasoning |
| 模拟 | 无 | `forceSimulate` → `simulateResult(agentType,...)` 返回固定 JSON、`success=true`、`tokensUsed=500L` |
| 生产调用方（本地 Grep） | `mod-ai-agent` `BaseAgentPlugin`（文本/多模态/`chatCompletionNoQuota`）；8090 `MerchantWxAgentController`；营销类 agent 间接注入 | 8089 `AgentController`（`call(agentType,input,estimatedTokens)`）；`AiOrderNlpService.call("ORDER_PARSE",...,800)` |

> 另有 `mod-merchant` 的 `ErpAiAgentService`（类名相近但独立），**不属于本“OmniRoute 双源”范围**；S4 先盘点其依赖与账本现状（列入 D9 旁注），不并入统一改造、不删除。

### 1.2 已核实的账本细节（`QuotaConsumption` 实体 + A 服务流水段）

- 字段：`storeId(NOT NULL)`、`quotaType=MODEL`、`agentType`、`modelTokens`、`remark`、`source=AGENT`、`refId(Long)`、`createdAt`；试戴 `tryonCount` 文本线恒不写。
- A 服务成功流水：`storeId / MODEL / agentType / modelTokens=actualTokens / remark="AI模型调用 - "+agentType / source=AGENT / refId=可选 Long`；失败不写 MODEL 流水，但写 `AiCallLog`（既有持久日志，非本次新增表）。
- `AiCallLog`：`siteId=storeId?:0`、`modelName=getModel()`、`callType="chat_"+agentType`、`cost=tokens`、请求/响应截断、`SUCCESS/FAILED`。
- **B 服务无上述任何账本写入**；这是“统一记账”要解决的核心漏账点，但无 `storeId` 时如何记账必须先拍板（D6），不得直接套用预扣。

### 1.3 现状问题清单（S4 要消除）

1. 两个默认 URL、两个默认组合名、两套旧键、两套 HTTP 构造与超时/重试语义；
2. B 路径不记账 + 缺 usage 固定 1000 + 模拟成功 500，成本不可见、口径不可比；
3. A 路径 5 次重试覆盖不可重试错误类，可能放大 401/404/欠费请求次数与延迟；
4. `model` 无白名单强校验，可被填任意厂商 code；
5. 错误未分类，Governor 无可靠 `errorClass` 输入（S1 先于治理落地，主稿 §5.2-1）；
6. 文本服务 bean 随 saas-core 分布在 8089/8090，无状态一致性治理（§7 边界）。

---

## 2. 目标组件设计（收敛优先，治理在后）

### 2.1 组件与建议落点（`mod-saas-core`；纯决策/契约可下沉 `mod-common`，对齐 S1/S3 分层）

| 组件（建议） | 职责 | 依赖 / 边界 |
|---|---|---|
| `TextConfigSource` | 读取主/备档案（url/model/apiKey/timeout/enabled）、旧键只读兜底、短缓存（建议 30s，主稿 §5.7）；输出不可变 `TextArchive` | 复用 S1 `BlockConfigSource` 口径；不直接发 HTTP；不回写旧键 |
| `TextArchive`（值对象） | `{role:primary/standby, archiveKey, apiUrl, model(组合名), apiKey, timeoutSeconds, enabled, multimodal:boolean}` | 字段齐全/缺失由 §3 门禁判定 |
| `ModelAliasWhitelist` | 组合名白名单加载与校验 `isAllowed(alias)`；拒绝厂商 code；来源 = 配置/网关核实清单，不硬编码全集 | 纯逻辑可单测；9.B-5 核实后维护 |
| `TextChatCaller`（统一执行器） | 构造 OpenAI 兼容请求、发起同步调用、解析 content 与 `usage(prompt/completion/reasoning)`、产出 `TextCallResult`；按档案取 url/key/timeout；不含账本、不含切换决策 | 唯一持有文本 HTTP client；收敛后 A/B 两处委托于此 |
| `TextBillingPort`（账本端口） | 有门店上下文：预扣/退款/补扣/写 MODEL 流水；无门店上下文：按 D6 策略（默认只记事件与实耗，不扣门店账） | 实现复用现有 `StoreQuotaModelRepository`/`QuotaConsumptionRepository`；不新增表列 |
| `TextCallResult`（结果对象） | `{success, content, tokens{prompt,completion,reasoning,total}, archiveKey, modelAlias, errorClass, rawStatus, message, requestRef}` | 供调用方、账本、事件、（后续）Governor 共用；不泄露 key |
| `TextGovernor`（§7，预留/小步） | 复用 S3 `LineGovernor`；收敛稳定后决定 `primary/standby` 档案 | 只决策；不发 HTTP、不记账；`standby.enabled=false` 时纯主 |

依赖方向：`Controller/Agent → TextFacade/调用编排 → TextChatCaller + TextBillingPort + (预留)TextGovernor`；`TextConfigSource` 被各组件只读共享；**client 不反向持有 Governor**（沿用主稿 §5.1、S3 §2.1）。

### 2.2 收敛后的调用编排（纯主阶段，默认无切换）

```
入口(8089 AgentController / 8090 MerchantWxAgentController / mod-ai-agent BaseAgentPlugin / AiOrderNlpService)
 → 统一编排方法(storeId?, agentType, systemPrompt, history?, images?, maxTokens, refId?)
 ① TextConfigSource.currentPrimary() → TextArchive；ModelAliasWhitelist.assertAllowed(archive.model)
 ② LOCAL 账本预检（storeId 存在且余额不足 → LOCAL_QUOTA_EXHAUSTED，不发外部请求）
 ③ TextChatCaller.chat(archive, messages, images?) → TextCallResult（内部按 §6 收敛重试）
 ④ TextBillingPort.apply(storeId?, result, agentType, refId, archive)
 ⑤ S1 事件/AiCallLog 记录 archive/model/tokens/errorClass
 ⑥ 返回 content + 实耗 tokens；失败按 errorClass 抛出/返回结构化错误
```

- `images` 为空走纯文本；非空走多模态消息（能力跟随档案；不额外造“文生图/出图”通道，主稿 §8.2/§2.3 定位为对话+图片理解）。
- 收敛阶段 ③ 不读 Governor 状态；`TextGovernor` 存在时仅在 §7 条件满足后才影响第 ① 步档案选择。

---

## 3. 配置模型、逻辑键与组合名白名单（零 DDL）

### 3.1 逻辑键 ↔ 存储映射（`lc_saas_config`；旧键只读兼容，主稿 §3.6）

| 逻辑档案 | 建议新键 | 旧兼容键（只读、不回写） | 默认（开发；代码兜底，不代表线上真值） |
|---|---|---|---|
| 主 `text.omniroute.*` | `text.omniroute.{enabled,api_url,model,api_key,timeout}` | `ai.omniroute.api_url/model/api_key/timeout`；A 服务历史读取 | `enabled=true`；`model=high-availability`；url/key 以库为准（9.B-1/9.B-3） |
| 备 `volc.text.omniroute.*` | `volc.text.omniroute.{enabled,api_url,model,api_key,timeout}` | 无（新建键位；**后端仍打 OmniRoute 网关**） | `enabled=false`；无真实值时保持关（§8.2） |
| 视觉辅助 `volc.vision.*` | `volc.vision.{enabled,api_key,model}` | `huoshan.ark_vision_model` 等旧键（只读） | 不参与主备、不计对话 token 账（主稿 §2.3、9.B-8） |
| 治理参数 | `text.standby.{enabled,primary,block,faildownThreshold,minStandbySeconds,probeIntervalSeconds,probeSuccessStreak,authFailDegrade,forcePrimary}`（与 S3 同构，主稿 §3.1） | 无 | `enabled=false`、`probeIntervalSeconds=0`（文本默认关探测，9.B-4） |

取值优先级：**库新键 → 旧兼容键 → 代码常量默认**（主稿 §2.4）；旧键命中后只用于构建档案，不回写新键。

### 3.2 组合名白名单（`model` 字段）

1. 语义：`model` 是 OmniRoute **路由策略组合名（别名）**，不是厂商具体模型 code；请求体 `"model":"<组合名>"` 由网关再分发（主稿 §2.3、§3.4）。
2. 初值候选（**待网关核实，不得当作最终全集**）：

| 组合名 | 现状出处 | S4 处理建议 | 待核 |
|---|---|---|---|
| `high-availability` | A `DEFAULT_MODEL` | 主档案默认候选 | 语义、计费、可用性（9.B-5） |
| `priority-fallback` | B `DEFAULT_MODEL` | **不作为统一硬默认**；是否保留为可选白名单项待网关核实（D7） | 与 high-availability 差异、是否仍有效 |
| `auto` | 历史推理模式 | 仅在核实可用且 `reasoning_tokens` 计费口径明确后加入；默认不选 | `max_tokens` 下限、reasoning 计费（9.B-5） |

3. 服务端校验（主稿 §3.5-5、§6.3-2）：
   - 保存档案 `enabled=true` 时，`model` 必须命中白名单；命中厂商 code 形态（直连模型 id、含具体供应商型号命名）→ 拒绝保存并提示“请选择组合名”；
   - 运行时档案加载再次校验；非法值降级为“该档案不可用”并告警，**不静默改用另一组合名**；
   - 主/备档案允许填不同组合名，但 key 必须不同（§3.3）。
4. 后台 UI：组合名下拉来自白名单服务端数据，不允许自由输入 code；切换默认组合名属配置变更、记入审计事件。

### 3.3 块级校验（复用 S1，文本线适用项）

- 主 `enabled=true` 必填 url/model/key；备 `enabled=true` 才强制必填，未启用=纯主（主稿 §3.5-1）；
- key 去重：备文本档案 ≠ 主文本档案；文本任一块 key ≠ 试戴 `zhiyun.tryon`/`volc.tryon.ark`、视频 `zhiyun.video`/`volc.video` 同名明文 key（主稿 §6.3-1、S1 G1/G2 规则）；
- `volc.vision` key 独立，不进入文本主备去重集合的“对话 key”语义，仅自身隔离；
- 无 key/无配置不得走模拟成功分支（§5）。

---

## 4. 统一记账口径（有门店 / 无门店两条路径；决策 D6）

### 4.1 有 `storeId` 路径（沿用并收敛 A 服务已验证的原子口径）

1. `ensureStoreQuotaRow(storeId)`；`deductBalanceAtomic(storeId, maxTokens)==0` → 抛 `QuotaInsufficientException`（`LOCAL_QUOTA_EXHAUSTED`），不发外部请求；
2. 调用成功：以 `usage.total = prompt + completion + reasoning` 为实耗；`maxTokens > actual` 退差额、`maxTokens < actual` 补扣超额（余额不足补扣不到记告警、不阻断，沿用现状语义并在 S6 对账审视）；调用失败全额退款；
3. 成功且 `actualTokens>0` 写 1 条 `QuotaConsumption(quotaType=MODEL, storeId, agentType, modelTokens, source=AGENT, refId=Long?)`；
4. `remark` 结构化扩展（不新增列、长度 ≤500）：
   `archive=primary;alias=high-availability;prompt=..;completion=..;reasoning=..;total=..;at=<ISO>;req=<requestRef>`；字符串业务号（如会话 uuid）只进 remark，`refId` 保持 Long；
5. `AiCallLog` 保留既有 `SUCCESS/FAILED` 记录，`modelName` 写组合名、`callType` 可带 archive；不新建日志表。

### 4.2 无 `storeId` 路径（原 B：8089 AgentController、ORDER_PARSE 等）——决策 D6（必须拍板）

现状：B 路径无门店、不扣账、且虚估 token。统一后禁止“不记账还返回模拟成功”，但**不能为系统内部调用强扣某个门店额度**。候选方案（稿中列全、给推荐，不替你定稿）：

| 方案 | 做法 | 优点 | 风险/代价 |
|---|---|---|---|
| **D6-a（推荐默认）“只记录、不扣门店账”** | 统一 caller 仍真实调用网关、按 `usage` 实耗；写 `AiCallLog` + S1 治理事件（含 agentType/archive/alias/totalTokens/errorClass）；不写 `QuotaConsumption`、不预扣；后台汇总“系统级 Agent 调用 token 总量”供对账 | 不污染门店额度、消除固定 1000/500 虚估、成本可见 | 需后台汇总视图；跨进程统计开发期近似（§7.3） |
| D6-b “系统默认额度桶” | 指定内部租户/系统门店统一扣减 | 成本归集到一处 | 需要额度归属实体与规则；零 DDL 下借用既有行需谨慎；语义偏财务，转产前定 |
| D6-c “维持现状不记账” | B 路径仅去模拟、不计 token | 改动最小 | 违背“统一记账、消除漏账”目标，不推荐；只作过渡 |

> 拍板前 S4 编码以 **D6-a 的事件+实耗记录** 为占位设计，不写门店 `QuotaConsumption`；一旦选 b，再补最小映射（不新增 DDL，复用既有字段承载，需评审）。

### 4.3 错误与记账一致性

- 调用失败（任何非本地错误类）：有 storeId 全额退款、不写 MODEL 成功流水；无 storeId 不涉及退款、只记 FAILED 事件；
- `FUND_EXHAUSTED`（网关返回余额/quota exceeded）：属供应商欠费，不跨档案替付（主稿 §6.4-5）；若发生在“已预扣本地额度、上游欠费失败”场景，本地预扣仍退款，供应商欠费事件进管理员告警；
- `CONFIG_ERROR`（url/model 非法/404/400）：不重试、不扣补、告警修配置。

---

## 5. 删除模拟路径与旧符号处置（主稿 §5.6）

### 5.1 必须删除/下线

| 现状符号 | 处置 | 约束 |
|---|---|---|
| `AiAgentService.forceSimulate` 字段 + `setForceSimulate` | 删除；配置/测试中不得再注入 true | 生产代码无模拟开关（主稿 §3.5-7） |
| `simulateResult(agentType,userInput)` 固定 JSON/500 token | 删除；`call()` 不再有模拟返回分支 | 同步改造 `AiAgentServiceTest` 中基于模拟成功的断言（改为契约测试/ mock HTTP，不打真实外网） |
| `extractTokens` 缺 usage 返回固定 `1000L` | 统一为：缺 usage 走保守估算并标注 `estimated=true`，不再凭空常量；严禁模拟时固定 500 | 实耗优先、估算可识别 |
| B 路径“缺 key 即占位成功/静默 omniroute” | 缺 key 且档案 enabled=true → `CONFIG_ERROR` 结构化失败；占位默认值仅用于“档案未启用/纯本地测试”，不得在生产成功路径生效 | 无静默兜底（主稿 §1.9） |
| A 路径对全部错误 5 次退避 | 按 §6 收敛为“可重试类有限短退避” | 错误类驱动 |
| 旧 `ai.omniroute.*`、`ai.model`、`ai.api_url`、`ai.api_key` 直读散落在 service 内 | 收敛到 `TextConfigSource`；旧键只读兜底；下线顺序按 9.B-7 另议，不在 S4 删除读取代码 | 灰度期可回退 |

### 5.2 `AiAgentService` 去留（决策 D9）

- **方案 D9-a（推荐）薄门面过渡**：`AiAgentService.call(...)` 保留方法签名与 `AgentResult` 兼容外壳，内部委托统一 caller/账本端口；类标 `@Deprecated`，新增注释指向统一组件；入口（`AgentController`、`AiOrderNlpService`）随后迭代改注入统一编排；编译期兼容、调用方分批迁移；旧文件先 `.bak` 备份。
- **方案 D9-b 直接删除**：入口一次性改完、测试同步重写；改动面大、回归风险高，建议在 D6 与白名单稳定后再做。
- 不论 a/b：`simulate*`、`forceSimulate` 不进入新实现；`ErpAiAgentService` 单独盘点，不与本类合并删除。

### 5.3 多模态/图片理解归属

- `chatCompletionWithImages` 的图片数组组装、响应解析保留到统一 caller 的 multimodal 变体；图片理解随**当前命中档案**（收敛阶段=主档案）；`volc.vision`（人脸分析）是独立辅助块，不与对话档案混用 key、不记对话 token（主稿 §2.3、9.B-8）。

---

## 6. 错误分类接入与重试收敛（复用 S1 分类器；Governor 未挂前只改善失败语义）

### 6.1 文本线六类映射建议（对齐主稿 §6.4、S3 §4）

| ErrorClass | 文本信号示例 | 收敛阶段行为（不跨档案切换） | Governor 阶段（§7） |
|---|---|---|---|
| `UPSTREAM_UNAVAILABLE` | 连接失败/读超时/5xx/网关 5xx | 至多 **1 次**短退避后失败；分类入事件；有 storeId 退款 | eligible：计 `faildownCount`，达阈走备档案 |
| `RATE_LIMITED` | HTTP 429 | 1 次短退避仍 429 才记失败；不得误判欠费 | eligible（条件同上）；不记欠费 |
| `AUTH_FAIL` | 401/403/无效 Bearer | 不盲目重试；告警“检查该档案 key”；`authFailDegrade` 默认 false 不切 | 默认不降级；true 且备健康才条件降级 |
| `CONFIG_ERROR` | 404、400、组合名非法、档案 url 非法、缺 key | 不重试、不切换、`CONFIG_ERROR` 失败并告警 | 永不进 faildownCount |
| `FUND_EXHAUSTED` | 上游返回余额不足/quota exceeded/insufficient balance | 不替付、不重试 5 次；`fundExhaustedCount`（Governor 桶）；终端脱敏、管理员告警；本地预扣退款 | 不跨档案、`forcePrimary` 对其无效（主稿 §6.2-5） |
| `LOCAL_QUOTA_EXHAUSTED` | 本地门店 token 预扣返回 0/无额度 | 调用前拦截、不发外部请求、提示充值 | 与供应商状态无关 |

### 6.2 重试边界（替换 A 现状 5 次全量重试）

1. 仅 `UPSTREAM_UNAVAILABLE`（瞬时网络/5xx）允许一次短退避；`RATE_LIMITED` 一次退避仍失败即终结；
2. `AUTH_FAIL/CONFIG_ERROR/FUND_EXHAUSTED` 零自动重试，避免无效放大与错误扣费窗口；
3. 一次“请求”内不出现主→备→主（收敛阶段甚至不出现主→备；治理阶段遵循 S3 单请求一次规则，主稿 §6.2-2）；
4. 退避参数不写死 2/4/8/16；开发期保守，治理阶段与 `faildownThreshold` 解耦（计数归 Governor，HTTP 重试归 caller，职责分离）。

### 6.3 错误对象统一

- 统一抛出/返回携带 `errorClass` 的文本调用异常或结果字段；调用方 `AgentController/BaseAgentPlugin/MerchantWxAgentController` 不再各自 `catch(Exception)` 吞掉后给无类错误；
- 错误消息对外脱敏（不回显 key、不回显完整供应商余额文案），内部日志记 status/body 摘要与档案（对齐主稿 §0 决策5 欠费脱敏要求）。

---

## 7. `Governor(text)` 预留与接线边界（收敛完成后小步启用；不等同 S3 试戴直接复制）

### 7.1 与 S3 复用点

- 复用 S3 `LineGovernor` 状态/计数/双门判定（冷却 `minStandbySeconds`、`probeSuccessStreak`）、`route/onResult/manualRevertPrimary/setForcePrimary/status` 骨架；
- 复用 S1 分类器与 `AICallEvent`（在其上追加 state/degradedSince，字段不冲突）；
- 主/备都是 OmniRoute `chat/completions`：Governor 只在“两套档案配置”之间选择，**不产生火山原生对话分支**（主稿 §2.3、§8.2）。

### 7.2 文本线差异（不能照抄试戴假设）

1. **决策时刻**：对话为同步单次调用，无“提交任务后轮询”概念；不存在视频式在途任务迁移（差异留给 S5）；
2. **轻探测**：`probeIntervalSeconds` 文本理论上可用极小 `max_tokens` chat 探主，但**是否被网关计费、频率上限未核实前一律置 0（纯被动）**（主稿 §9.B-4、§8.2）；因此试戴 D4 同类问题在文本线同样存在：持续走备时主无成功样本，自动 failback 可能不触发；开发期以手动回主 + 真实成功计数为主，不伪造样本；
3. **状态一致性风险最高**：服务 bean 跨 8089/8090（主稿 §9.A-2/9.A-6）；开发期维持“请求级当次 fallback + 单实例内存态”，多副本一致性、外部共享缓存留 S6（9.B-6），S4 不引入 Redis；
4. **账本归属**：降级到备档案成功，仍由 `TextBillingPort` 按门店本地 token 账记账；`remark.archive=standby`；**备档案上游费用与本地门店 token 账的口径关系**按网关计费核实（9.B-5），不在 S4 臆造换算；
5. **组合名随档案**：请求体 `model=当前档案组合名`；主备可选不同组合名，但不可用错 key。

### 7.3 接线步骤建议（收敛验收后再做，可独立回退）

1. `TextGovernor` 纯逻辑单测（状态/六类计数/双门，对齐 S3 §7 用例移植为文本版）；
2. caller 仅把 `TextConfigSource.currentPrimary()` 替换为“Governor.route 选择的档案”，默认 `enabled=false` 时返回主档案；
3. 结果回写 `onResult(archiveKey,success,errorClass)`；备档案保持 `enabled=false`，先观测不启用；
4. 实测备档案（独立 key、组合名、可用性）通过后再 `enabled=true` 小流量；`text.standby.enabled=false` 可随时退回纯主（主稿 §8 S4 回退方式）。

---

## 8. 后台、校验与灰度回退

### 8.1 后台管理（复用既有 `lc_saas_config` 管理面，不新建表）

- 文本区分“主 OmniRoute 档案 / 备 OmniRoute 档案 / 视觉辅助（不参与主备）”三区；组合名下拉；key 掩码；`enabled` 开关；治理参数折叠区（收敛阶段隐藏/只读）；
- 服务端保存执行 §3.3 校验与 S1 key 去重；非法组合名、重复 key 保存被拒并指明块名；
- 只读状态：当前命中档案、`errorClass` 计数、`fundExhaustedCount`、最近 FAILED/DEGRADED 事件；文本标注“进程内存态/跨副本未聚合”（§7.2-3）。

### 8.2 灰度顺序（默认纯主、逐步收敛、最后才谈切换）

1. **T0 纯旧兼容**：`TextConfigSource` 只读包装旧键，行为与现状对齐，差异日志对照（不改重试/账本）；
2. **T1 统一调用面**：A 入口逐步切统一 caller；B 门面委托（D9-a）；先不改变记账策略；
3. **T2 错误分类 + 重试收敛**：接 S1 分类器，可重试类限定一次；事件 `errorClass` 落地；
4. **T3 记账统一**：按拍板的 D6 落地无门店口径；补全 usage/reasoning；流水 remark 结构化；
5. **T4 白名单与去重校验**：后台下拉 + 服务端拒绝厂商 code/重复 key；
6. **T5 Governor 观测**：`TextGovernor` 装配但 `enabled=false`，只计数不切换；
7. **T6 备档案小流量**：实测通过后 `enabled=true`、`authFailDegrade=false`、`probeIntervalSeconds=0`，按 S3 同款阈值灰度（可选；未备齐则长期停留纯主，符合 §8.2）。

### 8.3 回退

| 触发 | 操作 | 效果 |
|---|---|---|
| 统一面异常 | 保留旧键只读兜底；门面委托可切回旧实现（`.bak` + 分支） | 不影响门店额度账与既有流水 |
| 治理异常 | `text.standby.enabled=false`、`forcePrimary` 或关备档案 | 恒主档案；内存态重启清零 |
| 白名单过严 | 白名单为配置化校验，调整合法项即可；不硬编码阻断全部调用 | 不触发 DDL |
| 记账策略分歧 | D6 方案切换在账本端口内隔离；历史 `QuotaConsumption` 不迁移不改写 | 历史流水只读 |

---

## 9. 验证用例、风险与编码前检查单

### 9.1 验证用例（设计清单；对齐主稿 §6.4/§6.5、S3 §7）

| # | 场景 | 期望 |
|---|---|---|
| 1 | 主档案 `enabled=false`/无备 | 恒主；无 DEGRADED 事件；等价纯主 |
| 2 | 保存厂商 code 到 `model` | 服务端拒绝；提示选组合名；不写入配置 |
| 3 | 两文本档案填相同 key / 文本 key 与试戴 key 相同 | S1 去重拒绝并指明块名 |
| 4 | 有 storeId 成功调用（含 reasoning usage） | 预扣成功、按 prompt+completion+reasoning 多退少补；1 条 MODEL 流水；refId Long 合法 |
| 5 | 上游失败且有 storeId | 全额退款、无成功 MODEL 流水、记 FAILED/AiCallLog、带 errorClass |
| 6 | 401/403 | 不重试 5 次；`AUTH_FAIL`；默认不降级；告警 key |
| 7 | 429 | 一次短退避仍 429 → `RATE_LIMITED`；不计欠费 |
| 8 | 上游余额不足/quota exceeded | `FUND_EXHAUSTED`；不替付、不跨档案；本地预扣退款；脱敏对外 |
| 9 | 本地预扣=0 | `LOCAL_QUOTA_EXHAUSTED`；不发外部请求；提示充值 |
| 10 | 缺 key 且 enabled | `CONFIG_ERROR` 结构化失败；无模拟成功 |
| 11 | `forceSimulate`/`simulateResult` 检索 | 生产 main 源码 0 命中；测试不再依赖模拟成功 |
| 12 | 无 storeId 调用（D6-a） | 真实调用、usage 实耗、记事件/AiCallLog；不写门店 MODEL 流水 |
| 13 | 旧键读取 | 新键缺省时旧键只读生效；读取不回写新键 |
| 14 | 收敛阶段错误结果 | 不发生主→备切换；只记录错误类与失败语义 |
| 15 | Governor 观测态（T5） | `enabled=false`：计数/事件可见，路由恒主；切换分支不可达 |
| 16 | 启用备档案后降级 | 仅 eligible 类达阈走备；成功 remark.archive=standby；单请求不横跳；冷却+streak 双门 |
| 17 | `probeIntervalSeconds=0` | 不发任何探测请求；日志无探测调用记录 |
| 18 | 组件依赖 Grep | 文本 HTTP client 唯一；client 不依赖 Governor；无火山原生对话类 |

### 9.2 主要风险与对策

| 风险 | 对策 |
|---|---|
| B 路径强扣门店账造成错账 | D6 先拍板；默认 D6-a 只记录；禁止在未确认前预扣 |
| 白名单把网关合法组合名挡掉 | 初值保守、配置化、9.B-5 核实后扩充；非法值告警而非静默换名 |
| 合并双客户端回归影响 8089/8090 多入口 | 门面过渡（D9-a）+ 分批切换 + 契约/单测覆盖；旧键兜底期保留 |
| 文本跨进程状态不一致被误读为全局故障 | 面板明示本机内存态；共享方案 S6；开发期不夸大为全局主备 |
| 轻探测被计费 | `probeIntervalSeconds=0` 直到 9.B-4 出结论；不写探测调度 |
| reasoning_tokens 漏算少收钱 | 统一 usage 三分量求和；缺 usage 标记估算；S6 对账 |
| 误造火山原生对话客户端 | 备档案仍走 OmniRoute；Grep 约束 + 代码评审（主稿 §6.1、§8.2） |

### 9.3 本期不做

- ✗ 不建 `lc_ai_model_provider/lc_ai_model_route` 等表、不加治理状态列；✗ 不引入 Redis/熔断框架；✗ 不做火山原生对话 client；
- ✗ 收敛阶段不自动跨档案切换、不发文本计费探测；✗ 不为无门店调用臆造扣账（D6 拍板前）；
- ✗ 不删除/合并 `ErpAiAgentService`；✗ 不把视频任务、人脸视觉块并入对话账本；✗ 不迁移历史流水、不改写旧键值。

### 9.4 编码前检查单（评审通过后使用）

1. 先确认决策点：**D6**（无 storeId 记账归属）、**D7**（`priority-fallback/auto` 白名单去留与默认）、**D8**（`chatCompletionNoQuota` 无账本入口并入统一 caller 后的事件口径）、**D9**（`AiAgentService` 门面过渡 vs 直接删除、兼容窗口）。
2. 确认 S1 分类器、配置源、去重守卫已落地（S1 DoD）；确认 S3 决策内核可被复用而非复制粘贴。
3. 盘点 `ErpAiAgentService`、`BaseAgentPlugin` 全部重载与 `chatCompletionNoQuota` 调用点，列迁移清单（D8）。
4. 取得网关组合名实表与 usage/reasoning 计费口径（9.B-5）；取得文本备档案真实 key/url 前保持 `volc.text.omniroute.enabled=false`。
5. 编译命令沿用主稿 §6.1 `mvn -pl mod-saas-core,mod-admin,mod-ai-agent -am compile`；改动前 `.bak` 备份、只 `git add -- 指定文件`、禁 `git add -A`；提交前 Grep 复核无 `forceSimulate/simulateResult`、无第二文本 HTTP client、无火山原生对话分支。
6. 实施顺序对齐 §8.2 T0→T5；每阶段独立可回退，收敛（T0–T4）与治理（T5–T6）分两次评审验收，避免“边收敛边切换”。
