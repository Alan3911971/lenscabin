#!/bin/bash
# =============================================================================
# LensCabin 数据库备份「异地第二副本」拉取脚本（2026-10-29 新建）
#
# 为什么是 pull 而不是 push
# -------------------------
# 生产机在公网（121.229.160.2），NAS 在用户内网（192.168.31.228）。
# **生产机主动访问不到 NAS**，这个方向物理不通——生产端 backup_nas.sh 的
# `REMOTE` 留空就是这个原因，它的日志每天都会老实承认「本次未做异地推送」。
#
# 所以本脚本反向做：由**能同时访问两端的本机**去生产拉、再推 NAS。
# 好处是**不需要新增任何密钥**：生产侧复用现有 `tycloud-deploy.key`，
# NAS 侧复用现有 `id_ed25519`，不动生产机 authorized_keys。
# 代价（必须知道）：**依赖本机在线**，本机关机的那天就没有异地副本。
# 若要做到 7×24 无人值守，需要给 NAS 单独生成一把专用密钥并加到生产机
# authorized_keys —— 那属于「新增可信入口」，须用户授权后另行实施。
#
# 校验策略：三方 md5 必须一致（生产 = 本机 = NAS），且 gzip 可解、表数达标。
# 任何一步不满足都非零退出，绝不「看起来成功」。
#
# 用法（本机 Git Bash）：
#   bash _ops/pull_backup_to_nas.sh            # 正常拉取
#   bash _ops/pull_backup_to_nas.sh --check    # 只体检，不传输
# =============================================================================
set -uo pipefail

PROD_SH="${PROD_SH:-/c/Users/Alandell/lc2.sh}"     # 生产通道封装（ssh 8036 + 团队钥）
NAS_HOST="${NAS_HOST:-alan@192.168.31.228}"
NAS_DIR="${NAS_DIR:-/volume1/homes/alan/backup/lenscabin-db}"
DB_NAME="lenscabin_com"
KEEP=14                       # NAS 上保留最近 N 份
NAS_KEY="${NAS_KEY:-/c/Users/Alandell/.ssh/id_ed25519}"   # 显式指定：计划任务环境的 HOME 未必指向本用户

# 注：timeout 不能直接作用于 shell 函数，所以把 timeout 放进函数内部
nas_ssh() {
    local t="$1"; shift
    local opts=(-o StrictHostKeyChecking=no -o ConnectTimeout=10)
    [ -r "$NAS_KEY" ] && opts+=(-i "$NAS_KEY" -o IdentitiesOnly=yes)
    timeout "$t" ssh "${opts[@]}" "$@"
}
MIN_BYTES=102400              # 100KB，低于此判为坏备份
MIN_TABLES=150                # 正常 203 张表；低于 150 视为残缺
CHECK_ONLY=0
[ "${1:-}" = "--check" ] && CHECK_ONLY=1

log()  { echo "[$(date '+%F %T')] $*"; }
die()  { log "!! 失败: $*" >&2; exit 1; }

# 所有本机侧解析都要去 CRLF，否则 Windows 下比较必然不等
q() { tr -d '\r\n'; }

[ -x "$PROD_SH" ] || die "生产通道脚本不可执行：$PROD_SH"

echo "=============================================="
log "步骤 1/5 查生产最新备份"
LATEST=$(bash "$PROD_SH" "ls -t /opt/lenscabin/backups/${DB_NAME}_*.sql.gz | head -1" 2>/dev/null | q)
[ -n "$LATEST" ] || die "生产上找不到任何 ${DB_NAME}_*.sql.gz"
NAME=$(basename "$LATEST")
log "  最新备份: $NAME"

META=$(bash "$PROD_SH" "stat -c%s $LATEST; md5sum $LATEST" 2>/dev/null | tr -d '\r')
R_SIZE=$(echo "$META" | head -1 | tr -d ' \n')
R_MD5=$(echo "$META" | tail -1 | awk '{print $1}' | tr -d '\\')
[ -n "$R_SIZE" ] && [ -n "$R_MD5" ] || die "取生产元信息失败"
log "  生产: ${R_SIZE}B  md5=$R_MD5"

[ "$R_SIZE" -lt "$MIN_BYTES" ] && die "生产最新备份仅 ${R_SIZE}B，低于 ${MIN_BYTES}B，这是坏备份（历史上出过 20 字节空壳），拒绝搬运"

# ---- NAS 侧：已存在同 md5 就跳过（幂等，每天重复跑不重复占空间）----
echo "----------------------------------------------"
log "步骤 2/5 查 NAS 现有副本"
NAS_LIST=$(nas_ssh 40 "$NAS_HOST" "ls -1 $NAS_DIR 2>/dev/null" | tr -d '\r' || true)
NAS_CNT=$(echo "$NAS_LIST" | grep -c "${DB_NAME}_.*\.sql\.gz" || true)
log "  NAS 现有 ${NAS_CNT} 份副本（上限 $KEEP）"

if [ "$CHECK_ONLY" -eq 1 ]; then
    log "--check 模式：只体检不传输，结束"
    echo "$NAS_LIST" | grep "${DB_NAME}_.*\.sql\.gz" | tail -5 | sed 's/^/    /'
    exit 0
fi

WORK=$(mktemp -d)
# 注：某些沙箱会拦截 rm -rf，失败也不影响主流程（临时目录在 /tmp，系统自清）
trap 'rm -rf "$WORK" 2>/dev/null || true' EXIT
LOCAL="$WORK/$NAME"

echo "----------------------------------------------"
log "步骤 3/5 下载到本机"
bash "$PROD_SH" "cat $LATEST" > "$LOCAL" 2>/dev/null || die "下载失败"
L_SIZE=$(stat -c%s "$LOCAL")
[ "$L_SIZE" = "$R_SIZE" ] || die "本机大小 ${L_SIZE}B ≠ 生产 ${R_SIZE}B"
L_MD5=$(md5sum "$LOCAL" | awk '{print $1}' | tr -d '\\')
[ "$L_MD5" = "$R_MD5" ] || die "本机 md5=$L_MD5 ≠ 生产 $R_MD5，传输被破坏"
log "  本机: ${L_SIZE}B  md5=$L_MD5  一致"

# 内容级校验：能解压 + 表数达标（md5 一致只证明比特没坏，不证明备份本身是完整备份）
TBLS=$(zcat "$LOCAL" 2>/dev/null | grep -c "^CREATE TABLE" || true)
[ "${TBLS:-0}" -ge "$MIN_TABLES" ] || die "解压后仅 ${TBLS:-0} 张表（要求 ≥${MIN_TABLES}），源备份本身不完整"
log "  内容校验: ${TBLS} 张表 ≥ ${MIN_TABLES}  通过"

echo "----------------------------------------------"
log "步骤 4/5 推送到 NAS"
if echo "$NAS_LIST" | grep -qx "$NAME"; then
    # 同名已存在：比对 md5 决定是否覆盖
    N_MD5=$(nas_ssh 40 "$NAS_HOST" "md5sum $NAS_DIR/$NAME 2>/dev/null" | tr -d '\r' | awk '{print $1}' | tr -d '\\')
    if [ "$N_MD5" = "$L_MD5" ]; then
        log "  NAS 已有同名同内容副本，跳过上传（幂等）"
    else
        log "  NAS 同名但 md5 不同（$N_MD5），覆盖上传"
        nas_ssh 180 "$NAS_HOST" "cat > $NAS_DIR/$NAME" < "$LOCAL" || die "上传失败"
    fi
else
    nas_ssh 180 "$NAS_HOST" "cat > $NAS_DIR/$NAME" < "$LOCAL" || die "上传失败"
fi

N_MD5=$(nas_ssh 40 "$NAS_HOST" "md5sum $NAS_DIR/$NAME 2>/dev/null" | tr -d '\r' | awk '{print $1}' | tr -d '\\')
[ "$N_MD5" = "$L_MD5" ] || die "NAS 校验失败：$N_MD5 ≠ $L_MD5"
log "  NAS: md5=$N_MD5  与生产/本机一致"

echo "----------------------------------------------"
log "步骤 5/5 NAS 侧保留策略（最近 $KEEP 份）"
nas_ssh 40 "$NAS_HOST" \
  "ls -t $NAS_DIR/${DB_NAME}_*.sql.gz 2>/dev/null | tail -n +\$(( $KEEP + 1 )) | xargs -r rm -f; \
   ls -lh $NAS_DIR/${DB_NAME}_*.sql.gz 2>/dev/null | awk '{print \"    \" \$5, \$9}'"

echo "=============================================="
log "✅ 异地副本完成：$NAME (${L_SIZE}B / ${TBLS} 表 / md5 $L_MD5)"
log "   生产 /opt/lenscabin/backups → NAS $NAS_DIR"
log "   ⚠ 本脚本依赖本机在线才执行；本机关机当日无异地副本"
exit 0
