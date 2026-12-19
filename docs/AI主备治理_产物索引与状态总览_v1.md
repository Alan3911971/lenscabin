# AI 主备治理 · 产物索引与状态总览 v1（只读收口）

- 生成日期：2026-11-03　性质：**只读索引与状态台账**，不引入新设计、不改代码、不写库、不连生产。
- 阶段定位：用户已选定「先只做后台展示层分块；后端选路 / 计费 / 降级后移」。当前处于 **P0 展示层本地完成静态校验**；生产 `saas.lenscabin.com` 仍为旧版、未部署；本地默认 profile 为 H2 内存库、不连 prod MySQL。
- 阅读顺序建议：§1 三线真相速查 → §3 产物台账 → §5 路线与卡点 → §7 授权后动作。机制细节见事实卡，设计规则见 S1–S6，行级键位见基线 v1。

---

## 1. 三线配置真相速查（代码事实；默认值≠线上真值）

| 维度 | 文本对话 MODEL | AI 试戴 TRYON | 视频 VIDEO |
|---|---|---|---|
| 运行服务（模块） | `ModelRouterService`（mod-saas-core，主计费链） | `HuoshanTryonService`（mod-saas-core） | `VideoGenerationService`（mod-ai-agent，仅 8090 装配） |
| 运行读取键 | `ai.omniroute.api_url/model/api_key/timeout` | 无 configRepo；由 `VolcAccountService`/`HuoshanConfigLoader` 注入内存字段 | `ai.video.api_url/query_url/model/api_key/timeout` |
| 代码默认（兜底，非真值） | URL lingdie:20128、model `high-availability`、key `omniroute`、60s | 智云 `Doubao-seedream-4.5`（URL 硬编码）；火山 ARK `doubao-seedream-3-0-t2i-250415` | `doubao-seedance-1-0-pro-250528`；火山 contents/tasks；`api_key` 空即报错 |
| key/model 真实来源 | DB 单键直读，缺失静默回落默认 | 智云：`geo.provider.active=model_seller` + `geo.provider.list` JSON 首个含 seedream 项；火山：`lc_volc_account` 激活账号 > env > yml > `huoshan.*` | DB 单键直读；`query_url` 可覆盖路径推导值 |
| 主备 / 梯队现状 | 单网关，无第二供应商、无 failover、无组合名选择器 | 启动期智云/火山**二选一互斥**；方法内按已注入字段走；火山池余额<5 元同池换号≤3；**无供应商主备、无健康回切、无候选梯队** | 单块、无第二供应商、无主备；在途任务不迁移 |
| 记账 | 预扣 token、成功多退少补，写 `lc_quota_consumption(MODEL)` | 成功扣 `lc_store_quota_tryon` 1 次；扣 0 行不阻断（D2 待定） | **零扣费、无额度仓库、不写流水**（D10 待定） |
| 后台能否分开设（现状） | 仅单一 `ai.omniroute.*`；旧 `ai.api_*` 为旁线 | 智云密钥藏 JSON、无独立块；火山受账号池/多级回落混合 | 仅单一 `ai.video.*`；无智云/火山分块 |
| 主要差距落点 | S4；组合名白名单 D7 | S2 显式化 + S3 Governor；智云内梯队 | S5；参数化 D11；扣账 D10 |

> 三条“智云/切换”不要混：① `geo.provider.*`＝二选一开关 + 智云密钥 JSON（`/admin/volc-accounts` 维护）；② `lc_volc_account`＝火山 ARK/CV 账号池；③ `HuoshanTryonService.zyApiKey`＝试戴智云运行时通道（由①注入，无独立后台块）。

---

## 2. 现状 × 用户核心要求（结论摘要，逐条依据见基线 v1 §6）

| # | 要求 | 现状结论 | 落点 |
|---|---|---|---|
| 1 | 试戴默认先智云 | 部分：受 `geo.provider.active` 控制且互斥，非独立试戴主位 | S2 |
| 2 | 根源选择 + 梯队（第1/第二、异常或余额不足切换、可回切） | 不满足：无候选序列、无 Governor、无自动回切 | S2 §6 / S3 |
| 3 | 智云内跨家升降级（梯队限定智云内） | 不满足：单 seedream、无多模型序列 | S2/S3 |
| 4 | 火山试戴/视频/文本分开独立块 | 不满足：文本/视频混于 `ai.*` 单块，无火山独立块 | S4/S5、P2 拆 client |
| 5 | 选谁为主按谁执行、主正常自动回切、主备独立钱包 | 不满足：无主备并存与回切、钱包未按供应商隔离 | S3/S6、D16 |
| 6 | 仅超时/5xx/429/404/401 降级；欠费不跨块、提示充值 | 部分：智云欠费不跨切符合方向；缺统一六类错误分桶 | S3 |
| 7 | 配置 OmniRoute 时可选组合名 | 不满足：model 自由文本、无选择器/白名单 | D7 / S4 |
| 8 | 代码隔离、不模糊兜底（一是一、二是二） | 部分：存在缺失静默回落默认、桥接复用 `geo.*`、死键 `ark_endpoint` | S1/S4/P2 |

---

## 3. 产物台账

### 3.1 已提交（commit `913a5a2`，8 文件，只读设计稿、零代码零 DDL）

| 文件 | 角色 |
|---|---|
| `docs/AI试戴视频文本分线配置与去兜底隔离方案_v1.md` | 主稿 v1.5.1：总体方案、六类错误、阈值/灰度/分期/不做清单 |
| `docs/AI主备治理_S1地基细化设计_v1.md` | 只读地基：逻辑键、组合名白名单、后台只读视图、编码前检查单 |
| `docs/AI主备治理_S2试戴显式化细化设计_v1.md` | 试戴候选梯队表、移出文本模型、显式主备块 |
| `docs/AI主备治理_S3试戴Governor细化设计_v1.md` | 状态/计数/双门回切/forcePrimary、六类错误降级 |
| `docs/AI主备治理_S4文本收敛细化设计_v1.md` | 主线收敛、火山文本独立块、旧键只读兼容、薄门面过渡 |
| `docs/AI主备治理_S5视频后置细化设计_v1.md` | 视频后置、在途不迁移、零探测、备块未实测保持关闭 |
| `docs/AI主备治理_S6生产前补齐细化设计_v1.md` | 观测集、对账、阈值校准、Go/No-Go 门禁、备份纪律 |
| `docs/AI主备治理_决策点拍板清单_D2-D17_v1.md` | D2–D17 矩阵 + 明细 + 默认行为速查 + 空白拍板表 |

### 3.2 未提交 · 只读事实与视图说明（建议提交组 B / 视图说明归组 A，见 §7）

| 文件（相对根） | 类型 | 作用 | 状态 / 校验 |
|---|---|---|---|
| `docs/AI三线模型调用现状与配置键位基线_v1.md` | 只读事实基线 | 三线调用来源、键位可保存性、现状×目标差距、外部实测待办 | 本轮新增；行级锚点 |
| `docs/AI现状源码补核事实卡_文本重试_用量估算_视频轮询_v1.md` | 只读事实卡 | 文本重试/usage 扣减、视频零扣费/硬编码参数/轮询状态机 | 未提交 |
| `docs/AI主备治理_S1编码前只读核查包_v1.md` | 只读 SQL 模板 | Q0–Q7 只读 SELECT/information_schema、回填表、G1–G9 准入；未连库无数值 | 未提交 |
| `docs/智云平台候选模型清单_P3外部实测待办_v1.md` | 只读候选清单 + 实测待办 | 截图提取图像 I1–I9 / 视频 V1–V6；展示名≠API code；§7 密钥名称脱敏归类（不含密钥值）；P3 回填表、映射与红线 | 未提交；真实密钥值计数=0 |
| `docs/AI主备治理_后端改造落地清单_P1-P3_v1.md` | 只读工程提案（零代码零 DDL） | 现状痛点 P-1~P-10、目标分层、零 DDL 配置草案、P1/P2/P3 文件级改造清单、扣账与六类错误降级矩阵、门禁/不做/验证回滚；与早期单点稿差异说明 | 189 行；secret 计数=0；未提交、未授权编码 |
| `docs/diagrams/AI三线现状配置调用与主备对照图_v1.html` | 静态对照图 | 现状结构图 + 八维对照矩阵；自包含无 CDN | shot.py `status=pass`，0 error/warning/findings |
| `docs/AI展示层分块_系统配置视图改动说明_v1.md` | 视图说明 | 分块规则、验证记录、渲染阻塞侦察 §10、脚本清单 §11、产物索引 §12、提交清单 §13 | 三脚本全 PASS |

### 3.3 视图层代码与静态校验脚本（本地改动，未提交、未部署）

| 路径 | 状态 | 说明 |
|---|---|---|
| `mod-admin/src/main/resources/templates/admin/saas-config.html` | ` M`（被跟踪、已重写） | 五卡重排；保存路由 `/admin/saas/config/save`、表单 id 不变；主模板零 `<input>`/`th:name` |
| `mod-admin/src/main/resources/templates/admin/fragments/config-row.html` | 新增 untracked | `cfgRow(entry)`；密钥可见框 + 隐藏 `.secret-raw`；普通 text；提交字段共 2 处 |
| `mod-admin/.../saas-config.html.bak-20261102` | 备份（被 gitignore `*.bak-*`） | 回退原件；非 `.html` 不被模板引擎扫描 |
| `_tools/_verify_saas_config_template.py` | 只读脚本 | **18 项 PASS**（结构/片段插入/标签配对/无 java·yml 跟踪改动） |
| `_tools/_verify_saas_config_coverage.py` | 只读脚本 | **51 键唯一归属 PASS；7 目标占位键 0 泄漏** |
| `_tools/_verify_saas_config_template_robust.py` | 只读脚本 | **24 项 PASS**（控制器对齐/null 保护/save 不新增键） |

### 3.4 早期稿 / 旁类（去留另议，不纳入本次主线提交）

- `docs/AI管理后台技术方案.md`（B 稿：单体 MySQL、一期 OmniRoute、二期预留 provider/route 表）；
- `docs/企业级Agent平台架构方案_v1.0.md` + `docs/agent-platform/`（蓝图 C：PG16+pgvector、租户周期签名票、双账本、MCP；与主备治理 S1–S6 两套不混用）；
- `docs/AI试戴机使用指南.md`（操作指南，非设计主线）。

---

## 4. 后台“键位可保存性”速记（结合 `SaasConfigController.save` 只更新既有键）

- **现存可保存且被服务真读**：`ai.omniroute.*`（文本主线）、`ai.video.*`（视频）、`huoshan.ark_api_key/ark_model`、`huoshan.access_key/secret_key`（火山账号池缺失时兜底）。
- **旁线/弱关联**：`ai.api_url/ai.api_key`（AiAgentService + merchant，非主链）；`geo.provider.active/list`（二选一 + 智云密钥 JSON，由 `/admin/volc-accounts` 维护）。
- **死项**：`huoshan.ark_endpoint` 仅预置、全仓无读取方。
- **目标态当前手填无效**：智云候选梯队、火山文本/视频独立块、主备 Governor 参数、组合名选择——既无 DB 行、控制器不新增、服务未读；须后端 P1/P2 先落地，禁止靠后台手填指望生效。

---

## 5. 路线与当前卡点

### 5.1 P0 展示层（当前阶段）
- 已完成：五卡分组模板、片段化、三份静态校验全 PASS、说明/基线/事实卡/核查包/对照图成文；离线 `compile` 四模块 BUILD SUCCESS（约 7.8s、未联网、依赖齐全）。
- 未完成（如实披露）：**真实浏览器渲染复核未做**。
  - 工具链实测可用：JDK Temurin 17.0.20.1（`JAVA_HOME=D:\devtools\jdk`，javac 在位）；Maven 3.9.9（`D:\workspace-java\maven-3.9.9\apache-maven-3.9.9\bin\mvn.cmd`，`mvn -v` 退出 0；未入 PATH，需全路径）。
  - 阻塞①（硬）：`/admin/saas/**` 需 `session_user`∈{SAAS_ADMIN,ADMIN}；mod-admin 无建号类、无 `.sql`，H2 `create-drop` 空库无账号，启动后 302 回登录页。
  - 阻塞②（已解除）：2026-11-03 离线 `-o -pl mod-admin -am compile` 四模块 BUILD SUCCESS、依赖齐全、无需联网；但 `compile` 不解析 Thymeleaf、不装配 Spring 上下文，不等于页面渲染通过。
  - 处置：不新增 Java 建号类、不改 yml、不起进程、不连外部库；真实渲染的剩余唯一前置是本地只读 SAAS_ADMIN 账号，须经授权后处理。

### 5.2 P1 显式路由 + 去回落 + 失败语义
- **P1.1 D2-A 扣账语义（2026-11-03 本地落地，未 commit/未 push/未部署）**：`HuoshanTryonService` 新增 `chargeTryonQuota(storeId):boolean`，原子扣减影响 0 行返回 false；CV×2 / ZY / Ark 四处成功点在 false 时返回失败「门店试戴额度不足，请联系商家充值」，不交付成功图、不写 TRYON 成功流水；`storeId==null` 视为不限制放行。离线 `mvn -o -pl mod-saas-core -am compile` BUILD SUCCESS；单测合计 13/13 通过（`HuoshanTryonServiceTest` 10 例 + 新增 `HuoshanTryonServiceQuotaTest` 3 例 D2-A 扣账判定，纯 Mockito 离线）。原件备份 `_backups/backup-20261103/HuoshanTryonService.java.bak`。
- **P1.2 待续（前置未决决策，未编码）**：错误六类分桶接线、智云候选梯队/根源选择、显式选路档案、Governor 主备自动回切；依赖 D3/D4/D5 等拍板，不在未决策略上先行落码。`simulateTryon` 当前为无调用死代码，删除留待后续统一处理。
### 5.3 P2 拆 client + 三区后台（试戴/文本/视频 × 主备块；组合名选择控件）
### 5.4 P3 候选模型点亮（智云真实 model code、双图参考、独立 key、组合名全集——须外部实测，代码无法替代）

---

## 6. 进入后端前必须先拍板（指向决策清单，不复制正文）

- **D2 ✅已拍板=D2-A**（扣0行不交付成功图、不写成功流水，决策清单 §6 已回填，P1.1 落地）；**D7** OmniRoute 组合名白名单全集（需网关实测，未定）；**D10** 视频是否扣账/单位/表归属（未定）；**D11** 视频 duration/ratio 参数化（未定）；
- 其余 D3/D4/D5/D6/D8/D9/D12–D17 见 `AI主备治理_决策点拍板清单_D2-D17_v1.md`；未拍板项按保守默认运行，不得宣称已定。

---

## 7. 授权后才执行的动作（当前一律未执行）

1. **本地提交（建议两组，均 `git add -- 指定文件`，禁 `git add -A`）**
   - 组 A 视图层：`mod-admin/.../saas-config.html`、`fragments/config-row.html`、三份 `_verify_saas_config_*.py`、`docs/AI展示层分块_系统配置视图改动说明_v1.md`；
   - 组 B 只读文档图：基线 v1、事实卡、核查包、候选模型清单 v1、后端改造落地清单 v1、`docs/diagrams/AI三线现状配置调用与主备对照图_v1.html`；
   - **强制排除**：`mod-merchant/.../MerchantBoardStatsController.java`（无关 ` M`）、`docs/diagrams/_shots/`、`_tools/` 其余过程产物、`*.bak-*`、早期 B 稿与蓝图 C。
   - 提交后核对：`git diff --cached --name-status` → `git show --name-status HEAD`；双推后 `git rev-parse HEAD` 与 `git ls-remote` 比对。
2. **本地渲染复核（授权后）**：全路径 Maven `compile` 三模块 → 默认 H2 profile（禁 prod、不连 `lenscabin_com` MySQL）→ 本地只读账号 → 仅浏览 `/admin/saas/config`，不点保存，结束停进程。
3. **后端编码（P1.1 已本地落地见 §5.2，仍未 commit/push/部署）**：依据 `docs/AI主备治理_后端改造落地清单_P1-P3_v1.md` 按 P1→P2→P3；P1.1 仅落地 D2-A 扣账拦截；不新建模型路由表、不引 Redis/熔断框架、不自动跨钱包替付。
4. **生产动作**：保存/切换/删除配置、重启、直连生产库、部署均须单独明确授权；助手不代填密钥、不代点保存。

## 8. 纪律边界（本阶段始终遵守）

- 除 P1.1 已授权的 D2-A 扣账拦截外，零生产选路/降级/跨块替付代码；零 DDL、零生产写操作；本地文件均落 D 盘；备份原件保留可回退。
- 事实与设计分离：现状列只写代码可证事实；目标态列标注“待编码/待拍板”；代码默认值不冒充线上真值；外部实测项保持“待核实”，不臆造 model code 与组合名。
