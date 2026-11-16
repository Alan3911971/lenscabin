# LensCabin 项目长期记忆（2026-10-30 精简重写）

## ★ 2026-11-16 23:05 交接（换账号，必读，覆盖 11-13 版）

- **接手第一步（与铁律一致）**：真读项目根五件套（`规矩文档.txt`、`踩坑日志.md`、`共享记忆.md`、`知识图谱.md`、`工作面板.md`——先看「下次开工从这里挑」）+ `运维接入与发版规范.md` / `运维手册.md`，要 `wc -l` + `sha256sum` 比指纹，别只扫标题。有未完成项直接接着做，别反问用户。
- **当前第 1 件事：发版待命（不是写代码）**。11-15~11-16 三批 App 业务闭环补全**全部代码就绪、已提交、已双推、未发版**：P0×4（收款流水/发货/售后审核/加工推进）+ P1-1/2/3/4（取镜签收/入库确认/盘点完成/会员储值/试戴建档）+ P2-4（出库类型下拉+PROCESS_USE）。**jar `778f359f12a05fe3fca0552465c2efce7616103fa761943af725ad18ccea437d`**（97,698,784B，11-16 00:32，已 `javap`/`unzip -p` 验真含新方法与模板）。静态层版本戳 `20261116a`（app-core 6 处 / page-members / page-tryon / page-erpnew + goods.html）。门禁唯一 FAIL 是「不在发布窗口」。
- **发版触发（规矩 292，别自作主张）**：只认用户**正式通知**；窗口只做否决（工作日 20:00-23:00）。用户通知时：门禁 `APPROVED=1` 放行 → jar 先传 `/tmp` 再 `deploy_merchant.sh` → 静态层传 `/www/wwwroot/lenscabin.com/storeapp`（先备份 `storeapp.bak-<yyyyMMdd-HHMMss>`）→ 带 session curl 验 HTTP 码 → 写发版记录。
- **11-15 已上线**：08:47 门店端测试说明状态清除；PC 端门店归属收口 `LC-PC-STORESCOPE-1113`（11-15 11:51 窗口外 APPROVED=1，jar `ff382083…`）。App 端 6 个 AI 屏是 11-13 上线的。
- **新增必看坑**：`2026-11-15-05`（`mvn | tail` 的 `$?` 是 tail 的退出码，必须 pipefail+日志文件）/ `-06`（`MerchantProduct` 无 storeId，门店库存查 `StoreProduct`）/ `-07`（`recharge()` 读-改-写竞态，加钱必须原子 UPDATE+IFNULL）/ `-08`（充值幂等键在开弹层时生成，成功后重拉余额）。
- **新公共口径（写代码前先看）**：① 收款流水 `lc_payment_record.platform` 白名单 `WECHAT/ALIPAY/CASH/CARD`，**BALANCE 不写**（充值时已确认，消费再记=算两次）；充值 `RCG-` 前缀、开单 `STORE-` 前缀。② App 新「按门店取数/写数据」一律引 `MerchantAppContext.currentStoreId()`（null 即 fail，禁止回落默认店）+ PC 侧 `AiAutomationQueryService#resolvePcStore` + `MerchantRoles.STORE_ROLES`。③ `split` 与 `split-src` 双目录必须同步（测试读 `split-src`，只改 `split` 会假红）。
- **git**：NAS 已到 `e09f1378`（交接提交在内）；**GitHub 只到 `692db46f`，欠 1 条交接提交**——本机代理 502 推不动（与 11-13 同症状），网络恢复后 `git push origin main` 补推。工作区 3 个脏文件（`_build_v2/out/login.html`、miniapp 两个 config）是构建/私有配置残留，非本轮改动，未提交。
- **下轮固定清单**（不要再问要不要做）：发版（见上）、`LC-APP-PIPELINE-1115` 内容流水线 App 化（最后一个 P1，需 2 个接口+接回 s-pipe 屏+首页计数换口径）、真机验收 6 条（发版后：充值 ¥500 对账/试戴建档/发货/售后/加工/入库盘点）、mod-admin 两个 role 入口、无 session 回调三处、`WechatPayController:67` 定价硬编码、第 3 批 App 屏（营销 9+装修 4+系统 7）。
- **用户偏好（必须遵守）**：不主动推进密钥轮换/擦除类安全项（11-10 明确取消）；交付不要弹屏、不自动开预览面板，只在文字里给路径与结论；审美负反馈=做减法。

## ★ 2026-11-13 交接（换账号，必读）

- **接手第一步**：读项目根 `工作面板.md` 第一节「下次开工从这里挑」→ 当前第 1 条是 `LC-PC-STORESCOPE-1113`（P0，进度 90%）：PC 端门店归属收口**已开发完成、未上线**，等 20:00-23:00 窗口 + 用户正式通知（规矩 292）。jar 已就绪 `ff382083a95af18d58ec3dd32d87c43954d5906fcd730fd6b0295a4318015003`（97,685,831B），门禁唯一 FAIL 是禁止发布时段。
- **今天已上线**：① 08:47 门店端测试说明状态清除；② 13:05 App 端 6 个 AI 屏接真数据（jar `4f241cb4…f386b9`，静态层 9 文件，备份 `storeapp.bak-20261113-130057`，commit `f38ae312`）。
- **新增三条必看坑**：2026-11-13-08（收口=全族扫描，读写分开清点，写入口不止 HTTP 参数）/ -09（门禁只验 jar 存在+sha，不验产物是否含最新源码，只跑 mvn test 不 package 会绿着放旧包）/ -10（`Set.of().contains(null)` 抛 NPE）。
- **新增公共底座**：`AiAutomationQueryService#resolvePcStore`（PC 门店归属唯一权威）+ `config/MerchantRoles.STORE_ROLES`（4 个角色写入口共用）+ `MerchantExceptionHandler` 的 ISE→409 出口。新写任何「按门店取数」的接口，一律引这两处，别再自造回落。
- **git**：NAS 已到 `8b476b1e`；GitHub 只到 `2cbc594f`（本地代理 502，最后一条 docs 提交没推上去，网络恢复后 `git push origin main` 补推）。
- **下轮固定清单**（不要再问要不要做）：mod-admin 两个 role 入口、无 session 回调三处（支付回调/发布器心跳/扫码槽位）、`WechatPayController:67` 定价硬编码、视图 409 分流、`flowStoreId` 读 IDOR、App 6 屏真机 MANAGER 验收、第 3 批 App 屏（营销 9 + 装修 4 + 系统 7）未开工。

## 0. 开工铁律
- **不得编译部署（除非用户明确授权）**；**不得整页重写用户已有页面**，只做增量（保留 DOM/样式/函数名）。流程：静态预览 → 用户确认 → 合并 → 编译 → 部署。
- 进会话先读项目根五件套+面板：`共享记忆.md`、`规矩文档.txt`、`踩坑日志.md`、`知识图谱.md`、`工作面板.md`（先看「下次开工从这里挑」，有未完成项直接接着做，别反问用户做什么）。要真读（wc -l + sha256sum 比指纹）。
- 工作记忆（`.workbuddy/memory/`）≠ 共享记忆：事实/教训必须落到项目根三件套+工作面板，别的会话才能 grep 到。
- 编译锁 `%TEMP%\lenscabin_build.lock`（用完必删）。任务板 `task_board.lenscabin.json`（完成置 done + notes）。
- 记账顺序：开发→用户确认→踩坑日志→共享记忆→知识图谱→规矩文档→git→GitHub+NAS 双推→报告。
- 引用坑号必须带体系标识：日期系 `坑 2026-10-22-31`，流水系 `坑 #13`~`#28`（`#27` 故意空缺）。禁止简写「坑 26」。

## 1. 产品红线
- 内容分发模块：纯分发（生产→审核→发布→回流）；**商业化整套不做**（点数/流量包/购买/充值/续费/额度字样禁用）。平台只 6 个：抖/快/小红书/B站/头条号/视频号。走官方 OAuth+Agent，不做蚁小二本地客户端（WS 30020~30030）与爬虫授权通道。
- token 商业化（AI 试戴+GEO）照常：复用 `lc_store_quota_model`，`agent_type=GEO`，SaaS 直销，合同收款线下；套餐 A/B/C 只是档位标记。
- 扣费必须原子 UPDATE（`balance>=?`，影响 0 行即拒绝，不许负余额）。
- GEO 口径：提及率/推荐率标「API 口径采样值」，不承诺必被推荐。

## 2. GEO
- 入口 `/merchant/ai/geo`；`MerchantGeoController`（JdbcTemplate，**不建 JPA 实体**，ddl-auto=update 会反向改表）；视图名写 `ai/geo-xxx`（prefix 已含 merchant/），片段 `~{ai/geo-frag :: ...}`。
- 巡检：Java 单线程池串行 → Python `geo_probe.py` → 原子扣费 → 回写批次。11 张 `lc_geo_*` 表。
- 硬坑：① `lc_geo_inspect_result` **无 deleted 列**；② 列名 `agent_type` 非驼峰；③ `tryon_count` NOT NULL 无默认，INSERT 必给 0；④ `ROW_COUNT()` 须与 UPDATE 同连接；⑤ `competitor_hits` 依赖 `lc_geo_competitor` 有名单；⑥ 时间字段先 `String.valueOf` 再截位；⑦ 提及率 0% 是真实结论不是 bug。
- Key 在 `/opt/lenscabin-ai-publisher/llm_keys.json`（不进 git），`llm_config.py` 读。火山必须用 `ep-xxxx` 接入点。MiniMax 走 `ai.omniroute.*`，model 必带前缀 `minimax-cn/MiniMax-Text-01`，**通道不可并发（poolSize=1，>15s 504）**，串行限速 + `max_tokens=512`，失败不扣费。

## 3. 架构/运维
- 四服务 systemd unit（Restart=always）：8081 site-api / 8090 merchant / 8092 tryon / 8089 admin。应用日志统一在 **`/opt/lenscabin/logs/lenscabin-<服务>/spring.log`**（按天轮转 `.gz`；merchant 的 `logs/` 这层不能漏，漏了就是 `/opt/lenscabin/lenscabin-merchant/` 不存在）。`/opt/lenscabin/logs/merchant.log` 与根目录 `mod-merchant.log` **都是历史遗留、早已停写**，别用。journald 也在但 `/var/log/journal` 不存在（volatile，重启即丢）⇒ 查历史用文件日志，查刚才那次 restart 的原始 stdout 用 `journalctl -u lenscabin-<服务>`。坑 #146。
- 新域名 SSL 必加 ACME location（`location ^~ /.well-known/acme-challenge/ { root /www/wwwroot/<域名>; }`），否则服务挂时续签死循环。续签靠 crontab `0 3 * * * certbot-renew.sh`，无 systemd timer。
- **接入（2026-10-29 改版）**：SSH `ssh tycloud`（root@121.229.160.2:**8036** + `~/.ssh/tycloud-deploy.key`）；旧 5366 与旧密钥已废；宝塔面板 5368（**本机不通，云安全组拦**）。SSH 必带 `-o HostKeyAlgorithms=+ssh-rsa -o PubkeyAcceptedAlgorithms=+ssh-rsa -o KexAlgorithms=+diffie-hellman-group1-sha1`。scp 不可用 → `ssh ... "cat > /tmp/x" < 本地文件`。Windows 写的 .sh 传前转 LF。**2026-11-09 本机实测**：这台的 `~/.ssh/config` 只有别名 `lenscabin`（同 IP:8036，密钥 `lenscabin_5366_key_recovered`），`ssh tycloud` 报 Could not resolve hostname —— 别按记忆里的别名硬连，先 `grep -i '^Host' ~/.ssh/config` 看真源再连（宿主名 `ecm-171f` 与记忆一致，是同一台）。
- MySQL：用户 `lenscabin_com`（**非 root**），库同名；密码取 `ssh ... "cat /root/mysql_pw_20261022.txt"`。同名账号有 `@localhost` 与 `@127.0.0.1` 两个，轮换需改两处。MySQL 5.7：无 REGEXP_REPLACE / ADD COLUMN IF NOT EXISTS。
- 部署：`mvn -Pprod -DskipTests -pl mod-merchant -am package` → 传 jar（~97MB）→ `deploy_merchant.sh`。**部署前比对类清单** `unzip -l | awk '{print $4}' | grep '\.class$' | sort` + `comm -13 new old`。**新页面上线必须带会话 curl 一遍 HTTP 码**（先 curl -c 登录，否则 302）。
- 改模板以**生产 jar 内版本**为基线（`unzip -p`）；mod-merchant 是 fat jar，会遮蔽 mod-ai-agent 同名模板。
- 本机 JDK 只能用 `D:\devtools\jdk`。浏览器实测用**生产内 Playwright**（`/root/.cache/ms-playwright/chromium-1223` + `DISPLAY=:55` + `--no-zygote`）。

## 4. 关键表
- 流水线 `lc_ai_content_pipeline`（`lc_content_pipeline` 不存在）。
- 自动化任务+执行历史共用 `lc_agent_task`：定义行 SCHEDULED/PAUSED/RUNNING，执行行 COMPLETED/FAILED 且 title 前缀 `[立即执行]`。SQL 不按门店过滤。
- AI 配置 `lc_saas_config`：`ai.api_key`/`ai.api_url`、`ai.omniroute.*`、`ai.video.*`、`ai.brand.*`、`ai.enabled.products`（改前先 SELECT，别自造键）。
- 发布台账 `lc_ai_publish_task`。

## 5. 发布链路
- `publish_status ∈ PUBLISHED/PARTIAL/FAILED/MANUAL/NO_PLATFORM`；只有真发出去才 PUBLISHED，全失败保持 COMPLETED 便于重发。
- 三类第三方阻塞：抖/快账号掉线 status=2 需重扫码；头条/小红书 403「流量不足」=蚁小二额度耗尽；B站 `Locator.set_input_files: Timeout`。
- 查账号：`HOME=/root YIXIAOER_PROJECT_DIR=/opt/yxer-project/yixiaoer-skill-3.2.20 /usr/local/bin/yxer accounts`；错误在 stderr。

## 6. UI/交付偏好
- **审美负反馈 = 做减法**（用户说「狗皮膏药」时去掉底框/标签只留纯色图形）。深色头部图标：纯白 > 描边盒；定宽图标要显式 margin-right。
- 小程序昵称三级：后台 name → 微信 nickname → `LensCabin会员+尾号`；登录不得用微信昵称覆盖 name。
- 延续会话先 `git log --oneline -8` + `git status` + grep 磁盘，别重做已完成的活。
- **交付不要弹屏/不要自动打开预览面板**，只在文字里说明路径与结论（用户原话「不要弹屏出来」）。
- grep 结果不许 `| head` 截断就下结论（曾误报「PC 无会员中心页」）。
- 小程序上传：本机打 tgz（排除 node_modules，结构 `lenscabin-platform/...`）→ 生产 `server_upload_run.py`（Windows venv 在 `Scripts/` 非 `bin/`）。UPLOAD_OK ≠ 线上生效，需用户 mp 后台提审。

## 7. 数字员工成本（2026-10-30 首批 production 样本，n=2）
- **单 run ¥0.21~0.31（2,084~3,079 token，均值 ¥0.26）**，1~2 轮即 FINAL。A1 OPERATIONS 2 轮 3,079；D2 MARKETING 1 轮 2,084。
- **静态模型 `_tools/agentcore_cost_model.py` 是上界**（4 轮满跑 ¥2.37），高估 **7.7 倍**，不能当预算预期。
- **成本由固定 prompt 主导**：system+few-shot 每轮全量重发（MARKETING ~837 token/轮 vs OPERATIONS ~340）→ 单轮越界问题比两轮诊断首轮更贵。降本砍固定段，不砍轮数。
- **熔断与计费不同源**：`budget.charge(reply.length()/4)` → A1 记 227/实 3,079（13.6×）、D2 记 26/实 2,084（**80×**）。属正确性缺陷，优先于降本。
- 采样：`_tools/run_agent_eval.py <编号>`，凭据走 `LC_EVAL_USER`/`LC_EVAL_PWD`（**不入库**）。**n≥20 才谈均值/p95，之前不做改造。**

## 8. 判据速查（别重复踩）
- **钱相关必须四方对齐**（规矩 239）：`balance` 减少量 = `total_consumed` 增量 = 流水 `model_tokens` 增量 = 该笔记账值，同事务窗口取。**`updated_at` / 守恒式 / binlog 语句都是「两种情形同结果」的伪证据**（JPQL 批量 UPDATE 不触发 `@PreUpdate`）——坑 2026-10-30-12/#133。
- **凭据靠指纹不靠文件名**（规矩 240，2026-10-31 复核更正）：**只用 `ssh tycloud`**（config 已配 8036 + `~/.ssh/tycloud-deploy.key` + IdentitiesOnly；**别名以本机 config 为准**——2026-11-09 这台是 `lenscabin`，见 §3），**禁显式 `-i`**（`-i` 覆盖 config，我曾因此用个人钥登 root，坑 #143）。指纹：`tycloud-deploy.key`=`jdqfsrQOH4t…pZyl3c`✅附录D / `fastadmin_deploy_key`=`iF8fSaKp…MkLxX0`❌ / `id_ed25519`=`LJ0h9ZGq…u1/E`❌个人。三把注释都写 `root@ecm-171f` 但不是同一把。Windows 下 chmod 无效，用 `icacls /inheritance:r /grant:r "$env:USERNAME:F"`。MySQL 用 `mysql --defaults-file=/root/.my.cnf`（口令文件路径会变）。
- **动生产前必过门禁**（规矩 248）：`bash scripts/pre-deploy-verify.sh`，FAIL>0 不许动手；窗口=工作日 20:00-23:00（库变更 22:00-23:00），越窗需 `APPROVED=1` + 批准人。一次只做一类变更（§1.2）。新包先传 `/tmp` 再落位。
- **窗口 ≠ 发版许可**（规矩 292，2026-11-05 用户纠正）：上线唯一触发条件是**用户正式通知**；窗口只做否决（不在窗口内不许发，在窗口内不代表可以发）。禁止写「待 XX:00 窗口发版/到点执行」这类把时间当触发器的措辞。
- **样本洁净度**：`est_tokens < 策略最小 max_tokens(256)` ⇒ 调用方压参数 ⇒ 不可作成本口径（坑 #126）。
- **配置真源三问**：哪台机哪个路径 / 容器实际挂载的是不是这份（`docker inspect` Mounts）/ 有无 tenant+version 区分样例与生产。

## 视频检测能力（2026-10-31 实测，推翻此前"生产无法检测 mp4"的结论）

- **生产能直接解码 mp4**：OpenCV（`cv2`）可打开 `/opt/lenscabin/uploads/ai/videos/<storeId>/<yyyyMMdd>/<md5>.mp4`
  （实测 241 帧 / 24fps / 竖屏 1088x1920 与 720x1280）。**不必装 ffmpeg**，OpenCV 自带解码器。
- **视频真实路径带 store 目录那层**：`/opt/lenscabin/uploads/ai/videos/1/20261008/xxx.mp4`。
  之前搜 `videos/*.mp4` 找不到就是因为漏了 store 层。
- **OCR 可用**：`tesseract 4.1.1`，语言包 `chi_sim / chi_tra / eng` 齐全；`PIL 11.3.0`、`cv2` 也在。
- **判据：必须按置信度过滤 raw stdout**。直接读 stdout 会吐出一堆乱码
  （如 `加if\swNy\*i*X"ee.a、AWTR1`），那是把背景当字识别了。
  正确做法：`-l chi_sim --psm 6 tsv` 后读 `conf` 列，只保留 `conf >= 60` 的词。
  实测 8 帧采样，可信词数 0~3 且全是「一」「入」这类单字 ⇒ **现有视频确实没有烧录字幕**。
- **结论**：视频线的「无字幕」扣分是真实结论，不是"检测能力缺失导致的假警报"。
  下一步若要做字幕检测，走 cv2 抽帧 + tesseract TSV 置信度过滤这条路，不需要装任何东西。

## 用户明确偏好（2026-11-10 23:37，必须遵守）

- **「不要总是改密钥，取消这个」**：不再主动推进/反复提醒密钥轮换、git 历史擦除、密钥清理复扫；`LC-SECRETS-1110` 已取消，SEC-1028-001 里的密钥待办同样不主动推进。除非用户明确重新提出，否则不要把它列进「需要用户做什么 / 下一步」。已完成的 HEAD 脱敏提交保留不回退。
- 安全类发现给一次结论即可，不要每回合挂在待办里催。
