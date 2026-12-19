# LensCabin 自用数据面 · 部署记录（第一台实例）

**部署时间**：2026-10-27 13:14 ~ 13:50
**目标机**：`121.229.160.2`（生产服务器，与 lenscabin.com 同一台）
**部署根**：`/opt/agentp`
**结论**：`gw` + `pg` 两容器运行中，`install-check.sh` **FAIL=0 / WARN=3**，生产 PG 上 e2e **67/67**。

---

## 1. 这次部署实际跑了什么

| 组件 | 状态 | 说明 |
|---|---|---|
| `pg`（pgvector/pgvector:pg16） | ✅ 运行 | 626MB 镜像，含 pgvector 0.8.7 + pgcrypto 1.3，11 张 `dp_*` 表 |
| `gw`（agentp/gateway:0.1.0） | ✅ 运行 | 233MB 镜像，票验签 + 原子预扣/结算 + 并发许可 + 唯一出口 |
| `rt` / `console` / `sync` | ⛔ 未部署 | 编排里有服务定义，**没有任何代码**，镜像不存在 |

起法只有两个服务，不是 `docker compose up -d`：

```bash
docker compose up -d pg gw
```

`rt`/`console`/`sync` 的镜像不存在，裸 `up` 会因找不到镜像直接失败。

## 2. 访问方式

```
127.0.0.1:18080   网关唯一业务出口
```

**只绑宿主回环**，不对外。设计上由客户自己的反向代理暴露；本机如果要外部可达，需另加 nginx vhost + 认证。
当前没有 `console` 页面，运维只能走 `python -m agentp status` 与 HTTP 只读端点。

| 端点 | 用途 |
|---|---|
| `GET /healthz` | 探活（无桶时 503） |
| `GET /internal/v1/status` | 全量状态（配置指纹、票、桶、provider 许可快照） |
| `GET /internal/v1/quota` | 余额/票（脱敏子集） |
| `POST /internal/v1/chat` | 唯一业务出口，需 `X-Request-Id` |

## 3. 本次部署的配置选择与理由

`config/platform.yaml` 用的是 `deploy/lenscabin/prod/platform.yaml`：

- `tenant: lenscabin` —— 票里的 tenant 必须与此完全一致，否则整票拒收。
- `version: 1` —— 库中无记录，首份配置。
- **provider 只有 `mock-local`（kind: mock）**。

为什么是 mock：`config.py` 硬性拒绝公网 `base_url`（数据面零公网依赖），而本机**没有客户内网的模型中继**（`127.0.0.1:20128` 无服务）。所以模型调用这一段是占位的，**账本/票/闸门/并发许可都是真的**。

接真实模型需要二选一，都要你拍板：
1. 客户内网起一个模型中继（推荐，符合设计的原始假设），然后在配置里加 provider 并把 `version` 提到 2；
2. 显式启用 `docker-compose.egress.yml` 允许网关出网 —— 与"数据面零公网依赖"冲突，等于放弃该承诺。

## 4. 验收证据

### 4.1 现场自检 `install-check.sh`

```
FAIL=0  WARN=3
WARN 三项 = runtime / console / sync 镜像未提供（P0 未实现，非环境问题）
```

含本次新增的两条硬检查：
- `网关端口已发布到宿主：127.0.0.1:18080->8080/tcp`
- `容器内（uid 10001）实际可读 secrets/pg_pass`

### 4.2 生产 PG 上跑全量 e2e

```bash
docker run --rm --network agent-platform-dp_data \
  -v /opt/agentp:/opt/agentp:ro -v /opt/agentp/secrets:/secrets:ro \
  -v /opt/agentp/deploy/lenscabin/verify-on-pg.sh:/run.sh:ro \
  --tmpfs /tmp --entrypoint sh agentp/gateway:0.1.0 /run.sh
```

结果 **67/67 通过**（sqlite 上 66/66，差 1 项是 T12.1 在 PG 有 pgvector 时真跑且通过）。

### 4.3 线上真实调用

| 动作 | 结果 |
|---|---|
| 第 1 次 `POST /internal/v1/chat` | 200，est=70 actual=8，余额 200000→199992 |
| 同一 `X-Request-Id` 重放 | **409 `DUPLICATE_REQUEST`**，账本仍只有一行 |
| 第 2、3 次（不同 id） | 200，各扣 4 |
| 最终余额 | `balance=199984 consumed=16 reserved=0`（8+4+4） |
| 账本 | 3 条全 `SETTLED`，provider/model 字段齐全 |
| 负余额行 | **0**（`balance<0 OR reserved<0`） |

### 4.4 崩溃自愈与余额保持

容器内杀 PID 1（模拟真实崩溃，非人工 `docker kill`）：

- 约 **2 秒** 自动恢复 healthy
- 余额仍是 **199984**，**没有**被重置回 200000
- 日志：`ticket={... 'rev': 1, 'balance': 199984, 'degraded': 'ok'}`

这一条如果坏了，等于每次重启白送一个周期的额度 —— 正是规范里 `rev` 三态（`<`拒 / `==`幂等 / `>`新周期）要挡住的事。

## 5. 本次部署暴露的三个真缺陷（本地验证全部漏掉）

| 缺陷 | 症状 | 根因 |
|---|---|---|
| **端口发布失效** | `HostConfig.PortBindings` 有值但 `NetworkSettings.Ports` 为 `null`，宿主无人监听，curl `Connection refused` | docker **不会**为"只挂在 `internal: true` 网络上的容器"编程端口转发。已加非 internal 的 `front` 网络（172.31.240.0/24） |
| **口令文件读不到** | gw 无限重启，日志只有 `PermissionError: '/run/secrets/pg_pass'` | 容器以 UID/GID 10001 非 root 运行，口令文件是 `root:root 600`。改为 `0:10001 640` + Dockerfile 固定 GID |
| **status 端点 500** | `/internal/v1/status` 返回 `{"code":"INTERNAL","message":"TypeError"}` | PG 的 `TIMESTAMPTZ` 经 psycopg 出来是 `datetime`，sqlite 是字符串；直接 `json.dumps` 抛 `TypeError`。`store.bucket()` 统一转 ISO 串 |

三个的共同点：**只有真机真 PG 真网络才暴露**。前两个压根与业务逻辑无关，第三个跨后端类型差异。

## 6. 回滚与运维

```bash
# 停
docker compose -f /opt/agentp/docker-compose.yml stop

# 看状态
cd /opt/agentp && docker compose ps && docker compose logs gw --tail=50

# 换新票（控制面签发后）
cp <新票>.ticket /opt/agentp/config/tickets/
docker compose -f /opt/agentp/docker-compose.yml restart gw

# 自检
cd /opt/agentp && bash install-check.sh
```

数据在 `agent-platform-dp_pgdata` 卷里。**删卷 = 丢账本**，回滚配置不要动它。

## 7. 明确没有做的事

- `rt`（Agent Loop）/ `console` / `sync`（用量包上行）/ MCP 工具网关 —— 全部无代码
- 公网暴露（无 nginx vhost、无认证）—— 刻意不做
- 真实模型接入 —— 缺内网中继，需拍板
- 离线镜像 tar（`images/`）—— 本包是构建式部署，`load-images.sh` 路径未使用
- 数据备份策略 —— 未配 pg_dump 定时任务
