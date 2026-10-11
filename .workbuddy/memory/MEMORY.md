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
- 生产环境：`121.229.160.2:5366`，SSH key `C:\Users\Administrator\.ssh\lenscabin_5366_key`，MySQL `lenscabin_com`（账号/密码同库名，**root 用不了**）。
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
