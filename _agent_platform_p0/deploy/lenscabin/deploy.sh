#!/usr/bin/env bash
# LensCabin 自用数据面 · 服务端部署脚本（在 121.229.160.2 上执行）
#
#   bash /opt/agentp/deploy/lenscabin/deploy.sh
#
# 起的容器：pg / gw / console / rt（四个都有真实镜像）。
# sync 的镜像还没有代码，写进编排只是把接口与挂载定死，不放进默认清单。
set -euo pipefail

ROOT="${AP_ROOT:-/opt/agentp}"
cd "$ROOT"

log()  { printf '\n\033[1m== %s ==\033[0m\n' "$*"; }
warn() { printf '\033[33m[WARN]\033[0m %s\n' "$*"; }
die()  { printf '\033[31m[FAIL]\033[0m %s\n' "$*" >&2; exit 1; }

log "0. 前置检查"
command -v docker >/dev/null || die "docker 不存在"

# ★★ 自动防线（坑 #62、#74 —— 同一个错连犯两次）：仓库里有两份同名配置，
#   config/platform.yaml（客户模板，tenant=acme）与 deploy/lenscabin/prod/platform.vN.yaml
#   （生产实例，tenant=lenscabin）。部署包若混入模板并解开，会把生产配置盖掉，
#   且模板 version 恰好也可能相同 → 网关拒收（同版本内容不同）或 tenant 错乱。
#   所以这里核对租户：不对就拒绝部署并给出恢复路径，而不是让网关以错误配置启动。
EXPECTED_TENANT="${AP_TENANT:-lenscabin}"
TENANT_IN_CFG=$(grep -m1 -E '^tenant:' config/platform.yaml 2>/dev/null | awk '{print $2}')
if [ "${TENANT_IN_CFG:-}" != "$EXPECTED_TENANT" ]; then
  die "config/platform.yaml 的 tenant 是 '${TENANT_IN_CFG:-<无>}'，不是本实例的 '$EXPECTED_TENANT'。
     大概率是部署包里混入了客户模板（config/platform.yaml 是模板，tenant=acme）。
     恢复：ls -t /opt/backups/agentp-*.tgz | head -1 取最新备份，
           tar xzf <备份> -C /tmp -p && cp /tmp/config/platform.yaml /opt/agentp/config/platform.yaml
     正确做法：部署包不要打 config/（模板）；实例配置单独 cp platform.vN.yaml。"
fi
echo "config tenant = $TENANT_IN_CFG ✓（与实例预期一致）"
docker compose version >/dev/null 2>&1 || die "docker compose 插件缺失"
[ -f config/platform.yaml ]      || die "缺 config/platform.yaml"
[ -f init/001_schema.sql ]       || die "缺 init/001_schema.sql"
[ -f gateway/Dockerfile ]        || die "缺 gateway/Dockerfile"
[ -f secrets/pg_pass ]           || die "缺 secrets/pg_pass（现场生成，不随包分发）"
[ -s secrets/pg_pass ]           || die "secrets/pg_pass 是空文件"
[ -f config/pubkeys/k2026a.pem ] || warn "没找到公钥 k2026a.pem，票会全部验签失败"
[ -f config/tickets/T-202610-0001.ticket ] || warn "没找到配额票，服务会以只读启动"

# ★ 口令文件权限：容器里的 gw 以 UID/GID 10001 非 root 运行，
#   纯 root:root 600 会让它 PermissionError 无限重启（真实部署才暴露的问题）。
#   故做成 root 拥有 + gid 10001 可读；root 拥有保证应用用户不能改它。
PERM=$(stat -c '%a' secrets/pg_pass)
OWN=$(stat -c '%u:%g' secrets/pg_pass)   # 用数字 gid：宿主上通常没有 gid 10001 的组名，%G 会显示 UNKNOWN
if [ "$PERM" != "640" ] || [ "$OWN" != "0:10001" ]; then
  warn "secrets/pg_pass 当前 uid:gid=$OWN mode=$PERM，修正为 0:10001 640（gw 容器以 gid 10001 读取）"
  chown 0:10001 secrets/pg_pass
  chmod 640 secrets/pg_pass
fi
stat -c 'pg_pass = uid:gid=%u:%g mode=%a' secrets/pg_pass

# 上游模型凭据同理：gw 以 gid 10001 读 /run/secrets/providers/*.token。
# 这里逐份检查而不是只看目录 —— 目录对了、里面文件还是 root:root 600 的话，
# 表现为调用时才 401/读凭据失败，比起不来难查得多。
# 人审令牌（console 的写接口凭证）。rt 不挂它 —— 所以运行时批不了自己的工单。
# 没有令牌 console 会拒绝一切写操作（fail closed），所以这里要生成一个。
if [ ! -f secrets/console/token ]; then
  mkdir -p secrets/console
  # 32 字节随机，十六进制输出；不用 openssl 是为了不依赖额外工具
  head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n' > secrets/console/token
  echo "" >> secrets/console/token
fi
chown 0:10001 secrets/console secrets/console/token
chmod 750 secrets/console
chmod 640 secrets/console/token
stat -c "console token = uid:gid=%u:%g mode=%a  %n" secrets/console/token
echo "（令牌内容不打印。它只对持有者有意义。）"

if [ -d secrets/providers ]; then
  chown 0:10001 secrets/providers
  chmod 750 secrets/providers
  found=0
  for t in secrets/providers/*.token; do
    [ -f "$t" ] || continue
    found=1
    chown 0:10001 "$t"
    chmod 640 "$t"
    stat -c "cred = uid:gid=%u:%g mode=%a  %n" "$t"
  done
  [ "$found" = "1" ] || warn "secrets/providers 下没有 *.token：启用真实模型时 provider 的 cred_file 会读不到"
fi

grep -q '^tenant: lenscabin$' config/platform.yaml \
  || die "config/platform.yaml 的 tenant 不是 lenscabin（票里的 tenant 必须完全一致）"

# 私钥绝不能出现在数据面
if find . -name '*.key.pem' | grep -q .; then
  find . -name '*.key.pem'
  die "数据面目录里出现控制面私钥，拒绝部署（私钥只属于控制面）"
fi

log "1. 构建网关镜像（WITH_PG=1：镜像自带 psycopg 与连接池）"
docker build \
  --build-arg WITH_PG=1 \
  --build-arg PIP_INDEX_URL="${AP_PIP_INDEX_URL:-https://pypi.org/simple}" \
  --build-arg PIP_TRUSTED_HOST="${AP_PIP_TRUSTED_HOST:-}" \
  -f gateway/Dockerfile \
  -t agentp/gateway:0.1.0 \
  . 2>&1 | tail -25

docker image inspect agentp/gateway:0.1.0 >/dev/null || die "镜像构建后仍不存在"

# ★ 用镜像里的同一身份实际读一次口令，别只信 stat。
#   "宿主上 640 root:10001" 和 "容器里 uid 10001 真能读" 是两件事：
#   镜像里的 agentp 组 gid 若不是 10001，宿主的 chown 就白做。
docker run --rm -v "$ROOT/secrets/pg_pass:/run/secrets/pg_pass:ro" \
  --entrypoint sh agentp/gateway:0.1.0 \
  -c 'id; test -r /run/secrets/pg_pass && echo "pg_pass 可读，$(wc -c < /run/secrets/pg_pass) 字节"' \
  || die "容器内读不到 secrets/pg_pass（镜像内 agentp 的 gid 与宿主 chown 的 gid 不一致）"

log "2. 起 pg 与 gw"
docker compose up -d pg gw 2>&1 | tail -20

log "3. 等待 pg 健康"
for i in $(seq 1 60); do
  CID=$(docker compose ps -q pg 2>/dev/null | head -1)
  S=""
  [ -n "$CID" ] && S=$(docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$CID" 2>/dev/null || true)
  if [ "$S" = "healthy" ]; then
    echo "pg healthy（耗时 $((i*2))s，容器 $CID）"
    break
  fi
  if [ "$i" = "60" ]; then
    docker compose logs pg --tail=40
    die "pg 120s 未就绪（最后状态=${S:-未创建}）"
  fi
  sleep 2
done

log "4. 等待 gw 起服务并加载票"
GW_OK=0
for i in $(seq 1 40); do
  CID=$(docker compose ps -q gw 2>/dev/null | head -1)
  if [ -n "$CID" ]; then
    ST=$(docker inspect --format '{{.State.Status}}/{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$CID" 2>/dev/null || true)
    RS=$(docker inspect --format '{{.RestartCount}}' "$CID" 2>/dev/null || echo 0)
    case "$ST" in
      running/healthy) echo "gw healthy（耗时 $((i*2))s，重启次数=$RS）"; GW_OK=1; break ;;
      restarting/*|exited/*)
        # 一看到崩溃就立刻打日志，别等 80 秒
        echo "gw 状态异常 $ST（重启次数=$RS），打印日志："
        docker compose logs gw --tail=30 || true
        die "gw 启动失败（状态 $ST）"
        ;;
    esac
  fi
  sleep 2
done
[ "$GW_OK" = "1" ] || { docker compose logs gw --tail=40 || true; die "gw 80s 内未 healthy"; }
docker compose ps

log "5. 容器内自检"
for i in $(seq 1 30); do
  if docker compose exec -T gw python -m agentp healthcheck 2>&1; then
    break
  fi
  [ "$i" = "30" ] && die "gw healthcheck 连续失败"
  sleep 2
done

log "6. 宿主机回环探活"
curl -sS --max-time 5 http://127.0.0.1:18080/healthz || die "/healthz 无响应"
echo
curl -sS --max-time 5 http://127.0.0.1:18080/internal/v1/quota || die "/internal/v1/quota 无响应"
echo

log "7. 数据库侧核对"
docker compose exec -T pg psql -U agentp -d agentp -c \
  "SELECT tenant_code, ticket_no, ticket_rev, balance, reserved, total_consumed, period_end FROM dp_quota_bucket;"
docker compose exec -T pg psql -U agentp -d agentp -c \
  "SELECT conname FROM pg_constraint WHERE conname LIKE 'dp_quota_bucket%check';"
docker compose exec -T pg psql -U agentp -d agentp -c \
  "SELECT extname FROM pg_extension WHERE extname IN ('vector','pgcrypto');"

log "部署完成"
echo "网关仅监听 127.0.0.1:18080（按设计由客户自己的反向代理暴露，不直接对外）"
