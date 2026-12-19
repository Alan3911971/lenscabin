#!/usr/bin/env bash
# 数据面离线安装自检
#
# 为什么要这个脚本：假设③"不允许我方远程接入客户内网排障"。
# 不能远程连进去看，就必须让现场的人一条命令跑完、把结果贴回来。
# 所以本脚本的原则是：能自动判的全自动判，判不了的说清"要人做什么"，绝不假装通过。
#
# 用法：  bash install-check.sh
# 退出码：0 = 全通过（允许 WARN）；1 = 有 FAIL，不得继续安装

set -uo pipefail

cd "$(dirname "$0")" || exit 1

FAIL=0
WARN=0
pass() { printf '  [PASS] %s\n' "$1"; }
warn() { printf '  [WARN] %s\n' "$1"; WARN=$((WARN+1)); }
fail() { printf '  [FAIL] %s\n' "$1"; printf '         处理：%s\n' "$2"; FAIL=$((FAIL+1)); }
sect() { printf '\n==== %s ====\n' "$1"; }

# 本 P0 实际交付、缺一不可的镜像
REQUIRED_IMAGES=(
  "pgvector/pgvector:pg16"
  "agentp/gateway:0.1.0"
  "agentp/console:0.1.0"
  "agentp/runtime:0.1.0"
)

# 编排里已定义服务、但代码尚未实现，因此镜像还不存在。
# 判 FAIL 会让本包永远装不上；静默忽略又会让人以为"五个服务都在跑"。
# 正解：WARN 并把边界说清楚。
PENDING_IMAGES=(
  "agentp/sync:0.1.0"
)

# 只拉起镜像确实存在的服务。裸 `docker compose up` 会去创建 rt/sync，
# 因镜像不存在而整条命令失败——那是必然失败，不是环境问题。
COMPOSE_SERVICES="${AP_COMPOSE_SERVICES:-pg gw console rt}"

# ---------------------------------------------------------------- 1 运行时
sect "1/8 容器运行时"

if command -v docker >/dev/null 2>&1; then
  pass "docker 已安装：$(docker --version 2>/dev/null | head -1)"
else
  fail "未找到 docker" "安装 docker 24+ 后重跑本脚本"
fi

if docker compose version >/dev/null 2>&1; then
  pass "docker compose 插件可用：$(docker compose version --short 2>/dev/null)"
else
  fail "docker compose 插件不可用" "安装 docker-compose-plugin（注意不是老的 docker-compose 二进制）"
fi

# ---------------------------------------------------------------- 2 镜像
sect "2/8 离线镜像就位（本包不允许联网拉取）"

for img in "${REQUIRED_IMAGES[@]}"; do
  if docker image inspect "$img" >/dev/null 2>&1; then
    pass "镜像存在：$img"
  else
    fail "镜像缺失：$img" "先执行 load-images.sh 导入离线 tar 包，再重跑"
  fi
done

for img in "${PENDING_IMAGES[@]}"; do
  if docker image inspect "$img" >/dev/null 2>&1; then
    pass "镜像存在：$img"
  else
    warn "镜像未提供：$img（本 P0 尚未实现该组件，服务未定义入口，不影响 pg/gw 运行）"
  fi
done

# ---------------------------------------------------------------- 3 密钥
sect "3/8 密钥与凭据文件"

if [ -f secrets/pg_pass ]; then
  MODE=$(stat -c '%a' secrets/pg_pass 2>/dev/null || echo "unknown")
  UG=$(stat -c '%u:%g' secrets/pg_pass 2>/dev/null || echo "unknown")
  # ★ 不是 600。gw 容器以 10001:10001 非 root 运行，root:root 600 会让它在
  #   _resolve_dsn() 打开口令文件时 PermissionError，表现为容器无限重启，
  #   日志里只有一串 traceback，很容易被误判成"配置错了"。
  #   期望 0:10001 640：root 拥有（应用用户不可改写）+ gid 10001 可读。
  if [ "$MODE" = "640" ] && [ "$UG" = "0:10001" ]; then
    pass "secrets/pg_pass 权限 0:10001 mode=640"
  else
    fail "secrets/pg_pass 为 uid:gid=$UG mode=$MODE（期望 0:10001 640）" \
         "chown 0:10001 secrets/pg_pass && chmod 640 secrets/pg_pass"
  fi
  # 别只信 stat：用镜像里的同一身份实际读一次
  if docker image inspect agentp/gateway:0.1.0 >/dev/null 2>&1; then
    if docker run --rm -v "$PWD/secrets/pg_pass:/run/secrets/pg_pass:ro" \
         --entrypoint sh agentp/gateway:0.1.0 -c 'test -r /run/secrets/pg_pass' >/dev/null 2>&1; then
      pass "容器内（uid 10001）实际可读 secrets/pg_pass"
    else
      fail "容器内读不到 secrets/pg_pass（宿主 stat 看着对，容器里读不了）" \
           "镜像内 agentp 的 gid 必须与宿主 chown 用的 gid 一致（10001）；否则 gw 会无限重启"
    fi
  fi
else
  fail "缺少 secrets/pg_pass" "从交付包拷贝，或生成随机强密码后写入"
fi

if ls config/pubkeys/*.pem >/dev/null 2>&1; then
  pass "公钥已就位：$(ls config/pubkeys/*.pem | wc -l) 个（含旧 key 以便轮换期验签）"
else
  fail "config/pubkeys/ 下没有公钥" "从控制面获取 Ed25519 公钥（.pem），放到 config/pubkeys/"
fi

if ls config/tickets/*.ticket >/dev/null 2>&1; then
  pass "配额票已就位：$(ls config/tickets/*.ticket | wc -l) 个"
else
  warn "config/tickets/ 下没有配额票 —— 服务能起但所有模型调用会被拒（QUOTA_EXHAUSTED 的前置）"
fi

# ---------------------------------------------------------------- 4 零公网依赖
sect "4/8 零公网依赖扫描（核心红线）"

# ★ 例外：platform.yaml 里显式授权的出网白名单。
#   这不是放宽红线 —— 红线针对的是"不知不觉依赖了公网"；
#   白名单是"明知故犯且逐条登记"，两者必须分开报，不能混成一个数。
EGRESS_ON="no"
ALLOWED_HOSTS=""
if [ -f config/platform.yaml ]; then
  EGRESS_ON=$(awk '/^egress:/{f=1;next} /^[a-z_]+:/{f=0} f&&/^[[:space:]]+enabled:[[:space:]]*true/{print "yes"; exit}' config/platform.yaml)
  if [ "$EGRESS_ON" = "yes" ]; then
    ALLOWED_HOSTS=$(awk '/^egress:/{f=1;next} /^[a-z_]+:/{f=0} f&&/^[[:space:]]+-[[:space:]]+[A-Za-z0-9._-]+:[0-9]+/{s=$0; sub(/^[[:space:]]+-[[:space:]]+/,"",s); sub(/:[0-9]+$/,"",s); print s}' config/platform.yaml)
  fi
fi
EXTRA_FILTER=""
for h in $ALLOWED_HOSTS; do EXTRA_FILTER="$EXTRA_FILTER|://$h"; done
if [ -n "$ALLOWED_HOSTS" ]; then
  warn "已开启出网白名单（egress.enabled=true），放行：$(echo $ALLOWED_HOSTS | tr '\n' ' ')" \
       "确认每一条都是必需的；白名单进 config fingerprint，控制面可审计"
else
  pass "未开启出网白名单（egress.enabled != true）"
fi

# 允许出现的主机：本机/内网地址 + 显式白名单。其余 http(s) 一律视为公网依赖
PUBLIC_REFS=$(grep -rEno 'https?://[A-Za-z0-9._-]+' config/ 2>/dev/null \
  | grep -vE "://(127\.0\.0\.1|localhost|0\.0\.0\.0|host\.docker\.internal|10\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.)$EXTRA_FILTER" \
  | wc -l | tr -d ' ')

if [ "${PUBLIC_REFS:-0}" -eq 0 ]; then
  pass "配置内未授权的公网地址引用数 = 0（白名单内 ${ALLOWED_HOSTS:-无} 已单独列出）"
else
  fail "配置内发现 ${PUBLIC_REFS} 处未授权的公网地址引用" "改为客户内网地址或 127.0.0.1，或逐条写进 egress.allowlist；未登记的公网依赖会让断网环境直接不可用"
  grep -rEno 'https?://[A-Za-z0-9._-]+' config/ 2>/dev/null | head -5 | sed 's/^/         /'
fi

CDN_REFS=$(grep -rEino 'cdn\.|jsdelivr|unpkg|cdnjs|fonts\.googleapis|fonts\.gstatic' config/ 2>/dev/null | wc -l | tr -d ' ')
if [ "${CDN_REFS:-0}" -eq 0 ]; then
  pass "未发现 CDN / 外部字体引用"
else
  fail "发现 ${CDN_REFS} 处 CDN/外部字体引用" "静态资源必须打进镜像（历史教训：公网 CDN 在客户网络 15s 超时把页面拖死）"
fi

# ---------------------------------------------------------------- 5 资源
sect "5/8 主机资源"

AVAIL_GB=$(df -Pk . | awk 'NR==2 {printf "%d", $4/1024/1024}')
if [ "${AVAIL_GB:-0}" -ge 20 ]; then
  pass "可用磁盘 ${AVAIL_GB}G（≥20G）"
else
  fail "可用磁盘仅 ${AVAIL_GB}G" "至少预留 20G（镜像 + PG 数据 + 审计 180 天）"
fi

MEM_GB=$(awk '/MemTotal/ {printf "%d", $2/1024/1024}' /proc/meminfo 2>/dev/null || echo 0)
if [ "${MEM_GB:-0}" -ge 8 ]; then
  pass "内存 ${MEM_GB}G（≥8G）"
elif [ "${MEM_GB:-0}" -ge 4 ]; then
  warn "内存 ${MEM_GB}G，低于推荐 8G —— 本地模型场景会 OOM，纯云模型场景可接受"
else
  fail "内存仅 ${MEM_GB}G" "至少 8G"
fi

CPU=$(nproc 2>/dev/null || echo 0)
if [ "${CPU:-0}" -ge 2 ]; then
  pass "CPU 核心 ${CPU}（≥2）"
else
  fail "CPU 核心 ${CPU}" "至少 2 核"
fi

# ---------------------------------------------------------------- 6 时钟
sect "6/8 时钟与区域（票据有效期依赖）"

if command -v timedatectl >/dev/null 2>&1; then
  SYNC=$(timedatectl show -p NTPSynchronized --value 2>/dev/null || echo "unknown")
  if [ "$SYNC" = "yes" ]; then
    pass "系统时间已同步（NTP）"
  else
    warn "系统时间未确认同步（NTPSynchronized=$SYNC）—— 时钟乱跳会导致票据判过期，建议配 NTP"
  fi
else
  warn "未找到 timedatectl，无法校验时钟同步 —— 请人工确认已配 NTP"
fi
printf '         当前时间：%s\n' "$(date -Is)"

# ---------------------------------------------------------------- 7 启动与 schema
sect "7/8 启动数据面并校验数据库"

if docker compose up -d $COMPOSE_SERVICES >/dev/null 2>&1; then
  pass "docker compose up -d $COMPOSE_SERVICES 执行成功"
else
  fail "docker compose up -d $COMPOSE_SERVICES 失败" "看 docker compose logs --tail=100 的输出贴回来"
fi

for i in $(seq 1 30); do
  if docker compose exec -T pg pg_isready -U agentp -d agentp >/dev/null 2>&1; then break; fi
  sleep 2
done

if docker compose exec -T pg pg_isready -U agentp -d agentp >/dev/null 2>&1; then
  pass "PostgreSQL 就绪"
  # ★ 两问必须分开：镜像里有没有这个扩展 / DDL 有没有把它 CREATE 出来。
  # 合成一问的话，DDL 没跑会报成"镜像缺 pgvector"，运维会去换镜像（做白工）。
  AVAIL=$(docker compose exec -T pg psql -U agentp -d agentp -tAc \
        "SELECT count(*) FROM pg_available_extensions WHERE name='vector'" 2>/dev/null | tr -d '[:space:]')
  if [ "${AVAIL:-0}" = "1" ]; then
    pass "pgvector 扩展在镜像内可用"
  else
    fail "镜像内不含 pgvector（pg_available_extensions 查不到）" \
         "必须用 pgvector/pgvector:pg16；换成官方 postgres:16 就会缺此扩展，DDL 首启直接失败"
  fi
  EXT=$(docker compose exec -T pg psql -U agentp -d agentp -tAc \
        "SELECT count(*) FROM pg_extension WHERE extname='vector'" 2>/dev/null | tr -d '[:space:]')
  if [ "${EXT:-0}" = "1" ]; then
    pass "pgvector 扩展已启用"
  else
    fail "pgvector 未 CREATE（init DDL 没执行或执行失败）" \
         "手动跑：docker compose exec -T pg psql -U agentp -d agentp -f /docker-entrypoint-initdb.d/001_schema.sql 并把错误贴回来"
  fi
  CHECK=$(docker compose exec -T pg psql -U agentp -d agentp -tAc \
        "SELECT count(*) FROM information_schema.table_constraints WHERE constraint_name='dp_quota_bucket_balance_check'" 2>/dev/null | tr -d '[:space:]')
  if [ "${CHECK:-x}" = "1" ]; then
    pass "余额非负约束存在（balance >= 0）"
  else
    # 这条约束是"不穿负"的最后一道物理防线，缺失必须当 FAIL，不是 WARN
    fail "未检测到 balance >= 0 的 CHECK 约束（查询结果=${CHECK:-查询失败}）" \
         "确认 init/001_schema.sql 已执行：docker compose exec -T pg psql -U agentp -d agentp -f /docker-entrypoint-initdb.d/001_schema.sql"
  fi
else
  fail "PostgreSQL 30 次探测仍未就绪" "docker compose logs pg --tail=100"
fi

# ---------------------------------------------------------------- 8 自检端点
sect "8/8 网关自检"

# ★ 端口发布必须实测：docker 不会为"只挂在 internal 网络上的容器"编程端口转发。
#   症状极具欺骗性 —— HostConfig.PortBindings 显示配置正确，但 NetworkSettings.Ports
#   是 null、宿主上没有任何监听、curl 直接 Connection refused。
if docker compose ps gw 2>/dev/null | grep -qE '127\.0\.0\.1:[0-9]+->'; then
  pass "网关端口已发布到宿主：$(docker compose ps gw 2>/dev/null | grep -oE '127\.0\.0\.1:[0-9]+->[0-9]+/tcp' | head -1)"
else
  fail "网关端口未发布到宿主（容器只挂在 internal 网络时 docker 不做端口转发）" \
       "确认 compose 里 gw 至少挂一个非 internal 网络（front）；改完 docker compose up -d --force-recreate gw"
fi

GW_HC=$(docker compose exec -T gw python -m agentp healthcheck 2>&1)
if [ $? -eq 0 ]; then
  pass "网关进程内 healthcheck 通过：$(printf '%s' "$GW_HC" | tr -d '\r' | tail -1)"
else
  fail "网关 healthcheck 失败" "docker compose logs gw --tail=100；输出：$(printf '%s' "$GW_HC" | tr -d '\r' | tail -3 | tr '\n' ' ')"
fi

RAW=$(curl -sS -m 5 -w '\n__HTTP__%{http_code}' http://127.0.0.1:18080/internal/v1/status 2>/dev/null)
CODE="${RAW##*__HTTP__}"
DIAG="${RAW%$'\n'__HTTP__*}"

# ★ 不能只判"有没有响应"：网关把未捕获异常统一转成 500 + {"code":"INTERNAL"}，
#   旧版脚本只看非空就当 PASS，于是"端点 500"被报成"网关正常"（真实部署时踩到）。
if [ -z "$DIAG" ] || [ "${CODE:-000}" = "000" ]; then
  fail "网关 /internal/v1/status 无响应" "docker compose logs gw --tail=100"
elif [ "${CODE}" != "200" ]; then
  fail "网关 /internal/v1/status 返回 HTTP ${CODE}" \
       "有响应但服务端出错，不是正常；输出：$(printf '%s' "$DIAG" | tr -d '\r\n' | head -c 200)"
elif printf '%s' "$DIAG" | grep -qE '"code": ?"INTERNAL"'; then
  fail "网关 /internal/v1/status 返回内部错误体（HTTP 200 但内容是 500 错误）" \
       "输出：$(printf '%s' "$DIAG" | tr -d '\r\n' | head -c 200)；看 docker compose logs gw"
else
  pass "网关 /internal/v1/status 200 且结构正常"
  printf '         %s\n' "$(printf '%s' "$DIAG" | tr -d '\r\n' | head -c 420)"
  if printf '%s' "$DIAG" | grep -q '"ticket": null'; then
    fail "网关无有效配额票" "检查 config/tickets 与 config/pubkeys 是否配套；用 python -m agentp load-ticket 看拒收原因"
  fi
  if printf '%s' "$DIAG" | grep -q '"degraded": "locked"'; then
    fail "配额票已过宽限期（实例只读）" "从控制面取新票放入 config/tickets 后重启 gw"
  elif printf '%s' "$DIAG" | grep -q '"degraded": "read_only"'; then
    warn "配额票已过 period_end（只读降级）—— 尽快换新票"
  fi
  if printf '%s' "$DIAG" | grep -q '"config_fingerprint": ""'; then
    fail "网关未读到配置" "确认 config/platform.yaml 存在且被挂载到 /etc/agentp"
  fi
fi

# ---------------------------------------------------------------- 汇总
printf '\n============================================\n'
printf '自检结果：FAIL=%d  WARN=%d\n' "$FAIL" "$WARN"
if [ "$FAIL" -eq 0 ]; then
  printf '结论：可继续安装。%s\n' "$([ "$WARN" -gt 0 ] && echo '（存在 WARN，请按上面提示人工确认）')"
  printf '请把本段完整输出贴回给我们存档。\n'
  exit 0
else
  printf '结论：存在 FAIL，不得继续。修复后重跑本脚本。\n'
  printf '若无法自行修复，请把本整段输出（含上面的处理建议）一起贴回。\n'
  exit 1
fi
