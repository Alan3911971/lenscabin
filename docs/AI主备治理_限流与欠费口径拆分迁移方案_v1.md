# AI 主备治理 · 限流与欠费口径拆分迁移方案 v1（只读设计 · 本期不改旧判定）

- **用途**：把上游失败中的「限流 429/rate limit」与「欠费/余额不足」两类语义彻底分开，作为**打开自动降级开关之前的强制前置**。本稿是设计与迁移步骤，**本期不修改 `isBalanceInsufficientError` 的 if 判定、不改变现网换号/重试行为、不写库、不打开 fallback 开关**。
- **配套**：`TryonErrorClassifier`（已入库，六类规则、12 例单测）、`TryonCallCoordinator`（已入库，欠费恒拒绝、跨钱包不替付）、决策清单 D3/D4/D5/D16/D17。
- **版本**：v1.0　**编写日期**：2026-11-03　**状态**：待评审；阶段 0（只读观测）已落地，阶段 1（判定收敛）待授权后执行。

---

## 1. 为什么必须先拆

现网 `isBalanceInsufficientError` 把「限流」混进「欠费」，会产生两类错误处置：

1. **限流被当欠费 → 误触发火山 AK 池内换号**（`switchToAvailableAccount`，≤3 次）。换号并不解决对方限流，反而消耗备用 AK、增加延迟与日志噪声；
2. **限流被当欠费 → 智云分支直接返回「请充值」文案**，用户被误导去充值，而真实原因可能只是短时 429；
3. 将来一旦接入 Governor 自动降级，若两类仍混用，会出现**限流误计为欠费（阻断切换）**或**欠费被当限流（错误跨块/跨钱包，违背 D5/D16 不替付硬口径）**。

结论：**口径拆分是「打开 `fallback.on`」的门禁前置**；在拆分完成并回归前，Governor/coordinator 保持默认关闭、只做只读观测。

## 2. 现状取证（代码锚点，行号以磁盘为准）

### 2.1 试戴线 `HuoshanTryonService`（mod-saas-core）

| 锚点 | 现状行为 | 问题 |
|---|---|---|
| `isBalanceInsufficientError(String)` L218–230 | 命中：余额不足 / insufficient balance / quota exceeded / 额度不足 / no enough balance **外加 `429`、`rate limit`** | 后两个词是限流信号，不属于欠费；是本次拆分对象 |
| CV 提交失败分支 L413–434 | 命中即 `switchToAvailableAccount()` 换火山 AK 并重提交一次 | 429/rate limit 被误换号 |
| Ark 分支 L477–484 | 命中且 `retryCount<MAX_SWITCH_RETRIES(3)` 递归换号 | 429/rate limit 被误换号 |
| 智云分支 L504–507 | 命中即返回「余额不足（智云）请充值」、不重试 | 429/rate limit 被误报为欠费、误导充值 |
| `checkAndSwitchAccountIfNeeded` L101–151 | 启动/调用前按**账户余额数值**（<5 元阈值）换号，属同池余额检查，与 API 返回文案判定不同层 | 保留；拆分对象仅限「错误文案判定」，不动余额数值检查 |
| `observeUpstreamError(stage,message)` L233 起 / 三处调用 | 已用 classifier 只读记录 Kind，**不改旧 if** | 阶段 0 已就位，作为拆分前后对照数据源 |

> 关键区分：`switchToAvailableAccount` 是**同一火山 AK 池内换号**，不是跨供应商主备切换；拆分不会删除它，只收紧「什么错误才触发它」。

### 2.2 文本线 `ModelRouterService`（mod-saas-core）

| 锚点 | 现状 | 与本方案关系 |
|---|---|---|
| `deductBalanceAtomic(storeId,maxTokens)==0` → 抛 `QuotaInsufficientException`（L115/L223） | 这是**门店本地余额**预扣，与上游供应商欠费不同层，口径正确，不动 | 保留；欠费拦截点在门店额度层 |
| `callOmniRouteApi` L350–370：`maxAttempts=5`、退避 2/4/8/16s，**各类异常统一进入退避重试**（未区分 429 与 5xx/超时） | 重试策略未按错误类型分流 | 列入阶段 2 优化：429 退避重试、鉴权类不盲目重试；本期不改 |
| `chatCompletionNoQuota`（无 storeId） | 不预扣、不写 MODEL 流水；事件口径随 D6/D8 | 本方案不处理记账，只关注错误分类 |

### 2.3 视频线 `VideoGenerationService`（mod-ai-agent）

| 锚点 | 现状 | 评价 |
|---|---|---|
| `pollGeneration` L266：`code==429 \|\| code>=500` 继续等待 | 429 被正确当作「对方临时扛不住」，任务不判死 | 口径正确，作为试戴线拆分后的对齐参照 |
| L264：`401/403` 当场判死 | 鉴权类不盲目轮询 | 保留；无欠费概念、无扣费（D10 本期不扣账） |

## 3. 目标口径（两类必须互斥、可判定）

| 维度 | 欠费 / 额度不足 `QUOTA_EXHAUSTED` | 限流 `RATE_LIMIT_429` |
|---|---|---|
| 本质 | 账户钱/额度耗尽，需充值后恢复 | 短时并发/配额速度受限，等待后可恢复 |
| 判定信号 | 状态码常为 402/403 业务码，或文案：余额不足 / 账户余额不足 / 额度不足 / insufficient balance / insufficient_quota / quota exceeded / no enough balance | 状态码 429，或文案：rate limit / too many requests / 请求过于频繁 / throttle |
| 允许降级（跨块） | **否（D5/D16）**：不跨块、不替付、只提示充值；`Governor` 不累计失败、`coordinator` 恒 `DENY_QUOTA_EXHAUSTED` | 是（达阈值后按 D3 跨请求跨请求走备；本期开关默认关） |
| 现网旧逻辑目标 | 保持/收紧为「真欠费才触发」提示或同池换号 | **不再触发欠费换号/充值文案**；改为限流类处置（退避/稍后重试/观测计数） |
| 文案返回 | 「额度不足，请充值/联系管理员」 | 「服务繁忙，请稍后重试」类，不误导充值 |

> 与 `TryonErrorClassifier` 对齐：`isQuotaExhaustedText` 已刻意不含 `429/rate limit`；`classify(httpStatus,...)` 中 `httpStatus==429` 独立归 `RATE_LIMIT_429`。阶段 1 的代码改造本质是让生产判定**改用同一套规则**，消除 `HuoshanTryonService` 内重复且过宽的私有判定。

## 4. 分阶段迁移（阶段编号对应门禁）

### 阶段 0 · 只读观测（已完成，行为不变）
- [x] `TryonErrorClassifier` 六类规则 + 12 例单测入库；
- [x] `HuoshanTryonService` 三处失败分支 `observeUpstreamError` 只记录 Kind/degradable，旧 if 原样保留；
- [x] `TryonRouteGovernor` 默认 `authFailDegrade=false`、`autoFailbackEnabled=false`；`TryonCallCoordinator.conservativeDefault()` 恒走主。
- **产出**：上线后采集真实 `stage × Kind × 文案片段` 分布，作为拆分与 D17 阈值校准依据。

### 阶段 1 · 旧判定收敛（行为变更点；**已获授权并本地落地、离线验证，尚未部署上线**）
1. 新增统一判定入口（复用 classifier）：
   - `isQuotaExhausted(message)` 仅识别欠费文案；`isRateLimited(status,message)` 识别 429/限流文案；删除 `isBalanceInsufficientError` 中 `429`、`rate limit` 两个分支；
2. 逐处改造并附最小单测：
   - **CV L413 / Ark L478**：仅 `isQuotaExhausted(...)` 才走 `switchToAvailableAccount()`；限流不换号，交返回结果与观测日志（后续阶段 2 再决定退避/降级）；
   - **智云 L504**：仅真欠费返回充值提示；限流返回可稍后重试类提示，不误报充值；
3. 行为差异清单（必须在评审中确认可接受）：
   - 429/rate limit 不再触发火山同池换号、不再触发智云充值文案；
   - 真欠费文案仍触发原提示/同池换号，D2-A 门店扣 0 拦截逻辑不受影响；
4. 离线回归：`HuoshanTryonServiceQuotaTest`、`TryonErrorClassifierTest`、新增限流/欠费样例用例（含「429 文案不命中欠费」「欠费文案不命中限流」「混合文案优先级」）。

#### 阶段 1 执行记录（2026-11-03，用户授权「接受 429 不换号」）

- **实际实现（最小 diff、统一词表）**：
  - `TryonErrorClassifier.isQuotaExhaustedText` 由 `private` 提升为包可见 `static`，作为唯一欠费文案词表；
  - `HuoshanTryonService.isBalanceInsufficientError` 改为一行委托 `TryonErrorClassifier.isQuotaExhaustedText(...)`，**删除 `429`、`rate limit` 两个误纳分支**；三处调用点（CV、Ark、智云）签名与结构不变，仅命中集收窄为真欠费；
  - 未新增 `isRateLimited` 生产判定、未新增限流退避/换号动作（留阶段 2）；观测层 `classify` 对 `httpStatus==429` 仍归 `RATE_LIMIT_429`。
- **实际行为差异（已接受）**：
  - CV / Ark：限流（429/rate limit）不再触发 `switchToAvailableAccount()` 同池换号，直接返回上游失败结果；
  - 智云：限流不再进入「余额不足（智云）请充值」分支，透传上游原始失败结果，不新增重试文案；真欠费仍返回充值提示；
  - 真欠费文案（余额不足 / 额度不足 / insufficient balance / quota exceeded 等）仍触发原提示或同池换号；D2-A 门店扣 0 拦截（`chargeTryonQuota`）未改动。
- **与原步骤的偏差（如实记录）**：①未单独建 `isRateLimited` 方法，限流生产动作本期不做；②智云限流采用「透传原始失败」而非新写「稍后重试」文案，避免新增未授权文案；③余额数值阈值换号 `checkAndSwitchAccountIfNeeded`（<5 元同池检查）保持不动。
- **验证**：离线 `mvn -o test`，mod-saas-core 本主题 + 旧服务测试共 **67 tests / 0 失败 / BUILD SUCCESS**；新增 4 例锁定「限流不命中欠费 / 真欠费命中 / 混合文案欠费优先 / 空值不命中」。**未执行线上部署、未改生产配置、未连库。**
- **未完成（留后续）**：限流退避一次再试主 AK、文本线重试按 Kind 分流、coordinator 主路径接线，均属阶段 2；真实 429 / 欠费响应样本仍需外部采集校准。
- **全仓残留扫描（阶段 1 收尾，只读反证、不改代码）**：
  - 试戴生成调用线欠费判定**唯一入口** = `HuoshanTryonService.isBalanceInsufficientError`（定义 L222；调用仅 CV L407 / Ark L472 / 智云 L498），无第二处生产定义，阶段 1 拆分覆盖完整；
  - 其余 `429 / rate limit` 命中均属本期**刻意不动**通道：① `VolcAccountService` 火山管控面余额/费用查询（429 等待 2 秒重试一次的运维通道，非试戴生成、不触发换号、不判欠费）；② `VideoGenerationService` 轮询 429/5xx 继续等待（视频线，D10/D13 未拍板）；③ `ModelRouterService` / `AgentEngine` 文本线统一重试（阶段 2 候选，本期不按 Kind 分流）；
  - 其余「余额不足 / insufficient」命中分属现金与会员钱包（`MemberWallet`/`BalanceService`/`OrderService` 等）、文本 token 原子扣减（`QuotaInsufficientException`）、以及试戴结果**返回文案**（非判定逻辑），一律不并入 AI 欠费词表，避免跨域误改；
  - 收尾补测：生产入口口径 +1 例、`ProviderBlock.fromCode` 精确查表（未登记块显式落空、无模糊兜底）+2 例；离线 mod-saas-core 合计 **70 tests / 0 失败 / BUILD SUCCESS**，全量 `test-compile` 通过。

### 阶段 2 · 接入协调层（阶段 1 完成 + 观测样本足够后）
- `coordinator.decide(...)` 输出替换内联分支选择；Governor 仅累计 `TIMEOUT/5xx/429/404/401` 等可降级类，欠费永不累计；
- 文本线 `callOmniRouteApi` 重试按错误类型分流（429 退避、鉴权不盲目重试）；
- 统一扣账顺序接入 `coordinator`（D2-A 已在成功出口拦截，最终收敛到协调点）。

### 阶段 3 · 开关灰度（D17 样本达标后）
- 先单门店/小流量打开 `fallback.on`，观测误降级率、横跳率、误判率；指标达标再扩大；`authFailDegrade`、`autoFailback` 默认仍关，手动回主为主（D4）。

## 5. 门禁与禁止事项（本期生效）

- 在阶段 1 完成前，**禁止**打开任何自动跨块/备块开关；`shouldUseStandby()` 不得驱动生产选路；
- **禁止**把 429/rate limit 计入欠费阻断集，也禁止把欠费计入可降级失败集；
- 拆分不得影响 D2-A：门店本地扣 0 行仍不交付成功图、不写成功流水；
- 余额数值阈值换号（`checkAndSwitchAccountIfNeeded`，同池、<5 元）与 API 文案判定是两层逻辑，本期不合并、不删除；
- 不新增 DDL、不写供应商余额表、不采集/入库密钥明文。

## 6. 待确认（评审项，不在本期实现）

1. ~~阶段 1 对「429 不再换号」的行为变化是否可接受~~ **已获授权接受（2026-11-03），本地落地并离线验证；部署上线仍需发布窗口单独执行，本提交不产生任何线上变更。**
2. 火山 `switchToAvailableAccount` 在限流场景是否应改为「退避一次再重试主 AK」而非换号（留阶段 2 决策）；
3. 文本线 5 次统一退避是否按 Kind 拆分（阶段 2）；
4. 真实上游欠费/限流响应的 HTTP 状态码与文案样本（外部采集，见《外部实测解锁清单》D 节）。
