#!/bin/bash
# LensCabin 数据库自动备份脚本 v3（2026-10-28 合并版）
#
# 版本沿革：
#   v1：`mysqldump | gzip` 后取 $? 拿到的是 gzip 的退出码 + 密码硬编码，
#       轮换后连续 6 天产出 20 字节空文件却天天报「备份成功」（坑 2026-10-28-39 / 坑 #92）
#   v2：三重断言 + 恢复演练 + 清理保护（另一会话 21:15 产出）
#   v3：在 v2 基础上，凭据改为「优先 .my.cnf，回退 yaml 解析」，保留期 7→14 天
#
# 四条铁律：
#   1. 凭据外置（/root/.my.cnf，600），禁止硬编码 —— 轮换时不会漂移
#   2. 成功判据 = 产物大小 + 内容断言 + 表数，绝不看退出码
#   3. 每天做恢复演练：导入临时库并比对表数，没演练过的备份不算备份
#   4. 清理时保证「至少留 1 份有效备份」，绝不允许把有效备份删空
# crontab: 0 2 * * * /opt/lenscabin/backup.sh >> /opt/lenscabin/logs/backup.log 2>&1

set -o pipefail

BACKUP_DIR="/opt/lenscabin/backups"
DB_NAME="lenscabin_com"
DB_USER="lenscabin_com"
DB_HOST="127.0.0.1"
MY_CNF="/root/.my.cnf"
KEEP_DAYS=14
MIN_BYTES=102400      # 100KB：生产库 dump 约 620KB，低于此值即异常
MIN_TABLES=50         # 生产库 200 张表，低于此值即异常
ADMIN_YML="/opt/lenscabin/config/application-admin-prod.yml"
BT_DB="/www/server/panel/data/default.db"
BT_PY="/www/server/panel/pyenv/bin/python"

DATE=$(date +%Y%m%d_%H%M%S)
OUT="$BACKUP_DIR/${DB_NAME}_${DATE}.sql.gz"
ERRLOG=$(mktemp /tmp/lc_backup_err.XXXXXX)

log()  { echo "[$(date '+%F %T')] $*"; }
fail() { log "备份失败: $*" >&2; [ -s "$ERRLOG" ] && head -5 "$ERRLOG" >&2; rm -f "$ERRLOG" "$OUT"; exit 1; }

# ---- 1. 凭据：优先 .my.cnf（600，root 专属），回退到应用 yaml 解析 ----
MYSQL_CONN_ARGS=""
if [ -r "$MY_CNF" ] && mysql --defaults-file="$MY_CNF" -e "SELECT 1" >/dev/null 2>&1; then
  log "凭据来源: $MY_CNF（外置，推荐）"
  MYSQL_CONN_ARGS="--defaults-file=$MY_CNF"
  ROOT_CONN_ARGS=""
else
  DB_PASS=$(awk '/jdbc:mysql/{f=1} f&&/password:/{gsub(/\r/,"");print $2; exit}' "$ADMIN_YML" 2>/dev/null)
  [ -z "$DB_PASS" ] && fail "无法获取数据库密码（.my.cnf 不可用且 $ADMIN_YML 解析失败）"
  log "凭据来源: $ADMIN_YML（回退，长度 ${#DB_PASS}）——建议检查 $MY_CNF"
  MYSQL_CONN_ARGS="-u$DB_USER -p$DB_PASS -h$DB_HOST"
  ROOT_CONN_ARGS=""
fi

mkdir -p "$BACKUP_DIR" "$(dirname /opt/lenscabin/logs/backup.log)"

# ---- 2. 导出 ----
# --no-tablespaces：MySQL 5.7 默认会 dump tablespaces，需要 PROCESS 权限，
# 而 lenscabin_com 只有本库权限（不给它提权，改为关掉该选项）
mysqldump $MYSQL_CONN_ARGS \
  --single-transaction --routines --triggers --no-tablespaces \
  --default-character-set=utf8mb4 \
  "$DB_NAME" 2>"$ERRLOG" | gzip > "$OUT"
rc=$?
[ $rc -ne 0 ] && fail "mysqldump/gzip 退出码=$rc（pipefail 已生效）"

# ---- 3. 落盘三重断言：大小 / 内容 / 表数 ----
sz=$(stat -c%s "$OUT" 2>/dev/null || echo 0)
[ "$sz" -lt "$MIN_BYTES" ] && fail "产物仅 ${sz} 字节，低于阈值 ${MIN_BYTES}（多半是 dump 失败的空文件）"

# 坑：本脚本开了 pipefail，绝不能用 `zcat ... | grep -q` 做存在性判断——
# grep -q 一旦匹配就提前退出，zcat 收到 SIGPIPE 退出码非 0，pipefail 会把成功的校验
# 判成失败。用 grep -c 一次拿数：它会读完整个输入，不会触发 SIGPIPE。
tbl=$(zcat "$OUT" 2>/dev/null | grep -c "^CREATE TABLE")
[ "${tbl:-0}" -lt "$MIN_TABLES" ] && fail "产物仅 ${tbl:-0} 张 CREATE TABLE，低于阈值 ${MIN_TABLES}"
log "落盘校验通过: ${sz} 字节 / ${tbl} 张表 -> $(basename "$OUT")"

# ---- 4. 恢复演练（导入临时库，验证真的能恢复出来） ----
# lenscabin_com 账号无 CREATE DATABASE 权限，演练用 root（凭据取自宝塔配置，仅 root 可读）
DRILL_DB="lc_restore_drill_$$"
ROOT_PW=""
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
  log "恢复演练通过: 临时库还原 ${dtbl} 张表（备份 ${tbl} 张）"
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
