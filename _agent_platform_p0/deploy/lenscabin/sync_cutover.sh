#!/usr/bin/env bash
# 用量上行（sync）切换工具 —— 在**数据面宿主机**上执行（默认 /opt/agentp）
#
#   bash deploy/lenscabin/sync_cutover.sh status   # 看容器与出箱积压（不动任何东西）
#   bash deploy/lenscabin/sync_cutover.sh check    # 零副作用预检（起一次性容器，同 egress 网络）
#   bash deploy/lenscabin/sync_cutover.sh on       # check 通过 → 备份 → 翻 mode=online → 起 sync
#   bash deploy/lenscabin/sync_cutover.sh off      # 停 sync → 翻回 mode=export
#
# ★ 为什么"翻一行配置"要单独做成交互很重的脚本：
#   1. mode=online 是**单向**动作：发了真包，控制面 (tenant, packet_no) 就前进了，
#      想让控制面重来只能人工清库 —— 而"清库"是最不该在深夜做的事；
#   2. 出网能力是**物理开关**（docker-compose.egress.yml），必须与 mode 同步打开，
#      只改一处会得到"mode=online 但连不通"或"能出网但没在传"的假象；
#   3. 预检必须用**和未来容器同一个网络**（ext），在宿主机 curl 只能证明宿主机通。
set -euo pipefail

ROOT="${AP_ROOT:-/opt/agentp}"
CONFIG="$ROOT/config/platform.yaml"
COMPOSE_BASE="-f docker-compose.yml"
COMPOSE_EGRESS="-f docker-compose.yml -f docker-compose.egress.yml"
CONTROL_URL="${AP_CONTROL_URL:-https://lenscabin.com/agentp/api}"
TENANT="${AP_TENANT:-lenscabin}"
KEY_IN_CONTAINER="/run/secrets/pkt-2026a.key.pem"

bump_version() {
  # version 单调递增是 bootstrap 防线的前提（同 version 必须同内容）。
  local f="$1"
  local cur; cur=$(grep -m1 -E '^version: [0-9]+' "$f" | awk '{print $2}')
  [ -n "$cur" ] || die "config 里找不到 version 行"
  sed -i "s/^version: [0-9]*\$/version: $((cur + 1))/" "$f"
  echo "config version: $cur → $((cur + 1))"
}

log()  { printf '\n\033[1m== %s ==\033[0m\n' "$*"; }
warn() { printf '\033[33m[WARN]\033[0m %s\n' "$*"; }
die()  { printf '\033[31m[FAIL]\033[0m %s\n' "$*" >&2; exit 1; }

cd "$ROOT" || die "进不去 $ROOT"

[ -f "$CONFIG" ] || die "没有 $CONFIG（先跑 deploy.sh）"

sync_mode() { grep -c '^  mode: online$' "$CONFIG" || true; }
outbox()    { docker compose $COMPOSE_BASE exec -T pg psql -U agentp -d agentp -c \
                "SELECT status, COUNT(*) cnt, MIN(packet_no), MAX(packet_no) FROM dp_usage_outbox GROUP BY 1 ORDER BY 1;" 2>/dev/null || true; }

cmd_status() {
  log "容器"
  docker ps -a --format '{{.Names}}\t{{.Status}}' | grep -E 'dp-(sync|gw|pg)' || true
  log "出箱积压（PENDING=待投 / SENT=发了没回执 / ACKED=已确认）"
  outbox
  log "sync 当前 mode"
  grep -n -A2 '^sync:' "$CONFIG" | head -5
}

cmd_check() {
  log "0. 前置"
  [ -f "$ROOT/secrets/pkt-2026a.key.pem" ] || die "缺 secrets/pkt-2026a.key.pem（tools/gen_packet_key.py 生成，公钥已交控制面）"
  [ -f "$ROOT/verify/check_sync_online_preflight.py" ] || die "缺 verify/check_sync_online_preflight.py"

  log "1. 预检（一次性容器，与 sync 同 egress 网络；不写控制面任何数据）"
  docker compose $COMPOSE_EGRESS run --rm --no-deps -T \
    -v "$ROOT/verify:/w:ro" \
    --entrypoint python sync /w/check_sync_online_preflight.py \
      --base-url "$CONTROL_URL" --tenant "$TENANT" \
      --key "$KEY_IN_CONTAINER" \
      --expect-next-no "${AP_EXPECT_NEXT_NO:-1}"
  local rc=$?
  if [ "$rc" != "0" ]; then
    die "预检未通过（见上）。**不要**翻 mode=online：白烧 attempts，涨满后队头永久卡死。"
  fi
  echo "预检通过。下一步：bash deploy/lenscabin/sync_cutover.sh on"
}

cmd_on() {
  local n; n=$(sync_mode)
  [ "$n" = "0" ] || { warn "config 里已经是 online（$n 处），跳过翻转"; }

  cmd_check

  log "2. 备份"
  local ts; ts=$(date +%Y%m%d-%H%M%S)
  mkdir -p "$ROOT/backups"
  cp "$CONFIG" "$ROOT/backups/platform.yaml.bak-synccutover-$ts"
  echo "config 备份 → $ROOT/backups/platform.yaml.bak-synccutover-$ts"
  # 游标必须单独留证：出事后判断"发到第几包"全靠它
  docker compose $COMPOSE_BASE exec -T pg psql -U agentp -d agentp -c \
    "SELECT * FROM dp_usage_seq; SELECT packet_no, status, attempts FROM dp_usage_outbox ORDER BY packet_no;" \
    > "$ROOT/backups/cursor-$ts.txt" 2>&1 || true
  echo "游标/积压快照 → $ROOT/backups/cursor-$ts.txt"

  log "3. 翻 mode=export → online（只改 sync 段那一行）"
  # 精确性防线：整个文件里 `^  mode: export$` 必须恰好 1 处，否则宁可不改
  local cnt; cnt=$(grep -c '^  mode: export$' "$CONFIG" || true)
  if [ "$cnt" != "1" ]; then
    die "config 里 '^  mode: export\$' 出现 $cnt 次（期望 1）。不敢 sed，请手工确认后改。"
  fi
  sed -i 's/^  mode: export$/  mode: online/' "$CONFIG"
  # ★ 翻 mode = 配置内容变更，必须同步升 version：bootstrap 会把 config 全文指纹
  #   登记进 dp_config，"同 version 两份内容"会被防线当事故拒收（2026-10-28 踩过：
  #   预检容器登记了 export 版指纹，sed 翻 online 后 sync 起不来，只能人工升 version）。
  bump_version "$CONFIG"
  grep -n -A2 '^sync:' "$CONFIG" | head -5

  log "4. 起 sync（含 egress 叠加层 —— 这一步才真正允许出网）"
  docker compose $COMPOSE_EGRESS up -d sync 2>&1 | tail -10

  log "5. 观察首轮（60s 一轮；先只放 1 个包时最容易看清）"
  sleep 20
  docker compose $COMPOSE_EGRESS logs --tail=20 sync || true
  outbox
  cat <<'TIP'

判读：
  - ACKED 增长、PENDING 归零      → 正常
  - 卡在 SENT 且 last_error 为空  → 请求发出但没回执（网络单向/超时），看 nginx access_log
  - PENDING 反复回退 + last_error → 看错误码：
      401 PACKET_BAD_SIGNATURE → 私钥与已部署公钥不是一对（预检本应拦住）
      409 SEQ_GAP              → 号段不对齐（本地库恢复过？），**不要**清远端表
      429                      → nginx 限流（5r/s burst 20），降速即可
回滚：bash deploy/lenscabin/sync_cutover.sh off
TIP
}

cmd_off() {
  log "1. 停 sync（先停发送，再退状态）"
  docker compose $COMPOSE_EGRESS stop sync 2>&1 | tail -3 || true
  log "2. 翻回 mode=online → export"
  local n; n=$(sync_mode)
  if [ "$n" != "0" ]; then
    sed -i 's/^  mode: online$/  mode: export/' "$CONFIG"
    bump_version "$CONFIG"
    echo "已改回 export（version 同步 +1，回滚也是配置变更）"
  else
    echo "本来就是 export"
  fi
  grep -n -A2 '^sync:' "$CONFIG" | head -5
  warn "已发出的包**没有**撤回：控制面已收下的包号不会再接受同号不同内容的重发。
     本地游标不受影响；下次 online 会从下一个号继续。"
}

case "${1:-}" in
  status) cmd_status ;;
  check)  cmd_check ;;
  on)     cmd_on ;;
  off)    cmd_off ;;
  *)
    cat <<'USAGE'
用法：bash deploy/lenscabin/sync_cutover.sh <status|check|on|off>

  status  看容器、出箱积压、当前 mode（只读）
  check   零副作用预检：证明链路通、私钥被接受、包号对齐（不动配置、不写控制面）
  on      预检 → 备份 → 翻 mode=online → 起 sync（叠加 egress 出网层）
  off     停 sync → 翻回 mode=export（已发出的包不撤回）

★ on 之前请确认两件外部条件（脚本查不到）：
  1. 客户/机房出网白名单已放行 lenscabin.com:443
  2. 控制面已放好公钥 /opt/lenscabin/agentp/pubkeys/pkt-2026a.pem 并重启 admin
USAGE
    exit 2 ;;
esac
