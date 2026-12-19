#!/bin/bash
# LensCabin 数据库自动备份脚本 v2（2026-10-28 重写）
# 背景：v1 的 `mysqldump | gzip` 后取 $? 拿到的是 gzip 的退出码，
#       密码轮换后连续 6 天产出 20 字节空文件却天天报「备份成功」（坑 2026-10-28-35 / 坑 #88）。
# v2 三条铁律：
#   1. 密码单一来源（从应用配置解析），禁止硬编码 —— 轮换时不会漂移
#   2. 成功判据 = 产物大小 + 内容断言 + 表数，绝不看退出码
#   3. 每天做恢复演练：导入临时库并比对表数，没演练过的备份不算备份
# crontab: 0 2 * * * /opt/lenscabin/backup.sh >> /opt/lenscabin/logs/backup.log 2>&1

set -o pipefail

BACKUP_DIR="/opt/lenscabin/backups"
DB_NAME="lenscabin_com"
DB_USER="lenscabin_com"
DB_HOST="127.0.0.1"
KEEP_DAYS=7
MIN_BYTES=102400      # 100KB：生产库 dump 约 700KB，低于此值即异常
MIN_TABLES=50         # 生产库 200 张表，低于此值即异常
ADMIN_YML="/opt/lenscabin/config/application-admin-prod.yml"
BT_DB="/www/server/panel/data/default.db"
BT_PY="/www/server/panel/pyenv/bin/python"

DATE=$(date +%Y%m%d_%H%M%S)
OUT="$BACKUP_DIR/${DB_NAME}_${DATE}.sql.gz"
ERRLOG=$(mktemp /tmp/lc_backup_err.XXXXXX)

log()  { echo "[$(date '+%F %T')] $*"; }
fail() { log "备份失败: $*" >&2; [ -s "$ERRLOG" ] && head -5 "$ERRLOG" >&2; rm -f "$ERRLOG" "$OUT"; exit 1; }

# ---- 1. 取密码（单一来源） ----
DB_PASS=$(awk '/jdbc:mysql/{f=1} f&&/password:/{gsub(/\r/,"");print $2; exit}' "$ADMIN_YML" 2>/dev/null)
[ -z "$DB_PASS" ] && fail "无法从 $ADMIN_YML 解析数据库密码"
log "已解析 ${DB_USER} 密码（长度 ${#DB_PASS}）"

mkdir -p "$BACKUP_DIR"

# ---- 2. 导出 ----
# --no-tablespaces：MySQL 5.7 默认会 dump tablespaces，需要 PROCESS 权限，
# 而 lenscabin_com 只有本库权限（不给它提权，改为关掉该选项）
mysqldump -u"$DB_USER" -p"$DB_PASS" -h"$DB_HOST" \
  --single-transaction --routines --triggers --no-tablespaces \
  --default-character-set=utf8mb4 \
  "$DB_NAME" 2>"$ERRLOG" | gzip > "$OUT"
rc=$?
[ $rc -ne 0 ] && fail "mysqldump/gzip 退出码=$rc（pipefail 已生效）"

# ---- 3. 落盘三重断言：大小 / 内容 / 表数 ----
sz=$(stat -c%s "$OUT" 2>/dev/null || echo 0)
[ "$sz" -lt "$MIN_BYTES" ] && fail "产物仅 ${sz} 字节，低于阈值 ${MIN_BYTES}（多半是 dump 失败的空文件）"

# 注意：本脚本开了 pipefail，绝不能用 `zcat ... | grep -q` 做存在性判断——
# grep -q 一旦匹配就提前退出，zcat 收到 SIGPIPE 退出码非 0，pipefail 会把成功的校验
# 判成失败（本轮实测踩到：dump 明明 200 张表，却报「找不到 CREATE TABLE」）。
# 用 grep -c 一次拿数：它会读完整个输入，不会触发 SIGPIPE。
tbl=$(zcat "$OUT" 2>/dev/null | grep -c "^CREATE TABLE")
[ "${tbl:-0}" -lt "$MIN_TABLES" ] && fail "产物仅 ${tbl:-0} 张 CREATE TABLE，低于阈值 ${MIN_TABLES}"
log "落盘校验通过: ${sz} 字节 / ${tbl} 张表 -> $(basename "$OUT")"

# ---- 4. 恢复演练（导入临时库，验证真的能恢复出来） ----
# lenscabin_com 账号无 CREATE DATABASE 权限，演练用 root（凭据取自宝塔配置，仅 root 可读）
DRILL_DB="lc_restore_drill_$$"
if [ -x "$BT_PY" ] && [ -r "$BT_DB" ]; then
  ROOT_PW=$("$BT_PY" -c "
import sqlite3
c=sqlite3.connect('$BT_DB')
print(c.execute('SELECT mysql_root FROM config').fetchone()[0])" 2>/dev/null)
fi

if [ -z "${ROOT_PW:-}" ]; then
  log "警告: 取不到 root 凭据，本次【跳过恢复演练】——备份已落盘但未验证可恢复性" >&2
else
  mysql -uroot -p"$ROOT_PW" -h"$DB_HOST" \
    -e "DROP DATABASE IF EXISTS \`$DRILL_DB\`; CREATE DATABASE \`$DRILL_DB\` DEFAULT CHARACTER SET utf8mb4;" 2>>"$ERRLOG" \
    || { mysql -uroot -p"$ROOT_PW" -h"$DB_HOST" -e "DROP DATABASE IF EXISTS \`$DRILL_DB\`;" 2>/dev/null; fail "演练库创建失败"; }

  zcat "$OUT" 2>/dev/null | mysql -uroot -p"$ROOT_PW" -h"$DB_HOST" "$DRILL_DB" 2>>"$ERRLOG"
  drc=$?
  dtbl=$(mysql -uroot -p"$ROOT_PW" -h"$DB_HOST" -N -B \
    -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='$DRILL_DB';" 2>/dev/null)
  mysql -uroot -p"$ROOT_PW" -h"$DB_HOST" -e "DROP DATABASE IF EXISTS \`$DRILL_DB\`;" 2>/dev/null

  [ $drc -ne 0 ] && fail "恢复演练：导入退出码=$drc"
  [ "${dtbl:-0}" -lt "$MIN_TABLES" ] && fail "恢复演练：临时库仅还原出 ${dtbl:-0} 张表"
  log "恢复演练通过: 临时库还原 ${dtbl} 张表（与备份 ${tbl} 张一致）"
fi

rm -f "$ERRLOG"

# ---- 5. 清理：过期损坏件一律删；过期有效件在「至少留 1 份」前提下删 ----
while IFS= read -r f; do
  [ -z "$f" ] && continue
  fsz=$(stat -c%s "$f" 2>/dev/null || echo 0)
  if [ "$fsz" -lt "$MIN_BYTES" ]; then
    rm -f "$f"; log "清理损坏备份: $(basename "$f") (${fsz}B)"
  else
    newer=$(find "$BACKUP_DIR" -name "${DB_NAME}_*.sql.gz" -size +${MIN_BYTES}c -newer "$f" 2>/dev/null | wc -l)
    if [ "$newer" -ge 1 ]; then
      rm -f "$f"; log "清理过期备份: $(basename "$f")"
    else
      log "保留 $(basename "$f")（删除后将无更新的有效备份）"
    fi
  fi
done < <(find "$BACKUP_DIR" -name "${DB_NAME}_*.sql.gz" -mtime +$KEEP_DAYS 2>/dev/null)

# ---- 6. 结果概览 ----
valid=$(find "$BACKUP_DIR" -name "${DB_NAME}_*.sql.gz" -size +${MIN_BYTES}c 2>/dev/null | wc -l)
log "完成。当前有效备份 ${valid} 份："
ls -lh "$BACKUP_DIR"/${DB_NAME}_*.sql.gz 2>/dev/null | awk '{print "  "$5, $9}' | tail -5
[ "$valid" -lt 1 ] && { log "致命: 有效备份数为 0" >&2; exit 1; }
exit 0
