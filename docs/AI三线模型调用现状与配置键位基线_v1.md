# AI 三线模型调用现状与配置键位基线（只读核实版 v1）

- 生成日期：2026-11-03　性质：**只读事实基线**，未改任何 Java/模板/配置/SQL，未连生产库，未读取密钥明文。
- 口径：行号锚点以当前工作区代码为准；“默认值”是代码硬编码兜底，**不等于线上当前生效真值**；线上明文/现值需只读 SQL 或后台掩码页核对（见 §7）。
- 范围：AI 试戴、文本对话（OmniRoute）、视频生成三条线 × 智云 / 火山；不含支付、邮件、阿里云、额度定价等无关配置。
- 配套：机制细节（重试 / usage 扣减 / 视频轮询）见《AI现状源码补核事实卡_文本重试_用量估算_视频轮询_v1.md》；主备阈值与分期见 S1–S6 与《决策点拍板清单 D2–D17》；后台展示层五卡重排见《AI展示层分块_系统配置视图改动说明_v1.md》。

---

## 1. 一句话总览（现状，非目标态）

| 业务线 | 运行服务（模块） | 运行时读取配置入口 | 代码默认模型（非线上真值） | 供应商主备 / 梯队 | 记账 |
|---|---|---|---|---|---|
| AI 试戴 | `HuoshanTryonService`（mod-saas-core） | 本类**无 configRepo**；通道由 `VolcAccountService` / `HuoshanConfigLoader` 注入 | 智云 `Doubao-seedream-4.5`（硬编码）；火山 ARK `doubao-seedream-3-0-t2i-250415`（硬编码，可被账号覆盖） | **智云/火山运行态二选一互斥**；火山内部有账号池余额换号；无供应商健康主备、无梯队、无自动回切 | 成功才扣 `lc_store_quota_tryon` 1 次（扣 0 行语义 D2 待定） |
| 文本对话 | `ModelRouterService`（mod-saas-core，主对话计费链） | `ai.omniroute.api_url/model/api_key/timeout`（`findByConfigKey`，缺失回落硬编码） | `high-availability`；URL `lingdie.com:20128/...`；key `omniroute` | 单一 OmniRoute，**无第二供应商块、无主备、无组合名下拉** | 预扣 token、成功多退少补，写 `lc_quota_consumption(MODEL)` |
| 视频生成 | `VideoGenerationService`（mod-ai-agent，由 mod-merchant/8090 装配，mod-admin/8089 不持有 bean） | `ai.video.api_url/query_url/model/api_key/timeout` | `doubao-seedance-1-0-pro-250528`；URL 火山 ark contents/tasks | **单供应商、无第二块、无主备**；`api_key` 为空直接抛错 | **零扣费、无额度仓库、不写流水**（D10 待定） |
| 文本旁线（非主链） | `AiAgentService` + `mod-merchant/MerchantAiConfigController` | 旧 `ai.api_url` / `ai.api_key` | — | 与主线并行、语义重叠，S4 收敛对象 | 不计入主对话 token 计费主链 |

> 关键纠正：`/admin/volc-accounts` 页面“当前使用 / 切换供应商”写的是 `geo.provider.*`（二选一 + 智云密钥 JSON），与用户要的“主备并存、主正常自动回切、独立钱包”不是一回事，勿混配。

---

## 2. AI 试戴线（重点：智云可选厂商模型 + 梯队；火山独立）

### 2.1 运行时通道优先级（`HuoshanTryonService.tryOn`，L361–376 附近）

1. **智云 ZY 通道**：`zyApiKey` 非空即优先（L362）；OpenAI Images 兼容 `POST {ZY_API_URL}`，Bearer 鉴权（L534–536），请求体 `model=zyModel`（L519）。欠费 / 429 / quota exceeded **不跨切火山**、提示充值（`isBalanceInsufficientError` 判定；`retry<1`）。
2. **火山 ARK Bearer 同步通道**：`arkApiKey` 非空（L374）；`POST {ARK_API_URL}` Bearer（L629–631）；同供应商账号池余额 <5.0 元阈值、≤`MAX_SWITCH_RETRIES=3` 次切换 `lc_volc_account`（这是**同供应商换号**，不是供应商主备）。
3. **火山 CV 签名异步通道**：`accessKey+secretKey` 齐备；`visual.volcengineapi.com`，Action `CVSync2AsyncSubmitTask` → `pollResult` 2s×30 轮询。

成功才 `deductStoreQuota(storeId,1)` 并写 `QuotaConsumption(TRYON, source=STORE_TRYON)`；扣减 0 行仅 log.error、不阻断成功图（**D2 待拍板**）。

### 2.2 各通道 key / model / URL 来源（现状真相，行级锚点）

| 通道 | 字段 | 来源与优先级 | 能否在“系统配置 `/admin/saas/config`”直接设置并生效 | 锚点 |
|---|---|---|---|---|
| 智云 ZY URL | `ZY_API_URL` | **硬编码常量** `https://aigw.telecomjs.com/v1/images/generations` | 否，不可配 | HuoshanTryonService L49 |
| 智云 ZY model | `zyModel` | 默认硬编码 `Doubao-seedream-4.5`；注入值来自桥接 JSON | 否，无独立模型键、无选择 UI | L50/L68/L243/L519 |
| 智云 ZY key+model | `configureZy(key, model)` | **唯一来源**：`geo.provider.active=="model_seller"` 且 `geo.provider.list`(JSON) 中 `key=model_seller` 的 `models[]` 里，**首个 `code` 含 `seedream` 且 apiKey 非空** 的项（取 code→model、apiKey→key） | 否；密钥藏在 `/admin/volc-accounts` 的 JSON 里，且硬过滤 seedream、只取 1 个 | VolcAccountService L238–279（L240/L242/L255–258/L267）；configureZy L240–250 |
| 火山 ARK key/model | `configureArk(arkKey, model)` | 主：`lc_volc_account` 激活账号 `arkApiKey/arkModel`；次：env `VOLC_ARK_API_KEY` → yml `volcengine.ark-api-key/ark-model` → DB `huoshan.ark_api_key` / `huoshan.ark_model` | `huoshan.ark_api_key/ark_model` 可在系统配置页保存，但**仅当 DB 无激活账号时才生效**（会被账号池覆盖） | VolcAccountService L215；HuoshanConfigLoader L75/L119–133/L159 |
| 火山 CV ak/sk/region | `configure(ak,sk,region)` | 主：激活账号；次：env `VOLC_ACCESS_KEY/SECRET_KEY` → yml `volcengine.*` → DB `huoshan.access_key/secret_key` | `huoshan.access_key/secret_key` 可保存，同样受账号池优先覆盖 | HuoshanConfigLoader L91–116/L165–167；VolcAccountService L225 |
| （死项）`huoshan.ark_endpoint` | — | 仅 `initDefaultConfig` 预置，**全仓无任何读取方**；ARK URL 实为类内常量 | 页面可见但不影响运行 | SaasConfigController L109；全仓 grep 仅此 1 处命中 |

> 注：类内 `arkModel` 字段默认 `doubao-seedream-3-0-t2i-250415`（L64）；`initDefaultConfig` 预置 DB 键 `huoshan.ark_model=doubao-seedream-4-0-250828`（L108）。两者都只是兜底默认、不是线上真值，且运行时被激活账号优先覆盖。

### 2.3 二选一互斥，而非主备（`initActiveAccount` L297–317）

- `geo.provider.active=model_seller` → 仅 `applyZyBridge()`，火山账号不应用、直接 return（L301–305）。
- 否则应用火山激活账号（L308–311），再调 `applyZyBridge()` 把智云清空（L315–316）。
- 结论：**运行态只挂一个供应商；没有“主活备、主恢复自动回切”，没有独立钱包隔离的主备块**。

### 2.4 现状 × 试戴侧硬诉求差距

| 用户诉求（原话要点） | 现状 | 缺口 / 落点 |
|---|---|---|
| 试戴默认先落智云 | 是否走智云由 `geo.provider.active` 决定，且与火山互斥；无独立“试戴主供应商”开关 | 需独立主供应商位 + 主备结构（S2/S3） |
| 根源选择、可梯队：第 1 调谁，异常/余额不够自动切第二个；智云内跨家升降级可以 | 智云只取首个 seedream、无候选列表、无失败降级、无健康回切 | 候选梯队 + Governor（S2 §6 / S3）；跨家限定智云内 |
| 指定智云平台内具体厂商图像模型（展示名 ≠ 真实 code） | 硬过滤 seedream、model 仅 1 个、URL 不可配；真实 code / 双图参考支持度未实测 | 候选模型清单 + 实测白名单（P3）；外部实测待 §7 |
| 火山 AI 试戴独立设置 | 与账号池/env/yml/DB 多级混合，边界不清 | 火山试戴独立块（S2/S3、P2 拆 client） |
| 欠费不跨主备、不替付、提示充值 | 智云欠费确实不跨切火山（方向符合）；但缺统一“只对超时/5xx/429/404/401 降级、欠费不跨块”的错误分桶（S3 六类分类） | 错误分桶 + 钱包隔离（S3/D16） |

---

## 3. 文本对话线（主链 ModelRouterService；旧 ai.api_* 为旁线）

### 3.1 主线四键（`ModelRouterService` L55–58 / L526–538 / L546–556）

| 配置键 | 代码默认（非真值） | 读取与缺失行为 |
|---|---|---|
| `ai.omniroute.api_url` | `http://lingdie.com:20128/v1/chat/completions` | `getConfigValue` 找不到/为空 → 回落默认；try/catch 吞异常（L546–556） |
| `ai.omniroute.model` | `high-availability` | 同上；**自由文本，无组合名下拉、无白名单校验** |
| `ai.omniroute.api_key` | `omniroute` | 同上 |
| `ai.omniroute.timeout` | 60 秒 | 解析失败回落 60（L538–542） |

- 纯文本通道最多 5 次重试、退避 2/4/8/16s；多模态 `callOmniRouteApiWithImages` 单次无重试（机制见事实卡）。
- 记账：预扣 `deductBalanceAtomic(storeId, maxTokens)`，影响 0 行抛 `QuotaInsufficientException`；成功按 usage（prompt+completion+reasoning tokens）diff 多退少补。
- **现状没有任何“火山独立文本 OmniRoute 块”（无 `volc.text.omniroute.*` 等键）**；也无主备切换与回切。

### 3.2 旧旁线 `ai.api_url` / `ai.api_key`（须与主线区分）

- 读取方：`AiAgentService`（`ai.api_key` L143、`ai.api_url` L172）；`mod-merchant/MerchantAiConfigController` 展示 `apiUrl`(L113)、读取 `ai.api_key`(L106)、写入 `ai.api_key`(L166)。
- `SaasConfigController.initDefaultConfig` 预置旧两键默认 `http://127.0.0.1:53682/...`（L120–121）。
- 结论：旧两键服务于旧 Agent / 商家展示旁线，**不是主对话 `ModelRouterService` 的配置**；S4 的收敛对象，避免后台两套文本键长期并存误解。

### 3.3 文本侧差距

| 诉求 | 现状 | 落点 |
|---|---|---|
| 选谁为主按谁执行、主检测正常后自动回切主 | 单通道、无主备 Governor、无回切 | S3/S4 |
| 火山块单独设置文本对话 OmniRoute（手动独立块） | 无火山文本键；与智云聚合共用单一 omniroute | S4 拆独立 client + 后台块（P2） |
| 配置 OmniRoute 时可选择“组合名” | model 为自由文本、无选择器/白名单 | 组合名白名单 + 选择控件（D7；全集需网关实测） |
| 代码隔离、不模糊兜底 | 缺失即静默回落硬编码默认（含默认 key `omniroute`） | S4 去隐式回落、显式配置缺失即明确报错（D3 倾向） |

---

## 4. 视频生成线（`VideoGenerationService`）

### 4.1 读取键与默认（L48–57 / L90–131 / L136）

| 配置键 | 代码默认（非真值） | 备注 |
|---|---|---|
| `ai.video.api_url` | `https://ark.cn-beijing.volces.com/api/v3/contents/generations/tasks` | 提交端点 |
| `ai.video.query_url` | 由 `api_url` 经 `translateToQueryUrl` 推导；可被显式 `ai.video.query_url` 覆盖（L101–115） | 轮询端点；智云网关只放行 POST 生成、GET 查询前缀易 401（坑#170 相关） |
| `ai.video.model` | `doubao-seedance-1-0-pro-250528` | 自由文本 |
| `ai.video.api_key` | 空；为空时 L170 直接抛“视频生成未配置：请配置 ai.video.api_key” | 不静默兜底 |
| `ai.video.timeout` | 60 秒 | |

- 轮询：429 / ≥500 续等；401/403 判失败；网络异常 catch 置 queued；**不切供应商、不跨块重试**（L245–331 机制见事实卡）。
- `duration` / `ratio` 由唯一调用点 `ContentPipelineService.triggerVideoGeneration` 硬编码（10s、`9:16`），后台无参（D11 待定）。
- 无额度仓库、零扣费、不写 `lc_quota_consumption`（D10 待定）；产物落 `/merchant/ai-files/videos/{storeId}/{yyyyMMdd}/`，过小回退远端签名 URL。
- 无智云视频块、无第二供应商、无主备。

### 4.2 视频侧差距：三线分开设置要求中，视频目前只有单一 `ai.video.*`，既不区分智云/火山，也无独立主备；是否扣账、单位、表归属与参数化均为待拍板项（D10/D11）。

---

## 5. 系统配置页“键位可保存性”清单（结合保存逻辑 `save` L83–99）

> 保存逻辑：仅对 `config_` 前缀参数，`findByConfigKey(key)` **命中已存在行**才 `setValue + save`（L89–93）；**键不存在则静默跳过、不新增行**。因此“页面加了字段”不等于“能存进去”。

### 5.1 A 类：键已存在、`save` 可更新，但要再分“是否被运行服务读取”

| 键 | 被谁真读 | 分类 |
|---|---|---|
| `huoshan.access_key` / `huoshan.secret_key` | HuoshanConfigLoader（账号池缺失时） | 试戴·火山 CV（弱兜底） |
| `huoshan.ark_api_key` / `huoshan.ark_model` | HuoshanConfigLoader（账号池缺失时） | 试戴·火山 ARK（弱兜底） |
| `huoshan.ark_endpoint` | **无读取方** | 死项，建议后续清理或接入，勿据此判断端点 |
| `ai.omniroute.api_url/model/api_key/timeout` | ModelRouterService | 文本主线·真读 |
| `ai.video.api_url/query_url/model/api_key/timeout` | VideoGenerationService | 视频主线·真读 |
| `ai.api_url` / `ai.api_key` | AiAgentService、MerchantAiConfigController（旁线） | 文本旁线，非主链 |
| `geo.provider.active` / `geo.provider.list` | VolcAccountService 桥接；由 `/admin/volc-accounts` 维护 | **试戴二选一开关 + 智云密钥 JSON**，非 `/admin/saas/config` 常规表单；语义与推理主备勿混 |
| `ai.brand.*`、`ai.enabled.products`、`ai.schedule.*` | 内容营销 / 调度服务（与本次供应商主备无关） | AI 内容调度卡，不在三线选路范围 |
| `quota.*` / `payment.*` / `mail.*` / `aliyun.*` | 额度定价、支付、邮件、语音 | 与模型供应商调用无关 |

### 5.2 B 类：目标态需要、但当前“保存会静默跳过 + 服务也未读”——禁止靠后台手填指望生效

下列为设计稿层面的目标键族（**具体键名以 S2/S3/S4/S5 定稿为准，本文不敲定**）；现状既无 DB 行、控制器不新增、服务不读取：

- 试戴：试戴主供应商位、智云候选梯队列表（按序 code + 各自 key）、火山试戴独立 client 配置、主备健康/回切参数、错误降级开关。
- 文本：火山独立 OmniRoute 块（url/model/api_key/timeout）、主供应商选择、组合名选择白名单、文本主备 Governor 参数。
- 视频：火山/智云视频独立块、视频主备、时长/比例可配参数。

> 落地前置（缺一不可）：① 控制器支持“新增不存在的键”或改用结构化配置；② 服务真正读取新键；③ 若用结构化表/JSON，先有数据结构与迁移；④ 外部实测真实 model code / 组合名全集。属后端 P1→P2→P3，不是展示层或后台手填可达成。

---

## 6. 现状 × 用户核心要求对照（总表）

| # | 用户要求（原话归纳） | 现状是否满足 | 主要缺口 | 设计落点 |
|---|---|---|---|---|
| 1 | 试戴 provider 默认先落智云 | 部分 / 否 | 二选一开关语义、非独立试戴主位 | S2 |
| 2 | 根源选择、梯队调用：第 1 调谁、异常/余额不足切第二、可回切 | 否 | 无候选序列、无健康 Governor、无自动回切 | S2 §6 / S3 |
| 3 | 智云内跨家升降级（梯队限定智云内） | 否 | 单 seedream、无多模型序列 | S2/S3 |
| 4 | 火山 AI 试戴 / 视频 / 文本分开独立设置 | 否 | 文本/视频混于 `ai.*` 单块，无火山独立块；试戴混合账号池 | S4/S5/P2 拆 client |
| 5 | 选谁为主就按谁执行；检测主正常后自动切回主；主备独立钱包 | 否 | 无主备并存、无回切、钱包未按供应商隔离 | S3/S6、D16 |
| 6 | 仅超时/5xx/429/404/401 降级；欠费/不足额不跨块、提示充值 | 部分 | 缺统一错误分桶；当前智云欠费不跨切符合方向 | S3 六类错误分类 |
| 7 | 配置 OmniRoute 时可选组合名 | 否 | model 自由文本、无选择器/白名单 | D7 / S4 |
| 8 | 代码隔离、语义明确、不搞模糊兜底（一是一、二是二） | 部分 | 多处缺失静默回落硬编码默认；桥接复用 `geo.*` 语义混淆；死键 `ark_endpoint` | S1 地基 / S4 去回落 / P2 隔离 |

---

## 7. 必须外部实测 / 只读查库才能确定（不得臆断）

1. 线上 `lc_saas_config` 各 AI 键**当前明文/现值**；尤其 `ai.omniroute.model` 当前到底是组合名还是厂商 code；`huoshan.ark_endpoint` 行是否真实存在。
2. 智云平台候选厂商图像模型的**真实 API model code**、是否支持双图参考、是否需每模型专属 key（展示名不能直接当 code；Wan2.6-Image / Qwen 系列等需实测）。
3. OmniRoute **组合名白名单全集**（含计费/限流规则），需网关侧提供。
4. `lc_volc_account.balance` 等实体有而 DDL 未声明的列，先 `information_schema` 探测；余额币种（¥ 口径）与扣费来源（预付费/后付费）。
5. 火山视频 / 文本端点真实 model code 与鉴权方式；`ai.video.query_url` 在各网关的可达性（GET 查询 401 风险）。
6. 未连库、无数值回填：本文只给代码侧事实，不替代生产只读 SQL（核查包模板见《S1 编码前只读现值核查包》）。

## 8. 与其他产物的边界

- 本文 = “配置调用现状 + 键位可保存性 + 差距定位”的决策基线，不包含实现代码、不包含阈值推导、不包含重试/轮询机制细节。
- 机制细节 → 事实卡；主备治理规则与阈值 → S1–S6；待拍板默认值 → D2–D17 清单；后台展示层重排与静态校验结果 → 展示层说明 v1（§10 启动侦察、§11 三类校验 18 / 51 键 / 24 项全 PASS）。
