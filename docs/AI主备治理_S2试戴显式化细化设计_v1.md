# AI 主备治理 S2 试戴显式化细化设计（Facade + 智云块内梯队 + 去自动换号 + 成功扣1次与流水溯源）

- **文档状态**：只读设计稿（本期不写业务代码、不改库、零 DDL；本文是主稿 S2 阶段落地细化，供评审后编码）
- **上游主稿**：`docs/AI试戴视频文本分线配置与去兜底隔离方案_v1.md` v1.5.1；**前置细化稿**：`docs/AI主备治理_S1地基细化设计_v1.md`（错误分类器、块配置模型、key 去重、只读观测直接复用）
- **版本**：S2-v1.0　**编写日期**：2026-11-02
- **一句话定位**：把试戴从“一个大类内隐式 if + 运行时自动换号”重构为“显式 Facade 编排 + 主块智云 rank 梯队 + 备块只建模不接线 + 成功一次扣账并写清 role/block/code”；**S2 不做跨供应商自动主备切换（属 S3）**。
- **硬约束**：零新增表/列；不引入 Governor 状态机；不发计费探测；改前备份、改后编译；生产操作单独确认；不删除旧符号导致不可回退（先隔离/短路、编译验证、再分批删除）。

---

## 0. 定位、边界与验收标准

### 0.1 做什么 / 不做什么（两层“切换”必须分清）

> **关键概念澄清**（避免把 S2 与 S3 混淆）：
> - **块内梯队（S2，本稿范围）**：主块 `zhiyun.tryon.models[]` 内部按 `rank` 排列的智云候选模型；同一主块内、仅可用性类错误可按序尝试下一个候选；**不跨供应商、不替火山钱包付费**。
> - **跨块主备（S3，不在本稿实现）**：主块（智云）整体不可用 → 备块（火山 ARK/CV）；由 `PrimaryStandbyGovernor` 按防抖状态机决定；S2 仅让备块 client“可被编译/单测”，不进入 `tryOn` 主流程。

| S2 动作 | 做 | 不做（留给 S3/后续） |
|---|---|---|
| 编排收敛 | `TryonFacade` 统一编排：预检 → 主块梯队 → 错误分类 → 成功扣账 → 结构化结果 | 不引入 `Governor`、不读 `standby.enabled` 选路 |
| 主块执行 | `ZhiyunTryonChain(rank)` + `ZhiyunImageClient`；候选门禁 `enabled && verified`；双图 EDIT | 不把未 verified 候选接入执行链 |
| 旧自动轮换 | 取消 `checkAndSwitchAccountIfNeeded/switchToAvailableAccount/tryOnArkWithRetry` 在 `tryOn` 主流程的调用；余额/切号不参与决策 | 后台手动“切账号/刷新余额”端点是否保留单独评审；不做运行时自动换号 |
| 备块 client | `VolcArkImageClient` 接口与配置读取可定义、可单测（S3 接线） | S2 主流程不调用 ARK/CV；CV 默认 disabled |
| 账本 | 整请求成功才原子扣 1 次；`remark` 记 role/block/code/rank/at；失败尝试不写成功流水 | 不新增扣费字段/表列；不扣视频、不碰文本账 |
| 后台 | 试戴区显式候选梯队表；主块=智云的手动声明；移出混入的文本对话模型预置 | 不做降级状态面板/回主按钮（S3）；不提供“自动切备”开关 |
| 错误 | 接入 S1 六类分类器；块内按规则决定是否换候选 | 不实现 429 退避定时器（S1 已给建议位，退避节奏 S3 统一） |

### 0.2 S2 完成标准（DoD，供编码勾选）

1. `tryOn` 主流程不再调用任何“查余额→自动换账号”逻辑；Grep 无 `checkAndSwitchAccountIfNeeded/switchToAvailableAccount` 在主链被触发。
2. 主块仅遍历 `enabled && verified` 候选，按 `rank` 升序；未 verified 候选不发起 HTTP。
3. 一次试戴整请求无论块内尝试几个候选，**成功只扣 1 次**、只写 1 条 `QuotaConsumption(TRYON,tryonCount=1)`；失败尝试不写成功流水。
4. 扣账原子方法返回 0（额度不足/无额度行）时，不向门店交付成功图、不写成功流水，并返回明确失败（见 §5.2 决策点 D2，评审确认后定稿）。
5. 流水 `remark` 含 `role/block/code/rank/at/req`，终端与日志不出现密钥明文。
6. `VolcArkImageClient` 未被主流程注入调用；`standby.*` 治理键在 S2 不被运行逻辑读取（沿用 S1 边界）。
7. 编译通过（§9.1）；旧兼容键读取不报错；回退路径演练通过（§9.4）。
8. 页面文本对话模型预置移出试戴配置区；试戴区只出现图像 EDIT 候选与火山试戴块的只读/禁用形态。

### 0.3 与主稿/前置稿对应

| 本稿 | 依据 |
|---|---|
| §1 现状取证 | 主稿 §5.6、附录 A、§9.A-3/4；S1 稿 §1（分类器）、§2（配置模型） |
| §2 目标结构 | 主稿 §5.1/§5.3；S1 稿 §7（落点与依赖方向） |
| §3 块内梯队 | 主稿 §2.1、§3.2.1、§4.1、原则 4/5 |
| §4 旧符号迁移 | 主稿 §5.6、附录 A |
| §5 账本 | 主稿 §2.1、原则 8、§9.A-3 |
| §6 后台 | 主稿 §3.2、§3.5、§3.6；S1 稿 §4（只读观测） |
| §7 错误口径 | S1 稿 §1（六类/矩阵）；主稿 §6.4 |
| §8 配置兼容 | S1 稿 §2.3；主稿 §3.6、§5.7 |
| §9 验证 | 主稿 §6.1/§6.2/§6.5；S1 稿 §0.2 |
| §10 S3 预留 | 主稿 §5.2、§8（S3 行） |

---

## 1. 现状代码取证（实测符号；行号随编辑漂移，以方法名为准）

### 1.1 主调用链 `HuoshanTryonService.tryOn(...)`（现状，问题点标注）

现状顺序（`mod-saas-core/.../service/HuoshanTryonService.java`）：

1. 门店额度预检 `checkStoreQuota(storeId)`（L338）；不通过直接返回文案“门店试戴额度不足，请联系商家充值”。
2. `isConfigured()`（L342）判断 zy/ark/ak-sk 任一存在；未配置时回调 `volcAccountService.initActiveAccount()` 重载（L346-348），重载后仍未配置才失败。
3. **智云优先**：`zyApiKey` 非空 → `tryOnZyWithRetry(...)`（L362-364）。
4. 否则 `checkAndSwitchAccountIfNeeded()`（L368）做余额检查/自动换号；失败返回“AI试戴服务余额不足，请联系管理员充值”。
5. `arkApiKey` 非空 → `tryOnArkWithRetry(...)`（L374-375，含换号递归重试）。
6. 再退到 CV AK/SK 签名异步：`buildPrompt`→`buildSubmitRequest`→`signedRequest` 提交→`pollResult` 轮询（2s×30）；提交返回码非 10000 且命中欠费词时 `switchToAvailableAccount()` 后重提一次（L398-418）。
7. 成功分支分散调用 `deductStoreQuota(storeId)`：CV 切号后成功 L412、CV 常规成功 L436、智云成功 L556、ARK 成功 L652。

问题点：①主链把“供应商选择、余额轮换、HTTP 调用、轮询、记账”揉在一个方法；②智云/ARK/CV 用 `if` 隐式互斥且互相覆盖配置位；③扣费点分散、remark 不溯源；④未配置时会触发数据库重载并继续猜测可用通道（与“失败不模拟、缺配置显式报错”原则冲突的中间态）。

### 1.2 旧余额/轮换方法与判定混用（待取消/改造对象）

| 现状符号 | 现状行为（取证） | S2 处置 |
|---|---|---|
| `BALANCE_THRESHOLD=5.0`、`MAX_SWITCH_RETRIES=3`（L80-81） | 余额低于 5 元即倾向换号；换号重试 ≤3 次 | 常量从 `tryOn` 决策路径移除；余额不再决定主备/候选切换（主稿 §0 决策第8条：不做多账号余额自动轮换、`switchAccount` 仅手动） |
| `checkAndSwitchAccountIfNeeded()`（L101-157） | 读当前激活账号余额；解析失败/不可得时放行；低于阈值→`switchToAvailableAccount()` | **从主链移除调用**；方法体可先保留为 `@Deprecated` 私有死代码，分批删除（§4） |
| `switchToAvailableAccount()`（L163-213） | 遍历 `findAll()` 账号，逐个 `refreshBalance`，找到余额≥阈值即 `switchAccount`；找不到也“继续用当前账号放行” | 主链移除；`VolcAccountService.switchAccount` 若保留仅限后台**手动**触发，不被业务链路调用 |
| `tryOnArkWithRetry(...)`（L450-473） | ARK 失败按 `MAX_SWITCH_RETRIES` 递归换号重试 | S2 主链不进入；`VolcArkImageClient` 只做单次调用（S3 接线），不内置换号重试 |
| `isBalanceInsufficientError(msg)`（L218-230） | 命中 `余额不足/insufficient balance/quota exceeded/额度不足/no enough balance`，**且误纳 `429`、`rate limit`** | 删除该混用判定；改由 S1 `UpstreamErrorClassifier`：429/限流=`RATE_LIMITED`，余额类=`FUND_EXHAUSTED`（§7.2） |
| `tryOnZyWithRetry(...)`（L475-487） | 实际只允许 1 次、欠费时换成“智云余额不足”文案；无真正重试 | 由 `ZhiyunTryonChain` 按 rank 显式替代；块内换候选规则见 §3 |
| `configureZy/configureArk/configure(...)`（L240-272） | 进程内 setter 覆盖 zy/ark/ak-sk 配置位 | 收敛为从 `BlockConfigSource` 读不可变块快照；setter 装配职责迁移到 §8.2 |
| `isConfigured()`（L274-278） | zy/ark/(ak+sk) 任一非空即 true（不区分主备） | 拆为 `primaryConfigured()` / `standbyBlockConfigured(...)`；S2 只断言主块配置完整 |

### 1.3 账本现状（`deductStoreQuota` L305-328）

- 已具备原子扣减 `storeQuotaRepo.deductBalanceAtomic(storeId, 1)`；旧 `setBalance(get()-1)` 非原子写法已被替换（注释 L308-310 记录了历史问题）。
- 流水固定 `quotaType="TRYON"`、`tryonCount=1`、`source="STORE_TRYON"`、`remark="门店AI试戴消耗"`（L321-326），**无 role/block/code/rank**。
- **隐患（D2 决策点）**：原子扣减返回 0 时仅 `log.error` 并 `return`，主链仍把“已生成图片”的成功结果返回给调用方（L314-317 + 各成功点先拿图后扣费）；需在 S2 调整顺序/失败语义（§5.2）。
- 实体 `QuotaConsumption`（`lc_quota_consumption`，已实测）真实字段：`id`、`storeId`(NOT NULL)、`factoryId`、`quotaType`(NOT NULL, len20)、`agentType`(len50，试戴为 null)、`tryonCount`(默认1)、`modelTokens`(Long, 默认0)、`remark`(len500)、`source`(len50：`STORE_TRYON/ONLINE_TRYON/AGENT`)、`refId`(**Long** 型)、`createdAt`。S2 **不新增列、不改类型**；文本型 requestId 只写入 `remark`，`refId` 维持 Long 业务关联（§5.3）。

### 1.4 后台现状（`AdminVolcAccountController` + `volc-accounts.html`）

- `GET /providers`（L228+）读 `geo.provider.active` + `geo.provider.list`；`POST /providers/save`（L272+）写 active 与 list JSON，校验 active 必须命中 list 某个 key；这是“供应商单选 active”旧语义。
- 页面 `defaultModels()`（html L241-245）预置 **DeepSeek/MiniMax/qwen-max/doubao-pro-32k/kimi-k2 等文本对话模型**，混入智云 `model_seller` 卡片；`switchModel` 在模型行内做 active 单选；provider radio 做供应商单选。
- 账号管理区：`/switch/{id}`、`/enable|disable/{id}`、`/refresh-balance/{id}`、`/test/{id}`（L135-203）。
- S2 改造方向（§6）：试戴配置区只承载图像 EDIT 候选梯队；文本预置模型整体移出；旧账号自动切换入口不作为试戴主链依赖；active 单选语义改为“主块=智云”的显式声明（`tryon.standby.primary=zhiyun`，S2 固定、不可跨供应商自动切换）。

### 1.5 装配现状

- `HuoshanConfigLoader`（`com.lenscabin.saas.config`）`@PostConstruct init()` 读取 `@Value` 的 `volcengine.*` 并调用 service setter；
- `VolcAccountService.applyZyBridge()`（L238+）从 `geo.provider.active/list` 解析 code/apiKey 调 `configureZy`；`applyAccountConfig`（L211+）、`initActiveAccount`（L297+）把账号表装配为 ARK/CV；
- S2 收敛为：启动/刷新时经 `BlockConfigSource` 生成块不可变快照注入 Facade；装配层不做运行时余额决策（§8.2）。

---

## 2. 目标结构与职责

### 2.1 目标组件（设计级，类名为建议）

| 组件（建议包） | 职责 | S2 是否接主流程 |
|---|---|---|
| `TryonFacade`（`com.lenscabin.saas.service.tryon`） | 统一入口：预检本地额度 → 主块梯队执行 → 错误分类汇总 → 成功扣账 → 返回结果；协调 client 与账本端口；为 S3 预留 Governor 注入位 | 是 |
| `ZhiyunTryonChain`（同包） | 取主块 verified 候选、按 rank 排序、按 §3 规则块内尝试、汇总首个成功候选与错误清单；不直接记账、不直接拼 HTTP | 是 |
| `ZhiyunImageClient`（同包 / `client` 子包） | 单次调用智云图像端点：构造双图请求、发送、解析 `data[0].url/b64_json`、把原始结果/异常交给 S1 分类器；无重试、无换号 | 是 |
| `VolcArkImageClient`（同包 `client`） | 单次调用 ARK `images/generations`；读取 `volc.tryon.ark.*`；**仅实现 + 单测，不被 Facade 主流程调用** | 否（S3 接线） |
| `VolcCvImageClient`（可选预留） | CV 签名异步提交/轮询；默认 disabled；S2 可不实现，仅保留配置模型（S1 已定义键） | 否 |
| `TryonBillingPort`（接口，`com.lenscabin.saas.service.tryon.billing`） | 封装“预检余额 / 原子扣 1 次 / 写流水 remark”；隔离 `StoreQuotaTryonRepository` 与 `QuotaConsumptionRepository` | 是 |
| `TryonConfigSource`（复用 S1 `BlockConfigSource`） | 解析 `zhiyun.tryon.models`、`volc.tryon.ark/cv.*`；新键优先、旧键只读兜底；输出不可变快照 | 是（只读配置） |
| 复用 S1：`UpstreamErrorClassifier`、`AICallEvent`、`KeyDedupGuard` | 错误分类、埋点、保存校验 | 是（复用，不重写） |

### 2.2 依赖方向（单向，禁止反向）

```
TryonStudioController / TryonDeviceApiController（8081）
        │
        ▼
TryonFacade ──▶ ZhiyunTryonChain ──▶ ZhiyunImageClient ──▶ 智云图像端点
   │                 │
   │                 └─(错误清单)─▶ UpstreamErrorClassifier（S1，common）
   ├──▶ TryonBillingPort ──▶ StoreQuotaTryonRepository / QuotaConsumptionRepository
   ├──▶ TryonConfigSource ──▶ BlockConfigSource（S1）──▶ SaasConfigService
   └──▶ AICallEvent.record（S1 埋点）

VolcArkImageClient（S2 仅可单测，不被上面注入调用；S3 由 Governor 决定是否启用）
```

约束：client 不记账、不选块；chain 不直接访问 repository；facade 不拼 HTTP；common 分类器不依赖任何业务 client（沿用 S1 §7.3）。

### 2.3 结果对象契约（设计）

- 统一结果携带：`success`、`resultImageUrl/localPath`、`requestId`、`usedRole`（S2 恒 `primary`）、`usedBlockId`（如 `zhiyun.tryon`）、`usedCode`（命中候选 code）、`usedRank`、`errorClass`（失败时）、`attempts`（块内候选尝试摘要：候选 code + errorClass，不含密钥）、`messageKey`（终端文案枚举）。
- 终端文案不携带上游原始报错与 key；`messageKey` 映射到前端/接口文案（§7.2）。
- `requestId` 规则：`zy-<yyyyMMddHHmmss>-<storeId 后4位>-<短随机>`，同时写入 `QuotaConsumption.refId` 与日志，保证“一次成功请求 ↔ 一条流水”可对账。

---

## 3. 块内智云 rank 梯队执行规则（S2 核心）

### 3.1 入链门禁（来自 S1 §2.4 schema，执行层再校验一次）

1. 仅 `enabled=true && verified=true` 候选进入执行列表；`enabled=true && verified=false` 跳过并记 DEBUG；`enabled=false` 不加载。
2. 按 `rank` 升序；rank 重复/缺失 → 配置校验拒绝（S1 `BlockConfigValidator`），不进入运行时排序猜测。
3. `mode=EDIT` 才允许双图试戴；`mode=T2I` 或 `multiImage=false` 的候选不进试戴链（主稿 §4.1 备注）。
4. 候选 `code` 非空且不等于展示名；`apiKey` 非空且通过 S1 key 去重（G1 组）。
5. S2 基线：仅 rank1 `Doubao-seedream-4.5` 满足门禁；其余候选保持 disabled/未 verified（S1 §6），梯队代码先就位、实际候选随实测点亮。

### 3.2 单请求块内尝试规则

| 维度 | 规则 |
|---|---|
| 尝试顺序 | rank 升序；同一请求内最多遍历“已入链候选”，不无限循环；记录 `attempts` |
| 可换下一候选 | 仅 `UPSTREAM_UNAVAILABLE`、`RATE_LIMITED`（块内同主块的可用性抖动）；其中首个候选命中 429 先按主稿 §0 决策5 做一次短退避、仍 429 再换下一候选（S2 仅单次固定短延迟，不建周期退避框架）；`AUTH_FAIL` 默认不换（`authFailDegrade=false`，S2 直接终止并告警） |
| 不换候选、直接终止本块 | `CONFIG_ERROR`、`FUND_EXHAUSTED`、`LOCAL_QUOTA_EXHAUSTED`、`AUTH_FAIL(默认)` |
| 成功语义 | 任一候选返回有效图 → 整请求成功，`usedCode/usedRank` 记该候选；后续候选不再调用 |
| 记账口径 | 仅最终成功在 Facade 层扣 1 次；中间候选失败不写流水、不扣额度 |
| 与跨块关系 | 主块全部候选失败 → S2 返回结构化失败；**不自动改走火山 ARK/CV**（S3 才允许跨块，且受六类与防抖约束） |
| 单请求不横跳 | 块内“候选 A 失败→候选 B”是主块内部动作；结果中 `role=primary` 不变；不得把块内换候选对外表述为“降级到备供应商” |

### 3.3 候选请求构造（沿用现状可行要素，按候选覆盖）

- 端点：`ZY_API_URL`（`https://aigw.telecomjs.com/v1/images/generations`）来源由配置给出，代码常量仅兜底（S1 §2.3）。
- 请求体：`model=<候选真实 code>`；`image=[人物图 data-url, 镜框图 data-url]`（双图，沿用 `tryOnZy` L518-528 的字段形态）；`response_format=url`；`size` 沿用 `2048x2048` 并允许候选配置覆盖（schema 预留，S1 §2.4）。
- 超时：候选/块级 `timeout`（默认建议 120s，沿用现状；由配置覆盖）；超时归 `UPSTREAM_UNAVAILABLE`。
- 鉴权：`Authorization: Bearer <候选独立 apiKey>`；不使用统一一把 key。
- 图片落地：成功 URL 仍经现有 `downloadAndSaveImage` 持久化到本地存储路径（职责可迁入 client 后由 Facade 校验返回值）；本地路径/URL 进入结果对象。

### 3.4 块内候选与“欠费/额度”的关系（防误替付）

- 智云主块候选若命中 `FUND_EXHAUSTED`（余额/quota exceeded）：**块内也不自动换下一个付费候选**——避免在同一供应商账户体系下反复触发欠费并制造成本痕迹；直接终止主块、`fundExhaustedCount`（S1 埋点）累加、返回 `UPSTREAM_BUSY` 类脱敏文案并 ERROR 日志告警管理员（S3 之前不跨块）。
- 若未来候选被证实分属独立钱包，再在 S3 治理模型中显式定义“块内是否允许跨 key 轮换”；S2 默认禁止，符合主稿“欠费不跨钱包”原则。

---

## 4. 旧符号取消 / 迁移映射表（含分批删除节奏与备份）

| 现状符号（文件） | S2 目标 | 迁移/删除节奏（先隔离后删除，保证可回退） |
|---|---|---|
| `tryOn(...)` 主方法内 `if` 隐式链（L334-445） | 由 `TryonFacade` 编排替代 | 新增 Facade 与 chain/client；旧 `tryOn` 先改为“薄门面”委托 Facade，保持 Controller 签名不变；编译通过并验证后再瘦身旧方法 |
| `tryOnZy(...)`（L489-569） | `ZhiyunImageClient.tryOneCandidate(...)` + chain 编排；双图构造/解析迁移 client | 逻辑逐段迁移；旧方法先 `@Deprecated`，无调用方后删除 |
| `tryOnZyWithRetry(...)`（L475-487） | `ZhiyunTryonChain` rank 遍历替代 | 随主链切换后删除 |
| `tryOnArkWithRetry(...)` / `tryOnArk(...)`（L450-473、L582+） | `VolcArkImageClient` 单次调用（S3 接线）；删除换号递归 | S2 不接入主链；client 实现后旧 ARK 方法保留一个编译期备份（`.bak`），确认 S3 方案后再删 |
| CV 提交/签名/轮询内联（`signedRequest/pollResult/buildSubmitRequest` 等 L378-439、L780-850） | 默认不启用；`VolcCvImageClient` 留待后续，S2 可不实现 | 配置 `volc.tryon.cv.enabled=false` 时不构造相关 client；代码先不删除，避免大爆炸变更 |
| `checkAndSwitchAccountIfNeeded/switchToAvailableAccount`（L101-213） | 主链移除；余额查询不参与决策 | 主链改 Facade 后，方法体标注 `@Deprecated` 并保留一个版本；下一阶段确认无引用后删除；`VolcAccountService.switchAccount` 仅限后台手动（评审保留/下线） |
| `isBalanceInsufficientError`（L218-230，含 429 误纳） | 删除；改用 S1 分类器 | 调用点先替换为分类器输出，再删私有方法 |
| `configureZy/configureArk/configure` 进程 setter（L240-272） | `BlockConfigSource` 不可变快照注入 | 保留过渡适配方法读取快照，避免一次性拆装配；`HuoshanConfigLoader.init()` 收敛职责（§8.2） |
| `simulateTryon(...)`（L887-891，已恒失败、无有效调用方） | 删除本体 | 随 Facade 重构一并删除；确认无引用（Grep）后删 |
| `VolcAccountService.applyZyBridge/applyAccountConfig/initActiveAccount/refreshBalance`（多方法） | `applyZyBridge` 映射主块只读；其余运行时决策职责退出业务链 | 只读映射保留到过渡结束；余额刷新按钮与后台手动动作另议，不进入 `tryOn` |
| 控制器注入 `HuoshanTryonService`（`TryonStudioController`、`TryonDeviceApiController`） | 先改为注入 Facade（Facade 内部持有旧/新服务过渡） | 保持 URL/请求/响应外形不变，前端无感知；分步替换字段类型 |

> 备份纪律（仓库规矩）：每个被重构文件改前复制 `.bak_YYYYMMDD` 类备份（放项目约定位置、不入本次提交范围）；改后 `mvn` 编译；不使用 `git add -A`；提交只加指定文件；未评审不提交生产相关变更。

---

## 5. 账本与流水设计

### 5.1 端口 `TryonBillingPort` 方法（设计签名级）

| 方法 | 职责 | 失败语义 |
|---|---|---|
| `boolean precheckLocalQuota(Long storeId)` | 等价现状 `checkStoreQuota`；`storeId=null` 按现状兼容放行；余额 NULL 视为无余额（不 NPE，沿用现状防御） | false → Facade 直接返回 `LOCAL_QUOTA_EXHAUSTED`，不发外部请求 |
| `DeductResult deductOnceAndRecord(Long storeId, LedgerTrace trace)` | 先原子扣 1 次，成功后写 1 条 `QuotaConsumption`；返回扣减/流水结果 | 扣减为 0/无额度行 → `DeductResult.NO_BALANCE`，不写流水（§5.2 D2） |

### 5.2 扣账顺序与决策点

- **推荐顺序（D1）**：预检 → 调用主块候选（拿图）→ 成功后**先原子扣账** → 扣账成功再返回成功结果；扣账失败（D2）不交付成功图。
- **D2（评审定稿项）**：原子扣减返回 0 时的对外行为，推荐：
  1. 不返回成功图、不写成功流水、记 `ERROR` 日志（storeId、requestId、候选 code、attempts）；
  2. 结果 `messageKey=LOCAL_QUOTA_EXHAUSTED`（门店侧引导充值）；
  3. 已下载到本地的临时图按既有临时文件清理策略处理，避免静默落库为“成功素材”；
  4. 是否对已上传/已出图做补偿记录，列为 S6 对账项，S2 不扩表。
  > 现状代码是“先拿图、扣不到仅告警仍返回成功”，D2 用于纠正该隐患；若评审要求保持旧行为，必须显式记录为“已知非原子窗口”，不默认保留。
- 幂等：`requestId` 唯一；同一请求不因块内多候选多次扣账；Facde 保证 `deductOnceAndRecord` 仅成功路径调用一次。

### 5.3 `QuotaConsumption` 字段映射（零 DDL）

| 实体字段 | S2 取值 | 说明 |
|---|---|---|
| `storeId` | 传入门店 id；为空时不写（兼容无店场景） | 不新增 factoryId 逻辑 |
| `quotaType` | `"TRYON"` | 与现状一致 |
| `tryonCount` | `1` | 整请求固定 1 次，不随块内尝试数放大 |
| `modelTokens` | `0` | 试戴不计 token（文本线口径不同，不串账） |
| `source` | `"STORE_TRYON"`（可保留） | 后续可在 remark 细分，不改 source 枚举依赖 |
| `factoryId` | 沿用现状：现状 `deductStoreQuota` 未赋值则不强行扩展；如 Facade 上下文可得可补，S2 不新增语义、不改 NOT NULL 约束 | 零 DDL |
| `refId` | **Long 型**；沿用现状关联业务记录（试戴记录 id 等 Long 外键）；**不得塞入字符串 requestId** | 类型兼容，不破坏现有读取 |
| `remark` | `role=primary;block=zhiyun.tryon;code=<候选code>;rank=<n>;at=<yyyy-MM-dd HH:mm:ss>;req=<requestId>` | 总长 ≤500；**禁止写 key**；失败不写成功流水（失败事件走 S1 日志/埋点，不入 QuotaConsumption） |
| `agentType` | 试戴保持 `null`（与现状一致），不填 `MODEL/VIDEO` 等文本/视频枚举 | S2 不改变其语义 |

### 5.4 预检前置与文案分层

- `precheckLocalQuota` 是 Facade 第一步，先于任何 HTTP；`LOCAL_QUOTA_EXHAUSTED` 不产生外部调用、不计供应商错误桶（S1 六类口径）。
- 文案分层：门店侧（额度不足→联系商家充值）；管理员侧（供应商欠费/配置错→日志与只读面板告警，不暴露给终端用户）；终端统一 `UPSTREAM_BUSY=“服务繁忙，请稍后重试”`。

---

## 6. 后台显式化（手动主选；S2 无自动降级 UI）

### 6.1 试戴配置区结构建议

1. **主块（智云）候选梯队表**：列 = rank、展示名、code（真实模型 code）、独立 apiKey（掩码回显）、mode(EDIT/T2I)、multiImage、enabled、verified、实测备注；支持增删行、上下移动改 rank；保存经 S1 `BlockConfigValidator + KeyDedupGuard`。
2. **备块 ARK 只读/禁用区**：`enabled` 在 S2 固定不可开启（或隐藏开关并置 false）；字段 `api_url/model/api_key/timeout` 可编辑但不接主流程（为 S3 预填，保存仍做去重校验）；CV 区默认折叠、`enabled=false`。
3. **主块声明**：`tryon.standby.primary=zhiyun` 在 S2 固定展示（只读）；不提供“primary 切到 volc”的运行时单选；真正主备选择随 S3 治理面开放。

### 6.2 从试戴页移出/下线的旧元素

- 移出 `defaultModels()` 中文本对话模型（DeepSeek/MiniMax/qwen-max/doubao-pro-32k/kimi-k2 等）；文本模型配置归 S4 `TextConfigSource` 与组合名下拉，不在试戴页出现。
- 供应商 radio 单选（`model_seller/volc`）与模型行“切换”按钮不再表达“运行时选路”；保留为配置编辑区的静态分组，或在 S2 重构中由新表单替代。
- 账号余额自动切换入口不作为试戴保存/调用依赖；`refresh-balance/test` 若保留，仅管理员手动维护账号表，不参与 Facade 决策。

### 6.3 保存校验（复用 S1）

- 主块 verified 候选至少 1 个才可“保存为启用”；否则保存提示“主块无可用 verified 候选，保持纯主不可用/请先完成实测”。
- key 去重按 S1 §3：G1 组（含各候选 apiKey、ARK apiKey）互异；CV AK/SK G2 独立校验；跨线 key 互斥（视频/文本键不在试戴页出现，但保存时全局校验覆盖）。
- `verified=true` 必须 `code` 非空；`mode=EDIT` 要求 `multiImage=true`（S1 §2.4）。

### 6.4 只读观测接入（复用 S1 §4）

- `AICallEvent` 填充：`line=TRYON`、`phase=CALL`、`role=primary`、`blockId=zhiyun.tryon`、`modelCode=usedCode`、`outcome`、`errorClass`、`latencyMs`、`configSource`；块内 `attempts` 摘要进事件 evidence（截断、无密钥）。
- S2 面板只展示事实计数与最近事件，不展示 `PRIMARY/DEGRADED` 状态、不提供切换按钮（S3 增加）。

---

## 7. 错误口径（复用 S1 分类器；S2 行为决策表）

### 7.1 试戴同步链路 × 六类处理

| ErrorClass | 块内是否换候选 | Facade 结果 | 是否记账 | 终端/管理员 |
|---|---|---|---|---|
| `UPSTREAM_UNAVAILABLE`（超时/网络/5xx） | 是（rank 下一候选；主块内） | 全部候选失败→失败、`UPSTREAM_BUSY` | 不写成功流水 | WARN 事件；不告警欠费 |
| `RATE_LIMITED`（429，无欠费词） | 是（块内；先一次短退避仍 429 再换下一候选；S2 只做单次短延迟，不建周期退避框架） | 失败→`UPSTREAM_BUSY` | 不写流水 | WARN；不与欠费混判 |
| `AUTH_FAIL`（401/403） | **否**（S2 默认终止；`authFailDegrade=false`） | 失败 + ERROR/WARN 告警凭证 | 不写流水 | 管理员排查 key；终端不暴露 |
| `CONFIG_ERROR`（404/400/非法 code/参数） | 否 | 失败 + `CONFIG_FAIL_HINT`（内部） | 不写流水 | 管理员修配置；不重试浪费成本 |
| `FUND_EXHAUSTED`（余额/quota exceeded） | **否（含块内，§3.4）** | 主块终止、`fundExhaustedCount` 累加、`UPSTREAM_BUSY` 终端脱敏 | 不写流水 | ERROR 管理员告警充值；不跨块替付 |
| `LOCAL_QUOTA_EXHAUSTED` | 不发外部请求 | 预检失败、`LOCAL_QUOTA_HINT` | 不写流水 | 提示门店/商家充值 |

### 7.2 必须纠正的现状错误判定

1. 删除 `isBalanceInsufficientError` 中 `429`、`rate limit` 归欠费的逻辑；限流≠欠费（S1 §1.3 P1/P4 优先级）。
2. 超时/空响应不再被笼统 `catch(Exception)` 转成统一“服务异常”后吞掉；先分类再决定块内行为与事件类型。
3. `CONFIG_ERROR`（如 model code 错误返回 404/400）不得触发换候选/换账号，避免对坏配置反复打多次外部请求。
4. 欠费错误不进入 `faildownCount`（S1 桶位 `FUND`）；S2 主链虽无 Governor，事件口径与 S3 保持一致，避免后续接入时重写日志语义。

---

## 8. 配置读取与兼容过渡

### 8.1 取值优先级（沿用 S1 §2.3）

`lc_saas_config` 新键（`zhiyun.tryon.models`、`volc.tryon.ark.*`、`volc.tryon.cv.*`）→ 旧只读兼容键（`geo.provider.list/active`、`huoshan.ark_api_key/ark_model`、`huoshan.ark_vision_model` 不属试戴）→ 代码常量兜底；旧键只映射到主块智云或只读兜底，不产生“备用自动通道”。

### 8.2 装配收敛建议

1. `HuoshanConfigLoader.@PostConstruct init()`：只做“启动时加载一次块快照并校验”，不做余额查询、不做运行时切换；快照随 S1 缓存 TTL 刷新（§5.7 主稿）。
2. `VolcAccountService.applyZyBridge()`：保留为“旧 `geo.provider.list` → 主块候选 JSON”的只读适配，输出交给 `BlockConfigSource`；不再直接 `configureZy` 覆盖可变字段。
3. `applyAccountConfig/initActiveAccount/refreshBalance` 退出 `tryOn` 决策链；账号表（`lc_volc_account`）保留给后台手动维护，S2 不读其余额决定调用。
4. Facde 持有不可变 `TryonConfigSnapshot`；刷新时整体替换引用，避免半更新状态。

### 8.3 旧键兼容边界

- 过渡期双读：新键存在以新键为准；新键缺失才回落旧键并在事件 `configSource=LEGACY_KEY` 标注，便于 S1 §5 现值核查与后续下线。
- 旧 `ai.video.*`/`ai.omniroute.*` 与试戴块无关，不在本稿读取；试戴不消费视频/文本 key（S1 §3.2 跨块互斥）。

---

## 9. 验证计划（对齐主稿 §6；S2 专属用例）

### 9.1 编译与静态检查

1. `mvn -pl mod-saas-core,mod-site-api -am compile` 通过（主稿 §6.1 基础上聚焦试戴链路；`mod-admin` 控制器层随页面调整另行编译）。
2. Grep：主链无 `checkAndSwitchAccountIfNeeded|switchToAvailableAccount|tryOnArkWithRetry` 调用；无 `configure*` 运行时互相覆盖；试戴代码不 import 视频/文本服务类。
3. Grep：无 `simulate` 返回成功路径；`isBalanceInsufficientError` 调用点为 0。

### 9.2 行为/单元用例（设计清单，编码落地）

| # | 用例 | 预期 |
|---|---|---|
| 1 | 预检 storeId 余额=0 | `LOCAL_QUOTA_EXHAUSTED`，无 HTTP 调用、无流水 |
| 2 | 仅 rank1 verified，其他 disabled/unverified | 只发起 1 次候选调用；未 verified 不请求 |
| 3 | rank1 超时、rank2(verified) 成功 | 块内换 rank2；`usedRank=2`；最终只扣 1 次、1 条流水、remark code=rank2 |
| 4 | 主块全部候选 `UPSTREAM_UNAVAILABLE` | S2 返回失败；不调用 ARK/CV；无扣账；事件为 FAIL/UPSTREAM |
| 5 | 主块 `FUND_EXHAUSTED` | 不换候选、不跨块、`fundExhaustedCount` 语义事件、脱敏文案 |
| 6 | 429（无欠费词） | 归 `RATE_LIMITED`，不计欠费；块内按规则处理，事件类正确 |
| 7 | 404/错误 model code | `CONFIG_ERROR`，不换候选、不扣账、告警 |
| 8 | 成功扣账原子方法返回 0 | 按 D2 不交付成功图、不写成功流水 |
| 9 | 流水 remark 格式完整、不含 key；`tryonCount=1`、`modelTokens=0` | 对账可读、合规脱敏 |
| 10 | 旧 `geo.provider.list` 存在而新键缺失 | 经兼容读取映射主块候选，`configSource=LEGACY_KEY`，不报错 |
| 11 | ARK client 存在但 S2 不被装配调用 | 主流程 event 无 `volc.tryon.ark` 命中；client 单测可独立运行 |
| 12 | 页面保存：两候选填相同 key | S1 `KeyDedupGuard` 拒绝并定位块/字段 |

### 9.3 端到端验收（测试环境，不打生产）

1. 试戴主流程走智云主块，成功图返回、门店扣 1 次、流水可查 role/block/code。
2. 人为置错主块超时/429 时的块内行为与日志；人为制造欠费响应（mock/测试 key）确认不跨块、文案脱敏。
3. 页面试戴区无文本对话模型；保存校验生效；只读面板事件正确。
4. 兼容旧键场景下启动与调用不报错。

### 9.4 回退演练

1. 回退方式：恢复 `.bak` 文件 / 关闭新 Facade 路由委托（Controller 切回旧服务薄壳）/ 不启用新配置键即回落旧读取。
2. 验证：回退后编译通过、试戴调用外形（URL/请求字段/响应字段）与重构前兼容；账本表结构未变、无新流水格式依赖旧消费方。
3. 禁止：在未完成备份前删除旧方法；禁止把回退依赖为“必须连库改配置”，优先代码侧可切回。

---

## 10. S2 → S3 接口预留（保证地基不返工）

| S2 产出 | S3 复用方式 |
|---|---|
| Facade 结果 `usedRole/usedBlockId/usedCode` 与错误清单 | S3 `Governor.onResult` 消费 `errorClass + blockId`，新增 `DEGRADED/FAILBACK` 状态不推翻结果结构 |
| `ZhiyunTryonChain` 作为 primary 执行器 | S3 增加 standby 执行器 `VolcArkImageClient`；Governor 决定返回 primary/standby 执行器，Facade 不直接判状态 |
| `TryonBillingPort.deductOnceAndRecord` | S3 跨块成功仍只扣 1 次；`remark.role` 可扩为 `standby`，`block/code` 记实际命中备块 |
| `VolcArkImageClient` 单次契约（输入/输出/错误分类） | S3 直接接线，不重写 client；CV client 再按需补 |
| `AICallEvent` schema | S3 在事件上追加 `state/degradedSince` 字段，不改既有事件字段名 |
| 配置快照 `TryonConfigSnapshot` | S3 读 `tryon.standby.*` 阈值/开关；S2 已忽略这些键但预留读取位置 |

---

## 11. 风险、不做清单与编码前检查单

### 11.1 本期不做（对齐主稿 §8.2 / S1 §8.1）

- ✗ 不引入 Governor、防抖、自动 failback、跨块切换；✗ 不发主动探测；✗ 不新增表/列/扣费类型；
- ✗ 不在 S2 点亮火山 ARK/CV 为自动备通道；✗ 不实现块内欠费轮换；✗ 不把视频/文本逻辑迁入试戴服务；
- ✗ 不一次删除旧符号（分批、可回退）；✗ 不改 Controller 对外 API 外形。

### 11.2 主要风险与对策

| 风险 | 对策 |
|---|---|
| 块内换候选被误解为“已降级到火山” | §0.1/§3.2 明确 role 恒 primary；事件/流水 role 字段约束；代码注释标注 |
| 扣账顺序不当导致“成功图流出但未扣费” | D1/D2 评审定稿；原子扣减失败不交付；对账抽样 |
| 旧方法删除过早、回退无门 | §4 分批节奏；`.bak` 备份；薄门面过渡；§9.4 演练 |
| 配置双读期新旧键语义漂移 | `configSource` 标注；S1 §5 现值核查先行；旧键只读不回写 |
| 候选 code 用展示名误填 | 门禁校验 + verified 流程约束；后台 code 与 name 分栏 |
| 文本模型继续混在试戴页造成误配 | §6.2 移出清单；保存校验按块类型拒绝文本 code |

### 11.3 编码前检查单（评审通过后使用）

1. 本文与主稿 v1.5.1、S1 稿口径复核一致（六类、零 DDL、默认纯主、不模拟、key 隔离）。
2. D2（扣减为 0 的对外行为）取得明确拍板后再实现扣账顺序。
3. 确认测试环境与可用 mock/测试 key；不在生产环境验证外呼行为。
4. 备份文件、编译命令、提交范围（只加指定文件、禁 `git add -A`）准备就绪。
5. 实施顺序建议：①配置源/快照适配 → ②分类器接入与旧判定替换 → ③chain/client 骨架与单测 → ④Facade 编排与账本 → ⑤后台表单与校验 → ⑥旧符号分批下线；每步编译可回退。
