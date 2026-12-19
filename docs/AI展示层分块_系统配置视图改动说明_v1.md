# AI 展示层分块 · 系统配置视图改动说明 v1

> 状态：**本地视图层改动 · 未部署 · 未提交 git · 零后端代码改动 · 零 DDL · 未连/未写生产库**
> 范围来源：用户选定「先只做后台展示层分块」——只重排配置界面展示分组；选路、主备降级、计费、组合名下拉、新增配置键均不在本次范围。
> 日期：2026-11-02

## 1. 边界与纪律

- 仅修改 `mod-admin` 的 Thymeleaf 模板；**未改任何 `.java` / `.yml` / SQL**，未新增配置键，未调用保存/切换/删除，未访问生产库。
- 保存接口仍为 `POST /admin/saas/config/save`，提交字段命名仍为 `config_<key>`，密钥“可见框 + 隐藏原值”提交机制逐行保留，**保存行为不变**。
- 后端 `SaasConfigController.save` 只更新已存在键、不新增键；因此目标态新键（尚未入库）在本页只做只读占位，**不渲染可提交输入框**，避免提交后被静默忽略。
- 生产 `https://saas.lenscabin.com/admin/saas/config` 仍为旧版，本改动需本地渲染复核并经授权后才可能部署。

## 2. 改动文件清单

| 文件（相对项目根） | 动作 | 说明 |
|---|---|---|
| `mod-admin/src/main/resources/templates/admin/saas-config.html` | 重写 | 由“按后端分组平铺”改为“试戴 / 文本 / 视频 / AI内容调度 / 通用”卡片 |
| `mod-admin/src/main/resources/templates/admin/fragments/config-row.html` | 新增 | 单行渲染片段：密钥 password 可见框 + `.secret-raw` 隐藏原值；普通 text 框；行为等价原模板 |
| `mod-admin/src/main/resources/templates/admin/saas-config.html.bak-20261102` | 备份 | 原模板完整备份（扩展名非 `.html`，不会被模板引擎扫描） |
| `_tools/_verify_saas_config_template.py` | 新增·只读校验 | 18 项结构/字段/标签配对检查 |
| `_tools/_verify_saas_config_coverage.py` | 新增·只读核对 | 线上 51 个键 → 新卡片唯一归属核对 |
| `_tools/_verify_saas_config_template_robust.py` | 新增·只读校验 | 24 项控制器属性对齐 / null 保护 / save 不新增键核对 |

## 3. 分组映射规则（控制器组 → 新卡片）

控制器 `SaasConfigController.list()` 分组规则保持不变；模板在展示层二次归类：

| 控制器组（源码 L60–67） | 新卡片 | 线上键数 |
|---|---|---|
| 火山引擎（`huoshan.*` / `volcengine.*`） | 试戴 · AI 图像试戴 | 4 |
| AI配置 `ai.omniroute.*` | 文本对话 · OmniRoute（主块） | 4 |
| AI配置 `ai.api_url` / `ai.api_key` | 文本对话 · 旧单块旁线（待 S4 收敛） | 2 |
| AI配置 `ai.video.*` | 视频生成（本期不扣账 · S5） | 4 |
| AI配置 其余（`ai.brand.*` / `ai.schedule.*` / `ai.enabled.products`） | AI 内容生成与定时调度 | 12 |
| 额度配置 `quota.*` | 通用卡（原样） | 2 |
| 邮件配置 `mail.*` | 通用卡（原样） | 4 |
| 阿里云配置 `aliyun.*` | 通用卡（原样） | 6 |
| 支付配置 `payment.*` | 通用卡（原样） | 7 |
| 其他（`billing.*` / `geo.provider.*` / `site.token.*`） | 通用卡（原样） | 6 |
| **合计** |  | **51** |

覆盖核对结论：51 个线上键全部唯一归属，无重复、无遗漏；7 个目标态占位键未泄漏为输入框。

## 4. 三条业务线卡片明细

### 4.1 试戴 · AI 图像试戴
- 可保存（已存在键）：`huoshan.access_key`、`huoshan.secret_key`、`huoshan.ark_api_key`、`huoshan.ark_model`。
- 只读占位（无输入框）：智云试戴通道 `https://aigw.telecomjs.com/v1/images/generations`，默认模型 `Doubao-seedream-4.5`（服务内常量，无独立后台键）；目标态 S2 为 rank 候选梯队（展示名 / 真实 code / 独立 key），块内仅对超时、5xx、429、404、401 顺序尝试，欠费不跨钱包、不替付。
- 账号余额、当前激活、手动切换在「模型配置」页（`/admin/volc-accounts`，`lc_volc_account`）维护，本卡片不操作。

### 4.2 文本对话 · OmniRoute
- 可保存（主块）：`ai.omniroute.api_url`、`ai.omniroute.model`、`ai.omniroute.api_key`、`ai.omniroute.timeout`。
- 旧旁线：`ai.api_url`、`ai.api_key`（标注待 S4 收敛，保留可编辑，不删现状）。
- 只读占位：`volc.text.omniroute.api_url/model/api_key/timeout`；组合名白名单（拒绝厂商 code）；主正常自动回切 Governor——均未实现，本页无切换按钮。

### 4.3 视频生成（本期不扣账 · S5）
- 可保存：`ai.video.api_url`、`ai.video.model`、`ai.video.api_key`、`ai.video.timeout`。
- 只读占位：duration / ratio 参数化（现状代码硬编码 10 秒、9:16）；火山视频独立块；是否计入额度（D10）、火山块实测前置（D13）未定稿。

## 5. 严格未做（后续编码范围，本次不越界）

1. 主备选路、Governor 回切、块内 rank 梯队、欠费不跨块（S2/S3）。
2. OmniRoute 组合名下拉白名单与强校验（S1 §2.6 / S4）。
3. 视频参数化、视频扣账边界（S5 / D10 / D11）。
4. 任何新增配置键入库；`save` 不新增键的后端约束未改动。
5. `/admin/volc-accounts`（`geo.provider.*` 巡检供应商 + ARK 账号池）未改动，避免把巡检语义误并入推理主备。
6. 未执行 `git add` / commit / push，未编译部署，未重启任何服务。

## 6. 既有差异待办（非本次引入，不擅自修改行为）

- `payment.wechat.mch_id`：控制器 `SECRET_KEYWORDS` 含 `mch_id`（list 返回脱敏并缓存 `rawValues`），而模板片段密钥判定沿用旧版 `mch_key`，导致该键按普通框渲染；普通框提交可能把掩码值回写覆盖真值。
- 处置建议：随 S1 保存统一改造（密钥判定与 `rawValues` 回写对齐）一并处理，本次展示层不夹带行为变更。

## 7. 验证记录与缺口

- 静态校验 `_verify_saas_config_template.py`：18 项 PASS（保存路径、表单 id、7 处片段插入、主模板无 `th:name`/`<input>`、隐藏值 JS、标签配对平衡、无 `.java/.yml` 跟踪修改）。
- 覆盖核对 `_verify_saas_config_coverage.py`：51 个线上键唯一归属 PASS，7 个占位键未泄漏 PASS。
- **未覆盖（如实披露）**：本地 8089 未启动、无库连接，未做真实浏览器渲染；Thymeleaf 表达式需在 `mod-admin` 启动后访问 `/admin/saas/config` 肉眼复核分组与“保存配置”结果（预期仅布局变化、保存结果与旧版一致）。

## 8. 回退方法

将 `saas-config.html.bak-20261102` 内容恢复为 `saas-config.html`，并删除 `fragments/config-row.html` 即可回到改造前；无后端联动、无数据需要回滚。

## 9. 下一步决策点（需确认后再动）

1. 本地启动 `mod-admin` 渲染复核：可行性与前置缺口见 §10，当前三项前置未满足，本轮未启动。
2. 是否将本次两个模板文件 `git add -- 指定文件` 并提交（纪律：禁止 `git add -A`，且必须排除无关的 `mod-merchant/.../MerchantBoardStatsController.java` 未提交改动）。
3. 进入后端编码前先拍板阻塞决策：D2（试戴扣 0 行语义）、D10（视频是否扣账/单位/表归属）、D11（duration/ratio 参数化）、D7（组合名白名单全集需网关实测）。

## 10. 本地真实渲染复核可行性侦察（2026-11-03，只读，未启动服务）

### 10.1 已核实的有利事实
- `application.yml`（默认 profile）：端口 8089；数据源 `jdbc:h2:mem:lenscabin;MODE=MySQL`、`ddl-auto=create-drop`（内存库、进程退出即销毁，不写外部库）；`thymeleaf.cache=false`；不激活 prod 时不连 MySQL。
- `application-prod.yml`：MySQL `localhost:3306/lenscabin_com`、`ddl-auto=validate`、`cache=true`；全仓无 `spring.profiles.active`，默认启动不进入该 profile。
- Maven `settings.xml` 已设 `<localRepository>D:\workspace-java\maven-repository</localRepository>`，依赖缓存落 D 盘；D 仓内存在 `com/h2database/h2` 构件。
- `AdminApplication`：`scanBasePackages=com.lenscabin`，`@EntityScan` 仅 common.entity/audit，`@EnableJpaRepositories` 仅 common.repository；`mod-admin/pom.xml` 不依赖 mod-ai-agent，视频 bean 不阻塞本模块启动。
- `.gitignore` 忽略 `target/`、`*.log`、`*.bak-*`（本次备份 `saas-config.html.bak-20261102` 不会入库）。

### 10.2 前置条件实测（2026-11-03 复测；工具链与运行态缺口分开看）

1. **构建工具链：实测可用（纠正旧“Maven 未定位”结论）**。
   - JDK：`JAVA_HOME=D:\devtools\jdk`，Eclipse Temurin 17.0.20.1，`bin\java.exe`/`bin\javac.exe` 均在位；`java`/`javac` 未加入 PATH，但 Maven 走 `JAVA_HOME` 取 JDK，不要求 PATH 上有 `java`。
   - Maven：`D:\workspace-java\maven-3.9.9\apache-maven-3.9.9\bin\mvn.cmd`（版本 3.9.9）；`mvn -v` 退出码 0，可正常解析 JDK 与本地仓。旧稿称“`maven-3.9.9\bin\mvn.cmd` 不存在”系少探一层目录（实际嵌套 `apache-maven-3.9.9`），`mvn`/`mvn.cmd` 不在 PATH，需全路径调用。
   - 根 `mvnw.cmd` 存在但缺 `.mvn/`（无 wrapper 配置），不能走 `mvnw`；JetBrains/IDE 内置 Maven 目录不存在。
   - 编译实测：2026-11-03 离线 `mvn -o -pl mod-admin -am compile` 四模块 BUILD SUCCESS（详见 §10.2-3）；`mvn -v` 环境自检亦通过。
2. **登录态：仍为硬阻塞**。`/admin/saas/**` 由 `AdminAuthInterceptor` 强制 `session_user` 且 role ∈ {SAAS_ADMIN, ADMIN}；全 `mod-admin` 只读检索无 `DataInitializer`/`CommandLineRunner`/`@PostConstruct` 建号逻辑、`resources` 下无任何 `.sql`；H2 `create-drop` 空库无账号，未登录会 302 回 `/admin/login`，**即使服务启动也看不到 `/admin/saas/config`**。需预置一个本地只读账号，或经授权连接已有开发库。
3. **多模块离线编译：已实测通过（2026-11-03，`-o` 离线未联网）**。命令 `mvn -o -f pom.xml -pl mod-admin -am compile`，reactor 四模块 root / mod-common / mod-saas-core / mod-admin 全部 BUILD SUCCESS、总耗时约 7.8s、退出码 0；本地仓 `D:\workspace-java\maven-repository` 依赖齐全、未触发联网下载。注意能力边界：`compile` 只验证 Java 编译与资源拷贝（mod-admin 约 205 个资源含 Thymeleaf 模板落入 `target/classes`），**不解析模板、不装配 Spring 上下文、不验证页面渲染**；且 `target/` 已被 `.gitignore`。运行时渲染仍受 §10.2-2 登录账号阻塞。

### 10.3 处置结论（本轮不主动编译/启动的理由）
- 工具链（JDK17 + Maven3.9.9）与离线编译（§10.2-3）已确认可行；真实渲染唯一决定性阻塞收敛为 §10.2-2 登录账号：H2 空库无内置建号、无 `.sql`，启动后 `/admin/saas/**` 仍被 302 拦在登录页，无法肉眼复核“五卡分组”。本轮不新增 Java 初始化类、不改 yml、不起进程、不连外部库；编译产物 `target/` 不入库。
- 分组归属、字段提交规则、null 保护与“保存不新增键”已由 §11 三类脚本确定性覆盖（18 / 51键+7占位 / 24，退出码均 0），不依赖页面渲染即可保证模板结构正确。
- 若授权做本地渲染复核，前置顺序：① 离线 `compile` 已验证通过、无需联网补依赖；② 关键前置＝在默认 H2 profile 下提供一个本地只读 SAAS_ADMIN 账号（需新增初始化手段或经授权连接已有开发库；不写生产、不写 prod profile）；③ 启动后仅只读浏览 `/admin/saas/config`，不点“保存配置”，结束即停进程。全程不激活 prod、不连 `lenscabin_com` MySQL、不部署到生产主机。

## 11. 校验脚本清单与结果（全部只读、零服务、零写库）

| 脚本 | 检查重点 | 结果 |
|---|---|---|
| `_tools/_verify_saas_config_template.py` | 保存路径/表单 id、7 处片段插入、主模板无 input/th:name、隐藏值 JS、标签配对、无 java/yml 跟踪修改 | 18 项 PASS |
| `_tools/_verify_saas_config_coverage.py` | 线上 51 个键 → 新卡片唯一归属；7 个目标态占位键不泄漏为字段 | 51 键 PASS，占位键 0 泄漏 |
| `_tools/_verify_saas_config_template_robust.py` | 控制器模型属性对齐、null 保护、占位块零控件、rawValues 兜底、组名白名单、save 不新增键 | 24 项 PASS |

> 脚本均为标准库 Python，`python <脚本路径>` 可复跑；不修改任何源码与数据。2026-11-03 复跑结果：18 PASS / 51 键唯一归属+7 占位 0 泄漏 / 24 PASS，三份退出码均为 0。

## 12. 相关只读产物索引（便于快速阅读，按“事实 → 机制 → 设计 → 视图改动”排序）

| 产物（相对项目根） | 回答什么 | 性质 / 状态 |
|---|---|---|
| `docs/AI三线模型调用现状与配置键位基线_v1.md` | 试戴/文本/视频各调什么、key/model 从哪来、后台键能否保存、现状×目标差距定位 | 只读事实基线；本轮新增、未提交 |
| `docs/AI现状源码补核事实卡_文本重试_用量估算_视频轮询_v1.md` | 文本两通道重试与 usage 扣减、视频零扣费/硬编码参数/轮询状态机等机制细节 | 只读事实卡；未提交 |
| `docs/AI主备治理_S1编码前只读核查包_v1.md` | Q0–Q7 只读 SQL 模板、回填表、G1–G9 准入清单（未连库、无数值回填） | 只读核查包；未提交 |
| `docs/diagrams/AI三线现状配置调用与主备对照图_v1.html` | 现状配置调用结构图 + 现状×S1–S6 八维对照矩阵（自包含单文件） | 只读图示；未提交；`_shots/` 为过程截图不交付 |
| 本说明 `AI展示层分块_系统配置视图改动说明_v1.md` | 展示层分块规则、验证记录、渲染缺口、回退方法、决策点 | 视图层；未提交 |
| 已入库 `913a5a2`：主稿 + S1–S6 + D2–D17 决策清单 | 主备治理设计规则、阈值、分期路线、待拍板决策 | 已提交；本视图层不重复复制其内容 |

## 13. 提交就绪清单（2026-11-03 只读盘点；**当前未执行 `git add`/commit/push**，须经用户批准后再按精确路径操作）

盘点事实：被跟踪改动仅两处——本任务 `mod-admin/.../saas-config.html`（` M`）与**必须排除**的 `mod-merchant/.../MerchantBoardStatsController.java`（` M`，大屏 KPI，与本主题无关）；其余本主题产物均为 untracked。`_tools/` 下存在大量无关过程产物（截图、临时 json、其他功能脚本），严禁 `git add -A` 或整目录 add。

### 13.1 建议分组 A · 展示层视图改动（模板 + 脚本 + 本说明）
```
git add -- mod-admin/src/main/resources/templates/admin/saas-config.html
git add -- mod-admin/src/main/resources/templates/admin/fragments/config-row.html
git add -- _tools/_verify_saas_config_template.py
git add -- _tools/_verify_saas_config_coverage.py
git add -- _tools/_verify_saas_config_template_robust.py
git add -- docs/AI展示层分块_系统配置视图改动说明_v1.md
```

### 13.2 建议分组 B · 只读事实与核查基线（纯文档与图，不含代码逻辑）
```
git add -- docs/AI三线模型调用现状与配置键位基线_v1.md
git add -- docs/AI主备治理_S1编码前只读核查包_v1.md
git add -- docs/AI现状源码补核事实卡_文本重试_用量估算_视频轮询_v1.md
git add -- docs/diagrams/AI三线现状配置调用与主备对照图_v1.html
```
> 第 4 条必须写到具体 html；**不要** `git add -- docs/diagrams/`，因为 `docs/diagrams/_shots/` 未被 `.gitignore` 覆盖，整目录 add 会带入过程截图。

### 13.3 强制排除项
- `mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantBoardStatsController.java`（无关 ` M`）。
- `docs/diagrams/_shots/` 过程截图；`_tools/` 下除 §13.1 三份 `_verify_saas_config_*.py` 外的全部产物。
- `*.bak-*`（已被 gitignore，不入库；回退原件 `saas-config.html.bak-20261102`）。
- 蓝图 C（`docs/企业级Agent平台架构方案_v1.0.md`、`docs/agent-platform/`）及其他去留未定的历史文档，不纳入本次提交。

### 13.4 提交后核对纪律（执行时）
`git diff --cached --name-status` 确认暂存集合与 §13.1/13.2 完全一致、无排除项混入；提交后 `git show --name-status HEAD` 复核；双推后 `git rev-parse HEAD` 与 `git ls-remote` 比对。当前阶段保持工作区原样、不提交、不部署、不连生产库。
