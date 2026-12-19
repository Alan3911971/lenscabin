# AI 调用主备治理与配置矩阵方案 v1.5.1（三线统一主备 · 六类错误差异化降级 · 防抖自动回切主 · 分期灰度 · 组合名选择）

- **文档状态**：只读设计稿（未编码、未改库、未改任何 Java/前端文件；零 DDL、不新增表/列）
- **版本**：v1.5.1（在 v1.5 主备模型基础上，按工程评审补充：①错误分为六类、差异化决定是否降级，不再把 401/404/欠费与可用性故障混为一类；②防抖阈值取保守初值、待观测校准；③发布默认纯主、逐线灰度、先试戴样板；④S1–S6 分期路线与“本期不做”边界；⑤本地核实依赖链/注入进程/账本归属，见 §9.A）
- **版本脉络**：v1.4 矩阵+文本双档案+组合名选择 → v1.5 三线统一主备+自动回切主 → **v1.5.1 错误分类定稿、保守阈值、分期灰度、本地取证补全**
- **编写日期**：2026-11-02
- **默认主块**：试戴主=智云；视频主=智云；文本主=primary OmniRoute 档案
- **发布默认（开发阶段）**：各线 `standby.enabled` 初始 false（纯主、只走已验证主块）；先在试戴线灰度开启半自动主备，验证稳定后逐线放开；设计上支持全自动，发布上保守开启

## 0. 已拍板决策（本轮锁定，覆盖前文冲突表述）

1. **统一主备模型（三线）**：试戴、视频、文本三条线各自声明 **primary（主）/ standby（备）**；平时优先主；主命中降级错误自动走备；主恢复并通过防抖校验后**自动 failback 切回主**。视觉辅助 `volc.vision.*` 为独立工具、不纳入主备治理。
2. **主备角色（默认）**：

   | 业务线 | primary 主块 | standby 备块（可选，默认可关） | 账本 |
   |---|---|---|---|
   | ① 试戴图像 | `zhiyun.tryon.models[]`（智云 rank 梯队） | `volc.tryon.ark.*`（ARK；`volc.tryon.cv.*` 默认关、备内可选） | TRYON 次数，整请求成功扣 1 次 |
   | ② 视频 | `zhiyun.video.*` | `volc.video.*`（默认 enabled=false，配好才作备） | 视频任务；主备决策在“提交任务”环节 |
   | ③ 文本对话/看图 | `text.omniroute.*`（primary OmniRoute 档案） | `volc.text.omniroute.*`（火山分区 OmniRoute 档案，默认关；仍走 OmniRoute 网关、非火山原生对话） | MODEL token |

3. **配置矩阵（最高粒度隔离）**：配置按 **(业务线, 主/备块)** 成块；每块独立 model/api_url/api_key/enabled；**块间禁止共用 key**；文本 `model` 为组合名白名单选择。

   | 业务线 | 主块 | 备块 | 自动行为 |
   |---|---|---|---|
   | ① 试戴 | 智云梯队 | 火山 ARK(+可选 CV) | 主降级→备；主恢复防抖达标→自动回主；单请求只扣 1 次 |
   | ② 视频 | `zhiyun.video.*` | `volc.video.*` | 主降级→备提交；主恢复→回主；已提交异步任务不回切 |
   | ③ 文本 | `text.omniroute.*` | `volc.text.omniroute.*` | 主降级→备档案；主恢复→回主；组合名各自独立选择 |
   | 视觉辅助 | — | `volc.vision.*` | 不参与主备、不出图 |

4. **状态机与防抖（`PrimaryStandbyGovernor`，每线独立实例、独立状态）**：
   - 状态：`PRIMARY`（主健康，优先主）⇄ `DEGRADED_STANDBY`（主不健康，走备）。
   - **降级**：主连续失败达 `faildownThreshold`（保守初值 2）次且命中“可降级错误类”→ 进入 `DEGRADED_STANDBY`，本次请求改走备。
   - **回切主（failback）**：备用期内，主连续成功达 `probeSuccessStreak`（保守初值 3）次且经过 `minStandbySeconds`（保守初值 180s 防抖冷却，抗抖动；初值待上线观测 DEGRADED/FAILBACK 频次后校准下调）→ 回到 `PRIMARY`，后续请求走主；事件落日志。
   - **单请求不横跳**：一次请求最多“主→备”一次，不在请求内主→备→主反复；回切发生在请求之间。
   - `forcePrimary=true`：仅对“可用性降级”人工锁定主（默认 false）；**对 `FUND_EXHAUSTED`（欠费）不生效**——主欠费时即使 `forcePrimary` 也返回明确欠费错误，不反复打主。
5. **错误六类与差异化降级（定稿口径，取代旧“401/404 一并降级”表述）**：

   | 错误类 `ErrorClass` | 典型信号 | 是否自动跨块降级 | 处置动作 |
   |---|---|---|---|
   | `UPSTREAM_UNAVAILABLE` | 超时、网络错误、5xx | **是** | 计入主失败计数，达阈值降级；回切防抖 |
   | `RATE_LIMITED` | 429 限流 | **是（先短退避一次仍 429 再降级）** | 不计欠费；退避后仍失败才切备 |
   | `AUTH_FAIL` | 401/403 鉴权失败 | **条件降级**：备块为独立 key 且自检健康时才切；开发期默认只告警不自动切 | 同时 warn 主块凭证；避免主备一起 key 失效时无效横跳 |
   | `CONFIG_ERROR` | 404、400、model code 不存在、参数非法 | **否** | 不切备（切了也错）；告警管理员修配置/参数，直接失败返回 |
   | `FUND_EXHAUSTED` | 余额不足 / insufficient balance / quota exceeded / 额度不足 | **否（永不自动跨钱包替付）** | 独立 `fundExhaustedCount`、**不计入 faildownCount**；后台块标红+日志告警给管理员充值；终端文案脱敏“服务繁忙稍后重试”；预留默认关闭的手动应急切备开关并留成本痕 |
   | `LOCAL_QUOTA_EXHAUSTED` | 门店本地次数/token 扣减为 0 | **否（调用前预检、根本不发外部请求）** | 提示门店/商家充值；先于一切外部调用拦截 |

   > 代码现状待改造点：视频提交当前笼统抛 `RuntimeException`、文本宽泛 `catch(Exception)` + 5 次指数退避，接入 Governor 前必须先统一错误分类器（§5.2），否则重试与降级都会吃错信号。
6. **探测成本按线适配（被动为主、主动探测受限）**：
   - 文本：备用期“可”发最小 `max_tokens` chat 轻探测主，**默认先关闭**，核实是否被网关计费、单次成本与频率上限后再决定开启（§9.B-4）；
   - 视频/试戴：**不发计费型主动探测**（建任务/出图即计费），回切以真实请求成功计数为主；低流量时段可能停留在备、无流量不回切，属已知取舍；
   - 统一治理组件提供 `probePrimary()` 扩展点，默认实现=被动计数；各线按成本选择是否启用轻探测。
7. **文本组合名规则**：文本 `model` 是 OmniRoute 网关路由策略别名（组合名），后台下拉白名单选择、服务端校验；禁止填厂商具体 code（`doubao-*`/`qwen-*` 等）。
8. **安全默认（定稿）**：火山供应商内不做多账号余额自动轮换，`switchAccount` 仅手动端点；CV 默认 `enabled=false`；各线 `standby.enabled` 开发默认 false（纯主灰度）；`FUND_EXHAUSTED` 永不自动跨钱包；Governor 开发期内存态、文本线一致性见 §9.A-6/§9.B-6。
9. **图片口径**：试戴出图=线①；不新增独立文生图服务；图片理解归线③、不出图。
10. **推进顺序（S1–S6 分期，详见 §8；设计目标全自动、发布逐线灰度）**：
    - **S1 地基**：错误六类分类器 + 块配置模型 + key 跨块去重校验 + 只读状态可见性（命中块/错误计数/决策日志）+ 线上现值核查 + 试戴固定基线模型；
    - **S2 试戴显式化**：拆 client、取消旧自动换号/隐式 if、成功扣 1 次、流水记 role/block/code、后台声明 primary（手动主选）；
    - **S3 试戴半自动主备**：Governor 试戴实例；仅可用性类降级；被动回切+强防抖；手动回主按钮；保守阈值灰度；
    - **S4 文本（先收敛双源再接入治理）**：统一 `TextConfigSource`、组合名白名单核实、去模拟/统一记账，再接 Governor；
    - **S5 视频（后置）**：双 key 拆分、提交时刻决策、在途任务不迁移、备块拿到真实值才启用、不发计费探测；
    - **S6 生产前补齐**：跨进程共享状态、告警通道、欠费应急手动切备、对账字段评估、防抖阈值校准、补单测。
11. **分线优先级**：试戴=样板线最先落地（对外调用集中、同步、账本简单）；文本先收敛 `AiAgentService`/`ModelRouterService` 双源再接治理；视频最后接入（异步、无计费探测、账本现状最简）。
12. 先评审文档再编码；改前备份、改后编译自测、遵守仓库纪律；每阶段可独立回退（退回纯主=关 `standby.enabled`/`forcePrimary`/关备块）。

> **版本演进**：v1.1 禁跨供应商 → v1.2 试戴双向显式链 → v1.3 供应商×业务线矩阵、视频双块、ARK/CV 分块 → v1.4 文本双档案、组合名选择 → **v1.5 三线统一主备降级 + 防抖自动回切主**。旧代码“未配置沿用火山、静默模拟成功、一把 key 通调三线、隐式 if 串联”行为一律作废。

---

## 1. 设计原则

1. **矩阵隔离**：以 (业务线, 主/备块) 为最小配置块；每块自有 model/api_url/api_key/enabled；保存按块校验，跨块复用同一 key 直接拒绝并指出块名。
2. **服务分线隔离**：试戴、视频、文本服务类互不注入；统一只复用“主备状态治理”这一无状态/轻状态组件，不互相调用业务逻辑。
3. **统一主备、独立状态**：三线共用 `PrimaryStandbyGovernor` 的状态机与防抖规则，但每线一个实例、互不影响；账本各自独立（次数 / 视频任务 / token）。
4. **主优先、降级有限、回切防抖**：平时走主；达阈值才降级到备；回切主需连续成功 + 最小停留冷却，防抖动反复横跳；`forcePrimary` 可人工锁定主。
5. **单请求不横跳、不循环**：请求内最多主→备一次；候选/块 id 去重；不在一次调用内反复切换。
6. **文本组合名白名单**：文本 `model` 只允许组合名；下拉选择、服务端校验、两档案可选不同组合名。
7. **错误六类、差异化降级（§0.5）**：仅 `UPSTREAM_UNAVAILABLE`/`RATE_LIMITED` 自动降级；`AUTH_FAIL` 条件降级；`CONFIG_ERROR`、`FUND_EXHAUSTED`、`LOCAL_QUOTA_EXHAUSTED` 不跨块；欠费独立计数、告警管理员、不替备钱包支付。
8. **成功才记账、口径清晰**：试戴整请求成功扣 1 次；视频记任务；文本记 token；日志/流水记录实际命中 `role=primary|standby` 与块 id。
9. **失败不模拟、不静默**：无模拟出图；主备均不可用时聚合报错（各块失败摘要）；缺块给结构化错误。
10. **零 DDL、可回滚**：复用 `lc_saas_config`；旧键仅读取兼容；`standby.enabled=false` 或 `forcePrimary=true` 或关闭备块即可退回纯主/单点。

---

## 2. 三线主备定义与账本（现状取证 → 目标态）

> 无 `application.yml`；运行值以 `lc_saas_config` 为准，代码常量仅出厂默认。

### 2.1 线① 试戴图像（primary=智云梯队，standby=火山 ARK；扣 TRYON 次数）

| 块（角色） | 现状（代码取证） | 目标态 |
|---|---|---|
| primary `zhiyun.tryon.models[]` | `HuoshanTryonService` 内智云单模型 `Doubao-seedream-4.5` 单 key；`applyZyBridge` 硬筛 seedream | rank 梯队 JSON：`rank/enabled/verified/code/apiKey/mode/multiImage`；跨厂商混排；候选独立 key/额度；智云梯队整体成功才算主成功；仅整体命中可降级错误类才计入主失败计数（§0.5） |
| standby `volc.tryon.ark.*` | ARK `images/generations`、`arkModel`(默认 `doubao-seedream-3-0-t2i-250415`)+Bearer；`watermark:false`、`image_weight:0.95` | 备块 `enabled/api_url/model/api_key/timeout`；主降级后调用；不自动换账号 |
| standby 内可选 `volc.tryon.cv.*` | CV 签名异步 `seededit_v3.0`、AK/SK/region；曾余额不足自动换号重提 | `enabled/access_key/secret_key/region/req_key`；默认 `enabled=false`；取消自动换号重提 |

- 记账：`lc_store_quota_tryon`（次数）+ `lc_quota_consumption(quotaType=TRYON, tryonCount=1, remark="role=primary\|standby · block= · code= · at=")`；**整请求成功仅扣 1 次**；失败尝试不写成功流水。
- 回切方式：试戴不做主动出图探测（避免生成图烧钱）；备用期以真实试戴请求对主（智云梯队）的成功计数达标后回切。

### 2.2 线② 视频（primary=智云，standby=火山；决策在提交任务；记视频任务）

| 块（角色） | 现状 | 目标态 |
|---|---|---|
| primary `zhiyun.video.*` | 生产现值 `aigw.../v1/videos/generations`、`doubao-seedance-2-0-mini-260615`、独立视频 key；现由单一 `ai.video.*` 承载 | `enabled/api_url/query_url/model/api_key/timeout`；承接生产现值；主块 |
| standby `volc.video.*` | 代码默认 `ark.../contents/generations/tasks`、`doubao-seedance-1-0-pro-250528`；无独立火山 key | `enabled=false/api_url/query_url/model/api_key/timeout`；独立 key；`enabled=true` 才作为备；主降级时由备提交任务 |

- 服务 `VideoGenerationService`（`mod-ai-agent`，被 `ContentPipelineService` 调用；**本地核实 `mod-ai-agent` 仅被 `mod-merchant`(8090) 直接依赖，视频 bean 仅存在于 8090 上下文**）；主备选择发生在**提交任务**；任务一旦提交进入轮询即归属提交块，**不因主恢复而迁移已提交任务**；不调试戴/文本服务。
- **账本现状（本地核实）**：视频仅由 `ContentPipelineRepository` 持久化流水线/任务状态，**当前不扣门店额度、不写 `lc_quota_consumption`**；本期沿用“记任务状态 + 命中块/角色日志”，不新增视频扣账逻辑；是否纳入配额扣账留待转产前评估（§9.B）。
- 视频不发计费型轻探测（建任务即消耗）；回切以主块提交成功计数达标为准；低流量停在备不回切为已知取舍。
- 现状一把 `ai.video.api_key` 复用两端点的做法废弃；迁移期旧 `ai.video.*` 仅作 `zhiyun.video.*` 只读兜底，绝不作为备块来源。

### 2.3 线③ 文本对话 + 图片理解（primary=OmniRoute 主档案，standby=火山分区 OmniRoute 档案；记 token）

| 档案块（角色） | 现状 | 目标态 |
|---|---|---|
| primary `text.omniroute.*` | `ModelRouterService` 默认 `lingdie:20128/v1/chat/completions`、`high-availability`；`ai.omniroute.*` 读取 | `enabled/api_url/model/api_key/timeout`；主档案；对话与图片理解复用当前命中档案；token 记 `lc_store_quota_model` |
| standby `volc.text.omniroute.*` | 无独立档案位（旧仅单一 `ai.omniroute.*`） | `enabled=false/api_url/model/api_key/timeout`；**后端仍组装 OmniRoute `chat/completions`**，只是配置归属火山、凭据/组合名独立；主降级后由备档案服务 |
| 辅助 `volc.vision.*` | `FaceAnalyzerService.ARK_CHAT_URL`、`arkVisionModel`，人脸分析 | `enabled/api_key/model`；视觉辅助；不参与主备治理、不混入对话账本、不出图 |

- **不做火山原生对话客户端**：备档案不是火山 `chat/completions` 直连，而是第二套 OmniRoute 档案；代码不出现火山原生对话分支。
- **双源现状（本地核实，S4 先收敛）**：`ModelRouterService` 写 `lc_store_quota_model`；`AiAgentService` 独立 HTTP、不写门店额度账且带模拟返回，二者默认 URL/组合名不同；统一前不接 Governor，避免治理只覆盖一路（§5.5）。
- 账本目标态：统一走 `ModelRouterService` 口径扣 token；`volc.vision.*` 视觉辅助不计入对话 token 账（§9.B-8）。
- 回切：文本轻探测**默认关闭**，核实是否被网关计费后再决定；否则以真实成功计数被动回切（§9.B-4）。
- **OmniRoute `model` = 组合名（路由策略别名）白名单**，不是厂商 code；已知候选（全集待核实）：

| 组合名 | 出处 / 含义（待网关核实） |
|---|---|
| `high-availability` | `ModelRouterService.DEFAULT_MODEL`；网关聚合 + 负载均衡 + 故障转移（主用候选） |
| `priority-fallback` | `AiAgentService.DEFAULT_MODEL`；优先级兜底；是否并入统一配置源见 §9.B-5 |
| `auto` | 历史推理模式（计 `reasoning_tokens`，注意 `max_tokens` 下限）；是否可用待核 |

### 2.4 “代码默认值 ≠ 线上值”取值规则（全部块通用）

- 优先级：**库 `lc_saas_config` 新逻辑键 → 旧兼容键 → 代码常量默认**。
```sql
SELECT config_key, config_value FROM lc_saas_config
WHERE config_key LIKE 'ai.%' OR config_key LIKE 'geo.provider%'
   OR config_key LIKE 'huoshan.%' OR config_key LIKE 'zhiyun.%'
   OR config_key LIKE 'volc.%' OR config_key LIKE 'text.%' OR config_key LIKE 'video.%'
   OR config_key LIKE '*.standby.%'
ORDER BY config_key;
```
- 密钥后台脱敏、文档只写 `<待填>`；逐块核对 key 不跨块共用。

---

## 3. 后台配置矩阵（块分区 + 主备健康参数；键映射见 §3.6）

### 3.1 统一主备健康参数（每线一组，可全局默认 + 线级覆盖）

| 逻辑键（以 `tryon` 为例，`video`/`text` 同构） | 开发默认 | 说明 |
|---|---|---|
| `tryon.standby.enabled` | **false**（灰度纯主） | false=关闭主备治理、强制只走主块；验证后逐线改 true；true=启用 Governor |
| `tryon.standby.primary` | `zhiyun` | 主块 id |
| `tryon.standby.block` | `volc`（留空=无备） | 备块 id；留空/禁用=纯主 |
| `tryon.standby.faildownThreshold` | 2 | 主连续“可降级错误”失败达此次数才降级（欠费/配置错误不计） |
| `tryon.standby.minStandbySeconds` | **180** | 最小备用停留（防抖冷却，抗抖动；保守初值，观测后校准） |
| `tryon.standby.probeIntervalSeconds` | 试戴/视频=0（被动）；文本=30（默认关闭探测、核实计费后再开） | 备用期轻探测主间隔；0=不主动探测、只靠真实成功计数 |
| `tryon.standby.probeSuccessStreak` | **3** | 回切主所需主连续成功次数（保守初值） |
| `tryon.standby.authFailDegrade` | **false** | true 时 401/403 在备凭证自检健康的前提下允许降级；false=仅告警不切（开发默认） |
| `tryon.standby.forcePrimary` | false | true=人工锁定主，仅对可用性降级生效；对欠费不生效（不反复打欠费主块） |

> 后台每线展示：当前状态 `PRIMARY/DEGRADED_STANDBY`、主失败计数 `faildownCount`、欠费计数 `fundExhaustedCount`、最近 DEGRADED/FAILBACK 时间与原因类、上述参数与 `forcePrimary`；状态为运行态内存、本期不新增表持久化（进程归属见 §9.A-1/§9.A-2，一致性分级见 §9.A-6，共享方案见 §9.B-6）。
> 进程归属（本地已核实，§9.A）：试戴对外调用集中在 8081；视频服务仅存在于 8090；文本服务 bean 随 saas-core 多进程、实际调用跨 8089/8090，跨进程一致性风险最高，开发期先用“请求级当次 fallback + 不持久化跨请求降级态”，生产前再定共享方案。

### 3.2 区① 试戴

- 主块 B：智云梯队 `zhiyun.tryon.models[]`，见 §3.2.1。
- 备块 C：`volc.tryon.ark.*`（`enabled/api_url/model/api_key/timeout`）。
- 备内可选 D：`volc.tryon.cv.*`（`enabled/access_key/secret_key/region/req_key`，默认关）；C、D 凭据独立。

#### 3.2.1 智云试戴梯队候选 JSON（`rank/enabled/verified`）

```json
{
  "kind":"IMAGE","provider":"zhiyun","role":"primary",
  "models":[
    {"rank":1,"enabled":true,"verified":true, "name":"Doubao-seedream-4.5",        "code":"<真实API code>","apiKey":"<候选1独立key>","mode":"EDIT","multiImage":true},
    {"rank":2,"enabled":true,"verified":false,"name":"Doubao-seedream-4.0",         "code":"<真实API code>","apiKey":"<候选2独立key>","mode":"EDIT","multiImage":true},
    {"rank":3,"enabled":true,"verified":false,"name":"Doubao-seedream-5.0-lite",    "code":"<真实API code>","apiKey":"<候选3独立key>","mode":"EDIT","multiImage":true},
    {"rank":4,"enabled":true,"verified":false,"name":"doubao-seedream-5.0-pro-0724","code":"<真实API code>","apiKey":"<候选4独立key>","mode":"EDIT","multiImage":true},
    {"rank":5,"enabled":true,"verified":false,"name":"qwen-image-edit-plus",       "code":"<真实API code>","apiKey":"<候选5独立key>","mode":"EDIT","multiImage":false},
    {"rank":6,"enabled":true,"verified":false,"name":"qwen-image-edit",            "code":"<真实API code>","apiKey":"<候选6独立key>","mode":"EDIT","multiImage":false},
    {"rank":7,"enabled":true,"verified":false,"name":"qwen-image-edit-max",         "code":"<真实API code>","apiKey":"<候选7独立key>","mode":"EDIT","multiImage":false},
    {"rank":8,"enabled":true,"verified":false,"name":"qwen-image-2.0-pro",         "code":"<真实API code>","apiKey":"<候选8独立key>","mode":"T2I","multiImage":false},
    {"rank":9,"enabled":false,"verified":false,"name":"Wan2.6-Image",               "code":"<真实API code>","apiKey":"<候选9独立key>","mode":"T2I","multiImage":false}
  ]
}
```

`rank` 小先试；`verified=true` 才入链；`mode=EDIT/T2I`；`multiImage` 常规候选要求 true；`code` 必须真实 API ID（禁用展示名直接充当）；`apiKey` 候选独立额度。

### 3.3 区② 视频（主/备两块，独立 key）

| 字段 | primary `zhiyun.video.*` | standby `volc.video.*` |
|---|---|---|
| enabled/api_url/query_url/model/api_key/timeout | 生产现值主块 | 默认 enabled=false；独立 key；配好才作备 |

- 主备由 `video.standby.*` 治理决定，不再有“手工 active 锁死”；仅 `forcePrimary` 可锁定主。
- 两块 `api_key` 不得相同、不得填试戴 key。

### 3.4 区③ 文本（主/备两个 OmniRoute 档案 + 组合名下拉）

| 档案块（角色） | 字段 | 说明 |
|---|---|---|
| primary `text.omniroute.*` | enabled/api_url/model(组合名)/api_key/timeout | 主档案；token 记账 |
| standby `volc.text.omniroute.*` | enabled/api_url/model(组合名)/api_key/timeout | 备档案，默认关；后端 OmniRoute；独立 key/组合名 |
| `volc.vision.*` | enabled/api_key/model | 视觉辅助，不参与主备 |

- `model` 为**组合名下拉**：候选白名单初值 `high-availability/priority-fallback/auto`，全集按网关核实维护；两档案可选不同组合名；服务端拒绝厂商 code。
- 两档案 key 相互独立，且不得与试戴/视频块相同。

### 3.5 块级服务端校验

1. 主块 `enabled=true` 必填齐全；备块仅 `enabled=true` 时校验必填；未启用备块=纯主（开发默认）。
2. 跨块 key 去重：同一明文 key 只能出现在一个块/档案（含主备之间、两文本档案之间），重复 key 保存被拒并指明块名。
3. 智云入链候选须 `verified=true`；`enabled && !verified` 占位不执行；先只点亮 1 个基线候选，其余实测一个点亮一个。
4. 健康参数取值合法（阈值 ≥1、冷却/间隔 ≥0、`forcePrimary`/`authFailDegrade` 布尔）；`standby.enabled=false` 时忽略全部降级逻辑。
5. 试戴 key 不得填入视频/文本块；视频/文本 key 不得填入试戴候选；文本 model 必须命中组合名白名单（禁止厂商 code）。
6. 降级只接受 `UPSTREAM_UNAVAILABLE`/`RATE_LIMITED`（+可选开启的 `AUTH_FAIL`）；`CONFIG_ERROR`/`FUND_EXHAUSTED`/`LOCAL_QUOTA_EXHAUSTED` 一律不写 `faildownCount`；欠费单独写 `fundExhaustedCount` 并触发管理员告警。
7. 配置中不得存在“无 key/无配置时返回模拟结果”的开关路径（对齐 §1.9）。

### 3.6 逻辑块 ↔ 物理存储兼容映射（零 DDL）

| 逻辑块 | 建议新键（`lc_saas_config`） | 旧键只读兼容 |
|---|---|---|
| 试戴主梯队 | `zhiyun.tryon.models`(JSON；可存 `geo.provider.list` 的 `kind=IMAGE`) | `geo.provider.list` / `geo.provider.active` |
| 试戴备 ARK | `volc.tryon.ark.{enabled,api_url,model,api_key,timeout}` | `huoshan.ark_api_key`、`huoshan.ark_model` |
| 试戴备 CV | `volc.tryon.cv.{enabled,access_key,secret_key,region,req_key}` | `lc_volc_account(accountType=CV)` |
| 视频主 | `zhiyun.video.{api_url,query_url,model,api_key,timeout}` | `ai.video.*` |
| 视频备 | `volc.video.{api_url,query_url,model,api_key,timeout}` | 无（待填） |
| 文本主档案 | `text.omniroute.{enabled,api_url,model,api_key,timeout}` | `ai.omniroute.*`、`ai.api_url`(旧) |
| 文本备档案 | `volc.text.omniroute.{enabled,api_url,model,api_key,timeout}` | 无（新增，后端 OmniRoute） |
| 视觉辅助 | `volc.vision.{enabled,api_key,model}` | `huoshan.ark_vision_model` |
| 主备治理 | `{tryon|video|text}.standby.{enabled,primary,block,faildownThreshold,minStandbySeconds,probeIntervalSeconds,probeSuccessStreak,forcePrimary}` | 无（新增运行配置） |

> 迁移：先只读双读（新键优先、旧键兜底），稳定后再废弃旧键；不含自动迁移脚本，迁移 SQL 实施前单独备份评估。

---

## 4. 候选模型清单（截图“输出图片”= 试戴主块智云候选；视频类排除）

### 4.1 智云试戴图像候选（9 个，初始 rank，实测后调；可跨厂商混排）

| rank | 厂商 | 展示名 | mode | multiImage | 默认 | 备注 |
|---|---|---|---|---|---|---|
| 1 | 豆包 | Doubao-seedream-4.5 | EDIT | true（在用） | enabled+verified | 基线首选 |
| 2 | 豆包 | Doubao-seedream-4.0 | EDIT | 待实测 | enabled, verified=false | |
| 3 | 豆包 | Doubao-seedream-5.0-lite | EDIT | 待实测 | enabled, verified=false | |
| 4 | 豆包 | doubao-seedream-5.0-pro-0724 | EDIT | 待实测 | enabled, verified=false | 日期后缀/成本待核 |
| 5 | Qwen | qwen-image-edit-plus | EDIT | 待实测 | enabled, verified=false | 双图待核 |
| 6 | Qwen | qwen-image-edit | EDIT | 待实测 | enabled, verified=false | |
| 7 | Qwen | qwen-image-edit-max | EDIT | 待实测 | enabled, verified=false | |
| 8 | Qwen | qwen-image-2.0-pro | T2I/EDIT 待定 | 存疑 | enabled, verified=false | 参考图能力存疑 |
| 9 | Wan | Wan2.6-Image | 疑似 T2I | 大概率 false | disabled, verified=false | 不支持参考图则排除 |

> 每候选须取得真实 `code`、独立 `apiKey`、双图支持、可用 `size`、成功样例、失败码归类；未达标保持 `verified=false`。

### 4.2 排除试戴、归视频评估

`wan3.0-video`、`wan3.0-video-prime`、`wan2.7-r2v/i2v/t2v`、`wan2.6-t2v`：按视频主/备块分别实测，不进试戴。

### 4.3 火山试戴落点

ARK 单一 model；CV `seededit_v3.0` 默认关；火山内不做多模型梯队、不自动轮换账号；火山视频块与试戴火山块使用不同 key。

---

## 5. 代码结构（实现期遵循；本期不改代码）

### 5.1 依赖方向

```
Controller（8081 / 8089 / 8090）
   │
   ├── TryonFacade ──▶ PrimaryStandbyGovernor(tryon 实例)
   │                       ├─ primary → ZhiyunTryonChain(rank) → ZhiyunImageClient
   │                       └─ standby → VolcArkImageClient(+可选 VolcCvImageClient,默认关)
   ├── VideoGenerationService ──▶ Governor(video 实例)
   │                       ├─ primary → zhiyun.video client  └─ standby → volc.video client
   └── ModelRouterService ──▶ Governor(text 实例)
                           ├─ primary → text.omniroute client(组合名)
                           └─ standby → volc.text.omniroute client(组合名, OmniRoute)

FaceAnalyzerService（volc.vision.*，独立辅助，不接 Governor）
公共：额度扣减、落盘、流水、错误分类；Governor 只产出“用哪个块”的路由决策与状态，不实现业务调用
```

> 进程归属（§9.A）：试戴调用在 8081；视频服务仅在 8090；文本 `ModelRouterService`/`AiAgentService` 随 saas-core、实际跨 8089/8090；Governor 实例按线挂载到对应进程，文本线为跨进程一致性重点。

### 5.2 `PrimaryStandbyGovernor`（S3 核心，三线复用；只做路由决策与状态，不实现业务 HTTP/账本）

1. **统一错误分类器 `UpstreamErrorClassifier`（S1 先于 Governor 落地）**：把 HTTP 状态码 + 响应体关键词映射为六类 `ErrorClass`（§0.5）；429 先短退避再判定；欠费关键词 `余额不足/insufficient balance/quota exceeded/额度不足` 归 `FUND_EXHAUSTED`；响应体为空/超时归 `UPSTREAM_UNAVAILABLE`。
2. 初始化：读 `{line}.standby.*`；无备块或 `enabled=false` → 恒 PRIMARY（纯主，开发默认）。
3. `route(lineId)`：返回 `{role, blockId}`；`forcePrimary=true` 仅对可用性降级强制 primary，对欠费结果不拦截调用、只阻断反复重试。
4. `onResult(lineId, blockId, success, errorClass)` 按错误类分流：
   - 主成功：`faildownCount` 清零、`fundExhaustedCount` 清零；若处于 DEGRADED 且满足回切条件 → 置 PRIMARY、记 FAILBACK 事件；
   - 主 `UPSTREAM_UNAVAILABLE`/`RATE_LIMITED`：`faildownCount++`；达阈值 → DEGRADED_STANDBY、记 DEGRADED(含 errorClass/块id/时间)；
   - 主 `AUTH_FAIL`：仅 `authFailDegrade=true` 且备块自检健康时才计入降级，否则只告警、不切；
   - 主 `CONFIG_ERROR`：只告警管理员、不计数、不切；
   - 主 `FUND_EXHAUSTED`：`fundExhaustedCount++`、**不进 faildownCount、不切备**；置“欠费告警”标记供后台展示；
   - 备成功/失败：只更新备用期成功计数（供回切判定），不改变账本归属与成本口径。
5. `probePrimary(lineId)`：默认被动（试戴/视频 `probeIntervalSeconds=0`，不发计费探测）；文本开启时用最小 `max_tokens` chat 轻探，受频率上限约束，是否计费核实后启用（§9.B-4）。
6. 回切条件：`now - degradedSince ≥ minStandbySeconds(180)` 且主连续成功 `≥ probeSuccessStreak(3)`；二者同时满足才回主，否则继续走备（防抖）；低流量无成功样本则不回切（已知取舍）。
7. 状态两层区分：**请求级当次 fallback**（本次主失败→本次用备，无需持久化）与**跨请求 DEGRADED/FAILBACK 状态**（开发期内存态；文本线跨 8089/8090，生产前按 §9.A-6/§9.B-6 定共享方案）；线程安全用单实例内锁/原子计数。

### 5.3 试戴接入（S2 显式化 + S3 主备样板）

- `TryonFailoverChain` 退化为“Governor 选出的块内执行”：primary 走 `ZhiyunTryonChain`；standby 走 `VolcArkImageClient`（CV 可选）。
- 单请求：先主后备最多一次；成功由 `TryonFacade` 扣 1 次；流水带 `role/block/code/at`。
- 错误分类按 §0.5 六类执行：仅 `UPSTREAM_UNAVAILABLE`/`RATE_LIMITED`（+可选 `AUTH_FAIL`）计入降级；`CONFIG_ERROR`/`FUND_EXHAUSTED`/`LOCAL_QUOTA_EXHAUSTED` 不降级；本地门店额度预检先于一切外部调用。

### 5.4 视频接入（S5，后置）

- `VideoConfigSource` 按 Governor 选中块返回 url/queryUrl/model/key/timeout；主块提交失败且属可降级错误类（§0.5）→ 备块提交；任务提交后轮询归属提交块，不迁移；回切主只影响后续新任务提交；欠费/配置错误不触发备提交。

### 5.5 文本接入（S4：先收敛双源，再接 Governor）

- **本地已核实的双源问题**：`ModelRouterService`（默认 `lingdie:20128`/`high-availability`，写 `lc_store_quota_model` + MODEL 流水）与 `AiAgentService`（默认 `192.168.31.228:20128`/`priority-fallback`，独立 HttpClient、**不写门店额度账**、且含 `forceSimulate`/`simulateResult` 模拟返回）是两套客户端、两个默认 URL 与组合名。
- **收敛动作**：统一为 `TextConfigSource`（主/备档案 + 组合名白名单）；`AiAgentService` 调用面（8089 `AgentController`、`AiOrderNlpService` 等）改走统一源；**删除 `forceSimulate`/`simulateResult` 模拟路径**；统一由 `ModelRouterService` 口径记账，避免漏账/双账。
- 收敛后再挂 Governor(text)：按选中档案返回 url/组合名/key/timeout；请求体 `model=组合名`；主降级→备档案；回切主→后续请求用主档案；图片理解随命中档案；无火山原生对话分支。
- 组合名全集、`reasoning_tokens` 计费差异核实后维护白名单（§9.B-5）；`priority-fallback` 是否保留为可选组合名由网关核实决定，不作为硬编码默认。

### 5.6 旧符号处置

| 现状符号 | 处置 |
|---|---|
| `tryOn()` 内 zy→Ark→CV 隐式 if 链 | Facade + Governor + 块内执行替代 |
| `checkAndSwitchAccountIfNeeded`/`switchToAvailableAccount` 运行时调用 | 取消自动；仅手动端点 |
| `tryOnArkWithRetry()` 换号重试 ≤3 | 取消；备块单次、结果交回 Governor |
| CV 余额不足自动换号重提 | 取消；CV 默认关、独立块 |
| `tryOnZyWithRetry()` | `ZhiyunTryonChain` 主块梯队 |
| `simulateTryon()`（无调用方、恒失败） | 删除 |
| `AiAgentService.forceSimulate`/`simulateResult`（模拟返回、且不记账） | 删除模拟路径；并入统一 `TextConfigSource` 与记账口径（§5.5） |
| `initActiveAccount`/`applyZyBridge`/`applyAccountConfig` | 按主/备块装配 client；块间密钥隔离、删互清 |
| 视频 `ai.video.*` 单块读取 | 主/备 `VideoConfigSource`；旧键只读兜底 |
| 文本 `ai.omniroute.*` 读取 | 主/备 `TextConfigSource`；Governor 选择；组合名白名单 |
| `saveProviders`/`providers()`/`volc-accounts.html` | 主备块分区、健康参数与状态展示、组合名下拉、跨块 key 查重 |

### 5.7 生效刷新

块配置缓存短 TTL（建议 30s）；Governor 状态独立于配置缓存（配置变更是重载块、不重置状态机，必要时可手动 `forcePrimary` 复位）。进程归属已本地核实（§9.A）：试戴对外集中 8081、视频仅 8090、文本跨 8089/8090；实施时按此决定状态可见范围，文本线生产前再评估共享状态。

---

## 6. 验证计划（实现后执行）

### 6.1 编译依赖
- `mvn -pl mod-saas-core,mod-admin,mod-ai-agent -am compile` 通过。
- Grep：业务服务不互相 import；文本无火山原生 chat 直连；试戴主 client 无 `watermark/image_weight`；Governor 不直接调用业务 HTTP。

### 6.2 主备降级与回切（核心）
1. 主连续失败达 `faildownThreshold` → 状态转 DEGRADED_STANDBY、后续走备；日志含 DEGRADED 事件。
2. 单请求内主→备最多一次，不存在主→备→主重复调用；整请求成功只扣一次（试戴）。
3. 备用期内主连续成功达 `probeSuccessStreak` 且过 `minStandbySeconds` → 自动回 PRIMARY、后续走主；日志含 FAILBACK。
4. 未达冷却期即使主偶发成功也不立即回主（防抖）；主再次失败则继续/重新计主失败。
5. `forcePrimary=true`：可用性故障时锁定主、不降级；但主 `FUND_EXHAUSTED` 时不反复打主，返回明确欠费错误。
6. `standby.enabled=false`（开发默认）或无备块：恒 PRIMARY、纯主、不进入任何降级/回切分支。
7. 主备都不可用 → 聚合错误（带各块 errorClass 摘要）；试戴不扣费、不写成功流水。
8. 欠费用例：主返回余额不足/quota exceeded → `fundExhaustedCount++`、状态不转 DEGRADED、不切备、后台标红告警、终端脱敏文案。

### 6.3 矩阵隔离与组合名
1. 主/备块 key 互不相同，且不与其他线块复用；重复 key 保存被拒。
2. 文本 model 填厂商 code 被拒；仅组合名白名单可保存；两档案可选不同组合名。
3. 视频主备 key 独立；已提交任务不因回切迁移；试戴 CV 关闭时不构造其 client。
4. 视觉块关闭时 `FaceAnalyzerService` 不携带 key、不进 Governor。

### 6.4 错误六类语义（分类器单测 + 行为用例）
1. `UPSTREAM_UNAVAILABLE`（超时/网络/5xx）：计入 `faildownCount`，达阈值降级。
2. `RATE_LIMITED`（429）：先短退避一次，仍 429 才计入降级；不得误判为欠费。
3. `AUTH_FAIL`（401/403）：`authFailDegrade=false`（默认）只告警不切；true 且备健康才条件降级。
4. `CONFIG_ERROR`（404/400/model code 非法）：不计数、不降级、直接失败并告警修配置。
5. `FUND_EXHAUSTED`（余额/quota exceeded/额度不足）：独立 `fundExhaustedCount`、不进 `faildownCount`、不跨块、不替备钱包支付；告警管理员、终端脱敏。
6. `LOCAL_QUOTA_EXHAUSTED`（门店本地次数/token 为 0）：调用前预检拦截、不发外部请求、提示门店充值。
7. 视频提交与文本调用在接入前先把笼统异常/宽泛 catch 替换为分类器输出，避免重试/降级吃错信号。

### 6.5 端到端
1. 试戴：主正常走智云；置错智云触发降级走火山、只扣 1 次；恢复主后自动回切；流水含 role/block/code。
2. 视频：主提交失败由备提交任务；主恢复后新任务回主；轮询不迁移。
3. 文本：主失败由备档案应答；轻探测/成功达标回切主；token 账正确、组合名随档案。
4. 三线账本（次数/任务/token）互不串账。

---

## 7. 回滚

- 无 DDL；代码回退即恢复；旧键兼容读取平滑过渡。
- 退回纯主：`{line}.standby.enabled=false` 或 `forcePrimary=true`；关闭备块（`enabled=false`）；试戴再把智云候选收敛到一个 verified 候选。
- 任何失败不产出模拟结果；DEGRADED/FAILBACK/每次命中块与错误类完整落日志。

## 8. 实施阶段（S1–S6；设计支持全自动，发布逐线灰度、每步可回退）

| 阶段 | 目标 | 主要产出 | 回退方式 |
|---|---|---|---|
| **S1 地基（先做，不接自动切换）** | 把“分得清、看得见、key 不串”做扎实 | 六类错误分类器；块配置模型；跨块 key 去重校验；只读状态面板（命中块/错误类计数/决策日志）；线上现值核查 SQL 执行；试戴固定 `seedream-4.5` 一个 verified 基线；**细化设计见 `docs/AI主备治理_S1地基细化设计_v1.md`** | 未引入切换逻辑，回退=不启用新键、沿用旧读取 |
| **S2 试戴显式化** | 消除旧隐式链与自动换号 | 拆 `ZhiyunImageClient`/`VolcArkImageClient`；取消 `checkAndSwitchAccountIfNeeded` 等运行时轮换；成功扣 1 次；流水记 role/block/code；后台声明 primary（手动主选）；**细化设计见 `docs/AI主备治理_S2试戴显式化细化设计_v1.md`** | 关新块、退回旧读取；旧符号保留备份文件 |
| **S3 试戴半自动主备（首个 Governor 实例）** | 验证降级+防抖回切 | `PrimaryStandbyGovernor(tryon)`；仅可用性类降级；被动回切 + 保守阈值（180s/streak3）；手动回主按钮；DEGRADED/FAILBACK 事件日志与面板；**细化设计见 `docs/AI主备治理_S3试戴Governor细化设计_v1.md`** | `tryon.standby.enabled=false` 或 `forcePrimary=true`；关 ARK/CV 备块 |
| **S4 文本（先收敛双源再接治理）** | 消除两套文本客户端与模拟/漏账 | 统一 `TextConfigSource`；删 `forceSimulate/simulateResult`；统一 token 记账；组合名白名单核实；再接 Governor(text)；条件降级/被动回切；**细化设计见 `docs/AI主备治理_S4文本收敛细化设计_v1.md`** | 文本 `standby.enabled=false`；保留旧 `ai.omniroute.*` 只读兜底 |
| **S5 视频（后置）** | 先拆 key 隔离，主备按需 | `VideoConfigSource` 主/备；提交时刻决策；在途任务不迁移；备块拿到真实 model/key 且实测后才 `enabled=true`；不发计费探测；**细化设计见 `docs/AI主备治理_S5视频后置细化设计_v1.md`** | `video.standby.enabled=false`；备块 disabled；旧 `ai.video.*` 兜底 |
| **S6 生产前补齐（转产前，非开发阻塞项）** | 一致性、可观测、对账、校准 | 跨进程共享状态；告警通道；欠费应急手动切备开关（默认关、留成本痕）；对账 block 字段评估；防抖阈值按观测校准；Governor/分类器/记账单测补齐；**细化设计见 `docs/AI主备治理_S6生产前补齐细化设计_v1.md`** | 共享方案可暂缓，开发期维持内存态 |

### 8.1 分线落地顺序与理由

1. **试戴最先**：对外调用集中在 8081（本地核实）、同步请求、账本简单（成功扣 1 次）、旧隐式链最乱，最适合作为 Governor 样板。
2. **文本居中**：先解决 `AiAgentService`/`ModelRouterService` 双源、模拟返回与漏账，再上主备；跨 8089/8090，状态一致性要求最高。
3. **视频最后**：异步任务、提交后不可迁移、不能发计费探测、当前无额度扣账；本期首要价值是把试戴/视频 key 拆开、消除一把 key 通调。

### 8.2 本期明确不做（避免过度工程与背债）

- ✗ 不引入 Redis / Resilience4j 等熔断框架（单体低并发，轻量自定义 Governor 足够）；
- ✗ 不新建 `lc_ai_model_provider`/`lc_ai_model_route` 等表（坚持零 DDL、复用 `lc_saas_config`）；
- ✗ 智云 9 个候选不一次性全点亮，实测一个 `verified=true` 点亮一个；
- ✗ 试戴/视频不发计费型主动健康探测；文本轻探测默认关、核实计费后再定；
- ✗ 欠费不自动跨钱包兜底；应急跨块仅保留默认关闭的手动开关；
- ✗ 未取得线上真实 model/key 的备块（火山视频、文本备档案、CV）一律 `enabled=false`；
- ✗ 不做火山原生通用对话客户端（文本备档案仍走 OmniRoute）。

## 9. 核查清单（9.A 本地已核实 / 9.B 外部与生产待核）

### 9.A 本地代码取证结论（已核实，无需生产库；按符号定位，行号会漂移）

1. **模块依赖链（读各应用 pom.xml）**
   - `mod-site-api`(8081) → common + saas-core，**不依赖 mod-ai-agent**；
   - `mod-admin`(8089) → common + saas-core，**不依赖 mod-ai-agent**；
   - `mod-merchant`(8090) → common + saas-core + **mod-ai-agent**。
2. **服务 bean 与对外调用进程（Grep 注入点）**
   - `HuoshanTryonService`：bean 随 saas-core 装配于三进程；对外调用仅 8081（`TryonStudioController`、`TryonDeviceApiController`）；8089/8090 无试戴 Controller；`HuoshanConfigLoader`(@PostConstruct)、`VolcAccountService` 为进程内装配/互调；
   - `VideoGenerationService`：bean 仅存在于 8090；唯一调用方 `ContentPipelineService`；Governor(video) 多进程一致性风险≈0；
   - `ModelRouterService`：调用方含 `AgentEngine`(saas-core 内)、8090 `MerchantWxAgentController`；
   - `AiAgentService`：调用方为 8089 `AgentController`、saas-core `AiOrderNlpService`；与 `ModelRouterService` 各自独立、不互相注入。
3. **账本现状**
   - 试戴：`lc_store_quota_tryon` 次数 + `lc_quota_consumption(TRYON)`，成功才扣；
   - 文本 `ModelRouterService`：`lc_store_quota_model` token + MODEL 流水；`AiAgentService` **不写门店额度账**、仅返回 `tokensUsed`；
   - 视频：仅 `ContentPipeline` 状态持久化，**无额度扣减、无 QuotaConsumption**（本期不新增扣账，见 §2.2）；
   - `volc.vision`（FaceAnalyzer）为辅助人脸分析，不混入对话 token 账。
4. **错误处理现状（S1 改造对象）**：视频提交笼统抛 `RuntimeException`、轮询 401/403 判死、429/5xx 继续等待；文本宽泛 `catch(Exception)` + 最多 5 次指数退避；**无统一错误分类器**，必须先补 §0.5 六类分类再上切换。
5. **模拟返回残留（按 §1.9 删除）**：`AiAgentService.forceSimulate/simulateResult`、`HuoshanTryonService.simulateTryon()`。
6. **多进程状态风险分级**：视频≈0（单进程）；试戴对外≈0（集中 8081，其余进程仅装配 bean）；**文本最高（跨 8089/8090）**，开发期用请求级当次 fallback + 内存态，生产前定共享方案（见 9.B 第 6 项旁的状态策略）。

### 9.B 仍需外部/生产环境核实（本地无法完成）

1. **线上 `lc_saas_config` 现值**：执行 §2.4 SQL，逐条归类主/备块；确认生产视频现值归 `zhiyun.video`；核查现有 key 是否跨块混用（视频 key 不得=试戴 key，两文本档案 key 不得相同）。
2. **欠费规则已定稿（实现按 §0.5，不再“待定”）**：`FUND_EXHAUSTED` 不跨钱包、独立 `fundExhaustedCount`、告警管理员、终端脱敏；`CONFIG_ERROR`/`LOCAL_QUOTA_EXHAUSTED` 不降级。实现时补“默认关闭的手动应急切备开关”，并记录成本归属与事后结算方式（是否允许主欠费时手动切备、切备成本计入哪个供应商）。
3. 智云 9 候选真实 `code` + 独立 key/额度、双图 `multiImage` 实测；火山 ARK 试戴 `model/key`；CV 是否启用；火山视频块、文本备档案 `model/key`（按需；未取得则保持 `enabled=false`）。
4. **文本轻探测计费**：最小 `max_tokens` chat 是否被网关计费、单次成本与频率上限；核实前 `probeIntervalSeconds=0`（纯被动）。
5. OmniRoute 组合名全集、语义、`reasoning_tokens` 计费差异；`high-availability/priority-fallback/auto` 之外是否存在合法组合名；统一 `TextConfigSource` 后白名单以网关实表为准，不硬编码。
6. **跨进程共享状态方案（生产前）**：文本线是否复用配置键存 DEGRADED 状态、还是引入外部缓存；开发期不阻塞；同步确认 8090 是否需要文本/试戴调用能力（依赖注入清单为准）。视频是否纳入门店配额扣账、以何单位（次数/秒数）与表归属，转产前决策，本期不新增 DDL。
7. 配置刷新策略：块缓存短 TTL（建议 30s）还是重启生效；旧 `ai.video.*`/`ai.omniroute.*`/`huoshan.*` 兼容读取的下线顺序；`.bak*` 备份按备份纪律另行处理，不在本次改动内删除。
8. `volc.vision` 是否需要独立审计日志；确认其不接 Governor、不出图、不占对话额度。

---

## 附录 A：符号处置对照

| 符号 | 文件 | 处置 |
|---|---|---|
| `tryOn(...)` | `HuoshanTryonService.java` | `TryonFacade` + Governor(tryon) + 块内执行 |
| `tryOnZy`/`tryOnZyWithRetry` | 同上 | `ZhiyunImageClient`/`ZhiyunTryonChain`（主块） |
| `tryOnArk`/`tryOnArkWithRetry` | 同上 | `VolcArkImageClient`（备块、取消换号重试） |
| CV 提交/轮询/余额换号 | 同上 | `VolcCvImageClient`（备内可选、默认关、取消自动换号） |
| `checkAndSwitchAccountIfNeeded`/`switchToAvailableAccount` | 同上 | 取消自动；仅手动端点 |
| `deductStoreQuota` | 同上 | 下沉公共；成功一次；remark 记 role/block/code/at |
| `applyZyBridge`/`applyAccountConfig`/`initActiveAccount` | `VolcAccountService.java` / `HuoshanConfigLoader.java` | 按主/备块装配、密钥隔离、删互清 |
| `saveProviders`/`providers()` | `AdminVolcAccountController.java` | 主备块/健康参数校验、跨块 key 查重、状态展示 |
| `defaultModels`/`switchModel`/收集逻辑 | `volc-accounts.html` | 分块表单 + 组合名下拉 + 主备状态面板；移出文本预置模型 |
| `VideoGenerationService` 配置读取 | `mod-ai-agent/.../VideoGenerationService.java` | Governor(video) + 主/备 `VideoConfigSource`；旧 `ai.video.*` 兜底；任务不迁移 |
| `ModelRouterService` 配置读取 | `mod-saas-core/.../ModelRouterService.java` | Governor(text) + 主/备 `TextConfigSource`；组合名白名单；无火山原生对话分支 |
| `AiAgentService` `priority-fallback` + `forceSimulate/simulateResult` | `mod-saas-core/.../AiAgentService.java` | S4 并入统一 `TextConfigSource`；删除模拟返回；统一 token 记账（对齐 ModelRouterService）；消除双默认 URL/组合名漂移；组合名以白名单为准 |
| `FaceAnalyzerService` | `mod-saas-core/.../FaceAnalyzerService.java` | `volc.vision.*`；视觉辅助独立、不进 Governor、不出图 |
| 新增 `PrimaryStandbyGovernor` | 新增公共组件（建议 `mod-common` 或 `mod-saas-core` 共享包） | 三线复用状态机/防抖/事件；不含业务 HTTP 与账本逻辑 |
