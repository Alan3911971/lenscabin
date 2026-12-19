# AI 主备治理 · P1.1 D2-A 扣账语义落地记录 v1

> 日期：2026-11-03　｜　阶段：P1 后端编码第一小步（本地，未 commit / 未 push / 未部署）
> 决策依据：**D2 = A（用户拍板 2026-11-03）**，见 `AI主备治理_决策点拍板清单_D2-D17_v1.md` §2 D2 与 §6 记录表。
> 纪律：零 DDL、零配置新增、零生产写操作、零密钥值落档；离线编译与本地单测验证。

## 1. 本次只做什么 / 不做什么

### 1.1 已落地（P1.1）
- 把试戴“成功后扣门店次数”的判定改为**以原子扣减影响行数为准**：扣 0 行即视为额度不足，不交付成功图、不写成功流水。
- 对外统一返回失败与引导充值文案，终端调用方据此走失败分支（不写试戴记录、不计数）。

### 1.2 本轮明确不做（属 P1.2 / P2 / P3，避免在未决策略上落码）
- 不做智云候选梯队与根源选择、不做主备 Governor / 自动回切（依赖 D3/D4/D5 拍板）。
- 不拆 provider client、不做三区后台与组合名选择控件（P2）。
- 不点亮任何未实测候选模型（P3）。
- 不删除 `simulateTryon`（当前已是无调用死代码，留待后续统一清理，避免本轮混入无关变更）。

## 2. 改动文件

| 文件 | 改动性质 | 说明 |
|---|---|---|
| `mod-saas-core/src/main/java/com/lenscabin/saas/service/HuoshanTryonService.java` | 方法重构 + 四处调用点拦截 | `deductStoreQuota():void` → `chargeTryonQuota(storeId):boolean`；CV×2、ZY、Ark 四处成功点据返回值拦截 |
| `_backups/backup-20261103/HuoshanTryonService.java.bak` | 回退备份（gitignore，不入库） | 改动前原件 45043B；回退即以此文件覆盖主文件 |
| `mod-saas-core/src/test/java/com/lenscabin/saas/service/HuoshanTryonServiceQuotaTest.java` | 新增（test scope，不进生产 jar） | D2-A 扣账判定 3 例纯 Mockito 单测；复用既有 `spring-boot-starter-test` 内置 mockito-core 5.7.0，未新增 pom 依赖 |

- **未新增**：生产类、生产 Bean、表 / 新列、`lc_saas_config` 键、生产依赖、配置文件；仅新增 1 个 test scope 测试类（见上表，不进生产 jar）。
- **签名兼容**：公开构造器 `HuoshanTryonService(StoreQuotaTryonRepository, QuotaConsumptionRepository)`、公开 `tryOn(...)` 两个重载签名、内部结果类 `HuoshanResult` 均未改，既有测试与两个生产调用方无需调整。

## 3. 行为契约（D2-A）

| 场景 | 旧行为（B，先出图放行） | 现行为（A） |
|---|---|---|
| `storeId == null`（无门店不限制） | 不扣账、正常返回 | 维持放行，`chargeTryonQuota` 返回 true，不拦截 |
| 原子扣减 `deductBalanceAtomic` 影响 1 行（余额充足） | 写一条 TRYON 流水，返回成功图 | 同：写一条 `QuotaConsumption(TRYON/STORE_TRYON,tryonCount=1)`，返回成功图 |
| 原子扣减影响 **0 行**（余额不足 / 无额度行） | 仅 `log.error`，**仍返回成功图**（缺口） | **返回 `HuoshanResult(false,…,"门店试戴额度不足，请联系商家充值")`；不返回成功图；不写 TRYON 成功流水；记 ERROR 日志（storeId/扣前余额）** |
| 上游 HTTP 非 200 / 无图片 / 异常 | 返回失败（未改动） | 维持原失败路径，本次不改动上游错误分桶（P1.2） |

> 实现底座：`StoreQuotaTryonRepository.deductBalanceAtomic(storeId,1)` 的 JPQL 已带 `COALESCE(balance,0)>=:amt` 门槛，影响 0 行 = 扣减失败；本次把“返回行数判定”真正接到四个成功出口。

## 4. 四处拦截点（通道 × 位置）

| # | 通道 | 方法 | 拦截逻辑 |
|---|---|---|---|
| 1 | CV（火山签名异步）主路径 | `tryOn` 主流程轮询成功后 | `result.isSuccess() && storeId!=null && !chargeTryonQuota(storeId)` → 返回失败充值提示 |
| 2 | CV 余额不足切号重试成功后 | `tryOn` 切号分支 | 同上 |
| 3 | ZY 智云同步（OpenAI Images 兼容） | `tryOnZy` | 扣 false → 返回失败充值提示（rid 仍回填，便于排查） |
| 4 | Ark Bearer 同步 | `tryOnArk` | 同 ZY |

## 5. 验证结果（本地、离线、不连生产）

| 验证项 | 命令 / 方式 | 结果 |
|---|---|---|
| 主代码编译 | `JAVA_HOME=D:\devtools\jdk`；`mvn -o -f pom.xml -pl mod-saas-core -am compile` | **BUILD SUCCESS**（mod-common + mod-saas-core；91 源文件；22.3s；仅两条与本次无关的既有 deprecation/unchecked 提示） |
| 既有单测 `HuoshanTryonServiceTest` | `mvn -o -pl mod-saas-core -am test -Dtest=HuoshanTryonServiceTest -Dsurefire.failIfNoSpecifiedTests=false` | **Tests run: 10, Failures: 0, Errors: 0, Skipped: 0**；BUILD SUCCESS |
| D2-A 扣账判定单测 `HuoshanTryonServiceQuotaTest`（新增） | 同上追加 `-Dtest=HuoshanTryonServiceQuotaTest`；纯 Mockito、不发网、不触库 | **Tests run: 3, Failures: 0, Errors: 0, Skipped: 0**；覆盖：扣1行→true+写流水、扣0行→false+`save` 未调用、storeId=null→放行 |
| P1.2-S-a 错误分类器单测 `TryonErrorClassifierTest`（新增，未接生产调用） | `-Dtest=TryonErrorClassifierTest`；纯静态规则、不发网、不触库 | **Tests run: 12, Failures: 0, Errors: 0, Skipped: 0**；覆盖白名单 429/5xx/404/401/超时可降级、欠费恒不可降级、欠费文案优先于 429 |
| 三类合计回归 | `mvn -o -pl mod-saas-core -am test -Dtest=TryonErrorClassifierTest,HuoshanTryonServiceQuotaTest,HuoshanTryonServiceTest -Dsurefire.failIfNoSpecifiedTests=false` | **Tests run: 25, Failures: 0, Errors: 0, Skipped: 0；BUILD SUCCESS**（92 源文件编译；警告仅既有 deprecation/unchecked，与本次无关）；Grep 确认分类器生产 main 零引用，仅测试调用，零运行行为变更 |
| 视图层三份静态脚本 | `_tools/_verify_saas_config_*.py` 复跑 | 18 PASS / COVERAGE OK(51键唯一归属) / 24 PASS，FAIL=0（展示层未受影响） |

- 说明：`compile` 不装配 Spring 上下文、不连库；HTTP 成功路径不发真实请求（走服务内判定 / 未配置失败路径）。D2-A 扣账判定已由 `HuoshanTryonServiceQuotaTest` 以 Mockito 覆盖；“上游已出图后扣 0 拦截不返回图”的端到端集成验证留待 P1.2 client 解耦后补充。

## 6. 缺口与后续（如实披露）

1. **Mockito 扣账判定用例（已补齐）**：新增 `HuoshanTryonServiceQuotaTest` 3 例（扣1行成功写流水 / 扣0行 false 且不写流水 / storeId=null 放行）；纯 Mockito、离线、复用既有测试依赖，未新增 pom 依赖。尚缺“上游已出图后扣 0 拦截不返回图”的端到端集成用例，待 P1.2 client 解耦后补。
2. **孤儿临时图**：ZY/Ark 在扣账前已 `downloadAndSaveImage` 落盘；扣 0 失败时该本地文件不向用户返回，但本轮未做删除清理，统一留 S6 对账与临时文件清理策略处理。
3. **错误六类分桶 / 选路档案 / Governor 自动回切**：错误分桶 S-a（纯静态 `TryonErrorClassifier` + 12 例单测）已落地且**未接生产调用、零行为变更**；选路档案、Governor 自动回切（S-b 观测接线 / S-c 最小降级）仍未编码，前置 D3（onceFallback）、D4（回切方式）、D10（视频是否扣账）未定稿；D5 按“欠费不跨块、不替付、提示充值”登记为关闭跨块降级。未决策略语义上不落码。
4. **`simulateTryon` 死代码**：无任何调用方，后续随去回落改造一并删除，本轮不单独删。
5. **提交与部署**：本次改动与文档均未 commit、未 push、未重启、未部署；提交需按 §7 授权与指定文件清单精确执行。

## 7. 回退方式

- 主代码回退：用 `_backups/backup-20261103/HuoshanTryonService.java.bak` 覆盖同名主文件，重新 `compile` 即可恢复旧行为；本次未改其他文件，无连带回退项。

## 8. 边界声明

- 不含任何明文密钥；未读取 / 回写 `lc_saas_config` 密钥值；未执行 SQL、未连 MySQL / H2 之外的任何库；未触发上游真实推理调用。
- 代码默认值（如 `zyModel`、`arkModel`）保持现状，未据此推断线上真值；真实 model code 与候选有效性仍属 P3 外部实测。

## 9. P1.2 施工前置：现状代码锚点与决策门（只读核查，本轮不改运行行为）

### 9.1 已定口径（实现约束）
- **D2-A**：扣 0 行不出图、不写流水（已落地，见 §3–§5）。
- **D5（按用户“余额不足不跨块、不替付、提示充值”口径先登记，待回填决策清单）**：欠费禁止跨供应商 / 跨钱包主备降级；可降级白名单仅限 **超时 / 5xx / 429 / 404 / 401**；“余额不足/欠费”必须与“限流/服务端错误/未授权”分流，禁止混判。

### 9.2 现状代码锚点（行号为参考值，以符号 Grep 定位为准）

| 主题 | 位置（符号） | 现状 | 与目标口径差距 |
|---|---|---|---|
| 余额/限流文案识别 | `isBalanceInsufficientError`（约 L218） | 命中“余额不足/insufficient balance/quota exceeded/额度不足/no enough balance”，**另含 `"429"`、`"rate limit"`** | 429/限流被误判为余额不足；应拆为两类，待 D3/D5 定调后修正，本轮未改 |
| 同供应商账号池换号（非跨块主备） | CV 提交失败分支（约 L401）、`tryOnArkWithRetry`（约 L462） | `switchToAvailableAccount()` 在火山 AK 池内换号重试 | 属同供应商账号容错，**不等于被禁止的跨块替付**；是否保留单独评估，本轮不删 |
| 智云余额提示（不切火山） | `tryOnZyWithRetry`（约 L486） | 余额不足时不换号，输出“AI试戴余额不足（智云）请联系管理员充值” | 方向接近 D5；缺状态码与门店本地额度区分 |
| HTTP 非 200 返回 | ZY（约 L545）、Ark（约 L643）、CV `signedRequest`（约 L855/859） | ZY/Ark 返回失败 `HuoshanResult`；CV 抛 `RuntimeException` 由主 catch 兜底 | 无统一状态码六类分类 |
| 异常兜底文案 | ZY catch（约 L572）、Ark catch（约 L670）、主 `tryOn` catch（约 L445） | 一律“试戴服务异常，请稍后重试” | 未区分超时 / 5xx / 401，无法支撑差异化降级 |
| 错误文案抽取 | `extractErrorMessage`（约 L862） | 仅取 message / ResponseMetadata.Error / error.message | 不含状态码语义，需上层补分类 |

### 9.3 决策门（未通过不写行为层代码）
- **D3 onceFallback**：决定一次调用内是否只降级一次；未定前不改 L401 / L462 / L486 重试分支。
- **D4 回切方式**：决定是否建主备状态与自动回切；未定前不建主备状态机、不发主动探测。
- **D10 视频扣账**：未定前视频线零改动、零扣费、不扩表列。
- **配置层（P2）**：`SaasConfigController.save` 只更新既有键、不新增行；主备块 / 候选梯队 / 组合名选择需先补后端配置读写，后台手填无法直接生效。

### 9.4 推荐安全切片（前一片离线验证通过再进下一片）
1. **S-a 错误分类器纯函数【已落地】**：`TryonErrorClassifier`（枚举 `TIMEOUT / UPSTREAM_5XX / RATE_LIMIT_429 / NOT_FOUND_404 / AUTH_401 / QUOTA_EXHAUSTED / OTHER`）+ `TryonErrorClassifierTest` 12 例；**未接生产调用（Grep 确认 main 零引用）、零运行行为**；规则上 429≠余额不足，欠费恒 `isDegradable=false`；三类合计 25 tests 全绿。
2. **S-b 只观测不切换**：分类结果仅写入日志 / 结果元数据，不改重试与换号走向，先积累真实状态码分布。
3. **S-c 拍板后接最小降级**：待 D3/D4 定稿；`QUOTA_EXHAUSTED` 永远排除在可降级集合外（D5 硬约束）。

### 9.5 本期禁止项（不做）
- 不跨供应商 / 跨钱包替付欠费请求；不主动探测主通道；不擅自删除既有同供应商账号池换号；不扩表列、不写视频扣费；不把 429 / 限流与余额不足混判（差异点留 S-a 修正）。
