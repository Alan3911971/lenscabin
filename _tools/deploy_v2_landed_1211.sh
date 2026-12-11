#!/usr/bin/env bash
# V2 设计系统 + 侧栏修复 + 黑页兜底 · 窗口内正式发版（§5.2 八步 + 失败自动回滚）
set -uo pipefail
cd "Y:/" || exit 1
SSH="ssh -o HostKeyAlgorithms=+ssh-rsa -o PubkeyAcceptedAlgorithms=+ssh-rsa -o KexAlgorithms=+diffie-hellman-group1-sha1 tycloud"
JAR=mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar
LOCAL_SHA=$(sha256sum "$JAR" | awk '{print $1}')
LOCAL_MD5=$(md5sum "$JAR" | awk '{print $1}')
TS=$(date +%Y%m%d_%H%M%S)
echo "== 步骤1 本地构建产物 =="; echo "LOCAL_SHA=$LOCAL_SHA"; echo "LOCAL_MD5=$LOCAL_MD5"; ls -lh "$JAR"

echo "== 步骤2 上传 /tmp =="
$SSH "cat > /tmp/mod-merchant-new.jar" < "$JAR" || { echo "UPLOAD_FAIL"; exit 1; }

echo "== 步骤3/4 双份备份 + /tmp 包完整性 =="
$SSH "set -e
J=/opt/lenscabin/mod-merchant.jar
cp -a \$J \$J.bak.$TS
mkdir -p /opt/lenscabin/backup
cp -a \$J /opt/lenscabin/backup/mod-merchant.jar.bak-$TS
echo REMOTE_MD5=\$(md5sum /tmp/mod-merchant-new.jar | awk '{print \$1}')
echo REMOTE_SHA=\$(sha256sum /tmp/mod-merchant-new.jar | awk '{print \$1}')
echo BACKUP1=\$J.bak.$TS
echo BACKUP2=/opt/lenscabin/backup/mod-merchant.jar.bak-$TS
ls -lh \$J.bak.$TS /opt/lenscabin/backup/mod-merchant.jar.bak-$TS" || { echo "BACKUP_FAIL"; exit 1; }

echo "== 步骤5 替换并重启 =="
$SSH "set -e
cp /tmp/mod-merchant-new.jar /opt/lenscabin/mod-merchant.jar
chown root:root /opt/lenscabin/mod-merchant.jar
systemctl restart lenscabin-merchant
echo RESTART_ISSUED" || { echo "RESTART_FAIL"; exit 1; }

echo "== 步骤6-8 验活（45s） =="
VERIFY=$($SSH "sleep 45
echo ACTIVE=\$(systemctl is-active lenscabin-merchant)
echo NRESTARTS=\$(systemctl show lenscabin-merchant -p NRestarts --value)
echo PID=\$(pgrep -f 'mod-merchant.jar' | head -1)
echo LIVE_SHA=\$(sha256sum /opt/lenscabin/mod-merchant.jar | awk '{print \$1}')
echo HEALTH=\$(curl -sS --max-time 10 http://127.0.0.1:8090/actuator/health | head -c 200)
for ep in /merchant/login /merchant/dashboard /merchant/ai/workbench; do
  echo EP_\$ep=\$(curl -s -o /dev/null -w '%{http_code}' --max-time 8 -L http://127.0.0.1:8090\$ep)
done
for c in design-v2-system.css sidebar-v2-fix.css workbench-light-v3.css; do
  echo CSS_\$c=\$(curl -s -o /dev/null -w '%{http_code}' --max-time 8 http://127.0.0.1:8090/static/merchant/\$c)
done
echo CSS_V2_SHA=\$(curl -s --max-time 8 http://127.0.0.1:8090/static/merchant/design-v2-system.css | sha256sum | awk '{print \$1}')
echo LOG_ERR=\$(journalctl -u lenscabin-merchant --since '2 minutes ago' --no-pager | grep -c 'APPLICATION FAILED TO START\|BeanCreationException\|Port already in use' || true)
" 2>&1) || true
echo "$VERIFY"

LIVE_SHA=$(echo "$VERIFY" | grep '^LIVE_SHA=' | cut -d= -f2)
ACTIVE=$(echo "$VERIFY" | grep '^ACTIVE=' | cut -d= -f2)
HEALTH=$(echo "$VERIFY" | grep '^HEALTH=' | cut -d= -f2-)
CSS_V2_SHA=$(echo "$VERIFY" | grep '^CSS_V2_SHA=' | cut -d= -f2)
LOCAL_CSS_SHA=$(sha256sum mod-merchant/src/main/resources/static/merchant/design-v2-system.css | awk '{print $1}')
EP_OK=$(echo "$VERIFY" | grep -c '^EP_.*=200\|^EP_.*=302')
LOG_ERR=$(echo "$VERIFY" | grep '^LOG_ERR=' | cut -d= -f2)

echo "== 判定 =="
echo "LIVE_SHA_MATCH=$([ "$LIVE_SHA" = "$LOCAL_SHA" ] && echo YES || echo NO)"
echo "CSS_SHA_MATCH=$([ "$CSS_V2_SHA" = "$LOCAL_CSS_SHA" ] && echo YES || echo NO) (local=$LOCAL_CSS_SHA live=$CSS_V2_SHA)"
echo "ACTIVE=$ACTIVE HEALTH=$HEALTH EP_OK=$EP_OK LOG_ERR=$LOG_ERR"

if [ "$LIVE_SHA" != "$LOCAL_SHA" ] || [ "$ACTIVE" != "active" ] || [ "$EP_OK" -lt 3 ] || [ "${LOG_ERR:-1}" != "0" ] || [ "$CSS_V2_SHA" != "$LOCAL_CSS_SHA" ]; then
  echo "VERDICT=FAIL_ROLLBACK"
  $SSH "set -e
J=/opt/lenscabin/mod-merchant.jar
cp -a \$J.bak.$TS \$J
chown root:root \$J
systemctl restart lenscabin-merchant
sleep 30
echo ROLLBACK_ACTIVE=\$(systemctl is-active lenscabin-merchant)
echo ROLLBACK_SHA=\$(sha256sum \$J | awk '{print \$1}')" || true
  exit 2
fi
echo "VERDICT=PASS_NO_ROLLBACK"
echo "BACKUP=/opt/lenscabin/mod-merchant.jar.bak.$TS"
echo "DEPLOY_TS=$TS"
