# LensCabin 项目长期记忆（2026-10-15 精简重写）

## 0. 开工铁律
- **不得编译部署，除非用户明确授权**；**不得整页重写用户已有页面**，只做增量（保留 DOM/样式/函数名）。先出静态预览 → 用户点头 → 合并 → 编译 → 部署。（2026-10-08 违规重写 pipeline.html 教训）
- **开工前必读五件套 + 面板**（`D:\workspace-java\lenscabin-platform\`）：`共享记忆.md`、`规矩文档.txt`、`踩坑日志.md`、`知识图谱.md`、`aoci.code.txt`（太大可 grep）、**`工作面板.md`（第 6 件，2026-10-27 起，规矩 161：先看「下次开工从这里挑」，有未完成项直接接着做，别反问用户做什么）**。要真读，不用 memory 摘要代替。
  - 2026-10-15 指纹：共享记忆 `4a8a1e27`/1559行、规矩 `79b53109`/599行（已 61 条）、踩坑 `0f005044`/1791行、知识图谱 `e9261772`/924行（被别的工作流扩过——指纹每次会话对比即可知有没有人改过）。
  - **必走**：进会话先 `ls` 仓库根 → `wc -l` + `sha256sum` 4 文件 → `cat`/`Read` 完整读 → 与历史指纹对比 → 才知道改了啥。
  - **血泪**：13:17 把 `.workbuddy/memory/2026-10-15.md` 当成"共享记忆"补，13:30 用户点名才发规矩 12 漏走两步，**工作记忆 ≠ 共享记忆**。
- **工作记忆 ≠ 共享记忆**：`.workbuddy/memory/YYYY-MM-DD.md` 只服务本会话上下文回查；**事实/教训/链路必须落到项目根的 `共享记忆.md` / `踩坑日志.md` / `知识图谱.md`**（别的工作流能 grep 到、人类维护能看到）。教训只写工作记忆 = 别的会话看不到 = 没记（规矩 25）。
- **编译锁**：`%TEMP%\lenscabin_build.lock`，获取=写入「名+时间」，用完**必须删除**。多会话协作，另一个会话（`Hermes`）可能同时在编同一个 jar。
- **上传前查+登记任务板**：`task_board.json`（旧）与 `task_board.lenscabin.json`（新，含 notes）。完成置 done 并在 notes 写通知。
- 记账顺序：开发 → 用户确认 → 踩坑日志 → **共享记忆（项目根的，不是工作记忆）** → 知识图谱 → 规矩文档 → git 提交 → GitHub+NAS 双推 → 报告。
- **引用「坑 N」必须带体系标识（2026-10-27 定，规矩 160）**：踩坑日志有**两套编号且数字重叠**——日期系 `坑 2026-10-22-31`（按当天第几坑、跨天从 01 重算）与流水系 `坑 #13`~`#28`（连续累加），都覆盖 13~26。写进共享记忆/知识图谱/规矩时**禁止简写成「坑 26」**（同一句已指错过两件事：10-22 的"上传前 diff"与 10-24 的"公网 CDN 慢"）。日期系写完整、流水系带 `#`。**`坑 #27` 是故意跳号留下的空缺**（为避开日期系 2026-10-22-27），别补写也别当丢条目。追新坑号前必须先 grep 现有编号。

## 1. 产品边界（用户明确，长期有效）
### 内容分发/发布模块
- 要纯分发：生产 → 审核 → 多平台发布 → 数据回流。
- **商业化整套不做**（模块级红线，非全站）：账号点数、流量包、资源条、购买/充值/续费弹窗、支付、额度卡。UI 禁出现「额度/购买/充值/续费/点数/流量包」字样。自用工具不转售。
- 不做本地客户端发布（蚁小二 WebSocket 30020~30030 + IndexedDB），走官方 OAuth + Agent；不做爬虫授权通道（`accountType:0`）。
- 平台只做 6 个：抖音/快手/小红书/B站/头条号/视频号。

### token 商业化（AI 试戴 + GEO，2026-10-13 拍板）
- 门店 token **向 SaaS 后台购买**（按 AI 试戴模式）。上面那条红线是模块级的，AI 试戴与 GEO 照常计费。
- 三决策：① 复用门店池 `lc_store_quota_model`（不建新账户，与试戴共用余额，记 `agent_type=GEO`、`source=GEO_PROBE/GEO_ARTICLE/GEO_REPORT`）；② SaaS 后台直销（`seller_type=SAAS`，绕过工厂、不扣工厂批发池）；③ 合同收款走线下，签约后 SaaS 手工充 token。
- 套餐 A/B/C = 服务档位标记（不计费）；token = 运行闸门（余额 0 拒绝执行）。
- 额度体系：SaaS `/admin/quota/*`（定单价 `quota.model.price` 默认 0.0001 元/token、批发充值、门店直充、报表）；工厂 `/merchant/*`；门店 `/admin/store/quota/*`。
- **扣费必须原子 UPDATE**：`UPDATE lc_store_quota_model SET balance=balance-?, total_consumed=total_consumed+? WHERE store_id=? AND balance>=?`，影响 0 行即拒绝，不允许负余额。

### GEO 套餐与信源
- GEO 套餐 A/B/C **收款走合同不进系统**，系统内只留档位标记。
- 信源 6 类全纳入（媒体号/行业站/问答/公众号/白皮书/短视频），清单 `_geo/_geo_source_catalog.json`。
  ★ 两套清单不合并：`_platform_catalog.json`=发布通道（6 平台）；`_geo_source_catalog.json`=GEO 信源（喂 RAG）。
- **口径红线**：提及率/推荐率一律标「API 口径采样值」，不得写成「用户在 App 里问就能看到」，不承诺必被推荐或成交。

## 2. GEO 模块（已上线生产）
- 入口 `https://lenscabin.com/merchant/ai/geo`；8 模板 `mod-merchant/.../templates/merchant/ai/geo-*.html` + 公共 `geo-frag.html`；后端 `MerchantGeoController`（**JdbcTemplate，不建 JPA 实体**——ddl-auto=update 会反向改表）。
- 11 张 `lc_geo_*` 表 + token 增量列已上生产（备份 `/opt/lenscabin/backup-db/bak_geo_ddl_20261013_1055.sql`）。
- 巡检链路：Java 触发（单线程池串行）→ Python `geo_probe.py` → 原子扣费 → 流水带 `geo_project_id` → 回写批次。
- 「GEO 效果监测」`/merchant/ai/monitor` 已接真实接口 `/merchant/api/geo/monitor`。**无采集通道的指标返回 null、前端显示「— 暂无数据采集通道」**，绝不拿占位数字冒充（当前无通道：平均排名、曝光、活动监测）。
- **2026-10-13 19:45 完整测试全绿**：8/8 页面 200、14/14 接口、写闭环通过、第 3 轮真巡检 run_id=7（2641 token、流水 148、余额 1,956,154、diff=0）、生产内 Chromium 零 console 错误。备份 `bak-20261013-190307`，提交 `48e3dfd`。
- 提及率/推荐率连续多轮 **0%** 是真实结论（试镜仓未被模型提及），别当 bug 修。

### GEO 硬坑（写代码前必看）
1. `lc_geo_inspect_result` **没有 `deleted` 列**（其它 GEO 表有）→ 相关 SQL 不能加 `deleted=0`。写 GEO SQL 前先 `SHOW COLUMNS`。
2. `lc_quota_consumption` 列名是 **`agent_type`**（下划线）非驼峰。
3. **`tryon_count` NOT NULL 无默认**，INSERT 必须显式给 0（否则 1364）。
4. **`ROW_COUNT()` 必须与 UPDATE 同连接取**，跨连接返回 -1 会误判扣费失败（实际已扣）。
5. 巡检结果 `competitor_hits` 依赖 `lc_geo_competitor` 有名单，否则恒为 `[]`。
6. 时间字段先 `String.valueOf(o)` 再截位，防 LocalDateTime 喂 SimpleDateFormat 抛 500。
7. 控制器视图名写 `ai/geo-xxx`（prefix 已是 `classpath:/templates/merchant/`），写 `merchant/ai/...` 会拼两次 → 全 500。模板片段写 `~{ai/geo-frag :: ...}`。

### 大模型配置
- 四家 Key 统一在 `/opt/lenscabin-ai-publisher/llm_keys.json`（不进 git），由 `llm_config.py` 读取（json→环境变量→火山硬编码）。wenxin 需 `api_key`+`secret_key`。新增模型只改 `llm_config.PROVIDERS`。
- 火山：裸模型名已停用，必须用 `ep-xxxx` 接入点 ID。
- **MiniMax**：走 SaaS 的 `ai.omniroute.*`（lingdie.com:20128），库里没任何键名带 minimax。Python 侧 model 固定 `minimax-cn/MiniMax-Text-01`（**必须带 provider 前缀**）；默认 `high-availability` 会路由到带英文 think 的 M2.7 吃光 max_tokens，`thinking:disabled`/`enable_thinking:false` 均无效。
- **MiniMax 通道不能并发**：中转站 `poolSize=1`，排队超 15s 即 504。必须串行限速、`max_tokens=512`。**调用失败不扣费**。

## 3. 关键架构事实
- **★ 四服务与守护（运维必查，2026-10-15 补齐 admin unit）**：8081 site-api / 8090 merchant / 8092 tryon / **8089 admin** 全部有 systemd unit（`lenscabin-api|merchant|tryon|admin.service`），都 `Restart=always RestartSec=10`。admin unit ExecStart 复用 `start_admin.sh` 的 JVM 参数（`-Xms256m -Xmx768m -Dserver.address=127.0.0.1 -Dspring.profiles.active=admin-prod -jar /opt/lenscabin/mod-admin.jar --spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml`），日志走 `StandardOutput=append:/opt/lenscabin/logs/admin.log`。`start_admin.sh` 仍保留作手动应急。**杀进程验证 Restart=always 已通过**（12s 拉起）。
- **★ saas.lenscabin.com 证书（2026-10-15 修）**：`saas.lenscabin.com_ssl.conf` 原来**缺 ACME location**，`location /` 把 `/.well-known/acme-challenge/` 也反代 8089 → 服务挂时 certbot 续签必失败（502 unauthorized）→ 死循环。已注入 `location ^~ /.well-known/acme-challenge/ { root /www/wwwroot/saas.lenscabin.com; }`。**新域名照此模板配**。
  - 续签命令**必须显式带验证器**：`certbot certonly --cert-name <域名> --webroot -w /www/wwwroot/<域名> --non-interactive --agree-tos --expand`（只给 --cert-name 报 Missing flags）。
  - 无 `certbot.timer`（非 systemd 安装）。自动续期靠 **crontab `0 3 * * * /usr/local/bin/certbot-renew.sh`**（renew --quiet + 拷宝塔 cert 目录 + nginx reload），它一直存在，别重复造。
- **★ 接入参数已于 2026-10-29 改版（旧写法会导致连不上/锁死，2026-10-30 实测复核）**：SSH 端口 **5366 → 8036**，旧密钥（`lenscabin_5366_key` / `prod_deploy_key` / cloud_key / bt_key）**已吊销**，正确别名 `ssh tycloud`（= `root@121.229.160.2:8036` + `~/.ssh/tycloud-deploy.key`，且 SSH 密码登录已关闭）。**8036 是 SSH，不是宝塔面板**；面板在 **5368**（`https://121.229.160.2:5368/696120cf`）。fail2ban sshd jail 覆盖 `22,5366,8036`（旧记忆说"管不到 8036"是错的）。
  △ 2026-10-30 07:58 从本机实测：**8036 通且返回 `SSH-2.0-OpenSSH_8.7` 头**；**5368 从本机不通（TCP 超时）**，边界在云安全组（机器内 firewalld 放行 ≠ 云安全组放行）。
- 生产：`121.229.160.2:8036`，SSH key `~/.ssh/tycloud-deploy.key`（**旧 `C:\Users\Administrator\.ssh\lenscabin_5366_key` 已废**）；**生产 MySQL 用户名 = `lenscabin_com`**（**不是 root**，用 root 报 `ERROR 1045 Access denied`），**密码已于 2026-10-22 轮换，不再写进任何记忆/文档**——现从服务器取：`ssh ... root@121.229.160.2 "cat /root/mysql_pw_20261022.txt"`（root-only 600）。△**同名账号有两个 host：`lenscabin_com@localhost` 与 `@127.0.0.1` 是两个独立账号**；CLI 走 socket 命中 localhost，JDBC 写 localhost 实际走 TCP 命中 127.0.0.1，轮换必须两个都改（详见踩坑日志坑 2026-10-22-14）。库名也是 `lenscabin_com`（**用户名与库名同名**）。标准写法：`PW=$(ssh ... "cat /root/mysql_pw_20261022.txt") && mysql -ulenscabin_com -p"$PW" lenscabin_com`。**MySQL 5.7**：无 `REGEXP_REPLACE`、无 `ADD COLUMN IF NOT EXISTS`。
- 对外入口 `https://lenscabin.com/merchant/`（nginx 反代 127.0.0.1:8090）；8090 只监听本机。宝塔 `https://121.229.160.2:5368/696120cf`。
- 日志 `/opt/lenscabin/logs/lenscabin-merchant/spring.log`（**不是** `mod-merchant.log`）。
- 部署：`mvn -Pprod -DskipTests -pl mod-merchant -am package` → 上传 `mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar`（~97MB，~4.5min）→ `bash deploy_merchant.sh`（自动备份 `bak-<ts>`）。全项目 clean 会挂，只编 `-pl mod-merchant -am`。
- **部署前必比对类清单**：`unzip -l jar | awk '{print $4}' | grep '\.class$' | sort`（两边都 `export LC_ALL=C`）→ `comm -13 new old` 查丢失。抢救的 class 存 `\_rescued_classes\`。
- **★ 新增页面上线后必须带会话 curl 一遍 HTTP 码**：类清单不丢类 ≠ 页面能打开（2026-10-13 GEO 7 页全 500 就是这么漏的）。curl 会被登录过滤器 302，需先 `curl -c` 登录。
- 改模板前以**生产 jar 内版本**为基线（`unzip -p`），别拿本地 .bak/HEAD 当基线。mod-merchant 是 fat jar，会遮蔽 mod-ai-agent 同名模板。
- **本机 JDK 只能用 `D:\devtools\jdk`**：PATH 里 `C:/tools/jdk-17.0.12+7` 缺 `lib/modules`，报错但**退出码 0 无 stderr**，会伪装成检查通过。
- **SSH 必须带** `-o HostKeyAlgorithms=+ssh-rsa -o PubkeyAcceptedAlgorithms=+ssh-rsa -o KexAlgorithms=+diffie-hellman-group1-sha1`（否则 `Connection reset by peer`，像认证失败实为算法协商失败）。**scp 走 SFTP 不可用**，用 `ssh ... "cat > /tmp/x" < 本地文件`。
- Windows 写的 `.sh` 传 Linux 前先转 LF（`\r\n`→`\n`），否则 `$'\r': command not found`。
- 浏览器实测用**生产内 Playwright**（`/root/.cache/ms-playwright/chromium-1223/...` + `DISPLAY=:55` + `--no-zygote`），本地 agent-browser 常 SIGTERM。

## 4. 关键表名
- 流水线 = `lc_ai_content_pipeline`（`lc_content_pipeline` 不存在）。
- 自动化任务与执行历史共用 `lc_agent_task`：定义行 SCHEDULED/PAUSED/RUNNING，执行行 COMPLETED/FAILED 且 title 前缀 `[立即执行]`。SQL 不按门店过滤。
- AI 配置在 `lc_saas_config`：`ai.api_key`/`ai.api_url`(ark)、`ai.omniroute.*`、`ai.video.*`、`ai.brand.*`、`ai.enabled.products`。改前先 SELECT，**别自造键**。
- 发布台账 `lc_ai_publish_task`。

## 5. 发布链路事实
- `publish_status ∈ PUBLISHED/PARTIAL/FAILED/MANUAL/NO_PLATFORM`；**只有真发出去才允许 `status=PUBLISHED`**，全失败保持 `COMPLETED` 便于重发。
- 三类第三方阻塞：① 抖音/快手账号掉线 `status=2` 需重扫码；② 头条号/小红书 403「流量不足」=蚁小二套餐额度耗尽；③ B站 `Locator.set_input_files: Timeout`。
- 查账号：`HOME=/root YIXIAOER_PROJECT_DIR=/opt/yxer-project/yixiaoer-skill-3.2.20 /usr/local/bin/yxer accounts`。
- 蚁小二错误在 stderr，需支持再抠一层 JSON。

## 6. 小程序 UI 偏好（2026-10-20 用户反馈定）
- **审美负反馈 = 做减法**：用户说「狗皮膏药」时去掉底框/文字标签只留纯色图形，别继续加边框/背景/标签（会员码入口四轮迭代：`▦`不明显 → 白底金边+标签像膏药 → 纯白二维码图形获认可）。
- 深色渐变头部上的图标：**纯色（白）> 描边盒**；定宽 `flex-shrink:0` 图标要显式 `margin-right` 与相邻可点元素留间距（「太靠近按钮」）。
- 小程序昵称三级：后台顾客姓名（`user.name`）→ 微信昵称（`user.nickname`）→ 尾号兜底 `LensCabin会员+尾号`；登录不得用微信昵称覆盖 `name`（site-api 已修，`04262f5` 已部署）。
- **延续会话开工先 `git log --oneline -8` + `git status` + grep 磁盘**：user.js/后端很可能前会话已提交部署，别重做。
- 小程序上传链：本机 IPv6 被 CI 拒 → 打 tgz（`tar --exclude node_modules`，结构 `lenscabin-platform/...`）→ 生产服务器 `server_upload_run.py`（managed venv 在 `.../python/envs/default/**Scripts**/python`，Windows venv 是 Scripts 不是 bin）。**UPLOAD_OK ≠ 线上生效，需用户 mp 后台提审。**
- PC 官网用户端会员中心页 = `/www/wwwroot/lenscabin.com/lenscabin/frontend/public/member.html`（frontend FastAdmin 站点公页，**不是**后台模板）。
  数据链路：nginx `/api/` → 8081 site-api `/api/v1/auth/me`（`ApiAuthController.java:263`，返 lc_user 字段）；
  会员数据 = `lc_store_member`（门店后台会员数据），经 `store_id + user_id` 关联（注册 upsert，channel=ONLINE），`findByUserId` 已有。
  **既有 bug**：member.html 读 `user.nickname||user.mobile` 但接口只返 username/phone → 用户名显示兜底"会员"、手机号"未绑定手机"，积分/优惠券/订单数全 0；PC 端缺昵称三级（name→nickname→尾号兜底）。
  教训：**grep 结果不许 `| head` 截断就下结论**（2026-10-20 因此误报"PC 无会员中心页"被用户当场纠正）。

## 7. 交付方式偏好（2026-10-22 用户明确要求）
- **不要弹屏/不要自动打开预览面板**：交付结果只在文字里说明文件路径与结论，不调用会弹出预览/面板的展示动作（用户原话「不要弹屏出来」）。需要看图/看文件时由用户自己打开。
