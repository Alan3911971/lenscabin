# AI 主备治理 · 后端改造落地清单（P1–P3 · 只读工程提案 v1）

- 版本：v1　编写日期：2026-11-03　性质：**只读工程落地提案**，不含可执行代码、不新增 DDL、不写库、不读线上明文密钥。
- 目的：把 S1–S6 规则稿与现状源码，收敛成“改哪些文件、新增哪些组件、分期顺序、编码门禁、验证与回滚”的工程清单；**进入编码前须完成对应决策拍板并取得明确授权**。
- 总原则（用户硬口径，不可软化）：① AI 试戴 / 文本对话(OmniRoute) / 视频生成三线分离；② 智云与火山独立设置、独立钱包；③ 选谁为主按谁执行，主恢复正常后自动回切（自动框架就位、手动回主优先，D4）；④ 欠费/余额不足**不跨块、不替付、提示充值**；⑤ 代码隔离、语义明确、不搞模糊兜底（一是一、二是二）；⑥ OmniRoute 配置可选组合名；⑦ 智云内允许跨家升降级（候选梯队，限定智云内）；⑧ 火山内 AI 试戴 / 视频 / 文本各自独立块。
- 阶段判断：当前为开发阶段、生产未正式上线；**生产灰度阈值（D17）、多副本状态共享（D14）后置**，一期优先“显式结构 + 去静默回落 + 错误分桶”，不提前引入缓存/熔断中间件。

---

## 1. 现状必须改造的痛点（文件 · 符号 · 证据 · 问题）

| # | 文件（符号） | 现状证据（行号为参考值，实现时按符号 Grep 定位） | 必须解决的问题 |
|---|---|---|---|
| P-1 | `HuoshanTryonService`（`zyApiKey/zyModel` L67–68；`configureZy` L240；`tryOnZy` L489） | 运行时仅单个智云 key/model；URL `ZY_API_URL` L49 硬编码；模型 `ZY_MODEL` L50 硬编码；无候选序列 | 无法“根源选择 + 智云内梯队（第1调谁、异常切第二）”；URL/model 不可显式配置 |
| P-2 | `VolcAccountService`（`initActiveAccount` L297–317；`applyZyBridge` L238–279；`applyAccountConfig` L211–232） | `active=model_seller` 只挂智云后 return；否则挂火山再清空智云；**启动期二选一互斥**，无主备并存 | 无“主/备独立档案、主恢复回切”；智云 key 藏在 `geo.provider.list` JSON、硬过滤 seedream、只取首个 |
| P-3 | `HuoshanConfigLoader.init`（L61–177） | env → yml → DB 多级回落；空 key 不覆盖但存在“缺失即回落默认”链路 | 需收敛为显式来源优先级；配置缺失应显式报错/空态，不落危险默认（去模糊兜底） |
| P-4 | `HuoshanTryonService.deductStoreQuota`（L305；调用点 L412/L436/L556/L652） | 多处成功后扣账；扣 0 行仅 `log.error`、不阻断成功图（D2 待定） | 扣账顺序统一到协调点；D2 拍板后实现“扣 0 行不交付成功图”分支；防漏扣/双扣 |
| P-5 | `ModelRouterService`（键常量 L55–58；`getConfigValue` L546–556） | 缺失即静默回落硬编码 URL/默认 key `omniroute`；`model` 自由文本、无白名单/组合名选择 | 去隐式回落；model 只收组合名别名、拒绝厂商 code（D7）；缺失显式失败而非用默认 key 兜底 |
| P-6 | `SaasConfigController.save`（L83–99） | `findByConfigKey(key).orElse(null); if(config!=null)` 才更新；**键不存在静默跳过、不新增**；`initDefaultConfig` L101–130 不含 `ai.omniroute.*`/`ai.video.*` | P2 需“受控白名单 upsert”：允许在批准键清单内创建/更新，仍禁止任意键写入；分组与脱敏同步扩展 |
| P-7 | `VideoGenerationService`（`mod-ai-agent/.../ai/service`，键 L48–57；`api_key` 空 L170 抛错） | 单供应商位、无第二块、零扣费；`duration=10`/`ratio=9:16` 由 `ContentPipelineService` 硬编码（D11） | 本期保持纯主；备块 `enabled=false`（D13 门禁）；扣账（D10）与参数化（D11）后置 |
| P-8 | `HuoshanTryonService.simulateTryon`（L887）等模拟返回 | 存在模拟成功分支倾向（S4 去模拟要求同源） | 新实现禁止模拟成功返回；旧分支隔离/删除须随对应阶段评审，不在试戴主链保留 |
| P-9 | 旧旁线 `AiAgentService` + `MerchantAiConfigController`（`ai.api_url`/`ai.api_key`） | 与主 `ModelRouterService` 双轨、语义重叠（D9） | D9-a 薄门面过渡、删除 simulate；本期不直接删文件，先隔离入口 |
| P-10 | `huoshan.ark_endpoint`（`initDefaultConfig` L109；全仓无读取方） | 死键；ARK URL 实为类内常量 | 显式化时清理或接入，不得据此判断端点；列入清理待办，不阻塞 P1 |

---

## 2. 目标代码分层（逻辑职责，非落码顺序）

> 一期统一放 `com.lenscabin.saas.ai.*` 子包，避免逻辑继续散落在既有巨型 Service；组件只做自己职责内的事，跨组件通过显式接口调用。

| 层 | 建议组件（新增为占位命名，实现时可微调） | 职责 | 明确不负责 |
|---|---|---|---|
| 配置模型 | `TryonRouteProfile`、`TextRouteProfile`、`VideoRouteProfile`；`CandidateModel{order,provider,code,keyRef,enabled,verified}` | 描述主/备档案、候选顺序、启用态、引用哪个密钥；不可变装配结果 | 不直接发 HTTP、不记账 |
| 配置存取 | `RouteConfigRepository`（读 DB 配置并装配 Profile；一期零 DDL，JSON 存 `lc_saas_config.config_value`） | 解析 JSON/扁平键、校验白名单、缺省显式报错；缓存装配结果（进程内） | 不引入 Redis；不写生产库 |
| 上游客户端 | `ImageTryonClient` 接口；`ZyunImageClient`、`VolcArkImageClient`；`TextOmniRouteClient`；`VideoClient`（占位） | 单一协议适配：构造请求、调用、解析、把异常归为六类错误码；返回标准化结果 | 不做选路、不记账、不决定降级 |
| 调用协调 | `TryonCallCoordinator`、`TextCallCoordinator`（替换现有 Service 内联流程） | 按 Profile 选主、按 Governor 状态决定主/备、汇总结果、统一扣账顺序（D2） | 不持有上游密钥明文、不直接拼 HTTP |
| 治理状态 | `RouteGovernor`（内存态，D14 默认①） | 最小状态集 `{provider,state,successStreak,failCount,since}`；达阈置 DEGRADED；双门回切；事件留痕 | 不发计费探测（D4）；不跨进程共享；不伪造主成功样本 |
| 记账/事件 | 复用 `QuotaLedgerService`/`QuotaConsumptionRepository`；新增事件留痕（文本内部调用 D6-a） | 试戴成功才扣 1 次；文本按 usage 多退少补；内部调用只记事件/AiCallLog | 不自动跨钱包替付；视频本期不扣账（D10） |
| 后台 | `SaasConfigController`（受控 upsert）+ 模板五卡后续接结构化块；组合名选择控件（D7）；候选排序/启用（P2） | 白名单内创建/更新、脱敏、分组展示、选择控件 | 不放开任意键写入；不展示明文密钥 |

---

## 3. 配置与数据结构草案（一期零 DDL；仅命名草案，不填值、不填密钥）

### 3.1 存储策略（一期）
- **不新建表、不加列（D15 默认）**：结构化配置以 JSON 文本存入 `lc_saas_config.config_value`（单列），扁平标量沿用现有键；是否升级结构化表转产前单独 DDL 评审。
- **密钥与模型 code 分离**：模型 `code` / 顺序 / `enabled` / `verified` 存普通配置键；**密钥值存 secret 型键并被 `isSecret` 脱敏**，候选通过 `keyRef` 引用，避免 JSON 内嵌明文密钥导致脱敏与回写失控。
- 白名单受控：只有下列批准命名空间允许 P2 upsert 创建；其余键维持“仅更新已存在行”。

### 3.2 命名空间草案（键名以定稿为准；示例值用占位符，禁止预填真实密钥）

| 线 | 配置项（草案） | 形态 | 一期策略 |
|---|---|---|---|
| 试戴 | `tryon.primary.provider` = `zhiyun` / `volc` | 标量 | P1 显式主供应商位；默认 `zhiyun`（用户口径默认智云） |
| 试戴 | `tryon.candidates.json` = `[{"order":1,"provider":"zhiyun","code":"<model-code>","keyRef":"tryon.zy.cand1.key","enabled":true,"verified":false}]` | JSON 文本 | P2 结构；P3 仅改 `enabled/verified` |
| 试戴 | `tryon.zy.cand1.key` …（secret 型，`keyRef` 指向） | secret | 密钥值由用户本人填；后端不回显明文 |
| 试戴 | `tryon.fallback.on`（仅超时/5xx/429/404/401 允许；`authFailDegrade=false` 初值） | 标量开关 | P1 错误分桶落地；阈值 D17 后置 |
| 文本 | `text.omniroute.primary.alias`（组合名白名单选择，D7） | 标量 | 主默认 `high-availability`；拒绝厂商 code 直填 |
| 文本 | `text.omniroute.api_url/api_key/timeout`（secret/标量） | 标量 | 去硬编码默认；缺失显式错误 |
| 文本 | `text.standby.*`（独立块） | 预留 | P2 后；本期不实现第二文本块 |
| 视频 | `video.primary.provider`；`video.standby.enabled=false` | 标量/开关 | 纯主；备块门禁 D13 关闭 |
| 视频 | `ai.video.api_url/query_url/model/api_key/timeout`（现状键，真读） | 标量/secret | 维持单 key 位；D10/D11 后置 |

> 现状 `geo.provider.*` 仅保留为只读兼容来源（旧桥接读取），新逻辑不再以它作为主备唯一开关；`huoshan.ark_endpoint` 死键不接入。

---

## 4. 分期文件级改造清单

### 4.1 P1 · 试戴显式路由 + 去静默回落 + D2 扣账语义（最先做；依赖 D2、D3/D4 默认）

| 动作 | 落点（新增 / 修改 / 隔离） | 说明 | 依赖决策 |
|---|---|---|---|
| 新增配置模型与装配读取 | 新增 `com.lenscabin.saas.ai.route.*`（Profile / CandidateModel / RouteConfigRepository） | 装配主/备与候选；缺配置显式空态，不回落危险默认。**部分已入库**：`ProviderBlock` 钱包域身份、`CandidateModel`、`CandidateLadder` 纯规则（11 例离线绿）；`Profile`/`RouteConfigRepository` 装配读取与主路径接线留 #34 | — |
| 新增图像客户端接口与两实现 | `ImageTryonClient`、`ZyunImageClient`、`VolcArkImageClient` | 协议适配 + 六类错误归类；替代 `tryOnZy`/`tryOnArk` 内联协议细节 | — |
| 新增试戴调用协调器 | `TryonCallCoordinator` | 主选择、Governor 状态决策、统一扣账顺序；`HuoshanTryonService` 退为门面/兼容壳。**纯决策器已入库**（默认 fallback 关闭、欠费拒绝、跨钱包不替付、缺配置显式空态，7 例单测；未接主路径、未统一扣账顺序、未替换门面）；主路径接线与统一扣账顺序待 D5 口径与外部实测 | D2 |
| 改造扣账顺序 | 修改 `HuoshanTryonService.deductStoreQuota`（L305）及调用点 L412/L436/L556/L652 | 统一到协调点；**D2-A**：扣 0 行→不交付成功图、不写成功流水、返 `LOCAL_QUOTA_EXHAUSTED`；临时图清理；补偿留 S6 对账 | **D2 必拍** |
| 错误分桶 | 新增 `UpstreamErrorClass` 枚举 + 归类器 | TIMEOUT / UPSTREAM_5XX / RATE_LIMIT_429 / NOT_FOUND_404 / AUTH_FAIL_401 / FUND_EXHAUSTED；前 5 类按策略降级，FUND_EXHAUSTED 不跨块 | D3/D4 默认 |
| Governor 初版 | `RouteGovernor`（内存） | onceFallback=false（D3）；达阈跨请求切备；手动回主优先、不发探测（D4） | D3、D4 评审确认 |
| 去模拟/去隐式默认 | 隔离 `simulateTryon`（L887）；移除智云 URL/model 硬编码对运行态的强制兜底 | 新主链不返回模拟成功；硬编码仅作编译期常量、不覆盖显式配置 | — |
| 兼容旧桥接 | 修改 `VolcAccountService.applyZyBridge/applyAccountConfig/initActiveAccount`；`HuoshanConfigLoader` | 旧 `geo.*`/env/yml/DB 仅作装配输入；二选一互斥改为显式主备装配；保留只读兼容、不破坏旧入口 | — |

**P1 产出**：试戴主供应商显式可选、智云内候选顺序接口就位（候选点亮在 P3）、欠费不跨块、扣账语义确定、离线编译通过、关键路径单测。

### 4.2 P2 · 拆 client + 三区后台 + 选择控件 + 受控 upsert（依赖 P1 稳定、D7/D9 策略）

| 动作 | 落点 | 说明 | 依赖 |
|---|---|---|---|
| 文本独立 client 与统一 caller | `TextOmniRouteClient`、`TextCallCoordinator`；改造 `ModelRouterService` | 去 `getConfigValue` 静默回落（L546–556）；model 走组合名白名单（D7）；缺失显式失败 | D7 主默认、D9 策略 |
| 旧门面过渡 | `AiAgentService` 标 `@Deprecated` 薄门面委托；`MerchantAiConfigController` 入口分批迁移；删 simulate 分支 | D9-a；不直接删旧文件；`ErpAiAgentService` 单独盘点不并入 | D9 |
| 文本内部调用记账 | 事件/AiCallLog 留痕（D6-a/D8）：不预扣、不写门店 MODEL 流水 | 与门店预扣/多退少补主链分离 | D6、D8 |
| 控制器受控 upsert | `SaasConfigController.save`；`list` 分组后续扩展 | **P2.1 已落地 `048c410`**：纯静态 `ConfigUpsertPolicy` + save 三分支（G1 既有键更新不拦 / G2 精确白名单新建带 description / 未登记键拒绝并 warn 仅记 key）；初始白名单仅 B1 `ai.omniroute.*` 四键，5 例纯 JUnit5 离线单测绿。**已完成（`c55be33`）**：后端 `SECRET_KEYWORDS` 与片段 `isSecret` 并集统一（补 `mch_key` / `mch_id`），修复 `payment.wechat.mch_id` 掩码被当真值回写的隐患。**未做**：list 分组扩展、模板结构化块、B2–B6 登记 | 骨架无外部依赖；扩展项依赖 §10.2-1 / D7 |
| 后台结构化块 | 模板五卡后续接：试戴主/备块、候选排序与启用；文本组合名下拉选择；视频纯主块只读展示 | 组合名来自白名单（D7 全集待网关实表）；候选 `verified` 前不可启用 | D7、P3 实测 |
| 火山三线独立块 | 试戴火山块、文本火山块（预留）、视频火山块（D13 关闭）各自配置位 | 独立钱包语义、独立 key、不与智云混用 | D13 |

### 4.3 P3 · 候选模型实测点亮（只改启用态，不改结构；依赖外部实测）

- 按《智云平台候选模型清单_P3外部实测待办_v1.md》§2.1/§3.1 字段逐项实测：真实 code、端点、双图参考、专属 key、错误码、计费限流；
- 仅 `verified=true` 且 `enabled=true` 的候选进入梯队；未实测保持关闭；
- 视频备块（D13）须完成“提交→轮询→转存”闭环 + key 去重后才允许 `enabled=true`。

### 4.4 视频线边界（贯穿 P1–P3）
- 本期纯主运行、零扣费（D10 默认：不写扣账代码、不扩表列）；
- `duration/ratio` 维持现状常量（D11 稿内推荐二期参数化，不阻塞主备）；
- 备块默认 `enabled=false`，门禁未过不点亮。

---

## 5. 扣账与错误降级落地规则

### 5.1 试戴扣账顺序（D2=A 已于 2026-11-03 拍板并入库 `bf7aac1`；下文 D2-A 为已落地行为）
1. 预检 `checkStoreQuota(storeId)`；2. 上游出图；3. 原子扣 `deductStoreQuota`；4. **扣减影响 0 行**：
   - **D2-A（已落地）**：不返回成功图、不写 `QuotaConsumption(TRYON)` 成功流水、记 ERROR（storeId/requestId/候选 code/attempts）、返回“门店试戴额度不足，请联系商家充值”引导充值；临时图清理后置 S6；
     - 实现锚点：`HuoshanTryonService.chargeTryonQuota(Long storeId):boolean`，在 CV 主流程、CV 切号重试成功、ZY、Ark 四个成功出口拦截；`storeId==null` 放行，影响 1 行才写 `QuotaConsumption(TRYON, source=STORE_TRYON)`，0 行记 ERROR 返回 false 且不写流水；
   - **D2-B（备选，未采纳）**：旧“先出图、扣不到仅告警返回成功”的非原子窗口已被 D2-A 取代，不再保留；
5. 扣减成功才写成功流水（`tryonCount=1, source=STORE_TRYON`）。

### 5.2 六类错误 × 降级矩阵（一期内存 Governor）

| 错误类 | 触发信号 | 是否允许同线内降级到下一候选/备 | 钱包/提示 |
|---|---|---|---|
| TIMEOUT | 超时（各通道超时配置） | 允许（按 D3 onceFallback=false，跨请求切；单请求主→备至多一次） | 不跨钱包 |
| UPSTREAM_5XX | 5xx | 允许 | 不跨钱包 |
| RATE_LIMIT_429 | 429/限流 | 允许 | 不跨钱包 |
| NOT_FOUND_404 | 404（模型/端点不存在） | 允许排查切换；记录配置错误 | 不跨钱包 |
| AUTH_FAIL_401 | 401/403 | **默认不自动降级**（`authFailDegrade=false`，D17 初值）；提示检查 key | 不跨钱包 |
| FUND_EXHAUSTED | 余额不足/欠费/quota exceeded | **禁止跨块、禁止替付**；停止切换，引导充值/联系管理员 | 独立钱包，不代付 |

> 智云内候选梯队（跨家升降级，用户允许）属于同一钱包域内顺序调用；智云 ↔ 火山为独立钱包域，FUND_EXHAUSTED 不跨域。

---

## 6. 编码门禁矩阵（不满足不写对应代码）

| 阶段 | 必须先定稿 | 可按默认先占位 |
|---|---|---|
| P1 试戴扣账 | **D2 ✅ 已定=A 并入库 `bf7aac1`** | 候选顺序/超时建议值 |
| P1 Governor | D3 ✅=onceFallback=false（单请求主→备至多一次、不横跳）；D4 ✅=failback 框架就位、手动回主为主、不发计费探测 | D5（应急切备保持关闭，❌未开放自动替付） |
| P2 文本收敛 | D6(含D8)、D9 策略、D7 主默认 | D7 白名单全集（待网关实表） |
| P2 视频备块 | D13 门禁判定（默认关即可开工纯主） | D10、D11、D12 |
| 转产前（S6） | D14、D15、D16、D17、外部实测闭环 | 外部告警通道、UI 增强 |

---

## 7. 不引入 / 不做清单（红线）

- 不引入 Redis、消息队列、熔断器/限流框架；Governor 一期内存态；
- 不自动跨钱包替付、不实现欠费应急自动切备（D5/D16 默认关闭、转产前定）；
- 不返回模拟成功、不保留 simulate 分支进入主链；
- 一期零 DDL：不新建路由表、不加块/model 归属结构化列（D12/D15 默认）；
- 不读、不记录、不提交线上密钥明文；密钥值由用户本人在受控后台填写；
- 不把图像 code、视频 code 填进 OmniRoute 文本组合名框（命名空间隔离，D7）；
- 不清理或改动 `MerchantBoardStatsController.java` 等无关工作区改动；不碰生产配置/重启/部署；
- `huoshan.ark_endpoint` 死键不在 P1 接入。

---

## 8. 验证与回滚计划

### 8.1 验证层级（由低到高，前一层不过不进下一层）
1. **离线编译**：`mvn -o -pl mod-admin -am compile` 及服务模块 compile（现状 mod-admin 四模块已 BUILD SUCCESS；新增模块纳入后复跑）；
2. **静态/单测**：配置白名单校验、六类错误归类、扣账顺序（D2-A 分支）、Governor 状态迁移单测；模板结构校验复用现有三脚本思路扩展；
   - 已达成（`8d9613a`，离线 `mvn -o -pl mod-saas-core -am test`）：D2-A 扣账 3 例 + `TryonErrorClassifier` 12 例 + 既有试戴 10 例 = **25 tests / Failures 0 / Errors 0 / BUILD SUCCESS**；Governor 状态迁移单测待行为层开工后补；
3. **本地只读渲染**：临时本地只读账号（不激活 prod、不连 `lenscabin_com` MySQL）只读浏览配置块，不点保存；
4. **外部实测闭环（P3/D13）**：逐候选真实调用，成功出图/出视频、错误码可归类、转存可用；
5. **上线门槛**：对应决策齐、编译通过、单测绿、回滚方案就绪、生产动作另行授权。

### 8.2 回滚
- 每个新组件提供特性开关，默认关闭；异常可一键退回“纯主 + 兼容门面”；
- 保留旧类与配置备份（模板 `.bak-*` 惯例）；DB 一期零 DDL、无表结构迁移，回滚不涉及 schema；
- 配置变更可按键回退；线上任何保存/切换由用户本人确认执行，助手不代操作。

---

## 9. 与既有产物的关系与差异说明

| 产物 | 关系 |
|---|---|
| S1–S6 细化稿 / 主稿 v1.5.1 | 规则与阈值来源；本稿负责把规则落成文件级工程步骤 |
| 《决策点拍板清单 D2–D17》 | §6 门禁直接对应；未拍板项按 §6“可默认占位”保守实现并标注 provisional |
| 现状基线 / 事实卡 / 候选清单 P3 | 提供现状事实、注入链锚点与候选实测字段；本稿不重复机制细节 |
| 展示层说明 v1 | 现状仅模板五卡静态重排、控制器未改；P2 才接结构化块与受控 upsert |
| 早期《智云试戴图像模型可选化方案_v1.md》 | 仅保留“候选须实测待验证、一期不建表、统一扣 1 次”等共识；其“火山仅互斥兜底、不改文本/视频、单选默认”边界与最新三线分离/主备/梯队口径**不一致，不作为施工依据**；差异在 P2 评审时合并取舍 |

## 10. 决策与授权状态（2026-11-03 实盘；替代旧“当前未授权编码”表述）

### 10.1 已闭环（本地已落地；未 push、未部署生产）
1. D2=A 已拍板并入库 `bf7aac1`：D2-A 扣账语义（原子扣减 0 行不出成功图、不写成功流水、引导充值）。
2. D3=onceFallback=false、D4=failback 框架就位且手动回主为主（不发计费探测、不伪造主成功数），已回填决策清单 `448c786`。
3. P1.2-S-a 错误分类器 `TryonErrorClassifier` + 12 例单测入库 `8d9613a`，生产 main 零引用、零行为变更；离线合计 25 例绿。
4. 本地 `commit` 已按精确白名单执行（#22 完成）；`push`（origin/nas）始终单独授权，本轮未推送。
5. 推进顺序沿用 P1（试戴显式路由+去回落+扣账）→ P2（拆 client+后台块+选择控件+受控 upsert）→ P3（实测点亮）。
6. P2.1 受控 upsert 骨架入库 `048c410`：G1 既有键更新不拦、G2 精确白名单新建（初始仅 `ai.omniroute.api_url/model/api_key/timeout` 四键）、未登记键拒绝并 warn（仅记 key 不记 value）；`ConfigUpsertPolicy` + `ConfigUpsertPolicyTest`（5 例离线绿、BUILD SUCCESS）；未改 list 分组与三条线读取；B2–B6 与红线键未登记。
7. secret 掩码一致性修复入库 `c55be33`：后端 `SECRET_KEYWORDS` 与片段 `config-row.html` 的 `isSecret` 并集对齐（secret_key / api_key / password / private_key / token / mch_id / mch_key）；`payment.wechat.mch_id` 改走 password 框 + hidden 原值回写，避免保存时把掩码（******末4位）当真值覆盖；离线 `test-compile` BUILD SUCCESS；不改放行白名单、分组与调用链。
8. P1 Governor 初版入库（D3/D4 门禁已满足）：新增纯内存 `com.lenscabin.saas.ai.route.TryonRouteGovernor`（PRIMARY / DEGRADED_STANDBY；可降级失败达 faildownThreshold=2 跨请求转备；最小备用窗口 180s 内不横跳；QUOTA_EXHAUSTED 绝不累计、AUTH_401 在 authFailDegrade=false 时不累计；recordPrimarySuccess 不自动回切、manualRecover 为回主入口；shouldAutoRecover 默认关闭、不发计费探测）；`TryonRouteGovernorTest` 10 例纯 JUnit5 离线绿；协调层接线待后续，当前不改变线上行为。
9. P1.2-S-b 错误分类器只读观测接线：`HuoshanTryonService` 在 CV 提交 / Ark / 智云三处失败分支新增 `observeUpstreamError`，调用 `TryonErrorClassifier` 记录 Kind 与 degradable 标志；不改动旧 `isBalanceInsufficientError` 判定、换号重试与返回值（429 / rate limit 口径收敛待 D3/D5 结论）；离线合计 25 tests / Failures 0 / Errors 0 / BUILD SUCCESS。
10. P1 行为不变增量：删除不可达 private `simulateTryon`（全仓无调用，消除模拟分支隐患；`HuoshanResult` 结果类型保留）；新增 `TryonGovernorDefaults`（D17 初值单一权威来源 + 非法/越界安全回落解析，6 例单测），Governor 无参构造改为复用集中默认并统一最小窗口单位为秒；本批离线 31 tests / Failures 0 / Errors 0 / BUILD SUCCESS；不改选路行为、不改旧判定、不接外部配置库；AiAgentService 因 D9 未拍板且有 AgentController/AiOrderNlpService 真实调用，本轮不改造。
11. P1 配置模型纯规则地基（§4.1 L74，依赖标注为“—”）：新增 `ProviderBlock`（业务线 + 钱包域身份，固化智云↔火山独立钱包、火山试戴/文本/视频三线独立块、同线≠同钱包；只表达记账归属，不做路由决策）、`CandidateModel`（`enabled && verified` 才可用，密钥仅以 `keyRef` 引用、对象内不存明文）、`CandidateLadder`（同一 provider 内按 order 升序梯队，拒绝跨 provider 混入与重复 order，返回首个可用候选；对齐硬口径⑦智云内跨模型升降级，P3 实测前 `verified=false` 不可选）；`AiRouteModelRulesTest` 11 例离线绿，本批合计 42 tests / Failures 0 / Errors 0 / BUILD SUCCESS；当前不被主路径调用、不读 DB、不发网络；`Profile`/`RouteConfigRepository` 装配读取与 coordinator 接线留 #34。
12. P1 协调器保守决策器（§4.1 L76，不接线）：新增 `TryonCallCoordinator` 纯规则决策函数——①`QUOTA_EXHAUSTED` 恒 `DENY_QUOTA_EXHAUSTED`（不跨块、不替付，对齐 D5/D16 本期关闭）；②主块无 verified 可用候选 → `EMPTY_PRIMARY`（禁止模拟成功/危险回落）；③fallback 关闭或 Governor 缺失 → 恒 `EXECUTE_PRIMARY`（默认等价现状行为）；④fallback 开启且 Governor 允许时仅同钱包域 `EXECUTE_STANDBY`，跨钱包 `STANDBY_BLOCKED_WALLET` 回退主块（不替付）；`conservativeDefault()` 工厂默认 `fallbackEnabled=false`；`TryonCallCoordinatorTest` 7 例离线绿，本批合计 49 tests / Failures 0 / Errors 0 / BUILD SUCCESS；当前不被 `HuoshanTryonService` 调用、不发 HTTP、不写库；主路径接线、统一扣账顺序与门面替换留后续（受 D5/D13 口径与外部实测约束）。
13. 只读设计两份（不改行为、不接线、不写库、不含密钥值）：①《AI主备治理_限流与欠费口径拆分迁移方案_v1.md》——取证 `isBalanceInsufficientError` L218–230 误纳 `429`/`rate limit`（CV L413/Ark L478 误触发同池换号、智云 L504 误报充值），列阶段 0 只读观测（已完成）→阶段 1 旧判定收敛（行为变更、须单独授权）→阶段 2 接协调层→阶段 3 灰度，并明确「打开 fallback.on 前必须先拆口径」；②《AI主备治理_外部实测解锁清单_脱敏键位与验收标准_v1.md》——D7 组合名、D13 视频提交/轮询/转存闭环、P3 候选点亮、D17 样本采集的键名级步骤、通过判据、保持关闭条件与空实测记录表；本批无代码改动、无测试回归需求。
14. 阶段 1 限流 / 欠费口径拆分（用户授权「接受 429 不换号」后本地落地、离线验证、**未部署上线**）：`TryonErrorClassifier.isQuotaExhaustedText` 由 private 提升为包可见 `static` 统一欠费词表；`HuoshanTryonService.isBalanceInsufficientError` 删除 `429`、`rate limit` 两个误纳分支、改为一行委托统一判定——CV / Ark 限流不再触发 `switchToAvailableAccount()` 同池换号，智云限流不再误报「请充值」（透传上游原始失败），真欠费文案仍走原提示 / 同池换号；D2-A `chargeTryonQuota` 扣 0 拦截、`checkAndSwitchAccountIfNeeded` 余额数值（<5 元）同池换号两层逻辑均未改动；`TryonErrorClassifierTest` +4 例（限流不命中欠费 / 真欠费命中 / 混合文案欠费优先 / 空值不命中），`HuoshanTryonServiceQuotaTest` +1 例直接锁定生产入口 `isBalanceInsufficientError`（真欠费命中、429/限流与空值不命中；该入口提升为包可见 `static` 仅供同包测试、零行为变化）；离线 mod-saas-core 合计 **68 tests / 0 失败 / BUILD SUCCESS**（含旧 `HuoshanTryonServiceTest` 10 例）；实际偏差与边界详见《限流与欠费口径拆分迁移方案_v1.md》阶段 1 执行记录；限流退避一次再试主 AK、文本线重试按 Kind 分流、coordinator 主路径接线留阶段 2，线上部署需发布窗口单独执行。
15. P1 配置模型补充块标识精确查表 `ProviderBlock.fromCode(code)`：按 `walletDomain()` 精确匹配、区分大小写、不 trim、不做前缀/包含模糊兜底；`null`/空白/未登记标识一律返回 `null`，交由协调层判 `EMPTY_PRIMARY`，禁止静默落到默认块或危险回落。`AiRouteModelRulesTest` +2 例（精确命中 3 块；空白/未知/尾随空格/大写名称均不落块）；纯静态、无 Spring/DB/网络、生产选路未调用；离线 mod-saas-core 合计 **70 tests / 0 失败 / BUILD SUCCESS**（规则模型 13、协调器 10、Governor 10、defaults 6、扣账 4、分类器 17、旧试戴服务 10）。

### 10.2 仍待确认 / 外部实测（未确认前不写对应行为代码）
1. P2 白名单受控 upsert 的**批准键范围**：P2.1 已保守放行 B1 文本主块四键；B2 智云梯队、B3 智云凭证、B4 火山文本块、B5 视频参数、B6 视频备块及三条红线键是否登记仍待拍板（§3.2 命名为草案，定稿后才允许新增对应配置行）。
2. D7：OmniRoute 组合名白名单全集与主默认（须网关实测，源码无法枚举；`high-availability` 仅现状默认值）。
3. D10 视频本期是否扣账（推荐不扣、不扩表）；D11 duration/ratio 是否本期参数化；D12/D15 结构化留痕；D13 视频备块点亮门禁。
4. D6/D8（文本无 storeId 调用记账归属）、D9（`AiAgentService` 旧旁线去留）、D14/D16/D17。
5. 新增 `com.lenscabin.saas.ai.*` 组件与既有 Service 改造的最终评审；线上保存/切换/重启/部署/写库一律用户本人执行或单独授权。
