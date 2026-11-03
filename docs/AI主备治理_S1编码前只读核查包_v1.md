# AI 主备治理 S1 编码前只读核查包（SQL 模板 · 回填矩阵 · 准入清单）

- **版本**：v1（2026-11 初版，只读设计文档，不含任何代码、不含 DDL、不含写操作）
- **定位**：本包是《AI主备治理_S1地基细化设计_v1.md》§5 的可执行扩展，对应主稿 §9.B 第 1 项“线上现值核查”。用于 **S1 编码前**把“线上到底在用哪把 key、哪个 model、哪套账户、余额与流水是否对得上”用只读方式摸清，结论回填后再决定是否进入编码。
- **适用对象**：文本 MODEL（token）、试戴 TRYON（次）、视频 VIDEO（本期不扣账）三条线；旁线（人脸分析 Baidu/Ark vision、旧站点元计费 mock）只登记、不改造。
- **执行铁律**：本包全部为 `SELECT` / `information_schema` 探测，**禁止任何 `INSERT/UPDATE/DELETE/DDL`**；禁止把代码常量默认值当作线上现值；禁止把明文 key 写入 git 提交物。

---

## 0. 证据基线（SQL 所引用表与列均来自下列已核实 DDL / 源码）

### 0.1 已核实表与关键列

| 表名 | 用途 | 已核实关键列 | DDL 来源 |
|---|---|---|---|
| `lc_saas_config` | 统一 KV 配置（文本/视频旧键、试戴旧键、`geo.provider.*`、旁线 key） | `id, config_key, config_value, description, updated_at` | `db/schema-mysql.sql` L420 |
| `lc_volc_account` | 火山账号（ARK Bearer / CV AK-SK 二选一，`active` 唯一期望为 1） | `id, account_name, account_type, access_key, secret_key, region, ark_api_key, ark_model, vision_model, active, status, last_used_at, updated_at`；`balance/balance_updated_at` 仅实体存在、DDL 未声明，须先探测 | `db/migration_volc_account_001.sql`；实体 `mod-common/.../entity/VolcAccount.java` |
| `lc_store_quota_tryon` | 门店试戴余额（INT 次） | `store_id UNIQUE, total_recharged INT, total_consumed INT, balance INT, updated_at` | `db/schema-mysql.sql` L214 |
| `lc_store_quota_model` | 门店文本 token 余额（BIGINT） | `store_id UNIQUE, total_recharged BIGINT, total_consumed BIGINT, balance BIGINT, updated_at` | `db/schema-mysql.sql` L224 |
| `lc_quota_consumption` | 消耗流水（`store_id NOT NULL`） | `store_id, factory_id, quota_type, agent_type, tryon_count, model_tokens, source, ref_id, remark, created_at` | `db/schema-mysql.sql` L563 |
| `lc_quota_topup` | 充值入账凭证（与消耗配对） | `store_id, factory_id, quota_type, amount, channel, status, balance_after, payment_ref, created_at` | `docs/sql/20261027_quota_topup_ledger.sql` L14 |
| `lc_wholesale_quota_tryon` | 工厂试戴批发（现状只读、无业务扣减） | `factory_id UNIQUE, total_purchased, total_distributed, balance` | `db/schema-mysql.sql` L527 |
| `lc_wholesale_quota_model` | 工厂 token 批发（同上） | `factory_id UNIQUE, total_purchased, total_distributed, balance` | `db/schema-mysql.sql` L537 |
| `lc_ai_call_log` | 旧站点调用/计费日志（旁线，不属主备改造链） | `site_id, model_name, call_type, cost, status, created_at` | `db/schema-mysql.sql` L496 |

> 若 `information_schema` 探测发现线上实际列与本表不一致，以**线上真实列**为准修订 SQL，并在 §5 回填“结构差异”一行；不得凭 DDL 臆造线上列。

### 0.2 配置读取优先级（来自源码，决定 Q2/Q7 怎么判读“实际现值来源”）

`HuoshanConfigLoader.init()` + `VolcAccountService.initActiveAccount()` 的真实优先级（试戴线）：

1. **DB 激活账号 `lc_volc_account`（`active=1`）**：`ARK` → `configureArk(ark_api_key, ark_model)`；否则 `CV` → `configure(ak, sk, region)`。
2. 环境变量 `VOLC_ACCESS_KEY / VOLC_SECRET_KEY / VOLC_ARK_API_KEY`。
3. `application.yml` 的 `volcengine.access-key/secret-key/region/ark-api-key/ark-model`。
4. `lc_saas_config` 旧键 `huoshan.access_key/secret_key/ark_api_key/ark_model/ark_vision_model`。
5. **最后**：`geo.provider.active=model_seller` 时走智云桥接 `configureZy(key, model)`，**覆盖**前面的火山配置；非 `model_seller` 则清除智云、保持火山。
6. 以上全空 → 进入 `SIMULATION mode`（仅 `log.warn`，生产属风险点，见 Q7）。

文本线 `ModelRouterService`、视频线 `VideoGenerationService`：每次调用 `SaasConfigRepository.findByConfigKey(...)` 现读，**库无值时代码常量兜底**（见 §0.3），二者不存在数据库账号表。

### 0.3 代码常量默认值清单（仅兜底，禁止直接当作线上现值）

| 线 | 常量（源码位置） | 默认值 | 核查意义 |
|---|---|---|---|
| 文本 | `ModelRouterService.DEFAULT_API_URL/MODEL/TIMEOUT/API_KEY` | `http://lingdie.com:20128/v1/chat/completions` / `high-availability` / 60s / `omniroute` | 库无 `ai.omniroute.*` 时服务实际用此值，记 `DEFAULT_FALLBACK` |
| 视频 | `VideoGenerationService.DEFAULT_API_URL/MODEL/TIMEOUT` | 方舟 `…/api/v3/contents/generations/tasks` / `doubao-seedance-1-0-pro-250528` / 60s | 库无 `ai.video.*` 时的兜底；线上主块现值须以库值确认（D10/D13） |
| 试戴智云 | `HuoshanTryonService.ZY_API_URL/ZY_MODEL` | `https://aigw.telecomjs.com/v1/images/generations` / `Doubao-seedream-4.5` | `geo.provider.list` 未给 model 时的兜底 code |
| 试戴 Ark | Ark 默认 model | `doubao-seedream-3-0-t2i-250415` | 来自 `lc_volc_account.ark_model` 或代码 |
| 试戴 CV | `REQ_KEY/SERVICE/REGION` | `seededit_v3.0` / `cv` / `cn-north-1` | AK/SK 签名通道常量，非可配置 key |

---

## 1. 执行环境与前置

1. 使用**只读数据库账号**执行；生产库优先，其次测试库（两套结果分别标注，不得混用）。
2. 执行顺序：`Q0 列结构探测 → Q1 配置键盘点 → Q2 账号盘点 → Q3 期望键矩阵 → Q4 凭证重复 → Q5 余额流水勾稽 → Q6 批发池 → Q7 风险点`。
3. 每条 SQL 的原始结果只在本地/只读报表留存；**回填表（§5）只写掩码与计数，不写明文密钥**。
4. 本包不连接库、不产出数值；任何“看起来应该是 X”的结论都须由 Q 系列结果支撑，禁止臆测填充。

### Q0 表结构探测（先跑，确认列名存在性）

```sql
-- Q0-1 关键表是否存在及列清单（只读）
SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME IN ('lc_saas_config','lc_volc_account','lc_store_quota_tryon',
                     'lc_store_quota_model','lc_quota_consumption','lc_quota_topup',
                     'lc_wholesale_quota_tryon','lc_wholesale_quota_model')
ORDER BY TABLE_NAME, ORDINAL_POSITION;

-- Q0-2 lc_volc_account 是否含 balance / balance_updated_at（实体有、DDL 未声明）
SELECT COLUMN_NAME
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME='lc_volc_account'
  AND COLUMN_NAME IN ('balance','balance_updated_at');
```

---

## 2. 现状现值只读 SQL

### Q1 配置键全量盘点（`lc_saas_config`；密钥字段脱敏输出）

```sql
SELECT config_key,
       CASE
         WHEN config_key LIKE '%api_key%' OR config_key LIKE '%secret_key%'
           OR config_key LIKE '%access_key%' OR config_key LIKE '%token%'
           OR config_key LIKE '%password%' OR config_key LIKE '%mch_id%'
           OR config_key LIKE '%private_key%'
         THEN CONCAT(LEFT(IFNULL(config_value,''),3), '***len=', CHAR_LENGTH(IFNULL(config_value,'')))
         ELSE config_value
       END AS value_masked,
       CHAR_LENGTH(IFNULL(config_value,'')) AS value_len,
       updated_at
FROM lc_saas_config
WHERE config_key LIKE 'ai.%'        OR config_key LIKE 'geo.provider%'
   OR config_key LIKE 'huoshan.%'   OR config_key LIKE 'zhiyun.%'
   OR config_key LIKE 'volc.%'     OR config_key LIKE 'text.%'
   OR config_key LIKE 'video.%'    OR config_key LIKE 'baidu.%'
ORDER BY config_key;
```

判读：记录“现状旧键承载”还是“已存在目标新键”；命中 §0.3 默认域名/默认 model 字样时不代表真值，需结合 Q2/Q7 判定是否走了代码兜底。

### Q2 火山账号盘点（试戴线来源层核对）

```sql
-- Q2-1 账号清单（不输出明文 key，只报是否存在与模型）
SELECT id, account_name, account_type, active, status,
       ( ark_api_key IS NOT NULL AND TRIM(ark_api_key) <> '' ) AS has_ark_key,
       ark_model, region, last_used_at, updated_at
FROM lc_volc_account
ORDER BY active DESC, id;

-- Q2-2 激活账号唯一性：正常应为 1；>1 表示 findActiveTrue() 只取其一、存在歧义隐患
SELECT COUNT(*) AS active_account_cnt
FROM lc_volc_account WHERE active = 1;

-- Q2-3 启用但无有效凭证的账号（禁用/空 key 会造成启动后落入模拟或空通道）
SELECT id, account_name, account_type, active, status,
       ( ark_api_key IS NOT NULL AND TRIM(ark_api_key)<>'' ) AS has_ark_key,
       ( access_key IS NOT NULL AND TRIM(access_key)<>'' )   AS has_ak,
       ( secret_key IS NOT NULL AND TRIM(secret_key)<>'' )  AS has_sk
FROM lc_volc_account
WHERE active = 1 OR status = 'ACTIVE'
ORDER BY active DESC, id;

-- Q2-4 仅当 Q0-2 确认 balance 列存在时执行（否则跳过，禁止引用不存在列）
SELECT id, account_name, account_type, active, status,
       balance, balance_updated_at
FROM lc_volc_account ORDER BY active DESC, id;
```

判读：`active=1` 的 `account_type` 决定启动时进入 ARK 还是 CV；`geo.provider.active`（Q1）为 `model_seller` 时该账号最终会被智云覆盖，需把两者对照写入 §5。

### Q3 期望目标键存在性矩阵（新键盘点；不要求已存在，只标出 MISSING/EMPTY/SET）

```sql
-- MySQL 8.x；若为 5.7，把 WITH 子句改写为派生表 SELECT ... FROM (SELECT 'key' k UNION ALL ...) e
WITH expected(k) AS (
  SELECT 'zhiyun.tryon.models'
  UNION ALL SELECT 'volc.tryon.ark.enabled'
  UNION ALL SELECT 'volc.tryon.ark.api_url'
  UNION ALL SELECT 'volc.tryon.ark.model'
  UNION ALL SELECT 'volc.tryon.ark.api_key'
  UNION ALL SELECT 'volc.tryon.cv.enabled'
  UNION ALL SELECT 'zhiyun.video.enabled'
  UNION ALL SELECT 'zhiyun.video.api_url'
  UNION ALL SELECT 'zhiyun.video.query_url'
  UNION ALL SELECT 'zhiyun.video.model'
  UNION ALL SELECT 'zhiyun.video.api_key'
  UNION ALL SELECT 'volc.video.enabled'
  UNION ALL SELECT 'text.omniroute.enabled'
  UNION ALL SELECT 'text.omniroute.api_url'
  UNION ALL SELECT 'text.omniroute.model'
  UNION ALL SELECT 'text.omniroute.api_key'
  UNION ALL SELECT 'volc.text.omniroute.enabled'
  UNION ALL SELECT 'volc.vision.enabled'
  UNION ALL SELECT 'volc.vision.api_key'
  UNION ALL SELECT 'volc.vision.model'
)
SELECT e.k AS expected_key,
       CASE WHEN c.config_key IS NULL THEN 'MISSING'
            WHEN TRIM(IFNULL(c.config_value,'')) = '' THEN 'EMPTY'
            ELSE 'SET' END AS state,
       CHAR_LENGTH(IFNULL(c.config_value,'')) AS value_len,
       c.updated_at
FROM expected e
LEFT JOIN lc_saas_config c ON c.config_key = e.k
ORDER BY e.k;
```

判读：`MISSING` 是编码后才落地的目标键，**不等于故障**；`SET` 才是迁移起点；备块相关 `enabled` 为 `MISSING/EMPTY` 时保持关闭（D4/D13，禁止填占位点亮）。

### Q4 凭证重复值排查（跨块 / 跨线共用 key；只输出掩码与位置，不输出明文）

```sql
-- Q4-1 lc_saas_config 内重复凭证
SELECT CONCAT(LEFT(v,3),'***len=',CHAR_LENGTH(v)) AS value_mask,
       CHAR_LENGTH(v) AS value_len,
       COUNT(*) AS ref_cnt,
       GROUP_CONCAT(config_key ORDER BY config_key SEPARATOR ' | ') AS keys_involved
FROM (
  SELECT config_key, config_value AS v
  FROM lc_saas_config
  WHERE config_value IS NOT NULL AND TRIM(config_value) <> ''
    AND ( config_key LIKE '%.api_key' OR config_key = 'huoshan.ark_api_key'
       OR config_key LIKE '%.access_key' OR config_key LIKE '%.secret_key'
       OR config_key LIKE '%.token' OR config_key LIKE '%password%' )
) s
GROUP BY v
HAVING COUNT(*) > 1
ORDER BY ref_cnt DESC;

-- Q4-2 跨表：lc_saas_config 与 lc_volc_account.ark_api_key 是否共用同一 bearer（外层只出掩码）
SELECT value_mask, value_len, ref_cnt,
       GROUP_CONCAT(loc SEPARATOR ' | ') AS locations
FROM (
  SELECT CONCAT(LEFT(v,3),'***len=',CHAR_LENGTH(v)) AS value_mask,
         CHAR_LENGTH(v) AS value_len, v, loc
  FROM (
    SELECT config_value AS v, CONCAT('cfg:',config_key) AS loc
    FROM lc_saas_config
    WHERE config_value IS NOT NULL AND TRIM(config_value) <> ''
      AND ( config_key LIKE '%.api_key' OR config_key='huoshan.ark_api_key' )
    UNION ALL
    SELECT ark_api_key AS v, CONCAT('volc_account#',id,'.ark_api_key') AS loc
    FROM lc_volc_account
    WHERE ark_api_key IS NOT NULL AND TRIM(ark_api_key) <> ''
  ) raw
) combined
GROUP BY v
HAVING COUNT(*) > 1;
```

判读（对齐 S1 §3.2）：重复命中即标 `DUP_CREDENTIAL`，S1 只**登记不自动改写**；主备独立钱包原则下，跨块共用 bearer 须在编码前拆清（D5/D16 成本归属相关）。智云候选 JSON `zhiyun.tryon.models` 内部每模型 `apiKey` 不在本表 SQL 覆盖范围，须导出 JSON 后离线比对，结果只记“是否重复”计数，不落地明文。

### Q5 余额与流水勾稽（只读发现差异，不修复）

```sql
-- Q5-1 门店试戴余额自洽：total_recharged - total_consumed - balance 应为 0
SELECT store_id, balance, total_recharged, total_consumed,
       ( total_recharged - total_consumed - balance ) AS inconsistency_delta
FROM lc_store_quota_tryon
ORDER BY store_id;

-- Q5-2 门店文本 token 余额自洽（BIGINT）
SELECT store_id, balance, total_recharged, total_consumed,
       ( total_recharged - total_consumed - balance ) AS inconsistency_delta
FROM lc_store_quota_model
ORDER BY store_id;

-- Q5-3 消耗流水按类型/来源汇总（source 现状：STORE_TRYON / AGENT 等；旧 RECHARGE 混入需单列观察）
SELECT quota_type, source, COUNT(*) AS rows_cnt,
       SUM(tryon_count) AS sum_tryon,
       SUM(model_tokens) AS sum_tokens,
       MIN(created_at) AS first_at, MAX(created_at) AS last_at
FROM lc_quota_consumption
GROUP BY quota_type, source
ORDER BY quota_type, source;

-- Q5-4 TRYON 流水次数与门店累计消耗比对（只读差异，供 D2 决策：扣减 0 行是否仍出图）
SELECT s.store_id, s.total_consumed AS book_consumed,
       IFNULL(SUM(c.tryon_count),0) AS ledger_tryon_sum,
       ( s.total_consumed - IFNULL(SUM(c.tryon_count),0) ) AS gap
FROM lc_store_quota_tryon s
LEFT JOIN lc_quota_consumption c
  ON c.store_id = s.store_id AND c.quota_type='TRYON'
GROUP BY s.store_id, s.total_consumed
ORDER BY gap DESC;

-- Q5-5 充值凭证台账与门店累计入账比对（EFFECTIVE 减 REVOKED）
SELECT t.store_id, t.quota_type,
       SUM(CASE WHEN t.status='EFFECTIVE' THEN t.amount ELSE 0 END) AS topup_eff,
       SUM(CASE WHEN t.status='REVOKED'  THEN t.amount ELSE 0 END) AS topup_revoked,
       COUNT(*) AS row_cnt
FROM lc_quota_topup t
WHERE t.store_id IS NOT NULL
GROUP BY t.store_id, t.quota_type
ORDER BY t.store_id, t.quota_type;
```

判读口径：
- `Q5-1/Q5-2` 的 `inconsistency_delta` 非 0 → 记账漂移，登记差异门店与方向，**本期只读不改账**；修复方案另立变更单。
- `Q5-4 gap ≠ 0` 直接关联 **D2**：现状“扣减返回 0 行仅告警、不阻断出图”会造成账面与流水/出图次数不一致，须在 D2 拍板后再改语义。
- `Q5-3 source` 出现 `RECHARGE` 等历史混写 → 只作历史背景，不作为本期改造数据修复依据。
- 视频线在任何消耗表中**不应出现 VIDEO 类型流水**；若出现须核对是否为历史误写（D10 边界证据）。

### Q6 工厂批发池现状（只读；验证“只读账面、无业务扣减”）

```sql
SELECT factory_id, total_purchased, total_distributed, balance,
       ( total_purchased - total_distributed - balance ) AS delta
FROM lc_wholesale_quota_tryon;

SELECT factory_id, total_purchased, total_distributed, balance,
       ( total_purchased - total_distributed - balance ) AS delta
FROM lc_wholesale_quota_model;
```

判读：现状业务代码无批发扣减路径；本 SQL 仅核账面恒等式是否平；两级库存闭环（门店消耗回扣工厂）**不在本期范围**，差异只登记、不设计补偿逻辑。

### Q7 未配置 / 模拟兜底 / 旧 mock 风险点

```sql
-- Q7-1 试戴路由开关现值
SELECT config_key, config_value FROM lc_saas_config WHERE config_key='geo.provider.active';

-- Q7-2 激活账号数（结合 Q2-2）；=0 且无 env/yml/DB key 时生产可能进入 SIMULATION
SELECT COUNT(*) AS active_account_cnt FROM lc_volc_account WHERE active=1;

-- Q7-3 文本/视频关键旧键是否存在且非空（空=走代码默认兜底）
SELECT config_key,
       CASE WHEN TRIM(IFNULL(config_value,''))='' THEN 'EMPTY' ELSE 'SET' END AS state
FROM lc_saas_config
WHERE config_key IN ('ai.omniroute.api_url','ai.omniroute.model','ai.omniroute.api_key',
                     'ai.video.api_url','ai.video.query_url','ai.video.model','ai.video.api_key')
ORDER BY config_key;

-- Q7-4 旧站点元计费日志规模（旁线盘点，判断是否存在两套记账并存，不纳入主备改造）
SELECT call_type, status, COUNT(*) AS rows_cnt, MIN(created_at) AS first_at, MAX(created_at) AS last_at
FROM lc_ai_call_log GROUP BY call_type, status ORDER BY rows_cnt DESC;
```

判读：
- `Q7-3` 为 `EMPTY`/缺行但服务仍在出文本/视频 → 实际走 §0.3 代码默认值，记 `DEFAULT_FALLBACK`，编码前必须确认真实目标主块值（D7/D13）。
- `geo.provider.active` 取值与 Q2 账号类型共同决定试戴实际通道；两者冲突（账号 ARK 存在但开关 `model_seller`）时以源码“智云最后覆盖”为准记录。
- `Q7-4` 仅用于判断旧 mock 影响面；去留属独立决策，不在 S1 编码范围。

---

## 3. 归类码（回填时统一使用，禁止自创口语描述）

| 归类码 | 含义 | 后续处置倾向 |
|---|---|---|
| `PRIMARY` | 该线主块现值明确、来源唯一、可被主块逻辑键承接 | S1/S2/S4/S5 迁移目标 |
| `STANDBY` | 备块存在且已实测真值（本期多数应为空） | 满足实测门禁方可 `enabled=true`（D13） |
| `LEGACY_CARRIER` | 线上现值挂在旧键（`ai.omniroute.*`、`ai.video.*`、`huoshan.*`） | S1 只读承接、S 阶段显式化，不立即删旧键 |
| `ORPHAN` | 键存在但当前代码无消费方 | 登记用途，编码前确认是否旁线/死键 |
| `MISSING` | 目标键不存在（编码后才落地） | 正常，不阻塞；备块 MISSING 保持关闭 |
| `EMPTY_SETTING` | 键存在但值为空 | 视为未配置，按兜底/告警处理，禁止当已配置 |
| `DUP_CREDENTIAL` | 同一凭证被多个块/表共用 | 编码前拆清，登记豁免须说明理由（D5） |
| `DEFAULT_FALLBACK` | 库/账号/env/yml 均空、实际用代码常量兜底 | 编码前补齐真值或明确接受，不得裸跑默认值上生产 |
| `SIMULATION_RISK` | 凭证全空、服务处于/可能进入模拟模式 | 转产门禁拦截项（S6 §10.1） |

---

## 4. 判读规则汇总（对齐 S1 §5.3 并扩展）

1. **先定来源层再定值**：试戴必须区分 `DB账号 / env / yml / DB旧键 / 智云桥接`；文本、视频必须区分 `DB旧键 / 代码默认兜底`。同一结果值要写明是哪一层生效。
2. **备块零真值不开灯**：视频备 `volc.video.*`、文本备 `volc.text.omniroute.*`、Ark/CV 备通道无实测值 → `enabled=false`，禁止占位 key 点亮（D4/D13）。
3. **重复凭证先治理再建主备**：`DUP_CREDENTIAL` 未消除前，主备“独立钱包、不替付”原则无法在配置层落地（D5/D16）。
4. **文本 model 区分组合名与厂商 code**：现值若是厂商 code 而非 OmniRoute 组合名 → 记入 S4 收敛项（D7），S1 不改调用。
5. **视频本期不扣账**：Q5 结果中视频无消耗流水属预期；扣账单位/表归属由 D10 另行拍板，SQL 不为视频臆造扣减口径。
6. **余额差异只登记不修数**：Q5 差异与 D2/D6 关联，决策未拍板前不写任何订正账务 SQL。
7. **`MISSING` ≠ 缺失故障**：目标新键不存在是迁移前常态，回填时不得标红为“错误”。
8. **SQL 结论不替代外部实测**：模型 code 真实可用性、双图参考支持度、组合名全集、网关探测计费，均属 §7 外部项。

---

## 5. 现值回填矩阵（执行 Q 系列后逐行填写；只写掩码/计数/归类码）

| 逻辑块 | 生效来源层 | 命中键 / 账号定位 | 值摘要（长度/掩码，不写明文） | 归类码 | 证据 SQL | 关联决策点 | 只读登记的处置建议 | 执行人/日期 |
|---|---|---|---|---|---|---|---|---|
| 试戴主梯队（智云） |  | `zhiyun.tryon.models` / `geo.provider.*` |  |  | Q1/Q2/Q4 | D3/D4 |  |  |
| 试戴备 ARK |  | `volc.tryon.ark.*` / `lc_volc_account.ARK` |  |  | Q2/Q3/Q4 | D4/D5 |  |  |
| 试戴备 CV |  | `volc.tryon.cv.*` / `lc_volc_account.CV` |  |  | Q2/Q3 | D4 |  |  |
| 视频主 |  | `zhiyun.video.*` / 旧 `ai.video.*` |  |  | Q1/Q3/Q7 | D10/D11/D13 |  |  |
| 视频备 |  | `volc.video.*` |  |  | Q3/Q7 | D13 | 无真值保持关闭 |  |
| 文本主档案 |  | `text.omniroute.*` / 旧 `ai.omniroute.*` |  |  | Q1/Q3/Q7 | D7/D8 |  |  |
| 文本备档案 |  | `volc.text.omniroute.*` |  |  | Q3 | D7 | 无真值保持关闭 |  |
| 视觉辅助（旁线） |  | `volc.vision.*` / Baidu 键 |  |  | Q1/Q2 | —（不改造） | 仅登记 |  |
| 门店试戴余额 |  | `lc_store_quota_tryon` | 门店数 / 差异门店数 |  | Q5-1/Q5-4 | D2 |  |  |
| 门店文本余额 |  | `lc_store_quota_model` | 门店数 / 差异门店数 |  | Q5-2 | D6 |  |  |
| 充值台账勾稽 |  | `lc_quota_topup` | EFFECTIVE/REVOKED 汇总 |  | Q5-5 | D2/D6 |  |  |
| 工厂批发池 |  | `lc_wholesale_quota_*` | 恒等式是否平 |  | Q6 | （不在本期） | 只读存档 |  |

**结构差异与异常备注（Q0/Q7 追加行）**：
- `lc_volc_account` 实际列 vs 预期：________
- `SIMULATION_RISK / DEFAULT_FALLBACK` 命中项：________
- 旧 `lc_ai_call_log` 旁线规模结论：________

---

## 6. 编码准入 Go / No-Go 检查单（S1 开工前逐项打勾；任一 No-Go 不进入对应编码）

| # | 准入项 | 通过标准 | 结果(Go/No-Go) | 证据 |
|---|---|---|---|---|
| G1 | 三线现值来源层唯一可解释 | 每块能回答“值来自 DB账号/env/yml/DB键/默认兜底 哪一层” |  | Q1/Q2/Q7 |
| G2 | 重复凭证清单闭环 | `DUP_CREDENTIAL` 全部拆分或书面豁免（D5） |  | Q4-1/Q4-2 |
| G3 | 备块默认关闭 | 所有备块无实测真值时 `enabled` 保持 false，无占位 key |  | Q3 |
| G4 | 文本主 model 口径明确 | 确认现值是组合名还是厂商 code（D7） |  | Q1/Q7-3 |
| G5 | 视频主块与扣账边界明确 | 现值归属确认；本期不扣账获书面确认（D10） |  | Q1/Q3/Q5 |
| G6 | 记账差异已登记并挂接决策 | Q5 差异行已填矩阵，D2/D6 口径待拍板、不改账 |  | Q5 |
| G7 | 无生产模拟/裸默认风险 | 不存在 `SIMULATION_RISK`、关键主块无 `DEFAULT_FALLBACK` |  | Q7 |
| G8 | 外部实测项未被 SQL 越权替代 | §7 未决项单列，不用库查询结果冒充实测结论 |  | §7 |
| G9 | 提交物脱敏 | 回填报告与 git 内容无明文 key/AK/SK/bearer |  | §8 |

> S1 内部子顺序（沿用 S1 附检查单）：①错误分类器 + 单测 → ②块配置模型与去重校验 → ③事件埋点与只读视图 → ④基线收敛与本核查包落地；每步可独立编译回退。G1–G3、G7 不满足时，不得开始“主/备配置落地”相关编码；G4/G5/G6 对应决策点未拍板时，相关通道保持现状只读运行。

---

## 7. SQL 无法覆盖、须外部实测确认的事项（禁止用查询结果代替）

1. **智云候选模型真实 model code 与能力**：展示名（如 Wan2.6-Image、Qwen 系列）≠ API code；是否支持双图参考（人像+镜架）须逐模型实测，产出真实 code、入参字段、返回形态、是否 401/404/429。
2. **每模型专属 key**：候选 JSON 内 `apiKey` 与块级 key 的关系、余额/配额归属，须平台侧核对（对应 S1 §2.4 JSON schema）。
3. **OmniRoute 组合名全集与白名单**：文本可用组合名（如 `high-availability` 实际路由哪些底层模型）以网关侧配置/文档为准（D7）。
4. **视频提交/查询端点真实行为**：智云网关 GET 查询同前缀 401 的坑（#170）须用真实 taskId 复核 `query_url` 配置方式；备块 `volc.video` 须先实测成功才可点亮（D13）。
5. **供应商实时余额/欠费语义**：账号余额字符串格式、“余额不足/欠费”关键词与 HTTP 状态映射，须以真实响应样本喂给错误分类器（S1 §1.3），SQL 无法取得。
6. **成本/计费探测**：各通道单次调用计费口径（试戴次、token、视频任务/时长/分辨率），须供应商账单核对；视频扣账单位（D10）据此决策。

---

## 8. 禁止动作红线（编码前、编码中、回填写入物全程适用）

1. 禁止执行任何写操作：`INSERT/UPDATE/DELETE/REPLACE/DDL/GRANT`，禁止 `TRUNCATE`；只读账号若收到写权限提示应拒绝使用。
2. 禁止回填/提交明文 `api_key / ark_api_key / access_key / secret_key / token / mch_id / private_key`；报告内只写 `***len=N` 与所属键名。
3. 禁止把 §0.3 代码常量默认值抄录为“线上现值”；默认值仅作兜底对照。
4. 禁止为点亮备块而填入占位/测试 key；禁止开启未实测备通道（D4/D13）。
5. 禁止在 D2/D6/D10 未拍板前改动扣费、退款、流水写入逻辑；禁止用“批量订正 SQL”抹平 Q5 差异。
6. 禁止把本包结论外推为 S3 Governor、跨进程状态（D14）或阈值生产校准（D17）结论；那些属 S6/后续阶段。
7. 禁止改动 `application.yml` / 环境变量作为“核查”动作；配置变更须走独立变更单与发布流程。

---

## 9. 与既有文档关系

- 上位：主稿《AI试戴视频文本分线配置与去兜底隔离方案_v1.md》§2.4、§9.B；细化稿 S1 §5（SQL 雏形）、§2.2（逻辑键清单）、§3（去重判定）、附录编码前检查单。
- 配套决策：D2（试戴扣 0 语义）、D4（手动回主/备块点亮）、D5（独立钱包不跨替付）、D6（无 storeId 调用归属）、D7（文本组合名白名单）、D10（视频本期不扣边界）、D11（视频参数化）、D13（视频备块实测前置）。
- 边界：本包不含 S3 状态机、S6 观测告警/对账定时任务、蓝图 C（PG / Ed25519 周期票 / 双账本）任何内容，两套方案互不混用。
