#!/usr/bin/env bash
# 商家后台登录页居中修复 · 发版（§5.2 八步 + 失败自动回滚）
# 变更：templates/merchant/login.html —— 居中从 body 挪到 .login-shell，卡片改 max-width
# 关键点：这是 Java 模板，必须重打 jar；光改源码不重启不生效。
# 验活特意加了两条「模板级」证据（jar 内 + 真实响应体），避免只看 200 就放行。
set -uo pipefail
cd "Y:/" || exit 1
SSH="ssh -o HostKeyAlgorithms=+ssh-rsa -o PubkeyAcceptedAlgorithms=+ssh-rsa -o KexAlgorithms=+diffie-hellman-group1-sha1 tycloud"
JAR=mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar
LOCAL_SHA=$(sha256sum "$JAR" | awk '{print $1}')
LOCAL_MD5=$(md5sum "$JAR" | awk '{print $1}')
TS=$(date +%Y%m%d_%H%M%S)
RT=/opt/lenscabin/mod-merchant.jar

echo "== 步骤1 本地构建产物 =="
echo "LOCAL_SHA=$LOCAL_SHA"
echo "LOCAL_MD5=$LOCAL_MD5"
ls -lh "$JAR"
echo "JAR_LOGIN_SHELL=$(unzip -p "$JAR" BOOT-INF/classes/templates/merchant/login.html | grep -c 'login-shell')"
[ "$(unzip -p "$JAR" BOOT-INF/classes/templates/merchant/login.html | grep -c 'login-shell')" -ge 1 ] \
  || { echo "PREFLIGHT_FAIL 本地 jar 里没有新模板"; exit 1; }

echo "== 步骤2 上传 /tmp =="
$SSH "cat > /tmp/mod-merchant-new.jar" < "$JAR" || { echo "UPLOAD_FAIL"; exit 1; }

echo "== 步骤3/4 双份备份 + /tmp 包完整性 =="
$SSH "set -e
mkdir -p /opt/lenscabin/backup
cp -a $RT $RT.bak.$TS
cp -a $RT /opt/lenscabin/backup/mod-merchant.jar.bak-$TS
echo REMOTE_SHA=\$(sha256sum /tmp/mod-merchant-new.jar | awk '{print \$1}')
echo BACKUP1=$RT.bak.$TS
echo BACKUP2=/opt/lenscabin/backup/mod-merchant.jar.bak-$TS
ls -lh $RT.bak.$TS /opt/lenscabin/backup/mod-merchant.jar.bak-$TS" || { echo "BACKUP_FAIL"; exit 1; }

echo "== 步骤5 替换并重启 =="
$SSH "set -e
cp /tmp/mod-merchant-new.jar $RT
chown root:root $RT
systemctl restart lenscabin-merchant
echo RESTART_ISSUED" || { echo "RESTART_FAIL"; exit 1; }

echo "== 步骤6-8 验活（45s） =="
VERIFY=$($SSH "sleep 45
echo ACTIVE=\$(systemctl is-active lenscabin-merchant)
echo PID=\$(pgrep -f 'mod-merchant.jar' | head -1)
echo LIVE_SHA=\$(sha256sum $RT | awk '{print \$1}')
echo HEALTH=\$(curl -sS --max-time 10 http://127.0.0.1:8090/actuator/health | head -c 120)
for ep in /merchant/login /merchant/dashboard /merchant/ai/workbench /merchant/ai/automation /merchant/ai/geo-overview /merchant/ai/member; do
  echo EP\$ep=\$(curl -s -o /dev/null -w '%{http_code}' --max-time 8 -L http://127.0.0.1:8090\$ep)
done
for c in design-v2-system.css v2-ops-console.css theme-ybg-v3.css merchant.css; do
  echo CSS_\$c=\$(curl -s -o /dev/null -w '%{http_code}' --max-time 8 http://127.0.0.1:8090/static/merchant/\$c)
done
echo JAR_LOGIN_SHELL=\$(unzip -p $RT BOOT-INF/classes/templates/merchant/login.html 2>/dev/null | grep -c 'login-shell' || true)
echo SERVED_LOGIN_SHELL=\$(curl -s --max-time 8 http://127.0.0.1:8090/merchant/login | grep -c 'login-shell' || true)
echo SERVED_MAXW=\$(curl -s --max-time 8 http://127.0.0.1:8090/merchant/login | grep -c 'max-width:400px' || true)
echo SERVED_OLD=\$(curl -s --max-time 8 http://127.0.0.1:8090/merchant/login | grep -c 'class=\"card\" style=\"width:400px' || true)
echo LOG_ERR=\$(journalctl -u lenscabin-merchant --since '2 minutes ago' --no-pager | grep -c 'APPLICATION FAILED TO START\|BeanCreationException\|Port already in use' || true)
" 2>&1) || true
echo "$VERIFY"

LIVE_SHA=$(echo "$VERIFY" | grep '^LIVE_SHA=' | cut -d= -f2)
ACTIVE=$(echo "$VERIFY" | grep '^ACTIVE=' | cut -d= -f2)
HEALTH=$(echo "$VERIFY" | grep '^HEALTH=' | cut -d= -f2-)
JAR_HIT=$(echo "$VERIFY" | grep '^JAR_LOGIN_SHELL=' | cut -d= -f2)
SRV_HIT=$(echo "$VERIFY" | grep '^SERVED_LOGIN_SHELL=' | cut -d= -f2)
SRV_MAXW=$(echo "$VERIFY" | grep '^SERVED_MAXW=' | cut -d= -f2)
SRV_OLD=$(echo "$VERIFY" | grep '^SERVED_OLD=' | cut -d= -f2)
LOG_ERR=$(echo "$VERIFY" | grep '^LOG_ERR=' | cut -d= -f2)
EP_OK=$(echo "$VERIFY" | grep -c '^EP.*=200\|^EP.*=302')
CSS_OK=$(echo "$VERIFY" | grep -c '^CSS_.*=200')

echo "== 判定 =="
echo "LIVE_SHA_MATCH=$([ "$LIVE_SHA" = "$LOCAL_SHA" ] && echo YES || echo NO)"
echo "EP_OK=$EP_OK/6 CSS_200=$CSS_OK/4"
echo "JAR_LOGIN_SHELL=$JAR_HIT SERVED_LOGIN_SHELL=$SRV_HIT SERVED_MAXW=$SRV_MAXW SERVED_OLD=$SRV_OLD"
echo "ACTIVE=$ACTIVE HEALTH=$HEALTH LOG_ERR=$LOG_ERR"

if [ "$LIVE_SHA" != "$LOCAL_SHA" ] || [ "$ACTIVE" != "active" ] \
   || [ "$EP_OK" -lt 6 ] || [ "$CSS_OK" -lt 4 ] \
   || [ "${JAR_HIT:-0}" -lt 1 ] || [ "${SRV_HIT:-0}" -lt 1 ] || [ "${SRV_MAXW:-0}" -lt 1 ] \
   || [ "${SRV_OLD:-1}" != "0" ] || [ "${LOG_ERR:-1}" != "0" ]; then
  echo "VERDICT=FAIL_ROLLBACK"
  $SSH "set -e
cp -a $RT.bak.$TS $RT
chown root:root $RT
systemctl restart lenscabin-merchant
sleep 30
echo ROLLBACK_ACTIVE=\$(systemctl is-active lenscabin-merchant)
echo ROLLBACK_SHA=\$(sha256sum $RT | awk '{print \$1}')
echo ROLLBACK_OLD_SERVED=\$(curl -s --max-time 8 http://127.0.0.1:8090/merchant/login | grep -c 'class=\"card\" style=\"width:400px' || true)" || true
  exit 2
fi
echo "VERDICT=PASS_NO_ROLLBACK"
echo "BACKUP1=$RT.bak.$TS"
echo "BACKUP2=/opt/lenscabin/backup/mod-merchant.jar.bak-$TS"
echo "DEPLOY_TS=$TS"
