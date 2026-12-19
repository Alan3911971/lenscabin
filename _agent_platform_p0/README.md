# 数据面交付包（P0 骨架）

配套规范：`docs/agent-platform/`（README、01 数据模型、02 配额票与双账本、03 工具网关）

---

## 目录

```
_agent_platform_p0/
├── docker-compose.yml            5 容器编排（pg / gw / rt / console / sync）
├── docker-compose.egress.yml     覆盖层：仅当客户同意出网时启用
├── config/
│   ├── platform.yaml             ★ 单一真源配置（version 单调递增）
│   ├── tickets/                  配额票（*.ticket，现场导入）
│   └── pubkeys/                  Ed25519 公钥（*.pem，新旧并存以便轮换）
├── init/001_schema.sql           数据面 DDL（pg 容器首启自动执行）
├── secrets/pg_pass               数据库口令（必须是 0:10001 mode=640，见下）
├── images/                       离线镜像 tar（交付介质拷入）
├── outbox/                       用量包导出目录
├── load-images.sh                离线导入镜像
├── install-check.sh              现场自检（8 组、FAIL 即中止）
├── deploy/lenscabin/             ★ 本机实际部署实例（配置 + 脚本 + 部署记录）
├── gateway/                      ★ 网关实现（P0 已完成，67 条断言全绿）
│   ├── agentp/
│   │   ├── config.py             配置单一真源 + 版本单调 + 公网地址拒绝
│   │   ├── ticket.py             Ed25519 验签、rev 三态、caps 交集、时钟守卫
│   │   ├── store.py              双账本：预扣/结算/退款/清扫（PG 与 sqlite 同一套 SQL）
│   │   ├── limits.py             Provider 并发许可 + 有界队列 + 熔断
│   │   ├── providers.py          openai_compatible / mock
│   │   ├── gate.py               编排：闸门 → 预扣 → 许可 → 调用 → 结算
│   │   └── server.py / __main__.py   HTTP 唯一出口 + CLI
│   ├── tools/sign_ticket.py      控制面签发工具（genkey / sign）
│   ├── verify/e2e_gateway.py     端到端验收（真实 HTTP + 真实并发），67 项
│   ├── verify/check_sql_pg.py    sqlglot 静态校验 PG/sqlite 方言（只验语法）
│   ├── Dockerfile                构建 context 必须是 _agent_platform_p0
│   └── requirements.txt          cryptography + PyYAML + psycopg[binary] + psycopg-pool
└── verify/ledger_ref.py          账本不变式可执行验证（sqlite 参考实现）
```

## 现场安装三步

```bash
bash load-images.sh      # 1. 导入离线镜像
chown 0:10001 secrets/pg_pass && chmod 640 secrets/pg_pass   # 2. 放好凭据与票
ls config/pubkeys/*.pem config/tickets/*.ticket
bash install-check.sh    # 3. 自检（FAIL 不准继续），把输出整段贴回
```

> **口令文件为什么是 640 而不是 600**：`gw` 容器以 UID/GID **10001** 非 root 运行，
> `root:root 600` 会让它在读 `/run/secrets/pg_pass` 时 `PermissionError`，**无限重启**。
> 用 `0:10001 640`：root 拥有（应用用户改不了它）+ gid 10001 可读。
> `install-check.sh` 会用容器里的同一身份**真读一次**，不只信 `stat`。

客户只允许访问 `127.0.0.1:18080`（网关）。**端口故意只绑本地**，由客户自己的反向代理暴露，避免与客户既有服务抢端口，也避免把管理面直接摊在内网。
（`127.0.0.1:18081` 是 console，**只绑回环**，由客户自己的反向代理决定是否暴露 ——
控制台等于「能批准执行高危动作」，绝不能直接摊在内网。）

## 构建网关镜像（在有网的一方构建，客户侧只 load）

```bash
# context 必须是 _agent_platform_p0，镜像内要同时有 gateway/ 与 init/
docker build -f gateway/Dockerfile -t agentp/gateway:0.1.0 --build-arg WITH_PG=1 .
docker save agentp/gateway:0.1.0 | gzip > images/agentp-gateway-0.1.0.tar.gz
```

**国内机房必须显式给 pip 镜像源**（pypi.org 常被墙，报错是 `ResolutionImpossible:
typing-extensions` / `no matching distributions available`，看着像版本冲突，其实是索引里
根本没返回包）：

```bash
docker build --build-arg WITH_PG=1 \
  --build-arg PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple \
  --build-arg PIP_TRUSTED_HOST=mirrors.aliyun.com \
  -f gateway/Dockerfile -t agentp/gateway:0.1.0 .
```

`WITH_PG=1` 会把 `psycopg` 打进镜像。**离线交付包里的镜像必须自带依赖**，客户现场不会装 pip。
不带 WITH_PG 时网关只支持 sqlite（用于本机验证），连 PG 会直接报缺驱动——这是故意的：
静默降级到 sqlite 会让现场以为在跑生产库。

## 网络隔离是物理的，不是约定的

```
rt（运行时）  ──只能连──>  gw（网关）  ──>  pg
                  rt 没有 data 网、没有 front 网
```

`data` 与 `edge` 两个 network 都是 `internal: true`，即**没有默认网关、无法访问外部**。

**但 `gw` 必须再多挂一个非 internal 的 `front` 网**，否则端口发布不生效：
docker 对"只挂在 internal 网络上的容器"**不会编程端口转发**——症状是
`HostConfig.PortBindings` 显示配置正确、`NetworkSettings.Ports` 却是 `null`、
宿主上没有任何监听、`curl` 直接 `Connection refused`。本机对照实验（同样参数换
普通 bridge 立即 200）已证实。

这是"零公网依赖"与"对外提供端口"的物理冲突点，必须认清代价：**gw 因此具备出网能力**。
模型出口仍被 config 层锁死（`provider.base_url` 必须是回环/私网，发现公网拒绝启动），
真要出网只能显式启用 `docker-compose.egress.yml`，属于客户明确授权的动作。

这不是洁癖：本项目发生过硬编码直连外部模型、绕开计费单点的事故（`gen-copy` → `api.minimax.cn`）。在 Agent 平台上同类事故会变成"绕开审计直接改客户数据"。靠 code review 挡不住，只能让**运行时容器**物理上连不出去。

## 已验证（实跑，非纸面）

### 网关端到端：同一套断言，sqlite 与 PostgreSQL 各跑一遍

```bash
# 1) 本机默认（sqlite）
python gateway/verify/e2e_gateway.py

# 2) 真实 PostgreSQL（任意可达实例）
AP_E2E_PG="postgresql://user@host:5432" python gateway/verify/e2e_gateway.py
```

`AP_E2E_PG` 指向一个**有建库权限**的账号即可，脚本会给每个用例自动建独立库、跑完 DROP 掉。

| 后端 | 结果 |
|---|---|
| sqlite | **66/66 通过** |
| PostgreSQL 16.4（真实驱动 psycopg 3.3 + 连接池） | **67/67 通过** |
| **生产 PG 16 + pgvector 0.8.7（容器内跑）** | **67/67 通过** |

sqlite 比 PG 少 1 条是 T12.1：`healthcheck` 的建表是严格模式，缺 pgvector 必须失败。
本机临时起的官方二进制裸包**没有 pgvector**，所以那 1 项如实 SKIP、不记成 PASS。
生产容器用的是 `pgvector/pgvector:pg16`，自带该扩展，T12.1 真跑真过 —— 所以生产上是 67/67 全额。

真起 HTTP 服务、真 Ed25519 签名票、真 200 并发：

| 用例 | 断言要点 | 结果 |
|---|---|---|
| T1 正常链路 | 200 / est=2 / actual=2 / 余额 998 / reserved 归零 / 账本 SETTLED | 8/8 PASS |
| T2 重复 request_id | 409 `DUPLICATE_REQUEST`，账本只有一行，只扣一次 | 4/4 PASS |
| **T3 200 并发 × 余额够 50 次** | **成功恰 50 次、其余全 402、无 5xx、余额归零、不存在负余额行**；PG 上额外断言**连接峰值 4 ≤ 池上限 16** | 7/7 PASS（PG 8/8） |
| T4 供应商失败 | 502 / 余额精确复原 1000 / FAILED 且无 actual / 连续失败不累积占用 | 8/8 PASS |
| T5 并发许可 | concurrency=1 时仅 1 成功、4 个 429、只扣 1 次钱、无悬空预扣 | 4/4 PASS |
| T6 旧票重放 | rev 小的票被拒，余额与版本都未被重置 | 3/3 PASS |
| T7 票过期降级 | 宽限期内 read_only 仍可调用；过宽限 locked 403 `TICKET_EXPIRED`，不扣费 | 6/6 PASS |
| T8 时钟不可信 | iat 在未来的票被 `CLOCK_SKEW` 拒收，仍用可用票 | 2/2 PASS |
| T9 caps 交集 | 票给 exec/egress 但本地禁 → false；票没给 model → 403 `TICKET_CAP_DENIED` | 6/6 PASS |
| T10 崩溃兜底 | 过期 RESERVED 被清扫退款 1000，账本 FAILED/`SWEEP_TIMEOUT` | 5/5 PASS |
| T11 配置版本 | 低版本拒收；同版本不同内容拒收 | 2/2 PASS |
| T12 healthcheck | 有桶 → 0；DB 不可达 → 1（不假装健康） | 2/2 PASS（sqlite 下 T12.1 SKIP） |
| **T13 只读端点** | `/healthz`、`/internal/v1/status`、`/internal/v1/quota` 全 200；status **整包可 JSON 序列化**、无 `INTERNAL` 错误码、`period_end` 是字符串 | 9/9 PASS |

200 并发实测：sqlite **1.23s**，PG **1.15s**。

### 为什么 PG 那一遍非跑不可

sqlite 全绿**不代表 PG 也对**。真跑 PG 后暴露了两类 sqlite 永远测不出来的缺陷：

> **① 连接爆炸**：gateway 是「每请求一线程」，原先每线程各开一条 PG 连接。200 并发 = 200 条连接，
> PG `max_connections` 默认 100 → 现场表现是 `FATAL: sorry, too many clients already`，
> 而测试后端换成 sqlite 后（文件连接随便开）这个问题完全隐形。
>
> **② 类型差异**：PG 的 `TIMESTAMPTZ` 经 psycopg 出来是 `datetime` 对象，sqlite 是字符串。
> `/internal/v1/status` 把 bucket 原样交给 `json.dumps`，在 PG 上直接
> `TypeError: Object of type datetime is not JSON serializable` → 500。
> 所有既有用例都只走 chat 与 healthcheck（后者只取 balance/degraded 两个标量），
> 所以 sqlite 与 PG 双双全绿也没抓到 —— 直到**真机部署**时才被 install-check 撞出来。

修法是加 `psycopg_pool` 连接池，并且池的 `connection()` 语义正好等同于事务（正常退出 commit / 异常 rollback / 一定归还），所以 `tx()` 在 PG 分支直接复用它。修完补了 T3.8 断言：**并发期间采样 `pg_stat_activity`，峰值必须 ≤ 池上限+2**——只证明「没报错」不够，得证明池真的在起作用。

### 无 docker 时怎么起一个临时 PG（本轮实测路径）

本机没有 docker / psql / WSL，用的是 PostgreSQL 官方免安装二进制：

```bash
# 1. 下载（约 323MB）PostgreSQL 官方 Windows 免安装 zip
curl -L -o pg16.zip https://get.enterprisedb.com/postgresql/postgresql-16.4-1-windows-x64-binaries.zip
unzip -q pg16.zip

# 2. 初始化（数据目录必须在本地盘，不能放 UNC 网络路径）
pgsql/bin/initdb -D /tmp/pgdata -U postgres -E UTF8 --locale=C -A trust

# 3. 前台启动（★ 不要用 pg_ctl start：它起的进程会被会话回收，
#    日志里能看到 ready 过，但几秒后连接就断了，很容易被误判成"PG 没起来"）
pgsql/bin/postgres -D /tmp/pgdata -p 55432 -c listen_addresses=127.0.0.1 -c fsync=off

# 4. 另一个终端跑验收
AP_E2E_PG="postgresql://postgres@127.0.0.1:55432" python gateway/verify/e2e_gateway.py
```

> 这个路径下缺 pgvector（官方裸包不带）。想在本地也验 T12.1 全绿，就用
> `docker run pgvector/pgvector:pg16` 起，或者装 pgvector 的 Windows 构建。

### 账本不变式参考实现：20/20

`python verify/ledger_ref.py` 用 sqlite 复刻账本语义，覆盖并发不穿负、幂等重复、票三态降级等 20 项。
这是**独立于 gateway 的第二份实现**，两份都过，才说明账本语义不是靠某份代码的偶然巧合成立的。

### SQL 方言静态校验：66 条

`python gateway/verify/check_sql_pg.py` —— 用 sqlglot 把 DDL（18 条）+源码内嵌 SQL（32 条）+ sqlite 翻译版（16 条）全部按对应方言解析一遍。

它挡的是「占位符写错 / PG 不认的函数」这类要到现场才炸的低级错误。**只验语法，不验语义**，不能替代真 PG。

## 已部署实例（2026-10-27，真机）

第一台实例已在生产服务器落地：`121.229.160.2:/opt/agentp`，`pg` + `gw` 两容器运行中。
完整记录见 `deploy/lenscabin/README.md`。

| 项 | 结果 |
|---|---|
| `install-check.sh` | **FAIL=0 / WARN=3**（WARN = rt/sync 镜像未提供，P0 未实现） |
| 生产 PG 上 e2e | **67/67**，无残留 `ap_*` 测试库 |
| 线上真实调用 | 200；重复 `X-Request-Id` → 409；扣费 8+4+4=16，余额 200000→199984，账本 3 条 SETTLED，负余额行 0 |
| 崩溃自愈 | 容器内杀 PID 1 → ~2s 自动恢复 healthy，**余额仍 199984 未被重置** |
| 端口 | `127.0.0.1:18080->8080/tcp`（只绑回环，不对外） |
| 资源 | pg 116MB / gw 38MB 常驻 |

**部署时暴露的 3 个真缺陷，本地验证全部漏掉**（已修，详见踩坑日志）：

1. **端口发布失效** —— 容器只挂 `internal: true` 网络时 docker 不做端口转发，`PortBindings` 有值但 `NetworkSettings.Ports=null`。已加非 internal 的 `front` 网。
2. **口令文件读不到** —— 非 root（10001）读 `root:root 600` → `PermissionError` 无限重启。已改 `0:10001 640` + Dockerfile 固定 GID。
3. **`/internal/v1/status` 500** —— PG 的 `TIMESTAMPTZ` 出来是 `datetime`，sqlite 是字符串，`json.dumps` 抛 `TypeError`。已在 `store.bucket()` 统一转 ISO 串，并补 T13 断言。

## 本轮范围与未完成项（诚实清单）

### 已完成（可跑、可验、可部署）

| 部件 | 状态 |
|---|---|
| `gateway`：票验签 + 预扣/结算/退款/清扫 + 并发许可/熔断 + HTTP 唯一出口 + CLI | 已实现；sqlite **66/66**、本地 PG **67/67**、**生产 PG 67/67** |
| 控制面签发工具 `tools/sign_ticket.py` | 已实现，签完自验签；私钥只在控制面（`keys-control/`，已 gitignore） |
| 镜像构建 `gateway/Dockerfile` + `requirements.txt` | **已真机构建**（233MB，含 psycopg + 连接池），生产在跑 |
| compose / install-check 与网关对齐 | 已改：healthcheck 走 `python -m agentp`；第 7 组拆「镜像有扩展 / DDL 建出来」两问；第 8 组加「端口已发布」与「5500 内容不是 500 错误体」；第 3 组按 `0:10001 640` + 容器内实读校验 |
| PG 连接池 | 已加 `psycopg_pool`，`AP_PG_POOL_MAX` 默认 16；T3.8 断言并发峰值读数（120 线程/200 请求实测峰值 4） |
| 部署脚本 | `deploy/lenscabin/deploy.sh`（含前置检查、镜像构建、崩溃即打日志、DB 侧核对）+ `verify-on-pg.sh`（容器内跑全量 e2e） |

### 未完成，必须说清

| 缺口 | 说明 / 风险 |
|---|---|
| ~~**真实模型未接入**~~ **已解决（2026-10-28）** | 生产已接真模型：火山方舟 `doubao-seed-2-1-pro-260628`，实测 200 返回真内容，`est=68 → actual=661` 按上游 usage 结算，余额 199984→199323。
  · 之前判"容器无出网能力"是**假阴性**（`sh` 不支持 `/dev/tcp`），容器内 python socket 实测公网可达；
  · 之前判"火山 key 失效"也是误判 —— 是模型名过时（扫 `/v3/models`，138 个里 5 个可用）；
  · 真 bug：`providers.py` 从未发 `Authorization` 头，mock 断言全绿也发现不了（已修，见坑 #56）；
  · 出网改为**显式白名单**（`egress.enabled` + `allowlist`，进 fingerprint 可审计），未登记的公网地址仍拒绝启动 |
| ~~`rt`（Agent Loop）~~ **已实现（2026-10-28，双后端 27/27 + 真机隔离验证）** | `runtime/rtp/loop.py`：模型 → 工具 → 模型的主循环、EXEC 人审挂起与续跑、每回合换 turn_id。**真机验证 rt 出不去**：只挂 edge（internal）→ 公网域名解析失败、PG 到不了、只有 gw 可达。rt 拿不到凭据，也**批不了自己的工单**（console 的人审接口要令牌，rt 不挂） |
| ~~`console`（内网控制台）~~ **已实现（2026-10-28，双后端 24/24）** | `console/console/app.py`：标准库 http.server、**零第三方依赖**、CSS 全内联（零 CDN/零外部字体）。5 个页面：概览 / 人审工单 / 调用审计 / 工具注册 / 配额与票。三条硬约束：① 端口只绑 `127.0.0.1:18081` ② **不直连数据库**，一切经 gw ③ 人审必带操作人。生产已上线（容器 healthy，5 页全 200） |
| ~~`sync`（用量包上行）~~ **已实现（2026-10-28，双后端 36/36）** | 终态行聚合→Ed25519 签包→严格按 `packet_no` 升序串行投递→控制面幂等应用。`online` 模式代码已就绪（`agentp sync` 常驻投递），只是**生产仍配 `export`**——等控制面真身部署后再切，切之前出网白名单要含控制面域名 |
| ~~MCP 工具网关~~ **已实现（2026-10-28，双后端 60/60）** | `gateway/agentp/toolspec.py` + `tools.py`：注册校验（Draft 2020-12，用官方 jsonschema）/ 三层授权取交集 / EXEC 人审绑 `args_digest`+工具名 / 审计必留痕含 DENY / 链式调用防护。新增表 `dp_tool_approval`、`dp_tool_run_scope`。生产 `tools.enabled=[]` —— 代码上线但默认不开任何工具；**第三方 API 适配器仍是桩**（真适配器属 P1） |
| ~~控制面 `ap_*` 表 + `/api/v1/usage/packets`~~ **已上线，生产 e2e 12/12 通过（2026-10-28）** | `db/agent_platform_control_plane.sql`（ap_tenant / ap_usage_packet(UNIQUE tenant+packet_no) / ap_usage_rollup，MySQL 5.7 语法）+ mod-admin `service/agentp/`（`PacketCanonicalJson` 跨语言 canonical、`Ed25519PacketVerifier` fail-closed、`AgentPacketService` 201/200/409 三语义 + 显式 DataSource 事务锁租户行）+ `AgentPacketController`（`/agentp/api/v1/usage/packets`）。**生产已建表、已放公钥 `/opt/lenscabin/agentp/pubkeys/k2026a.pem`、nginx 已加 `location /agentp/`（限流 5r/s burst 20）**；`verify/e2e_control_plane_receiver.py` 对 `https://lenscabin.com/agentp/api` 打 **12/12 通过**（含 T13 并发同号 5 请求 = 1×201 + 4×200 + 零 5xx），rollup 账实相符（4 包 1000 token，last_packet_no=4）。**数据面 `sync.mode` 仍为 export**，切 online 前需放开出网白名单 |
| 网络隔离的实际验证 | ✅ **已真机验证（2026-10-28）**：rt 容器内 `ark/minimax` 域名解析失败、`pg:5432` 解析失败、`127.0.0.1:5432` 连接被拒，**只有 `gw:8080` 可达**；`docker inspect` 显示 rt 只挂 edge 网、无 data/front、无 pg_pass 挂载、无 /run/secrets。gw 经 front 确实能出公网，靠 config 层白名单（未登记即拒绝启动） |
| 公网暴露 | 刻意不做：无 nginx vhost、无认证。要对外必须先加认证，`/internal/*` 无鉴权，直接暴露 = 谁都能扣你的额度 |
| 数据备份 | 未配 `pg_dump` 定时任务。删 `agent-platform-dp_pgdata` 卷 = 丢账本 |
| 并发模型 | `ThreadingHTTPServer` 每请求一线程，200 并发靠连接池+队列扛住了，但**这不是高并发形态**。P0 够用（单客户内网，几十 QPS），上量必须换 asyncio 或 uvicorn+gunicorn |

按方案的实施路径，剩余部分属于 P0 第 2~8 周。**判据不变：拔掉网线仍能完成一次调用并正确扣本地余额** —— 网关侧（票验签 + 预扣 + 结算 + 退款）在 sqlite 与生产 PG 上均已成立；"断网运行→恢复上行→对账一致"的数据面（`sync`）已成立，**控制面收包端代码已就绪待部署**，两边接上才算整条链路闭环。
