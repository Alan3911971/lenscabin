# AI 主备治理 S3 试戴 Governor 细化设计（半自动主备 · 状态决策 · 防抖回切 · 手动控制 · 灰度纯主起步）

- **文档状态**：只读设计稿（本期不写业务代码、不改库、零 DDL；S3 阶段落地细化，供评审后编码）
- **上游主稿**：`docs/AI试戴视频文本分线配置与去兜底隔离方案_v1.md` v1.5.1；**前置稿**：`docs/AI主备治理_S1地基细化设计_v1.md`、`docs/AI主备治理_S2试戴显式化细化设计_v1.md`
- **版本**：S3-v1.0　**编写日期**：2026-11-02
- **一句话定位**：实现**首个 `Governor` 实例（试戴线）**——只做“选哪块执行 + 状态计数 + 迁移决策 + 事件”，不拼 HTTP、不碰账本；在 S2 Facade/双 client 之上，把“仅可用性类错误降级、阈值防抖、被动计数回切、手动回主/锁定主”落成可验证规则；**不发计费探测、不跨钱包替付、内存态、零 DDL**。
- **硬约束**：Governor 不直接调用业务 HTTP、不记账（主稿 §5.2）；状态开发期内存、不建表；`standby.enabled` 开发默认 `false`（纯主灰度）；未取得真实 ARK model/key 的备块保持 `disabled`；`FUND_EXHAUSTED` 永不跨块替付。

---

## 0. 定位、边界与验收标准

### 0.1 做什么 / 不做什么

| S3 动作 | 做 | 不做（留给 S4/S5/S6 或本期外） |
|---|---|---|
| 状态决策 | `PRIMARY ⇄ DEGRADED_STANDBY`；失败/成功计数；降级与回切判定；线程安全内存态 | 不做持久化状态表、不引入 Redis/熔断框架（主稿 §8.2） |
| 执行解耦 | Facade 向 Governor 问 `route`，执行 `ZhiyunTryonChain`(主) 或 `VolcArkImageClient`(备)；结果回写 `onResult` | Governor 不发 HTTP、不扣账、不组装提示词 |
| 降级范围 | 仅 `UPSTREAM_UNAVAILABLE`、`RATE_LIMITED`（先短退避仍失败）计入降级；`AUTH_FAIL` 默认不切 | `CONFIG_ERROR`/`FUND_EXHAUSTED`/`LOCAL_QUOTA_EXHAUSTED` 不降级 |
| 回切 | 双条件防抖框架（冷却 180s × 主连续成功 3）+ 手动回主按钮；试戴被动、不发计费探测 | 不发出图类主动探测；不实现欠费手动应急替付（键位预留，规则见 §5.3 D5） |
| 账本 | 跨块成功仍整请求扣 1 次；`remark.role=standby` 时记实际备块 code | 不新增扣账逻辑/表列；失败不写成功流水 |
| 复用面 | 抽象出可复用的决策内核，供 S4 文本、S5 视频后续接线 | S3 不实现 video/text Governor；不迁移已提交异步任务（视频才涉及） |

### 0.2 S3 完成标准（DoD）

1. `standby.enabled=false`（默认）时 Governor 恒 `PRIMARY`，无任何降级/回切分支执行，行为等价纯主（主稿 §6.2-6）。
2. `route/onResult` 职责单一：Governor 无 `HttpClient/Repository` 直接依赖；Grep 可验证（主稿 §6.1）。
3. 主连续 eligible 失败达 `faildownThreshold=2` 才转 `DEGRADED_STANDBY`；`CONFIG_ERROR/FUND_EXHAUSTED/AUTH_FAIL(默认)` 不推进降级计数。
4. 单请求最多“主→备”一次，不存在主→备→主；整请求成功只扣 1 次（主稿 §6.2-2、§5.3）。
5. 回切双条件 `now - degradedSince ≥ minStandbySeconds(180)` 且主连续成功 `≥ probeSuccessStreak(3)` 同时满足；未达冷却即使偶发成功也不回主（主稿 §6.2-3/4）。
6. `FUND_EXHAUSTED`：`fundExhaustedCount++`、不进 `faildownCount`、不转 DEGRADED、不切备；`forcePrimary` 对欠费不生效（主稿 §6.2-5、§6.4-5）。
7. 主备均失败 → 聚合错误（各块 errorClass 摘要），不扣费、不写成功流水（主稿 §6.2-7）。
8. 状态与计数为单实例内存；重启清零有明确说明；事件落 `AICallEvent`（追加 `state/degradedSince`，不改 S1 既有字段）。
9. 手动回主、`forcePrimary`、纯主回退三条路径均可在测试环境演练且不产生持久脏状态。

### 0.3 与主稿 / 前置稿对应

| 本稿 | 依据 |
|---|---|
| §1 参数 | 主稿 §3.1、§0 决策4/5/6；S1 §2（键定义） |
| §2 状态/决策内核 | 主稿 §5.2、§5.1；S2 §10 预留 |
| §3 Facade 接线 | 主稿 §5.3；S2 §2（组件/结果契约）、§5（账本端口） |
| §4 错误矩阵 | 主稿 §6.4、§0 决策5；S1 §1（六类与单测） |
| §5 后台/手动 | 主稿 §3.1 注、§8 S3、§9.B-2 |
| §6 灰度回退 | 主稿 §7、§8、§8.2 |
| §7 验证 | 主稿 §6.2、§6.4、§6.5；S1 §4（只读观测） |
| §8 复用与后续 | 主稿 §5.2-5、§5.4、§5.5、§9.B-6 |

---

## 1. 治理参数（S3 才被运行逻辑读取；S2 已预留读取位）

| 逻辑键（`tryon.standby.*`） | 开发默认 | S3 读取方式 | 备注 |
|---|---|---|---|
| `enabled` | `false` | false → 构造“纯主 Governor”，所有分支短路 | 灰度总开关；true 才进入状态逻辑（主稿 §3.1） |
| `primary` | `zhiyun` | 主块 id，绑定 `ZhiyunTryonChain` | 与 `zhiyun.tryon.models[]` 关联 |
| `block`（备块 id） | `volc`（留空=无备） | 绑定 `VolcArkImageClient`；`volc.tryon.cv.*` 默认 disabled，CV 不自动接线 | 无备块时即使 enabled=true 也不降级（主稿 §3.1） |
| `faildownThreshold` | `2` | 主连续 eligible 失败达此数转 DEGRADED | 保守初值，S6 按观测校准 |
| `minStandbySeconds` | `180` | 备用停留冷却；回切时间门之一 | 抗抖动（主稿决策4） |
| `probeIntervalSeconds` | **`0`（试戴被动）** | 0=不主动探测；S3 不读非零探测调度 | 出图计费，禁止探测（主稿决策6、§9.B-4 仅文本待核） |
| `probeSuccessStreak` | `3` | 主连续成功数；回切成功门之一 | 见 §2.5 D4：试戴样本来源受限 |
| `authFailDegrade` | `false` | true 且备块自检健康时才允许 AUTH_FAIL 降级；false 仅告警 | 默认开发不切（主稿 §3.1） |
| `forcePrimary` | `false` | true=可用性故障锁定主；**对 FUND 不生效** | 人工应急，非长期默认 |
| `onceFallback`（建议新增，D3） | `false` | PRIMARY 未达阈值时，主 eligible 失败是否当次请求内尝试备 | 灰度保守默认关，详见 §2.4 |

> 参数来源：`lc_saas_config` 新键 → S1 旧兼容键 → 代码默认；经 S1 `BlockConfigSource` 只读快照加载，Governor 不直接读库（S1 §2.3、S2 §8.1）。

---

## 2. Governor 组件设计（只决策、不执行业务）

### 2.1 组件与落点（建议）

| 组件（建议包名） | 职责 | 依赖 |
|---|---|---|
| `LineGovernor`（抽象内核，建议 `mod-common` `com.lenscabin.common.ai.governor`） | 状态枚举、计数、`route/onResult/forcePrimary/manualRevertPrimary` 通用骨架；纯逻辑、可单测 | 仅 S1 `ErrorClass`；不依赖 HTTP/仓库 |
| `TryonGovernor extends LineGovernor`（`mod-saas-core` `...service.tryon.governor`） | 试戴线参数绑定、主/备执行器选择、事件写 `AICallEvent` | `TryonConfigSnapshot`、S1 事件埋点；不直接依赖 client HTTP 实现（由 Facade 注入执行器引用） |
| `GovernorSnapshot`（不可变返回值） | `{state, role, blockId, reason, eligible, countInfo, degradedSince}` | —— |
| 执行器（S2 已定义契约） | `ZhiyunTryonChain`、`VolcArkImageClient`；由 Facade 持有，Governor 只建议“用哪个执行器 id” | S2 §2.1 |

约束：依赖方向 `Facade → TryonGovernor → (决策内核/事件)`；`Governor → client` 只能是弱引用接口 id，**禁止反向：client 不持有 Governor 实例、不自行决定切换**（主稿 §5.1 依赖方向）。

### 2.2 状态模型与内部计数

- **跨请求状态（单实例内存）**：`PRIMARY`（默认）/ `DEGRADED_STANDBY`。
- **内部字段**（内存、非表列）：
  - `faildownCount`：主 eligible 连续失败数；主成功清零；
  - `fundExhaustedCount`：主 `FUND_EXHAUSTED` 累计（独立桶，不与 faildown 混）；
  - `primarySuccessStreak`：主连续成功数（回切门）；
  - `degradedSinceMs`：进入 DEGRADED 的时间戳（冷却门）；
  - `lastEventAt`、`lastDecisionReason`、`forcedPrimary`（运行态，区别配置 `forcePrimary`）；
  - 最近 N 条内存环形 `DecisionEvent`（供只读面板，不入库；S1 §4 口径）。
- **请求级当次信号**：`RouteDecision.invokedStandbyThisRequest` 只表达“本次是否走了备”，不写回跨请求 state；保证请求内不横跳（§2.4）。

### 2.3 核心方法签名（设计级，非编码）

1. `GovernorSnapshot route(TryonRouteContext ctx)`：进入请求时决策。
   - `enabled=false` 或无备块 → `PRIMARY` + reason=`PURE_PRIMARY_DISABLED`；
   - `forcePrimary=true` → 可用性视角锁定 `PRIMARY`（但欠费类结果仍按 §4 快速失败，不反复打主）；
   - `state=DEGRADED_STANDBY` → `STANDBY`；
   - 其余 → `PRIMARY`。
2. `void onResult(ResultFeedback fb)`：结果回写，`fb={blockId, success, errorClass, eligible, latencyMs, at}`；`eligible` 来自 S1 分类器建议位；按 §4 矩阵更新计数与状态，并产出不可变事件。
3. `void manualRevertPrimary(String operator, String reason)`：管理员手动回主 → 置 `PRIMARY`、清零 `faildownCount/primarySuccessStreak`、记 `MANUAL_FAILBACK`。
4. `void setForcePrimary(boolean on)`：只更新运行态锁定（可用性），不落库；配置 `forcePrimary` 由配置快照进入。
5. `GovernorStatusView status()`：只读面板数据（含计数、degradedSince、阈值、最近决策），无写方法暴露给只读查询路径。

### 2.4 决策与计数流转（含决策点 D3/D4；D5 见 §5.3）

**主流程（state=PRIMARY）**

1. `route→PRIMARY`，Facade 执行主块 `ZhiyunTryonChain`。
2. 主成功：`faildownCount=0`、`primarySuccessStreak++`；`fundExhaustedCount` 仅作历史累计展示、不阻断主成功；返回成功。
3. 主失败：交 S1 分类器得 `errorClass`：
   - eligible（`UPSTREAM_UNAVAILABLE`/`RATE_LIMITED`（短退避仍 429））：`faildownCount++`；
     - **D3（默认保守）**：未达 `faildownThreshold` 时，本请求**不**当次切备、直接返回失败；达阈值后 `state=DEGRADED_STANDBY` 并记 `DEGRADED` 事件（后续请求走备）。
     - 若评审开启 `onceFallback=true`：未达阈的当次请求可一次性尝试备（请求级 fallback，不改跨请求 state、不累计备侧回切样本），需先过备块 enabled/key 门禁；默认 false 以避免未确认稳定性前提前消耗备钱包。
   - `AUTH_FAIL`：`authFailDegrade=true` 且备块自检健康才 `faildownCount++`；默认 false 只告警、不计数、不切。
   - `CONFIG_ERROR`/`FUND_EXHAUSTED`/`LOCAL_QUOTA_EXHAUSTED`：不进 `faildownCount`（FUND 进 `fundExhaustedCount`），按 §4 处理。

**备流程（state=DEGRADED_STANDBY）**

1. `route→STANDBY`，Facade 执行 `VolcArkImageClient`（CV 若启用另行装配，默认不接）。
2. 备成功：不更新主失败计数；账本仍由 Facade 整请求扣 1 次（§3.3）；记备成功事件。
3. 备失败：按错误类记事件；`FUND_EXHAUSTED` 同样不替付；若备块 `CONFIG_ERROR/AUTH_FAIL` 且不可用，记 `STANDBY_UNAVAILABLE` 面板告警，不自动反复重排。
4. **回切（双条件，§2.5）**：满足才 `PRIMARY` + 记 `FAILBACK`；否则维持 `STANDBY`。

### 2.5 回切判定（防抖双门）与决策点 D4（试戴零探测的样本来源）

- **时间门**：`now - degradedSinceMs ≥ minStandbySeconds(180000ms)`。
- **成功门**：`primarySuccessStreak ≥ probeSuccessStreak(3)`，且样本来自“真实主块成功请求”。
- **D4（必须评审确认的实现约束）**：试戴出图即计费，`probeIntervalSeconds=0`、**不发主块主动探测**（主稿决策6）。因此在持续 DEGRADED 且流量全走备期间，不会天然产生“主成功样本”，`primarySuccessStreak` 无法自动累积 → 纯自动 failback 可能长期不触发。S3 的确定处理：
  1. **自动 failback 框架就位**：计数、双条件、事件、状态迁移完整可用，一旦主块被路由到（手动回主后、或流量分配使主参与、或未来接入非计费健康信号）即按防抖回切；
  2. **S3 回主以“手动回主按钮”为主要手段**（主稿 §8 S3 明示手动回主按钮）；手动回主后进入观察：若主连续 3 次成功且冷却已过，保持 PRIMARY；若主再次 eligible 失败则重新计数/可再降级；
  3. **明确已知取舍写入面板提示**：低流量/零主样本时停留在备属预期，不强行伪造成功数；不允许“备失败就当主成功”之类的错误计数；
  4. **非计费探测/外部健康源**列为 S6 决策（§8.2），不在 S3 引入任何出图调用。
- 未达冷却期：即使出现主成功样本也不回主，仅累计 streak；冷却过后、streak 达标才迁移（主稿 §6.2-4）。

### 2.6 线程安全与内存态边界

- 试戴对外调用集中在 8081（主稿 §9.A-2/9.A-6，跨进程风险≈0）；Governor 为该进程内单例；计数用原子变量/短临界区，`route` 与 `onResult` 的状态迁移用一致内存可见性（如 `volatile state` + 同步更新计数的小锁），避免并发双写计数错乱。
- **不持久化**：无 `lc_` 新表/列；重启后默认 `PRIMARY`、计数清零（文档与面板明示）。
- 8081 若未来多副本：各副本内存态独立属已知限制，共享方案转产前按主稿 §9.B-6 决策，S3 不实现跨进程同步。
- 面板展示“本机进程态”，避免把单机计数误报为全局一致结论。

---

## 3. 与 S2 Facade / Client 的接线

### 3.1 请求时序（state=PRIMARY，未达阈，D3=false 默认）

```
Controller(8081) → TryonFacade
 ① precheckLocalQuota（LOCAL 不通过→LOCAL_QUOTA_EXHAUSTED，不发外部请求）
 ② snapshot = governor.route(ctx)
 ③ 按 snapshot.role 选择执行器：
      PRIMARY → ZhiyunTryonChain（块内 rank 尝试，规则见 S2 §3）
      STANDBY → VolcArkImageClient（单次；CV 默认不接）
 ④ 执行结果 + S1 分类器 errorClass → governor.onResult(feedback)
 ⑤ 成功且经 TryonBillingPort 原子扣 1 次、写 1 条流水（S2 §5）
 ⑥ 返回扩展结果对象（role/blockId/code/state/reason/requestId）
```

- 当 `DEGRADED_STANDBY`：②直接选备执行器；备成功即走扣账；不尝试主（D4，避免计费探测/双调）。
- `onceFallback=true`（可选）：PRIMARY 主失败 eligible 且未达阈 → Facade 在同一请求内最多追加一次备调用；`invokedStandbyThisRequest=true`；记账仍只 1 次。

### 3.2 备块（ARK）接线门禁

1. `tryon.standby.enabled=true` 且 `volc.tryon.ark.enabled=true`、`api_url/model/api_key` 齐全、通过 S1 key 去重（与主块/其他线 key 不重复）；任一不满足 → Governor 视为“无可用备块”，`route` 不返回 STANDBY。
2. `VolcArkImageClient` 单次调用契约沿用 S2 §10；错误同样交给 S1 分类器，client 内部不自带换号重试（S2 §4 已取消旧 `tryOnArkWithRetry`）。
3. `volc.tryon.cv.*` 默认 `enabled=false`：不构造 CV client（主稿 §6.3-3）；未来启用需单独实测与 key 校验。
4. 备块未取得真实 model/key 前保持 disabled（主稿 §8.2、§9.B-3）；禁止用占位/模拟响应充当备成功（主稿 §1.9、S2 §2.5）。

### 3.3 账本与结果扩展（复用 S2 端口，不改表）

- 跨块成功：`TryonBillingPort.deductOnceAndRecord` 仍只执行一次；`remark` 扩为：
  `role=standby;block=volc.tryon.ark;code=<arkModel>;at=<...>;req=<requestId>`；主成功时 `role=primary`（S2 §5.3）。
- `tryonCount=1`、`modelTokens=0`、`agentType=null`、`refId` 维持 Long；失败与块内/备块尝试过程不写 `QuotaConsumption`。
- 结果对象在 S2 `usedRole/usedBlockId/usedCode/errorClass` 基础上追加 `state`、`decisionReason`、`invokedStandbyThisRequest`；这些是返回/事件字段，不映射新表列。

### 3.4 事件埋点（复用 S1 `AICallEvent`）

- 既有字段保留；追加（事件体字段，非数据库列）：`state`、`degradedSinceMs`、`faildownCount`、`fundExhaustedCount`、`decisionReason`、`executorRole`。
- `DEGRADED` / `FAILBACK` / `MANUAL_FAILBACK` / `STANDBY_UNAVAILABLE` 作为 `decisionReason` 或事件子类型记录；面板按时间倒序展示（S1 §4.3，只读、无执行按钮除管理员手动操作区）。

---

## 4. 错误类 × S3 决策矩阵（试戴线）

| ErrorClass | eligible 降级？ | 计数位置 | state 动作 | 备执行 | 回切贡献（主成功 streak） | forcePrimary 关系 |
|---|---|---|---|---|---|---|
| `UPSTREAM_UNAVAILABLE`（超时/网络/5xx） | **是** | `faildownCount++`；达阈→DEGRADED | 未达阈保持 PRIMARY（D3=false 当次不切备）；达阈后续走备 | DEGRADED 期走 ARK | 主成功才 streak++ | true 时不降级、坚持主；欠费外的可用性锁定生效 |
| `RATE_LIMITED`（429，先短退避仍 429） | **是** | 同上（不与欠费混） | 同上 | 同上 | 同上 | 同可用性 |
| `AUTH_FAIL`（401/403） | **默认否**（`authFailDegrade=false`） | 默认不进 faildown；仅告警 | 不转 DEGRADED | 不走备 | 不改变 | true 也不能让失效 key 变健康；告警换 key |
| `CONFIG_ERROR`（404/400/非法 code/参数） | 否 | 不计数、不切 | 不迁移 | 不走备 | 无（坏配置修完前不算健康） | 无效于配置错误；告警管理员 |
| `FUND_EXHAUSTED`（余额/quota exceeded） | **否（永不跨钱包）** | `fundExhaustedCount++`；独立桶、不进 faildown | 不转 DEGRADED、不切备、不反复打主 | 不走备（不替付） | 欠费期间不计健康成功 | **对 FUND 不生效**：不锁定重试欠费主块，直接返回欠费类失败 + 管理员告警（主稿 §0 决策4 注、§6.2-5） |
| `LOCAL_QUOTA_EXHAUSTED`（门店本地 0 次） | 否（预检拦截） | 不进供应商桶 | 不发外部请求、不迁移 | — | — | 与供应商状态无关；提示门店充值 |

补充规则：
1. **备块自身错误**不反向更新主 `faildownCount`；备 `FUND_EXHAUSTED` 记 `standbyFund` 事件与面板告警，不“切回欠费主”。
2. **主备都失败**：返回聚合结果（`errors=[{blockId,errorClass,messageKey}]`），Facade 不扣账；事件记录两块失败摘要。
3. 429 与欠费词先按 S1 优先级判定（欠费词优先于 429），杜绝旧代码把 `rate limit` 当余额不足（S2 §7.2 已要求删除旧判定）。
4. 本地预检失败不调用分类器外部信号（无外部 errorClass），不影响 Governor 供应商状态。

---

## 5. 后台可见性与手动控制（只读为主 + 受控手动动作）

### 5.1 只读状态面板（8089 管理侧，数据来自内存视图）

- 展示：`state`、`enabled/block`、`faildownCount/fundExhaustedCount/primarySuccessStreak`、`degradedSince`、最近 DEGRADED/FAILBACK/MANUAL_FAILBACK 事件、当前阈值参数、主/备 key 掩码与 enabled 状态。
- 面板只读事实：不展示“自动健康探测开关”（试戴=0 探测）；不把本机计数标成全局共识（§2.6）。
- 复用 S1 只读视图口径，新增列不建表（事件计数在内存，列表为内存环形）。

### 5.2 手动动作（受控、记审计事件）

| 动作 | 效果 | 约束 |
|---|---|---|
| **手动回主** `manualRevertPrimary` | state→PRIMARY、清 faildownCount/streak、记 `MANUAL_FAILBACK(operator,reason,at)` | 不绕过后续 eligible 失败计数；主再次失败按规则重新降级；不写库状态表 |
| **锁定主** `forcePrimary=true`（可用性） | 可用性类不降级、坚持走主 | 对 `FUND_EXHAUSTED` 无效；应急后应复位 false；面板标注“临时锁定” |
| 禁用备块 / `enabled=false` | 退回纯主恒 PRIMARY | 等价主稿 §7 回退主路径之一 |

### 5.3 欠费手动应急开关（D5：仅规则预留，S3 不实现替付链路）

- 主稿 §9.B-2：主欠费时“默认关闭的手动应急切备”需记录成本归属与事后结算（切备成本计入哪个供应商、是否允许）。
- **S3 处置**：仅在配置键位与文档层预留 `tryon.standby.fundEmergencyManual=false`（默认关）与字段说明；不实现“主欠费自动/一键走备付费”的执行逻辑，不修改 `FUND_EXHAUSTED→不切备` 的硬规则。
- 待成本归属拍板后，于 S6 决定是否开放、开放后也仅限**手动单次**、且强制写成本痕（事件 + 流水备注 `role=standby;reason=FUND_EMERGENCY_MANUAL`），仍不做自动跨钱包替付。

---

## 6. 灰度发布与回退

### 6.1 灰度顺序（默认纯主起步，逐步开治理）

1. **阶段 G0（默认）**：`enabled=false`；Governor 恒 PRIMARY；等价 S2 纯主，验证 S2 账本/梯队稳定。
2. **G1 观测**：`enabled=true` 但备块 `enabled=false`/无 key：只采集 eligible 失败计数与事件，`route` 仍恒主；验证计数/事件/面板正确，不发生任何备调用。
3. **G2 备块实测**：在测试环境取得 ARK 真实 model/key、通过 key 去重与单次调用实测；生产保持 disabled 直至验收（§3.2）。
4. **G3 小流量降级**：备块启用、`authFailDegrade=false`、`onceFallback=false`；连续 eligible 失败达阈才切备；观察 `DEGRADED/FAILBACK` 频次与阈值是否需校准（S6）。
5. **G4 手动控制演练**：演练手动回主、`forcePrimary`、欠费不切、主备双失败聚合。
6. 阈值（2/180s/3）为保守初值，观测充分前不下调；不追求高频自动回切（主稿决策4 防抖意图）。

### 6.2 回退方式（对齐主稿 §7，均可逆、无库变更）

| 触发 | 操作 | 效果 |
|---|---|---|
| 治理异常 | `tryon.standby.enabled=false` | 恒 PRIMARY，退回纯主；已有内存状态被忽略 |
| 备块不稳 | `volc.tryon.ark.enabled=false` | 不构造备执行器；即使 state=DEGRADED 也无备可用，按主链 + 告警处理 |
| 锁定主排障 | `forcePrimary=true`（可用性） | 不自动降级；故障排除后复位 |
| 代码层回退 | 恢复 S2/Facade 薄壳与 `.bak`；Governor bean 可经配置不装配 | 不影响 `lc_quota_consumption` 历史流水与门店额度账 |

> 回退不删除历史事件日志；内存态重启自然清零；不要求改库即可回到纯主。

---

## 7. 验证用例（设计清单，编码落地；对齐主稿 §6.2/§6.4）

| # | 场景 | 期望结果 |
|---|---|---|
| 1 | `enabled=false` | route 恒 PRIMARY；无 DEGRADED 事件；账本同 S2 |
| 2 | 主连续 eligible 失败 1 次（D3=false） | faildownCount=1，state 仍 PRIMARY，不当次切备 |
| 3 | 主连续 eligible 失败 2 次 | faildownCount=2，转 DEGRADED，记 DEGRADED 事件含 class/block/at |
| 4 | DEGRADED 后请求 | route=STANDBY→ARK；成功扣 1 次、remark.role=standby |
| 5 | 单请求主失败→（onceFallback=true 时）备成功 | invokedStandbyThisRequest=true；只扣 1 次；无主→备→主循环 |
| 6 | 冷却 <180s 且主 streak 偶发 | 不 FAILBACK，state 保持 STANDBY |
| 7 | 冷却 ≥180s 且主连续成功 3 | 转 PRIMARY、记 FAILBACK、faildownCount 清零 |
| 8 | `CONFIG_ERROR` | 不计数、不降级、不切备、告警 |
| 9 | `AUTH_FAIL` 默认 `authFailDegrade=false` | 只告警、不进 faildown、不切；true 且备健康才计数（条件分支单测） |
| 10 | 主 `FUND_EXHAUSTED` | fundExhaustedCount++、state 不变、不切备、forcePrimary 不强制重试、终端脱敏 |
| 11 | 备自身 `FUND_EXHAUSTED` | 不替付、不回切欠费主、记备侧欠费告警 |
| 12 | 主备双失败 | 聚合错误摘要、不扣账、无成功流水 |
| 13 | 手动回主 | PRIMARY、计数清零、MANUAL_FAILBACK 事件含操作人/原因；再失败按规则重计 |
| 14 | 并发请求同时 onResult | faildownCount/streak 无丢失更新；state 迁移一致（并发单测） |
| 15 | 进程重启 | state=PRIMARY、计数清零、面板明示“进程内存态”；历史日志仍可查 |
| 16 | 备块缺 key/disabled | Governor 不返回 STANDBY；不触发 ARK client；纯主行为 + 配置告警 |
| 17 | 事件 schema 扩展 | S1 既有事件字段不变；新增 state/degradedSince 等为可选附加字段 |
| 18 | D3=onceFallback=false 默认 | 未达阈不产生备调用（验证不提前消耗备钱包） |

---

## 8. S3 → 后续阶段复用与边界

| S3 产出 | S4 文本 / S5 视频 / S6 复用 |
|---|---|
| `LineGovernor` 内核（状态/计数/双门判定） | S4 `TextGovernor`：文本唯一差异=可选轻探测（`probeIntervalSeconds` 待计费核实，9.B-4）与跨进程一致性要求更高；S5 `VideoGovernor`：决策点在“提交任务”、在途任务不随回切迁移（主稿 §5.4） |
| `RouteDecision/ResultFeedback/GovernorSnapshot` 契约 | 各线替换执行器与账本端口；不改决策语义 |
| 错误矩阵（六类） | 三线共用；仅 eligible 集合按线可调（AUTH_FAIL 条件降级） |
| 事件扩展字段 | S1/S2 既有事件不破坏；面板复用只读骨架 |
| `fundEmergencyManual` 预留 | S6 在成本归属拍板后决定是否开放手动应急（D5） |
| 内存态与并发实现 | S6 评估文本线跨进程共享（9.B-6）；试戴线 8081 单进程约束保持，不提前引入缓存中间件 |

### 8.1 本期不做

- ✗ 不引入 Redis/Resilience4j/熔断器框架；✗ 不发试戴计费探测；✗ 不实现欠费自动替付与应急替付链路（D5 仅预留）；
- ✗ 不实现 text/video Governor 本体；✗ 不建治理状态表/持久化列；✗ 不让 client 自行切换；
- ✗ 不改动视频任务、文本 token 账；✗ 不在备块未实测时点亮生产备；✗ 不跳过门店本地额度预检。

---

## 9. 风险、对策与编码前检查单

### 9.1 主要风险与对策

| 风险 | 对策 |
|---|---|
| 零探测下 DEGRADED 长期不自动回切（D4） | 明确手动回主为主手段；面板展示“无主样本/停留备”原因；S6 评估非计费健康源；不伪造成功计数 |
| 未达阈就打备造成成本与不稳 | D3 默认 `onceFallback=false`；G1 只观测不接备；备门禁严格（key/实测/去重） |
| 计数并发错乱 | §2.6 原子/小锁；用例 14 并发单测 |
| 内存态被误当全局一致 | 面板标注“本机进程态”；多副本限制留 §2.6/9.B-6 |
| 欠费被误纳入降级/替付 | §4 FUND 行硬规则；D5 不自动；独立计数桶与告警 |
| Governor 越界直接发 HTTP/记账 | 分层依赖 + Grep 检查（主稿 §6.1）+ 评审依赖方向图 |
| 回退残留状态影响纯主 | `enabled=false` 恒 PRIMARY；回退不依赖清库；重启清零 |

### 9.2 编码前检查单（评审通过后使用）

1. 确认 D3（onceFallback 默认值）、D4（试戴回切样本来源/手动为主）、D5（应急开关仅预留）三项决策被评审接受。
2. 确认 S2 账本 D2（扣减为 0 行为）已先定稿，S3 不重复定义扣账顺序。
3. 备块 ARK 真实 model/key 与单测可用；未取得则保持 disabled，不写模拟备响应。
4. 依赖方向、编译命令（主稿 §6.1：`mvn -pl mod-saas-core,mod-admin,mod-ai-agent -am compile`）、备份与提交范围（只加指定文件、禁 `git add -A`）就绪。
5. 实施顺序建议：①通用决策内核纯逻辑单测（§4 矩阵/双门）→ ②`TryonGovernor` 绑定参数与事件 → ③Facade 接线（route/onResult、备执行器门禁）→ ④面板只读 + 手动动作 → ⑤灰度 G0→G3 用例验证；每步可回退、`enabled=false` 随时回纯主。
