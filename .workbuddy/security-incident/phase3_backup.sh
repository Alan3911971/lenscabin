#!/bin/bash
# 阶段三-A：修复备份脚本（事故最大放大器：静默失败 6 天）
# 根因：① 脚本硬编码旧密码，10-22 轮换后失效 ② [ $? -eq 0 ] 检查的是管道末尾 gzip 的退出码，
#       mysqldump 的失败被吞掉，照样打印"备份成功"，产出 20 字节空壳
set -u
echo "########## 阶段三-A 备份修复 $(date '+%F %T') ##########"

echo; echo "===== [1] 备份旧脚本 ====="
cp -a /opt/lenscabin/backup.sh /opt/lenscabin/backup.sh.bak-$(date +%Y%m%d) 2>&1 && echo "已备份"

echo; echo "===== [2] 凭据外置到 /root/.my.cnf(600) ====="
# 从应用 yaml 解析当前密码，避免再出现硬编码不同步
APP_PW=$(grep -rh 'password:' /opt/lenscabin/config/*.yml 2>/dev/null | head -1 | sed 's/.*password: *//; s/["'"'"']//g' | tr -d '\r')
if [ -z "$APP_PW" ]; then echo "!! 无法从 yaml 解析密码，中止"; exit 1; fi
cat > /root/.my.cnf <<EOF
[client]
user=lenscabin_com
password=$APP_PW
host=127.0.0.1
EOF
chmod 600 /root/.my.cnf
echo "已写入 /root/.my.cnf"
echo "--- 验证凭据可用 ---"
mysql --defaults-file=/root/.my.cnf -e "SELECT 'CREDENTIAL_OK' AS r, @@bind_address AS bind_addr;" 2>&1 | grep -v Warning

echo; echo "===== [3] 写入修复后的备份脚本 ====="
cat > /opt/lenscabin/backup.sh <<'SCRIPT'
#!/bin/bash
# LensCabin 数据库自动备份（2026-10-28 修复静默失败缺陷）
# 修复要点：
#   1. set -o pipefail —— 管道任一环失败都能捕获（旧版只检查 gzip 退出码，mysqldump 报错被吞）
#   2. 凭据外置到 /root/.my.cnf，不再硬编码（旧版 10-22 换密码后失效，产出 20 字节空壳）
#   3. 产物非空校验 —— 小于 10KB 直接判失败
#   4. 失败时保留坏文件并打印醒目告警，不再谎报成功
# crontab: 0 2 * * * /opt/lenscabin/backup.sh
set -o pipefail

BACKUP_DIR="/opt/lenscabin/backups"
DB_NAME="lenscabin_com"
MY_CNF="/root/.my.cnf"
DATE=$(date +%Y%m%d_%H%M%S)
KEEP_DAYS=14
MIN_SIZE=10240
OUT="${BACKUP_DIR}/${DB_NAME}_${DATE}.sql.gz"
LOG="/opt/lenscabin/logs/backup.log"

mkdir -p "$BACKUP_DIR" "$(dirname $LOG)"

echo "[$(date)] === 备份开始 ==="

# 前置检查：凭据文件存在且能连通
if [ ! -f "$MY_CNF" ]; then
  echo "[$(date)] 【备份失败】找不到凭据文件 $MY_CNF" | tee -a "$LOG" >&2
  exit 1
fi
mysql --defaults-file="$MY_CNF" -e "SELECT 1" >/dev/null 2>&1
if [ $? -ne 0 ]; then
  echo "[$(date)] 【备份失败】数据库连接失败，请检查 /root/.my.cnf 凭据" | tee -a "$LOG" >&2
  exit 1
fi

# 执行备份（pipefail 保证 mysqldump 失败能捕获）
mysqldump --defaults-file="$MY_CNF" \
  --single-transaction --routines --triggers \
  --default-character-set=utf8mb4 "$DB_NAME" 2>>"$LOG" | gzip > "$OUT"
RC=$?

# 非空校验
SIZE=$(stat -c%s "$OUT" 2>/dev/null || echo 0)

if [ $RC -ne 0 ]; then
  echo "[$(date)] 【备份失败】mysqldump/gzip 退出码=$RC，坏文件保留为 $OUT.bad" | tee -a "$LOG" >&2
  mv "$OUT" "$OUT.bad" 2>/dev/null
  exit 1
fi

if [ "$SIZE" -lt "$MIN_SIZE" ]; then
  echo "[$(date)] 【备份失败】产物仅 ${SIZE} 字节（阈值 ${MIN_SIZE}），判定为异常，保留为 $OUT.bad" | tee -a "$LOG" >&2
  mv "$OUT" "$OUT.bad" 2>/dev/null
  exit 1
fi

echo "[$(date)] 备份成功: $OUT ($(du -h $OUT | cut -f1))" | tee -a "$LOG"

# 清理过期备份
find "$BACKUP_DIR" -name "*.sql.gz" -mtime +$KEEP_DAYS -delete
echo "[$(date)] 清理完成，保留最近 ${KEEP_DAYS} 天" >> "$LOG"
SCRIPT
chmod +x /opt/lenscabin/backup.sh
echo "新脚本已写入"

echo; echo "===== [4] 立即执行一次备份并验证 ====="
rm -f /opt/lenscabin/backups/*.sql.gz.bad 2>/dev/null
bash /opt/lenscabin/backup.sh
echo "退出码: $?"

echo; echo "===== [5] 验证产物 ====="
ls -lh /opt/lenscabin/backups/*.sql.gz 2>/dev/null | tail -5
echo "--- 最新一份解压校验(应能看到建表语句) ---"
LAST=$(ls -t /opt/lenscabin/backups/*.sql.gz 2>/dev/null | head -1)
if [ -n "$LAST" ]; then
  echo "文件: $LAST  大小: $(stat -c%s $LAST) 字节"
  zcat "$LAST" 2>/dev/null | head -3
  echo "--- 表数量 ---"
  zcat "$LAST" 2>/dev/null | grep -c "^CREATE TABLE"
fi

echo; echo "########## 阶段三-A 完成 $(date '+%F %T') ##########"
