#!/bin/bash
# LensCabin 数据库自动备份脚本
# 保留7天，每日凌晨2点执行
# crontab: 0 2 * * * /opt/lenscabin/backup.sh

BACKUP_DIR="/opt/lenscabin/backups"
DB_NAME="lenscabin_com"
DB_USER="lenscabin_com"
DB_PASS="${DB_PASSWORD:CHANGE_ME_SEE_SERVER}"
DATE=$(date +%Y%m%d_%H%M%S)
KEEP_DAYS=7

# 创建备份目录
mkdir -p $BACKUP_DIR

# 执行备份
mysqldump -u$DB_USER -p$DB_PASS $DB_NAME | gzip > $BACKUP_DIR/${DB_NAME}_${DATE}.sql.gz

# 检查备份是否成功
if [ $? -eq 0 ]; then
    echo "[$(date)] 备份成功: ${DB_NAME}_${DATE}.sql.gz"
else
    echo "[$(date)] 备份失败!" >&2
    exit 1
fi

# 删除7天前的备份
find $BACKUP_DIR -name "*.sql.gz" -mtime +$KEEP_DAYS -delete

echo "[$(date)] 清理完成，保留最近${KEEP_DAYS}天备份"

# 显示当前备份
ls -lh $BACKUP_DIR/*.sql.gz 2>/dev/null | tail -5
