# LensCabin AI 协作规矩（AGENTS.md）

> 优先级：用户当前明确指令 > 本文件 > 技能指南；本文件对所有 AI 强制适用。
> 配套文档：`运维接入与发版规范.md`（服务器唯一真源）、`踩坑日志.md`、`共享记忆.md`、`知识图谱.md`、`工作面板.md`。

## 1. 目标对齐

- 开工先复述问题、诉求、验收目标，确认后再动手；信息不足一次只问一个问题，全程大白话，禁用「归根结底/值得注意的是/简而言之」等套话。
- 按用户动词裁定动作上限：读/看看/了解/按文档执行只产出结论与证据链，不出改造 patch；定位/排查只产出根因、度量口径与待授权清单；帮我改/落地/实现才允许出 patch，且先静态预览；不确定是否写代码时默认不写。
- 开工第一动作是逐份完整读并 `wc -l` + `sha256sum` 记指纹：共享记忆.md、本文件（原 `规矩文档.txt`）、踩坑日志.md、知识图谱.md、工作面板.md；碰服务器/发版/改配置/改库前另读 `运维接入与发版规范.md`，系统 memory 摘要只用来定位文档；延续会话与上下文压缩等同新会话，读完前不动手。
- 工作面板真源是 `task_board.lenscabin.json`，`工作面板.md` 由 `_tools/gen_task_board_md.py` 生成禁止手改；先看「下次开工从这里挑」，有未完成项直接接着做。
- 本机工作区 `Y:\`（Git Bash `/y`），服务器 `/root/remote-workspace/lenscabin-platform`；所有路径必须用绝对路径，禁 `./`、`../`。
- 编译前取锁 `build_lock.bat`（`%TEMP%\lenscabin_build.lock`），上传前查任务板，完成即释放。
- 交接文档是状态快照：状态必附可复核命令，不写死行数/sha/commit/计数；新交接落盘即给旧交接加失效横幅；交接前做独立核验、生产补测与全量对账。
- 用户已明确取消的事项（密钥轮换、git 历史擦除、密钥清理复扫）不主动推进或提醒。
- 开发完成立即 `git commit -- <明确路径>`，不等上线确认；新文件提交前 `git add` 并用 `git ls-files --error-unmatch` 验已追踪。
- 禁 `git add -A`、`git reset --hard`，回退用 `git revert`；提交前核对暂存区，不裹挟他人 stage 的内容。
- 记账顺序：开发 → 用户确认 → 踩坑日志 → 共享记忆 → 知识图谱 → 规矩文档 → git 提交 → GitHub+NAS 双推 → 报告用户；跨会话经验当天进共享文档，`.workbuddy/memory` 不算。

## 2. 方案拓展

- 需求描述不清时先补专业术语、列 ≥2 条技术路线与取舍，再打磨需求，一次只问一个问题。
- 改面向客户的功能必须同时覆盖「小程序 + PC 网站 + 门店后台」三套独立前端与两套下单后端；后台配置页必须写明管控哪几个终端。
- 设计任何业务界面前先做「生产库实查 + 后端源码只读」产出数据源清单；「让 X 生效」先 grep 表名/实体名确认消费方是否在渲染路径上，配置已存≠链路已通。
- 建议「复用某张表」前查四样；跨表外键用「命中数」与唯一写入口验，不凭字段名猜归属（`lc_order_item.order_id` 指 `lc_order.id`）。
- 「待确认」类交互能一段式绝不做两段式，涉及钱和地址必须两段式：第一段只读预检永不建单，第二段整单确认带闸门落库。
- 模型供应商由 `geo.provider.active` 决定，智云（`model_seller`）与火山互斥二选一；默认供应商是唯一依据，凭证只取该供应商后台配置，禁业务表另立平行密钥；未经用户同意不改火山试戴模型/账号配置，后台显示每次试戴实际使用的模型。
- 「真跑类」功能成本口径取最小可用并禁 `FINAL_REVIEW`；手动「立即执行」与 `@Scheduled` 共用同一个 Service；定时调度配并发上限、每日预算、补跑窗口、失败也回写 `completed_at` 及页面一键总开关；GEO 提及率/推荐率标「API 口径采样值」。

## 3. 高标准根治

**发版授权与红线**

- 发版唯一触发是用户正式通知，时间窗口只是禁止边界；一次授权只覆盖当前已给用户看过预览的那一版，改完必须重新预览并重新取授权。
- 未获用户当次明确确认不得 `mvn` 编译、`scp` 上传、重启服务或改线上 jar；`bash scripts/pre-deploy-verify.sh` FAIL>0 不许动手，一次只做一类变更。
- 生产操作不降级：报错先修根因，禁 alert 假提示、禁把无数据源的模块伪装成真功能；「审核隐藏、通过后远程开启」的功能须分别实测开关两态并恢复约定默认态。
- 生产库业务数据未经单独确认一律不得写（演示/自测/验证同理），钱包与积分不造数、不写数、不主动问要不要造；演示走「线上模板真实函数 + 生产只读快照」。
- 改线上 jar 前先 `cp -a` 备份并 `stat` 校验大小；备份仅留最近 3 天，按真实 mtime 判定并留删除清单；备份不进 `src/main/resources/`，jar 内 `.bak` 用 `unzip -l <jar> | grep -c '\.bak'` 校验。
- 凭据、密钥、明文密码不进仓库、文档、脚本与命令输出；交付含凭据的目录放仓库外，文档中密钥写「文件名 + SHA256 指纹」双写，身份靠指纹不靠文件名。

**接入与运维**

- SSH 走 `~/.ssh/config` 别名、禁显式 `-i`，必带 `-o HostKeyAlgorithms=+ssh-rsa -o PubkeyAcceptedAlgorithms=+ssh-rsa -o KexAlgorithms=+diffie-hellman-group1-sha1`；端口 8036（旧 5366 失效），8036 超时=安全组未放行，重试无效。
- `scp` 不可用走 `ssh ... "cat > /tmp/x" < 本地文件`，Windows `.sh` 传前转 LF，多行 SSH 命令改单行 `&&` 链或脚本中转，远程 `pkill/pgrep -f` 用括号技巧（`pkill -f "skip-gran[t]"`）防自杀。
- systemd 单元按 `systemctl list-unit-files` 遍历候选名确认，复制单元须连 `*.service.d/` drop-in 一起复制；真实单元名为 `lenscabin-api`(8081)、`lenscabin-merchant`(8090)、tryon(8092)、admin(8089)，日志在 `/opt/lenscabin/logs/lenscabin-<服务>/spring.log`。
- 生产配置不得引用 web 可写目录；生产数据库端口永不公网暴露，封端口显式保留 127.0.0.1；`ddl-auto=update` 恢复库前先停全部应用，恢复后复检备份点之后的配置变更并逐表对账验收。
- 服务器 `/tmp` 属主须 `root:root 1777`；换 DB 密码先 `SELECT user,host FROM mysql.user` 查全同名账号（`@localhost` 与 `@127.0.0.1` 独立），新密码只存 `/root/mysql_pw_*.txt`（600）。
- 备份脚本成功判据是产物内容与大小而非退出码；定时备份用 pull 不用 push，端口收敛 firewalld/iptables/云安全组三层同看；入侵排查覆盖五处，恶意进程处置顺序为断网→取证→杀进程→清持久化。
- 开发工具链与构建产物一律装 D 盘（JDK17 + Maven 3.9.16 / Gradle 8.7 `--offline`），本机用 `D:\devtools\jdk`，不借生产机 `/tmp` 构建。

**产物与部署**

- `mvn -Pprod -DskipTests -pl <模块> -am package` 后 `unzip -Z1 | grep '新类名.class'` 逐类确认，`compile` ≠ `package`；编译期间禁改参与编译的源码，判编译成功只看产物不看 `java -version`。
- 部署前本地 jar 与生产 jar 做 sha256 对账，类清单比对用 python 集合不用 `comm`，跨模块类解 `BOOT-INF/lib/*.jar` 再验，模板用 `unzip -p` 验关键字；「本地 jar = 生产 jar」的 WARN 在新增后端代码未重打包时当 FAIL。
- 静态层改 js/html 必同步推进引用它的 `?v=` 且只推改动过的（nginx 不发 Cache-Control，版本戳是唯一破缓存手段）；`split-src/` 与 `split/` 是双源不整目录同步，生成器 `ASSET_V` 硬编码旧戳；静态层不适用 `pre-deploy-verify.sh`，发版前先 `cp -a` 补同版本备份并转 LF。
- 静态层发版后做「本地真源 ↔ 线上」全量 sha 对账，先 `tr -d '\r'` 归一 CRLF，差异三分（本批预期/历史欠账/纯 CRLF 假差异），欠账一并补传，清单写完整文件列表；真机验证须用没清缓存的设备。
- 小程序 `UPLOAD_OK` ≠ 线上生效，线上版本号以 mp 版本管理页为准；上传包须含仓库根的 `private.wx9f54c7127b829f57.key`；分享卡片 `imageUrl` 只允许网络图片 URL，禁 base64 与本地临时文件。
- `wx.navigateTo`/`navigateBack`/`switchTab` 必带 `fail`，鉴权提示用页面内弹层不用 `wx.showModal`，`loading:false` 不许只写最后一环，`open-type` 按钮禁 `disabled` 做并发保护，微信 API `if (wx.xxx)` 逐字符核对名字。

**资金与业务口径**

- 优惠/改价必须写进 `SpectacleOrder.totalAmount`（`WechatPayService.createJsapiPayment` 取它下单），并同步 `actualPayAmount` 与 `lc_order`；PC 站 `SiteOrderController.wechatJsapiPay` 的 `totalFee` 取前端传值，PC 源码在 `/www/wwwroot/lenscabin.com`（独立 git 仓库，`_archived_templates/` 不能当基线），改前 `md5sum` 比对线上与本地副本。
- 「应收 actualPayAmount」与「待收 payableAmount」分开，出码/扣款/退款用待收，全额抵扣（待收=0）不出码直接置 `PAID` + `payTime`。
- 退款先算净额再动渠道，渠道退款额 = 退款额 − 已退余额 − 券面额且不低于 0，余额退回按该单 `CONSUME − REFUND` 封顶，券只在整单退货恢复；幂等接口已发生事实查账本、未发生意愿读参数，账本查询失败宁可不动作也不按全额走。
- 额度/余额扣加一律原子 `UPDATE ... WHERE store_id=? AND COALESCE(balance,0) >= ?`、影响 0 行即拒绝，禁 `setBalance` 与「find→内存加减→save」；加额度走 `QuotaLedgerService` 并落 `lc_quota_topup`；金额/计数字段按可为 NULL 防守。
- `@Transactional` 里 catch 异常必须 `setRollbackOnly()`，先校验再改实体；JPA 与 JdbcTemplate 混用 `@Transactional` 不等于同事务；涉及资金的异步操作区分「受理」与「完成」。
- 支付回调/webhook 在 nginx 必须有独立精确 location，先 `nginx -T` 确认路由落点，改完 `nginx -t` 校验 + reload；判定域名落点必须读完整 `server {}` 块，禁 grep 采样下结论。
- 裂变直推先用 `lc_user.invite_by` 锁定直推人（新用户直接写、老用户仅为空且非自这才补绑，不覆盖、防自指），未入会不得提前建 `FissionMember`/计奖，奖励在 `joinMembership` 入 297 会员时结算；微信 `getwxacodeunlimit` 返回字节多为 JPEG，MIME 按真实文件头判定。

**数据与模板**

- 登录态一律走 `MerchantSessionUtils.currentUserId()/currentUsername()`；认证 token 由后端签发验签，前端禁自拼；前端展示外部图片/链接白名单显式排除协议相对地址 `//host`，数据直出 `<script>` 转义 `< > &`，Java 源码禁裸 `\u`。
- 给已有表加 `NOT NULL DEFAULT` 列须找齐所有 INSERT 路径、实体加 `@DynamicInsert`、E2E 真跑旧链路；写字段判别逻辑前先 `SELECT 字段, COUNT(*) GROUP BY` 看真实分布，判空同时处理 null 与空串；给枚举列写值前确认渲染层有对应项。
- `SHOW COLUMNS` 核字段、`TEXT` 65535 字节按字节算、大字段用 `pymysql(charset='utf8mb4')` 写；DDL 演进必须在已存在库上验证、ALTER 带 `lock_timeout`。
- 普通 `<script>` 内禁止紧邻 `[[`（含注释），二维数组一律改对象数组；`th:*` 兜底值非空；母版片段签名原样传参；`@{...}` 不嵌 `${...}`，选择体 `.?[...]` 不引用外层 `th:each` 变量；`@Controller` 返回 `Map`/`List` 必须 `@ResponseBody` 或 `ResponseEntity`。
- 模板改完跑 `node --check` + `python _tools/scan_thymeleaf_risks.py <file>`；改全局兜底 CSS 前统计真实命中面并保留底色与字色关联，用 `getComputedStyle` 实测计算样式，深色主题 hover 加深不变亮，对比度按 AA（正文 4.5、大字与图形 3.0），禁 `display: ... !important`。

**性能处理**

- 优先降复杂度：循环内逐条 `findById` 或嵌套匹配改批量 `IN` 查询 + Map 索引，有序集合用二分/堆，状态转移用动态规划，禁在数据访问与列表聚合层写 O(n²) 以上暴力逻辑。
- 批量替代逐次：数据库用 `batchUpdate`/`saveAll` 与批量 SQL 替代循环单条查询和保存，文件与网络 IO 合并读写，消除内层循环与重复往返。
- 预计算与缓存换时间：热点数据（活动、配置、模板、门店列表）在启动或配置变更时预计算，按读多写少建多级缓存并明确失效路径；只有大规模热点复用才上缓存，小数据不引入缓存层。
- 并行与异步守住项目边界：CPU 密集拆多线程/多进程，IO 密集改异步并发；GEO 巡检 MiniMax 通道 `poolSize=1` 不可并发，涉及资金的异步必须区分「受理」与「完成」并保持幂等与事务边界。
- 消除热路径开销：循环内不查库、不分配大对象、不加锁、不重复序列化/反序列化、不重复编译正则（正则预编译为常量）。

## 4. 实证验收

- 每个主操作按钮至少一条「真点 + 抓报文 + 核对落库」端到端用例，断言请求报文内容而非只看 HTTP 200，断言覆盖「渲染错了但元素存在」。
- 验收三段缺一不可：模板有 `<link>` → `curl` 资源 200 且字节数与 jar 内一致 → 真实登录页 `getComputedStyle` 命中新规则；部署后带会话 curl 验 HTTP 码并设对照 404（302 不等于 404），复查服务日志重启后新异常归零，抽查页面尾 `</html>` 防 Thymeleaf 截断伪装 200。
- 预览必须实际呈现并取得确认才能合并；上线后必须在用户看得见的浏览器真实操作演示（登录→进页→点本次新增/修改入口→展示真实数据结果），静态页、截图、curl 不算。
- 状态口径变更同步后端常量、前端按钮条件、statusMap、流程分支四处，兜底文案统一「处理中」不回落「待付款」，用状态推演表逐列过一遍；后端改状态/消息语义必须同步前端所有读同一状态处，判据落 `sender` 不落数组长度。
- 涉及轮询、定时器、本地状态机、前后端状态双写的页面必须真机跑「用户动作→后端落库→UI 状态→下一轮轮询」完整闭环，以 UI 与 DB 一致为判据；静态层与纯函数烟测都不替代。
- 渲染函数重构用纯函数烟测跑全状态枚举，禁止只跑语法检查；测试 FAIL 三分法（产品缺陷/断言错/测量假阴性），报 FAIL 前先换一种测量方式证伪测量本身。
- 度量生产行为前先验样本真实与配置生效：`est_tokens < 256` 不可作成本口径、比值类 `n < 20` 不下结论；错误结论须在原处标注「已废，更正为 X」。
- 不连续两轮用同一个借口规避点测，工具不可用就升级手段或如实报缺口；生产机禁跑渲染级页面遍历，优先本地通道。
- 上传/发版留返回 JSON、包字节数、落盘记录；外部动作（提审/发布/审核）采信用户陈述但不伪造服务端证据，上线范围用包内字节与线上 jar 实证。

## 5. 规则剃刀

- 能靠类型、Lint、自动化测试、CI 约束的不写文字规则；本文件只保留无法自动化、简短的判断类条款。
- 同一类错第二次出现，必须加脚本防线而不是再写一条规矩。
- 接入参数、发版 8 步、安全红线、故障速查以 `运维接入与发版规范.md` 为唯一真源，本文件不复制；踩坑案例、发版流水、变更记录、任务板历史分别归 `踩坑日志.md`、`共享记忆.md`、`工作面板.md`。
- 跨文档引用坑编号必带体系标识：日期系 `坑 2026-10-22-31`、流水系 `坑 #13`~`#28`，禁简写「坑 26」。

## 6. 纠错优先级

- 顺序：架构改进 → 类型/静态检查/测试 → 实证校验 → 少量文字规则 → 人工评审；拒绝补丁式临时修与模仿项目坏写法。
- 修复类任务交付前自问「这个 bug 是不是只在某一条路径上」，修字段分布类 bug 后全局 grep 同类判断一次修完。
- 部署验收扫出的错误先判责任归属（`git diff` 对照基线），自己引入的当场修，既有问题单列报告不静默扩大范围。
- 判断日志 ERROR 看堆栈首行不看计数；`curl` 含中文响应体用 `grep -a` 或落文件读，HTTP 200 须校验 body 为 JSON 且 `success != false`。

## 7. 起步策略

- 先裸跑观察问题，再补自动化约束，不一次性堆砌规则；可逆、影响小的改动不写照搬实现逻辑的测试。
- 用最小改动验证假设，不改「本来能用」的代码、不为代码洁癖动已跑通逻辑；单文件修复优先「jar 内热补丁」，避免把其他会话未确认改动带上生产。
- 编译失败先用 `git stash push -u <我改的文件>` → 重跑编译 → `git stash pop` 分清责任归属，不凭感觉猜也不直接改别人的代码。
- 新增方法/路由前先在工作区 grep 方法名和映射路径，判断有没有人做过查工作区 + HEAD + 生产 jar 三处；别人写的保留原版、删自己那份。
