#!/bin/bash
# LensCabin 备份第二副本脚本（2026-10-28 新建）
# 背景：cron 里原本引用 /www/wwwroot/lenscabin.com/backup_nas.sh，但该文件【根本不存在】，
#       于是每天 03:00 定时报 "No such file or directory"，无人过问（坑 2026-10-28-35）。
# 作用：把当天最新一份【有效】备份复制到第二副本目录并做完整性校验，
#       防止单目录被误删/被勒索方盯上。可选推送到远程（配了才推，没配就告警，绝不静默）。
# crontab: 0 3 * * * bash /www/wwwroot/lenscabin.com/backup_nas.sh > /tmp/lenscabin_backup.log 2>&1

set -o pipefail

SRC_DIR="/opt/lenscabin/backups"
DST_DIR="/www/backup/failover_db"
DB_NAME="lenscabin_com"
MIN_BYTES=102400
MIN_TABLES=50
KEEP_COPIES=7

# 可选远程推送：留空即跳过（会明确告警，不静默假装成功）
# 例：REMOTE="user@host:/path/"
REMOTE=""
REMOTE_PORT=""

log()  { echo "[$(date '+%F %T')] $*"; }
fail() { log "第二副本失败: $*" >&2; exit 1; }

mkdir -p "$DST_DIR"

# ---- 1. 找源文件：取最新一份【通过大小和表数校验】的备份 ----
SRC=$(ls -t "$SRC_DIR"/${DB_NAME}_*.sql.gz 2>/dev/null | head -1)
[ -z "$SRC" ] && fail "$SRC_DIR 下无任何备份文件"

sz=$(stat -c%s "$SRC" 2>/dev/null || echo 0)
[ "$sz" -lt "$MIN_BYTES" ] && fail "最新备份 $(basename "$SRC") 仅 ${sz} 字节，拒绝复制"

# 注：不开 pipefail 的 grep -q 才是安全的；这里开了 pipefail，必须用 grep -c 读完输入
tbl=$(zcat "$SRC" 2>/dev/null | grep -c "^CREATE TABLE")
[ "${tbl:-0}" -lt "$MIN_TABLES" ] && fail "最新备份仅 ${tbl:-0} 张表，拒绝复制"

log "源备份校验通过: $(basename "$SRC") (${sz}B / ${tbl} 表)"

# ---- 2. 复制到第二副本目录 ----
DST="$DST_DIR/${DB_NAME}.sql.gz"
cp -f "$SRC" "$DST" || fail "复制失败"
dsz=$(stat -c%s "$DST" 2>/dev/null || echo 0)
[ "$dsz" -ne "$sz" ] && fail "复制后大小不一致: 源 ${sz}B vs 副本 ${dsz}B"

# 副本自身可读性校验（能解压且表数一致才算数）
dtbl=$(zcat "$DST" 2>/dev/null | grep -c "^CREATE TABLE")
[ "${dtbl:-0}" -ne "$tbl" ] && fail "副本表数 ${dtbl:-0} 与源 ${tbl} 不一致"
log "第二副本已就位: $DST (${dsz}B / ${dtbl} 表)"

# ---- 3. 保留最近 N 份副本（带日期戳）----
cp -f "$DST" "$DST_DIR/${DB_NAME}_$(date +%Y%m%d).sql.gz" 2>/dev/null
ls -t "$DST_DIR"/${DB_NAME}_2*.sql.gz 2>/dev/null | tail -n +$((KEEP_COPIES+1)) | while read -r old; do
  rm -f "$old"; log "清理旧副本: $(basename "$old")"
done

# ---- 4. 远程推送（未配置则明确告警，绝不静默通过）----
if [ -n "$REMOTE" ]; then
  if [ -n "$REMOTE_PORT" ]; then
    rsync -az -e "ssh -p $REMOTE_PORT" "$DST" "$REMOTE" || fail "远程推送失败: $REMOTE"
  else
    rsync -az "$DST" "$REMOTE" || fail "远程推送失败: $REMOTE"
  fi
  log "远程推送成功: $REMOTE"
else
  log "警告: 未配置 REMOTE，本次【未做异地推送】——当前只有本机两份副本，" \
      "生产机无法主动访问内网 NAS，如需真异地请在 REMOTE 填入可访问的远端路径" >&2
fi

log "完成。副本目录现状："
ls -lh "$DST_DIR"/${DB_NAME}*.sql.gz 2>/dev/null | awk '{print "  "$5, $9}' | head -5
exit 0
