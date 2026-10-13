# LensCabin 项目长期记忆

## 产品边界（用户明确，长期有效，勿违反）

### 内容分发 / 发布模块
- **要的是纯分发能力**：生产 → 审核 → 多平台发布 → 数据回流。
- **商业化整套一律不做，且已从所有文档中删除、不再记录**：账号点数、云发布流量包、右上角资源条、购买弹窗（一次性/续费/升级、月付/年付）、支付宝/微信扫码支付、订单轮询到账、授权账号扣点数、额度卡。
  - 理由：自用工具不是转售平台，门店发自己的内容不存在"买点数"。
  - 连带：`lc_platform_account.today_publish_count` / `daily_limit` 的限流展示方案也已移除（容易让人联想到额度）。若日后需要防误刷屏上限，须重新与用户确认。
- **不做本地客户端发布**（蚁小二那套 WebSocket 30020~30030 + IndexedDB 模拟真人操作）。走官方 OAuth 通道 + Agent 接管。
- **不做爬虫授权通道**（`accountType: 0`，cookie 爬虫，合规风险高）。
- **平台只做实际在用的 6 个**：抖音 / 快手 / 小红书 / B站 / 头条号 / 视频号。不追求 60+ 平台全量。
- UI 上**禁止出现**"额度 / 购买 / 充值 / 续费 / 点数 / 流量包"等字样。

### token 商业化（AI 试戴 / GEO，2026-10-13 用户拍板，长期有效）
- **按 AI 试戴的模式走，门店的 token 需要向 SaaS 软件后台购买才可以使用**（用户原话）。发布模块那条红线是**模块级**的，AI 试戴与 GEO 照常计费，别再一刀切删商业化。
- 三项决策：① **复用门店 token 池** `lc_store_quota_model`（不新建账户表，与 AI 试戴共用余额，消耗记 `agent_type=GEO`、`source=GEO_PROBE/GEO_ARTICLE/GEO_REPORT`）；② **SaaS 后台直销**（门店提申请 → SaaS 确认到账，绕过工厂转售、**不扣工厂批发池**，用 `seller_type=SAAS` 区分）；③ 合同套餐收款走线下，**签约后由 SaaS 后台手工充 token**，即录即到账。
- 套餐 = 服务档位（A/B/C 标记，不计费）；token = 运行闸门（余额为 0 则 GEO 巡检/稿件生成拒绝执行并提示购买）。
- 既有额度体系全貌：SaaS 后台 `/admin/quota/*`（定全局单价 `quota.model.price` 默认 0.0001 元/token、给工厂批发充值、给门店直充、看消耗报表）；工厂 `/merchant/*`（向 SaaS 采购、设门店转售价、确认门店购买单）；门店 `/admin/store/quota/*`（看余额、提交购买申请）。
- 产物：`_geo/schema_geo_token.sql`（增量 DDL，含执行前检查与回滚）、`_geo/preview_geo_token.html`（5 页签预览）。
- **扣费必须原子 UPDATE**：`UPDATE lc_store_quota_model SET balance=balance-?, total_consumed=total_consumed+? WHERE store_id=? AND balance>=?`，影响行数 0 即拒绝，**不允许负余额**。GEO 单次消耗远大于试戴，读-改-写并发必超扣。

### GEO 生成式引擎优化模块（2026-10-12/13 用户定案，长期有效）
- **套餐不做商业化**：GEO 套餐 A/B/C **销售收款走合同，不进系统**（用户 2026-10-12 拍板）。系统内只保留"服务档位标记"，绝不做选套餐下单、剩余量、支付、续费。
- **信源扩边界已全部授权**：GEO 信源 6 类（媒体号/行业站/问答社区/公众号/白皮书/短视频）全部纳入，清单 `_geo/_geo_source_catalog.json`。
  ★ **两套平台清单职责分离，不要合并**：`_platform_catalog.json` = 发布 Agent 通道（6 短视频平台）；`_geo_source_catalog.json` = GEO 信源投放（喂 RAG 检索）。短视频信源复用现有发布 Agent。
- **四家大模型 Key 统一配置在一处**：`/opt/lenscabin-ai-publisher/llm_keys.json`（不进 git），由 `llm_config.py` 统一读取（优先级 json→环境变量→火山硬编码回退）。doubao/deepseek/qwen 填字符串，**wenxin 需 api_key + secret_key**。新增模型只改 `llm_config.PROVIDERS`。
- **口径红线**：所有"提及率/推荐率"必须标注**「API 口径采样值」**。各家开放 API 与 C 端 App 是两套逻辑，不得写成"用户在 App 里问就能看到"。不承诺每次必被推荐、不承诺成交数量。
- **火山坑（2026-10-12 实测）**：裸模型名 `doubao-1-5-pro-32k-250115` 已停用，报 `InvalidEndpoint.ClosedEndpoint`，必须用 `ep-xxxx` 接入点 ID（填 `llm_keys.json` 的 `doubao.model`）。

### GEO 表已上生产（2026-10-13 10:55，长期有效）
- **11 张 `lc_geo_*` 表已建**：project / knowledge / question / source / article / inspect_run / inspect_result / issue / lead / competitor / publish_plan。
- **token 增量已加**：`lc_store_quota_purchase.seller_type`（SAAS/FACTORY）、`lc_geo_inspect_run` 与 `lc_geo_article` 的 `model_tokens`+`quota_consumption_id`、`lc_quota_consumption.geo_project_id` + `idx_qc_agent`/`idx_qc_geo`。
- **★ 写 GEO 扣费代码的三个硬约束（实测踩过）**：
  1. `lc_quota_consumption` 列名是 **`agent_type`**（下划线），不是驼峰。
  2. **`tryon_count` 是 NOT NULL 无默认值**，INSERT 必须显式给 0，否则 ERROR 1364。
  3. **`ROW_COUNT()` 必须与 UPDATE 同一连接取**，拆成两次调用返回 -1，会误判"扣费失败"（实际已扣）。
- 备份在 `/opt/lenscabin/backup-db/bak_geo_ddl_20261013_1055.sql`，回滚脚本在 `schema_geo_token.sql` 末尾。
- 冒烟脚本 `_geo/smoke_geo_ddl.py`（生产可用，`--keep` 保留数据）。

### GEO 后端与探针（2026-10-13 11:30，长期有效）
- **`geo_probe.py`（生产）已改造**：串行 `--interval 3` + 失败退避(5/10/15s) + 连续失败 3 次熔断；开始时建 `RUNNING` 批次、明细实时落库、收尾原子扣费；余额 0 闸门拒绝执行。中转站 poolSize=1，**绝不能并发**。
- **`MerchantGeoController.java` 已建（未部署）**：走 **JdbcTemplate 不建 JPA 实体**（避免 `ddl-auto=update` 反向改表）；7 页面路由 + overview/projects/questions/competitors/sources/knowledge/inspect/issues/leads API；巡检用单线程池串行调 Python 脚本。
- **★ 现有 `merchant/ai/monitor.html` 就是「GEO效果监测」页但全是写死示例数据** —— GEO 改造优先落在这里（现成入口），比新建 7 个页面更急。

### GEO 模块已上线生产（2026-10-13 13:00 部署，长期有效）
- **入口**：`https://lenscabin.com/merchant/ai/geo`；「AI 工作台 → 监测」左侧导航底部 🎯 GEO 项。
- **7 个页面**（模板 `mod-merchant/src/main/resources/templates/merchant/ai/geo-*.html` + 公共片段 `geo-frag.html`）：
  总览 / 体检 / 问句 / 信源 / 知识 / 巡检 / 线索。后端 `MerchantGeoController`（JdbcTemplate，**不建 JPA 实体**——ddl-auto=update 会反向改表）。
- **改任何 GEO 模板前先看**：生产 jar 里的模板可能与 git HEAD 不一致（别人改了未提交）→ **以生产版本为基线做增量**，别拿 HEAD/.bak 当基线。
- **巡检链路**：Java 只触发（单线程池串行）→ Python `geo_probe.py` 执行 → 原子扣费 → 流水带 `geo_project_id` → 回写批次。
- **验证数据**：项目 id=5、run_id=5、2740 token、流水 146、余额 1,960,392；MiniMax 对「试镜仓」提及率 0%（真实结论）。
- **Git**：控制器 + 8 模板已提交；`monitor.html` 的 GEO 入口未提交（混合他人未提交改动）。
  ★ 更正（2026-10-13 晚）：那批改动（`AI_CENTER_TOGGLE` 段）**已进 git HEAD**，monitor.html 现在可正常提交。
- 页面路由在 **mod-ai-agent 的 `AiWorkbenchController`**（`@RequestMapping("/merchant/ai")`，返回 `"ai/xxx"`）；但模板放 mod-merchant 会遮蔽同名（fat jar），新增模板一律放 `mod-merchant/src/main/resources/templates/merchant/ai/`。

### 「GEO 效果监测」页 `/merchant/ai/monitor` 已换真实数据（2026-10-13 18:07 上线）
- 原页 18 个关键词 / 12.5% 提及率 / 8.3 排名 / 1,286 曝光 / 活动数据**全是写死演示数据**，现已接真实数据。
- **新增接口 `/merchant/api/geo/monitor`**（`MerchantGeoController`）：一次返回项目 + 整体指标 + 按轮次趋势 + 问句明细 + 引用信源 + 竞品命中。monitor.html 用 AJAX 渲染（纯增量，没动 mod-ai-agent 控制器，也没删原有 DOM）。
- **★ 原则：没有采集通道的指标一律返回 null / 前端显示「— 暂无数据采集通道」**，绝不拿占位数字冒充真实数据。目前无通道的三项：AI 搜索平均排名、曝光、整块活动监测（需对接巨量引擎/腾讯广告 API）。
- **接口失败不回退演示数字**（显示红色错误条），无 GEO 项目显示去建项目的引导。
- **★ SQL 坑：`lc_geo_inspect_result` 没有 `deleted` 列**（`lc_geo_question`/`lc_geo_inspect_run` 都有）→ 巡检结果相关 SQL 不能加 `deleted=0`。写 GEO SQL 前先 `SHOW COLUMNS`。
- 二轮巡检后趋势有 2 个点；提及率/推荐率**连续两轮 0%**——真实结论，别当 bug 修。
- 本地校验 Java 单文件语法（不走 mvn）：解 fat jar 的 `BOOT-INF/lib/spring-*.jar` 到 `_thyout/_cp`，再 `javac -encoding UTF-8 -cp "_thyout/_cp/BOOT-INF/lib/*;mod-merchant/target/classes"`，用完删 `_cp`。
- **MiniMax 走 SaaS 的 `ai.omniroute.*`**（`lingdie.com:20128` 中转）。库里**没有任何键名带 minimax**，别去 `llm_keys.json` 找 Java 侧的配置。Python 侧 model 固定写 **`minimax-cn/MiniMax-Text-01`**（带 provider 前缀才认）：默认的 `high-availability` 会路由到推理模型 M2.7，自带大段英文 `<think>` 吃光 max_tokens，`thinking:disabled` 与 `enable_thinking:false` 在该中转站都无效。
- **MiniMax 通道不能并发**：中转站 `minimax-cn` 的 `poolSize=1`，排队超 15s 就 504（`OmniRoute's local rate-limit execution expiration ... maxWaitMs=15000ms`）。GEO 批量巡检必须串行限速；`max_tokens` 必须限制（不限→504，512→可过）。调用失败**不扣费**。

## 工作铁律（用户反复强调，务必遵守）
- **未经用户明确确认，不得编译部署**；**不得整页重写用户已有页面**。用户原话：「你怎么能把我原来的改了，必须在我原来的基础上完成」「你应该按规矩文档执行」。
- 正确流程：① 原版基础上**只做增量**（保留全部 DOM/样式/函数名/弹窗，只换函数体）② 先产出**静态预览页**给用户看 ③ 用户点头后才合并正式模板 → 编译 → 部署。
- 违规教训（2026-10-08）：曾整页重写 `merchant/ai/pipeline.html` 并擅自部署，已回滚原版并把改造移到预览副本。规则文档见项目根 `规矩文档.txt`。
- **开工前必读五件套**（规矩第 8、23 条）：路径全部在 `D:\workspace-java\lenscabin-platform\` 下——`共享记忆.md`、`规矩文档.txt`、`踩坑日志.md`、`知识图谱.md`、`aoci.code.txt`（2549 行/243KB，太大时可 grep 关键词代替全读）。**这是每个新会话的第一步，要真读并核对路径，不允许用 memory 摘要代替**。2026-10-09 因只读摘要就开工、漏掉铁律 13，被用户当面点名两次。
- 规矩文档已到 **23 条**，最新两条：第 22 条=微信营销 Agent 每账号独占一套虚拟机（独立 Xvfb/微信/Agent/noVNC），扫码登录绑的是手机微信当前账号；第 23 条=开工必读执行检查（读五件套+取锁+用户确认）。改规矩文档前先 re-read 最新版（多人同时改，09:19 刚被另一会话更新过）。

## 🔒 编译锁与任务板（铁律 13，2026-10-09 前一直没执行，已犯错）
- 项目是**多 AI 协作**（本机 git 署名统一是 `Hermes`，不等于外部开发者；另一个会话可能正在同时编译/部署同一个 jar）。
- **编译前必须**：`build_lock.bat acquire "<我的名>"`（锁文件 `%TEMP%\lenscabin_build.lock`，5 分钟超时）；完成后 `release`。
- **上传前必须查任务板**：`task_board.json`（旧，4 任务）与 `task_board.lenscabin.json`（新，含 notes/hermes_wake）都要看；登记任务后再上传，完成置 done、并在 notes 写阻塞/完成通知供其他会话读取。
- 违规代价（2026-10-09 实锤）：我没取锁也没登记，另一个会话 08:00/08:08 两次部署 → fat jar 顶层混入业务 class → Spring 启动失败 → **生产 8090 崩溃重启循环**。
- 记账铁律（第 12 条）顺序：开发 → 用户确认 → 踩坑日志 → 共享记忆 → 知识图谱 → 规矩文档 → git 提交 → GitHub+NAS 双推 → 报告用户。10-08/10-09 曾连续两天零提交，已补记。

## 多会话协作硬规则（2026-10-09 事故后立）
- **编译前必须比对「生产 jar 类清单」与「本地源码」**：曾因另一个会话的 `MerchantWxAccountDeleteController.java` 既没提交 git、本地也不存在，我用本地代码编译后把它静默弄丢（新 jar 196 类 vs 备份 197 类），而 HTML 里仍调用它 → 404。
  - 比对命令：`unzip -l 新jar | awk '{print $4}' | grep '\.class$' | sort > new.txt` 同理出 old.txt，再 `comm -13 new.txt old.txt`。
  - 补救：停服 → 用 python zipfile 从备份 jar 把缺失 class 追加回当前 jar 的 `BOOT-INF/classes/`（保持原 compress_type）→ 启动 → 用不存在的 id 调接口验证映射已注册。
  - 抢救的 class 存 `\_rescued_classes\`。
- **改任何模板前先 `unzip -p` 拉生产当前 jar 内的模板做基线**，别拿本地备份当基线——别人可能刚部署过。
- 编译锁：`build_lock.bat`（`%TEMP%\lenscabin_build.lock`）。遇到陈旧锁（超过数小时无人释放）先判定失效并在 task_board 登记接管，用完**必须删除锁文件**释放。

## 关键架构事实
- **模板视图名必须相对 `spring.thymeleaf.prefix`**（= `classpath:/templates/merchant/`）：控制器返回 `ai/xxx`，**不要**写 `merchant/ai/xxx`（前缀会被再拼一次 → `templates/merchant/merchant/...` → 页面 500）。模板里同理写 `th:replace="~{ai/xxx :: frag}"`。
  ★ 2026-10-13 GEO 7 个页面全 500 就是这个原因，而 13:00 上线时只验了「类清单不丢类 + 服务能启动」没验页面。**新增页面路由上线后必须 curl 一遍 HTTP 码 —— 类清单不丢类 ≠ 页面能打开。**
- 生产环境：`121.229.160.2:5366`，SSH key `C:\Users\Administrator\.ssh\lenscabin_5366_key`，MySQL `lenscabin_com`（**密码不是库名**，是 `3jDKD2z5Y8j6yEcS`，实测 2026-10-13；root 用不了）。密码别猜，直接读 `/opt/lenscabin/config/application-prod.yml` 的 `datasource.password`（admin/factory 三份里都有，值相同）。
- **生产后台对外入口：`https://lenscabin.com/merchant/`**（nginx `/merchant/` 反代 127.0.0.1:8090，已验证 200）。8090 只监听本机，外网只能走 nginx 或 SSH 隧道。宝塔面板 `https://121.229.160.2:5368/696120cf`（su3911971），站点根 `/www/wwwroot/lenscabin.com`。
- **生产库是 MySQL 5.7**：没有 `REGEXP_REPLACE`、没有 `ADD COLUMN IF NOT EXISTS`，清洗类 SQL 用 `LOCATE + SUBSTRING`。
- 【更正】`application-prod.yml` 写的是 `ddl-auto: validate`，但 **systemd 单元 `lenscabin-merchant.service` 的启动参数用 `--spring.jpa.hibernate.ddl-auto=update` 覆盖了它** → 新增实体字段启动时会自动建列。即便如此，破坏性 DDL 仍应先备份表。
- 生产商户端日志：`/opt/lenscabin/logs/lenscabin-merchant/spring.log`（**不是** `/opt/lenscabin/mod-merchant.log`，后者已停更）。
- 部署：`mvn -Pprod -DskipTests -pl mod-merchant -am package` → scp `mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar`（约 97MB，上传 ~4.5 min）到 `/opt/lenscabin/mod-merchant.jar`（先备份旧包到 `backup/`）→ `cd /opt/lenscabin && bash deploy_merchant.sh`。
- mod-merchant 是 fat jar，模板会遮蔽 mod-ai-agent 的同名模板：改 AI 页面必须改 mod-merchant 版本。
- 全项目 clean 编译会挂，**只编 `-pl mod-merchant -am`**（`-am` 会带上 mod-common / mod-ai-agent 的新代码）。
- 验证新接口是否上线：解包 `BOOT-INF/lib/mod-ai-agent-*.jar` 后 `strings` 类文件查方法名；curl 探针会被登录过滤器统一 302，**不能用来判断映射是否存在**。
- **本机 JDK（2026-10-11 实锤）**：能用的只有 `D:\devtools\jdk`（Temurin 17.0.20.1，完整）。PATH 里排在前面的
  `C:/tools/jdk-17.0.12+7` **缺 `lib/modules`**，任何 `java`/`javac` 调用都报 `Failed setting boot class path`，
  且**退出码 0、无 stderr** —— 会把"根本没跑起来"伪装成"检查通过"。编译固定用：
  `PATH="/d/devtools/jdk/bin:$PATH" JAVA_HOME="D:\\devtools\\jdk" /c/tools/apache-maven-3.9.5/bin/mvn -Pprod -DskipTests -pl mod-merchant -am package`
- **SSH / SCP 到生产（2026-10-11 实锤）**：必须带
  `-o HostKeyAlgorithms=+ssh-rsa -o PubkeyAcceptedAlgorithms=+ssh-rsa -o KexAlgorithms=+diffie-hellman-group1-sha1`
  （否则报 `Connection reset by peer`，**看起来像认证失败，实为算法协商失败**）；
  **`scp` 走 SFTP 通道在老服务端不可用**，改用 stdin 管道：`ssh ... "cat > /tmp/x" < 本地文件`，
  多文件合并成一次连接：`tar czf - -C _up . | ssh ... "tar xzf - -C /tmp"`；SSH 会间歇性 banner 超时，失败隔 30~45s 重试、尽量合并连接。

## ⚠️ 并发会话冲突（2026-10-08 实际踩到）
- **有另一个 Agent 会话（git 提交者 `Hermes`）在同时改同一批页面**，会在你部署后接着部署（12:38/12:46/12:56 三次启动都不是我做的）。改 `pipeline.html` 前**必须先拉生产当前版本做基线**：
  `unzip -p /opt/lenscabin/mod-merchant.jar BOOT-INF/classes/templates/merchant/ai/pipeline.html > _prod_cur.html`
  禁止拿本地 `.bak` 当基线，否则会覆盖别人的增量（实测差点删掉对方 +854 行的「微信/QQ 营销 Agent 团队」功能）。
- **合并两份增量用三路合并**（零冲突、不覆盖任何人）：
  `git merge-file -p _prod_cur.html <共同祖先=用户原版> <我的改造版> > _merged.html`
  然后 `cp _merged.html` 写入正式模板。合并后必须 `node --check` 验 JS。
- `backup/` 目录的备份命名：`deploy_merchant.sh` 用纯时间戳 `bak-${ts}`；我手工备份用 `bak-pre-xxx-${ts}`。**不存在任何 `-tpl-` 流程**（曾误判，已更正）。

## 发布链路（P0-5）事实 · 2026-10-08 端到端跑通结论
- **代码链路已 100% 跑通**：建任务 → 5 步 AI 生成（含人工改写 `edit`、重跑 `regenerate`）→ 逐级审核 → 自动视频（豆包 doubao-seedance，约 2.5 min）→ `COMPLETED` → 审核通过发布 → `lc_ai_publish_task` 台账 → `publish-kit` 人工素材包。
- **发布状态语义（已修，勿退回）**：`publish_status ∈ PUBLISHED/PARTIAL/FAILED/MANUAL/NO_PLATFORM`；**只有真发出去才允许 `status=PUBLISHED`，全失败必须保持 `COMPLETED`**（便于修好后重发）。曾有无条件写 PUBLISHED 的谎报 bug，5 平台全失败也记成功。
- **最后一步卡在第三方（非代码）**，三类原因要分开看：
  1. 抖音 `69c92aac...` / 快手 `69c92af5...`：**账号掉线 `status=2`**（发布要求 status=1），需到蚁小二重新扫码授权。
  2. 头条号 / 小红书：**403「流量不足以本次发布」** —— 蚁小二套餐额度耗尽（第三方服务费用，与「平台不做商业化」无关，用户自己的分发账号套餐）。
  3. 哔哩哔哩：`B站准备失败: Locator.set_input_files: Timeout` —— B站走 yxer 内置本地客户端上传通道，超时。
- 查账号在线状态：`HOME=/root YIXIAOER_PROJECT_DIR=/opt/yxer-project/yixiaoer-skill-3.2.20 /usr/local/bin/yxer accounts`（`platformName` + `status`）。代码里已加发布前预检 `onlinePlatforms()`。
- **蚁小二错误信息在 stderr**：`extractYxerError` 必须支持"再抠一层"（error.message 本身可能是一坨 JSON）+ 附 `details`，否则落库是 500 字 JSON 没法看。
- **纯 curl 跑通姿势**（比浏览器稳，可复用）：`curl -c lc.txt -X POST -d "username=admin&password=XXX" http://127.0.0.1:18090/merchant/login`（302 成功，无 CSRF）→ 打 `/merchant/api/ai/pipeline/*`。Git Bash 的 `/tmp` 对 Windows python 不可见，脚本里用相对路径。
- 本地无 bcrypt 时用 managed venv：`C:\Users\Administrator\.workbuddy\binaries\python\envs\default\Scripts\python.exe`（已装 bcrypt）。

## 关键表名（易记错，2026-10-11 实测更正）
- **内容生产流水线表 = `lc_ai_content_pipeline`**（`lc_content_pipeline` **不存在**，报 1146）。字段：task_id/status/current_step/mode/title/step1_output…；
  「立即执行」产出落这里，status=REVIEW + current_step=1 + mode=STEP_REVIEW，可在流水线页继续人工审核。
- 自动化任务与执行历史共用 `lc_agent_task`：定义行 status ∈ SCHEDULED/PAUSED/RUNNING，执行行 status ∈ COMPLETED/FAILED
  且 title 前缀 `[立即执行]`、triggered_by=manual-run。SQL **不按门店过滤**（任何门店都能看到全部行）。
- AI 配置在 `lc_saas_config`，键：`ai.api_key` / `ai.api_url`（ark 火山）、`ai.omniroute.*`、`ai.video.*`（doubao-seedance）、`ai.brand.*`、`ai.enabled.products`。改配置前先 `SELECT config_key FROM lc_saas_config WHERE config_key LIKE 'ai.%'`，**别自造键**。

## 真跑事实（2026-10-11 20:27，用户授权过的一次）
- 自动化页点「立即执行」→ 22 秒返回，真实调用火山 ark 大模型生成第 1 步选题，产出流水线号 `CP819056A7`。
- ⚠️ 执行历史「结果」列目前显示 **「消耗 0 tokens」**：`tokens_used` 恒写 0（未接真实 token 统计），
  形同假数据。应改为显示**耗时**（`output_content` 已有「耗时 Xs」）。**待用户点头再改**。
- 演示数据行：`lc_agent_task` id=1（title 含「演示数据，可删除」）+ id=2（真跑执行记录）。用户可自行在页面删除。
