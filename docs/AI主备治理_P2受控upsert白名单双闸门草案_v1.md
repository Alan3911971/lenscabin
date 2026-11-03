# AI 主备治理 · P2 受控 upsert 白名单与写入双闸门设计（v1 · 设计稿 + P2.1 骨架已本地落地）

> 状态：**P2.1 骨架已本地入库 `048c410`（双闸门 + 初始白名单仅 B1 文本主块四键，5 例纯 JUnit5 离线单测绿、BUILD SUCCESS）；§8 其余键范围 / 模板结构化块 / 读取接线仍待拍板，未实现、未 push、未部署**。本文规定“配置怎么安全落库”，不改调用链选路、不填密钥值、零 DDL。
> 已实现边界：`ConfigUpsertPolicy`（纯静态、无 Spring 注解）+ `SaasConfigController.save` 三分支（G1 更新 / G2 白名单新建 / 未登记拒绝并 warn，warn 仅记 key 不记 value）；**未改** list 分组、模板片段、secret 关键词集合、三条线读取；B2–B6 与自动 failback / 欠费替付 / 视频扣费红线键一律未登记。
> 配套关系：本文是《后端改造落地清单 P1-P3》§3.2（命名空间占位）与 §4.2（P2 行）的工程放行规则细化；B2–B6 命名仍为草案，最终以拍板键名为准。

---

## 1. 目标与边界

1. 让 admin「系统配置」页在**受控白名单内**支持“首次创建配置行（upsert insert）”，解决现状 `SaasConfigController.save` 对不存在键静默跳过、新块无法落库的问题（P-6 / §4.2）。
2. **不放开任意键写入**：仅“新建不存在的行”受白名单约束；更新既有行维持现状，避免误伤其它模块已写的键。
3. 本期不改动 ModelRouter / Video / Tryon 的读取与选路行为；新键在对应决策落地前不被调用链读取，做到“可存不读、零行为影响”。
4. 红线：零 DDL（沿用 `lc_saas_config.config_value TEXT` 存 JSON/标量）；不预填、不记录、不外发任何密钥明文；不引入自动 failback / 跨钱包替付开关。

## 2. 现状写入面取证（决定为什么必须双闸门）

### 2.1 admin 保存接口（本期改造对象）
- `mod-admin/.../SaasConfigController.java`
  - `save(@RequestParam Map params)`（L83–99）：只处理 `config_` 前缀参数；`findByConfigKey(key).orElse(null)`，**仅 `config != null` 才 setValue/setUpdatedAt/save；不存在键无 else 分支，静默跳过、不 insert**。
  - `list`（L48–81）：`findAll()`，空库才 `initDefaultConfig()`；分组按前缀 `quota./huoshan./volcengine./payment./mail./aliyun./ai.`；`isSecret` 命中 `SECRET_KEYWORDS={secret_key,api_key,password,private_key,token,mch_id}`，对命中键把展示值 `mask()`、原值缓存进 `rawValues` 供 hidden 回写。
  - `initDefaultConfig`（L101–130）：仅初始化 18 个默认键，**不含 `ai.omniroute.*`、`ai.video.*`、主备块 / 候选梯队 / 备块键**；且只在整表为空时执行，库非空不会补键。

### 2.2 同一张表 `lc_saas_config` 的其它写入方（本期不改、必须被“更新闸门”兼容）
| 写入方 | 模块 | 键域（取证） | 写入形态 |
|---|---|---|---|
| `MerchantSystemController` | mod-merchant L283 | 通用系统设置 | `findByConfigKey().orElse(new SaasConfig())` 自建行（已有 upsert 先例） |
| `MerchantAiConfigController` | mod-merchant | `ai.brand.*`、`ai.text.model`、`ai.video.model`、`ai.model.temperature/maxToken`、`ai.video.timeout`、`ai.api_key`、`ai.enabled.products`、`ai.model.savedAt` | `setCfg` upsert |
| `AdminVolcAccountController` | mod-admin | `geo.provider.*`（含 `geo.provider.active`，JSON 存候选模型/激活位） | L382 `orElseGet` 自建行（已有 upsert 先例） |
| `AgentTaskScheduler` | mod-merchant | `ai.schedule.enabled/max_concurrent/daily_limit/window_minutes` | 读为主 |

> 结论：`/admin/saas/config/save` **不是唯一写入者**。因此不能做“全局精确白名单、不在名单一律拒绝”，否则会把其它模块已写入、admin 页需要展示回显的既有键更新也拦截掉。必须分“更新 / 新建”两个闸门。

### 2.3 视图层契约（新键要有字段才会提交）
- `templates/admin/saas-config.html`：三业务卡 + 内容生成卡 + 兜底分组；每个可见行都由 `fragments/config-row :: cfgRow(entry)` 渲染，**`entry` 只来自 DB 既有行；“待补键”区块是静态说明、无 input、不提交**（L46–50、L72–77、L93–98）。
- `fragments/config-row.html`：
  - 普通行：`<input type=text name="config_<key>" value=...>`；
  - secret 行：可见 password 框**无 name 不提交**，提交靠 hidden `.secret-raw name="config_<key>" value=rawValues[<key>]`；
  - 片段 `isSecret` 关键词 = `secret_key/api_key/password/private_key/token/mch_key`。
- **配套小修（§6.4）**：片段认 `mch_key`、后端认 `mch_id`，集合不一致；`payment.wechat.mch_id` 后端会脱敏但模板按普通行渲染，存在掩码值回写隐患，需统一两侧关键词并集。

### 2.4 三条主线的服务读取现状（读取侧本期不动）
| 主线 | 服务 | 已读键（常量取证） | 现状回落 |
|---|---|---|---|
| 文本 | `ModelRouterService` | `ai.omniroute.api_url/model/api_key/timeout`（L55–58） | `getConfigValue` 空/异常静默回落代码默认（URL / `high-availability` / key=`omniroute` / 60s）；`model` 自由文本、无组合名白名单 |
| 视频 | `VideoGenerationService` | `ai.video.api_url/query_url/model/api_key/timeout`（L53–57） | 空 key 抛“未配置”；零扣账；duration/ratio 硬编码在 `ContentPipelineService` 调用侧 |
| 试戴 | `HuoshanTryonService` / `HuoshanConfigLoader` | `huoshan.access_key/secret_key/ark_api_key/ark_model/ark_vision_model`、`baidu.api_key/secret_key`；智云端点/模型为类内常量、无后台键 | D2-A 扣账已落地；智云通道无独立键位 |

---

## 3. 核心设计：写入双闸门（G1 更新 / G2 新建白名单）

### 3.1 闸门语义（伪代码，仅设计、不落码）

```text
save(params):
  acceptedUpdate = 0; acceptedInsert = 0; rejectedNewKeys = []
  for entry in params:
    if not entry.key.startsWith("config_"): continue
    key = entry.key.substring(7); value = entry.value
    existing = repo.findByConfigKey(key).orElse(null)
    if existing != null:
        # G1 更新闸门：维持现状行为，不做白名单拦截（保护 §4 全部既有键）
        existing.setConfigValue(value); existing.setUpdatedAt(now); repo.save(existing)
        acceptedUpdate++
    else if isAllowedNewKey(key) == true:
        # G2 新建闸门：仅精确命中白名单才 insert；写入白名单登记的 description；value 为空也允许建空行
        cfg = new SaasConfig(); cfg.setConfigKey(key); cfg.setConfigValue(value)
        cfg.setDescription(NEW_KEY_META.get(key).description); cfg.setUpdatedAt(now)
        repo.save(cfg); acceptedInsert++
    else:
        # 不在新建白名单的陌生键：不 insert、不抛错、不影响其它键保存；记 warn 便于排查
        rejectedNewKeys.add(key); log.warn("config.upsert.rejected (not in new-key allowlist) key={}", key)
  redirect with flash: "配置已保存"  # 文案可附加“N 个未登记新键被忽略，详见服务日志”（§8 确认后定）
```

### 3.2 设计要点
1. **G1 不设前缀/精确白名单拦截**：只要库里已有该行就允许更新，覆盖 §4 全部既有键（含其它模块写的 `ai.brand.*`、`geo.provider.*` 等），保证现状后台保存零回归。
2. **G2 用“精确键集合”而非前缀通配**：禁止 `startsWith("ai.")` 整段放行，防止任意 `ai.*` 新键被创建；新增一个键就要在 `NEW_KEY_ALLOWLIST` 显式登记。
3. **元数据登记**：`NEW_KEY_META: Map<key,{description,secret,line}>` 供 insert 时补 `description`、供 `list` 分组与脱敏判定复用；secret 标志与 §6.4 统一后的关键词保持一致。
4. **被拒键静默不落库但显式记日志**：不抛 500、不中断其它合法键保存；日志只打 key，不打 value（避免密钥进日志）。
5. **空值策略**：secret 新键允许建空行（占位待填）；普通标量空值按表单原值落库；不把代码默认值写进库（默认值仍由服务层保留，避免把环境默认固化成配置）。
6. **不新增 `com.lenscabin.saas.ai.*` 组件**：本期仅在 `SaasConfigController` 内加常量与私有判定方法，服务读取层零改动（对应 §10.2-5 的低授权门槛路径）。

---

## 4. G1 现状键保护清单（更新闸门必须覆盖；更新不拦截、不要求进新建白名单）

> “来源”列给出取证出处；状态列为“服务已读 / 他模块已写 / initDefault 预置”。本表用于回归核对：改造后这些键在 admin 保存时必须仍可更新。

### 4.1 额度 / 火山 / 旧旁线（initDefault 或服务读取）
| 键 | 来源 | secret | 状态 |
|---|---|---|---|
| `quota.tryon.price` / `quota.model.price` | initDefault L103–104；`SaasQuotaController`/`MerchantQuotaController` 读 | 否 | 预置+读 |
| `quota.device.recharge.enabled` | `TryonDeviceApiController` L396 | 否 | 读 |
| `huoshan.access_key` / `huoshan.secret_key` | initDefault；`HuoshanConfigLoader` L107–111 | 是 | 预置+读 |
| `huoshan.ark_api_key` | initDefault；`HuoshanConfigLoader` L124 | 是 | 预置+读 |
| `huoshan.ark_model` / `huoshan.ark_vision_model` | initDefault(ark_model)；Loader L131/L137 | 否 | 读 |
| `huoshan.ark_endpoint` | initDefault L109；**全仓无读取方（死键，P-10，不接入）** | 否 | 预置但死键 |
| `baidu.api_key` / `baidu.secret_key` | `HuoshanConfigLoader` L145–151 | 是 | 读（无预置行） |

### 4.2 文本 / 视频 / 调度 / 品牌（服务已读或他模块 upsert）
| 键（前缀归并） | 来源 | secret | 状态 |
|---|---|---|---|
| `ai.omniroute.api_url/model/api_key/timeout` | `ModelRouterService` L55–58 | api_key 是 | 服务已读、无预置行、靠代码默认回落 |
| `ai.video.api_url/query_url/model/api_key/timeout` | `VideoGenerationService` L53–57 | api_key 是 | 服务已读、无预置行 |
| `ai.api_url` / `ai.api_key` / `ai.model` | `AiAgentService` L143/159/172（旧旁线 D9） | api_key 是 | 旧旁线去留待定 |
| `ai.brand.name/industry/positioning/audience/description/site/savedAt` | `MerchantAiConfigController` L136–142 | 否 | 他模块 upsert |
| `ai.text.model`、`ai.model.temperature/maxToken/timeout/savedAt`、`ai.video.model`、`ai.enabled.products` | `MerchantAiConfigController` L159–199 | 否 | 他模块写/读 |
| `ai.schedule.enabled/max_concurrent/daily_limit/window_minutes` | `AgentTaskScheduler` L61–128 | 否 | 读 |
| `geo.provider.*`（含 `geo.provider.active`，JSON） | `AdminVolcAccountController` L40/L42/L373–382 | 视内层 key | 他模块 upsert（激活/候选，非本治理直接块） |

### 4.3 既有分组（非 AI 主线，G1 原样保留）
`payment.wechat.mch_id/api_key`、`payment.alipay.app_id/private_key`、`mail.smtp.host/port/username/password`、`aliyun.access_key/secret_key`，以及微信/扫码/功能开关等业务既有键——**统一原则：凡库中已存在行，G1 一律可更新，不在本期白名单改造范围内收紧**。

---

## 5. G2 拟新建键分级表（精确键；“建议”为草案，§8 拍板后定放行与否）

> 类型：标量 / secret / JSON / 开关。“本期建议”：放行新建（可存，未必被读）/ 仅占位不建 / 禁止新建。

| 分级 | 键（草案名） | 类型 | secret | 本期建议 | 依赖决策 / 读取方 | 说明 |
|---|---|---|---|---|---|---|
| **B1 文本主块** | `ai.omniroute.api_url` | 标量 | 否 | **建议放行新建** | 无；`ModelRouterService` 已读 | 让主块在 admin 可见可填；存而不改变默认回落逻辑 |
| B1 | `ai.omniroute.model` | 标量 | 否 | **建议放行新建（存储）**，枚举强校验后置 | **D7**；`getModel()` | 先允许落值；组合名下拉/拒绝厂商 code 的校验等 D7 全集实测后再加 |
| B1 | `ai.omniroute.api_key` | secret | 是 | **建议放行新建（空占位）** | 无 | 值由用户本人填；脱敏 + hidden raw 回写 |
| B1 | `ai.omniroute.timeout` | 标量(int) | 否 | **建议放行新建** | 无 | 解析失败仍回落默认，与服务现状一致 |
| **B2 智云试戴梯队** | `tryon.candidates.json` | JSON(数组) | 否 | **建议先登记、默认空 `[]`，S2 结构定稿再接** | S2 / D5；试戴链未接读 | 形如 `[{order,provider,code,keyRef,enabled,verified}]`；`verified=false` 不得启用 |
| B3 | `tryon.zy.api_url` / `tryon.zy.model` | 标量 | 否 | **暂缓（P3 实测后）** | P3 外部实测；当前服务内常量 | 展示名≠真实 code，须实测后定键值 |
| B3 | `tryon.zy.api_key` | secret | 是 | **暂缓** | P3 | 独立钱包语义，待实测 |
| **B4 火山文本独立块** | `volc.text.omniroute.api_url/model/api_key/timeout` | 标量/secret | api_key 是 | **本期仅占位、不新建** | **D7、D9**；S4 | 主备分离第二块，本期不接调用；避免提前落地未拍板块 |
| **B5 视频参数化** | `ai.video.duration` / `ai.video.ratio` | 标量 | 否 | **可选放行（只存不读）** | **D11**；`ContentPipelineService` 调用侧 | 服务层 `submitGeneration` 已收参，缺调用方传参；读取接线等 D11 |
| **B6 视频备块** | `video.standby.enabled`（及备块凭证键） | 开关/secret | 视键 | **本期禁止新建** | **D13 默认关**、D10 | 纯主运行；门禁通过前不提供落库位 |

### 5.1 本期明确禁止进入 G2 的键（红线，不登记、不提供字段）
| 禁止键（语义） | 理由（对接决策） |
|---|---|
| `failback.auto.enabled` / 自动回主触发位 | **D4**：手动回主为主、不发计费探测、不伪造主成功数 |
| `balance.failover.enabled` / 欠费应急跨块切换 | **D5/D16**：欠费禁止跨钱包、禁止替付，提示充值 |
| `video.billing.enabled` / 视频扣费单位 | **D10** 未定；本期视频零扣账、不扩表 |
| 任意未登记的 `ai.*`、`huoshan.*`、`tryon.*` 新前缀 | 防止 G2 被宽松前缀绕过；新增一律走 §8 拍板后显式登记 |

---

## 6. 配套改造与分期（确认后实施；本期先不写码）

### 6.1 后端（`SaasConfigController`，低侵入）
1. 新增 `NEW_KEY_ALLOWLIST: Set<String>`（精确键，取值以 §5 拍板结果为准）与 `NEW_KEY_META: Map<String,String[]>`（description/secret/line）。
2. `save` 增加 G2 insert 分支与 `isAllowedNewKey(key)` 私有方法；被拒键 `log.warn`（仅 key）。
3. `list` 分组可选扩展：B1 主块自然落入“文本对话卡”；新增键分组归属在模板落地时同步，本期不改分组判定以免视图失配。
4. `isSecret` 关键词统一为并集（§6.4），`rawValues` 覆盖新增 secret 键。

### 6.2 模板 / 片段（决策与后端就绪后再改）
1. 仅对 G2 放行且需要录入的键，把“待补键静态占位”替换为 `cfgRow(entry)` 或组合名 `select`；未放行键继续保持纯说明占位。
2. `ai.omniroute.model` 的组合名下拉**依赖 D7 白名单全集实测**，未实测前保持文本输入并标注“仅保存、强校验未启用”。
3. 字段 `name="config_<key>"` 契约、secret hidden raw 回写机制保持不变。

### 6.3 服务读取（本期不动，逐决策接线）
- B1 键服务已读，无读取改造；B2/B3/B5 在建档后默认不被调用链读取，待 S2/S5 对应决策落地再接入；接入前不产生任何调用行为变化。

### 6.4 secret 判定一致性小修（独立小项，可先行）
- 后端 `SECRET_KEYWORDS` 与片段 `isSecret` 统一为并集：`{secret_key, api_key, password, private_key, token, mch_id, mch_key}`；
- 修正 `payment.wechat.mch_id` 在前端按明文行渲染、后端已脱敏导致的回写错位；确保 secret 行统一走 hidden raw 原值回写，禁止用 `******xxxx` 掩码串覆盖库内真值。

### 6.5 离线单测用例（控制器层 mock `SaasConfigRepository`，无需 Spring 上下文/数据库）
1. 既有键 → G1 更新 value 与 `updatedAt`，不产生 insert；
2. B1 白名单内不存在键 → G2 insert，description 取自 META；
3. §5.1 红线键 / 未登记陌生键 → 不 insert、不抛异常、计数进入 rejected；
4. secret 新键进入 `list` 时被 mask、且 `rawValues` 保留原值；
5. 空 secret 占位键可建空行且不写入任何代码默认值；
6. 回归：§4 既有键在改造后 `save` 行为与现状一致（快照式断言更新不报错、不新增行）。

---

## 7. 验证与回滚

### 7.1 验证层级（前层不过不进下一层）
1. 离线编译：`mvn -o -pl mod-admin,mod-saas-core -am compile`；
2. 离线单测：§6.5 用例全绿（沿用 `-Dsurefire.failIfNoSpecifiedTests=false`、`-am`）；
3. 本地只读渲染：不连 prod、不连 `lenscabin_com` MySQL，不以 admin 身份点保存；
4. 生产动作（线上保存/切换/重启/部署/写库）一律用户本人执行或另行授权。

### 7.2 回滚
- 无 DDL、无表结构变更，回滚不涉及 schema；
- G2 白名单为控制器内常量，回滚 = 移除 insert 分支 / 清空 allowlist，即退回“仅更新既有键”现状；
- 误建的占位行可按键精确删除（仅在用户授权下操作）；代码默认值未固化入库，删除占位行不影响服务旧行为。

---

## 8. 待用户确认项（拍板后才进入 §6 编码；建议值供参考）

1. **B1 文本主块四键**是否允许 admin 受控新建（建议：允许；model 的组合名强校验随 D7 后置）。
2. **B2 `tryon.candidates.json`** 命名与“空数组占位、verified=false 不可启用”是否采纳；B3 智云试戴三键是否推迟到 P3 实测（建议：推迟）。
3. **B4 火山文本独立块**本期是否维持“仅占位不新建”（建议：是，待 D7/D9）。
4. **B5 `ai.video.duration/ratio`** 是否本期“只存不读”建档（建议：待 D11 明确后再定；保守可不建）。
5. **B6 视频备块键**是否确认本期禁止新建（建议：禁止，随 D13）。
6. §5.1 三条红线键（自动 failback / 欠费替付 / 视频扣费开关）确认不提供落库位（建议：确认禁止）。
7. §6.4 secret 关键词统一小修是否随本期一并做（建议：做，独立低风险项）。
8. 本期是否接受“只改 `SaasConfigController`、不新增 `com.lenscabin.saas.ai.*` 组件”的低侵入路径（建议：接受）；若要拆 `TextOmniRouteClient` 等组件，单列授权。
9. 任意新增键的最终命名若与本草案不同，以拍板名为准并回填 §5 表。

---

## 9. 与既有产物关系
- 《后端改造落地清单 P1-P3》§3.2 命名空间草案 → 本文提供“放行规则 + 现状保护清单 + 分级表”；
- §4.2 P2“控制器受控 upsert / 后台结构化块 / 火山三线独立块” → 本文给出控制器侧最小实现边界，模板与 client 拆分另分期；
- §6 门禁矩阵：B1 不依赖未决决策可先行；B2/B3/B4/B5/B6 分别受 S2、P3、D7/D9、D11、D13 门禁约束；
- 现状基线 / 事实卡提供读取侧机制细节，本文不重复源码行号级描述，取证出处见 §2/§4 引用。
