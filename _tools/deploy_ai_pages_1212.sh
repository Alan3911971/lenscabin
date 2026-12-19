#!/usr/bin/env bash
# AI 独立壳页修复 + V2 版面层 · 发版（§5.2 八步 + 失败自动回滚）
# 相对 12-11 版新增：
#   ① 新建静态层 v2-ops-console.css 的在线 SHA 校验（新文件，最容易被漏掉的一环）
#   ② AI 页端点 200/302 校验（本次修复的直接对象）
#   ③ og-root 外壳类是否进了已部署的 jar（原来探 HTTP 页面是假阴性：服务器 curl 无会话 → 302 登录页）
set -uo pipefail
cd "Y:/" || exit 1
SSH="ssh -o HostKeyAlgorithms=+ssh-rsa -o PubkeyAcceptedAlgorithms=+ssh-rsa -o KexAlgorithms=+diffie-hellman-group1-sha1 tycloud"
JAR=mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar
CSS=mod-merchant/src/main/resources/static/merchant/v2-ops-console.css
LOCAL_SHA=$(sha256sum "$JAR" | awk '{print $1}')
LOCAL_MD5=$(md5sum "$JAR" | awk '{print $1}')
LOCAL_CSS_SHA=$(sha256sum "$CSS" | awk '{print $1}')
TS=$(date +%Y%m%d_%H%M%S)

echo "== 步骤1 本地构建产物 =="
echo "LOCAL_SHA=$LOCAL_SHA"
echo "LOCAL_MD5=$LOCAL_MD5"
echo "LOCAL_CSS_SHA=$LOCAL_CSS_SHA"
ls -lh "$JAR" "$CSS"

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
for ep in /merchant/login /merchant/dashboard /merchant/ai/workbench /merchant/ai/automation /merchant/ai/geo-overview /merchant/ai/member; do
  echo EP\$ep=\$(curl -s -o /dev/null -w '%{http_code}' --max-time 8 -L http://127.0.0.1:8090\$ep)
done
for c in design-v2-system.css workbench-light-v3.css workbench-v2-layout.css v2-ops-console.css; do
  echo CSS_\$c=\$(curl -s -o /dev/null -w '%{http_code}' --max-time 8 http://127.0.0.1:8090/static/merchant/\$c)
done
echo CSS_V2_SHA=\$(curl -s --max-time 8 http://127.0.0.1:8090/static/merchant/v2-ops-console.css | sha256sum | awk '{print \$1}')
echo OG_ROOT_HIT=\$(unzip -p /opt/lenscabin/mod-merchant.jar BOOT-INF/classes/templates/merchant/ai/automation.html 2>/dev/null | grep -c 'merchant-content og-root' || true)
echo LOG_ERR=\$(journalctl -u lenscabin-merchant --since '2 minutes ago' --no-pager | grep -c 'APPLICATION FAILED TO START\|BeanCreationException\|Port already in use' || true)
" 2>&1) || true
echo "$VERIFY"

LIVE_SHA=$(echo "$VERIFY" | grep '^LIVE_SHA=' | cut -d= -f2)
ACTIVE=$(echo "$VERIFY" | grep '^ACTIVE=' | cut -d= -f2)
HEALTH=$(echo "$VERIFY" | grep '^HEALTH=' | cut -d= -f2-)
CSS_LIVE_SHA=$(echo "$VERIFY" | grep '^CSS_V2_SHA=' | cut -d= -f2)
OG_HIT=$(echo "$VERIFY" | grep '^OG_ROOT_HIT=' | cut -d= -f2)
EP_OK=$(echo "$VERIFY" | grep -c '^EP.*=200\|^EP.*=302')
LOG_ERR=$(echo "$VERIFY" | grep '^LOG_ERR=' | cut -d= -f2)
CSS_OK=$(echo "$VERIFY" | grep -c '^CSS_.*=200')

echo "== 判定 =="
echo "LIVE_SHA_MATCH=$([ "$LIVE_SHA" = "$LOCAL_SHA" ] && echo YES || echo NO)"
echo "CSS_SHA_MATCH=$([ "$CSS_LIVE_SHA" = "$LOCAL_CSS_SHA" ] && echo YES || echo NO) (local=$LOCAL_CSS_SHA live=$CSS_LIVE_SHA)"
echo "CSS_200=$CSS_OK/4 EP_OK=$EP_OK/6 OG_ROOT_HIT=$OG_HIT"
echo "ACTIVE=$ACTIVE HEALTH=$HEALTH LOG_ERR=$LOG_ERR"

if [ "$LIVE_SHA" != "$LOCAL_SHA" ] || [ "$CSS_LIVE_SHA" != "$LOCAL_CSS_SHA" ] \
   || [ "$ACTIVE" != "active" ] || [ "$EP_OK" -lt 6 ] || [ "$CSS_OK" -lt 4 ] \
   || [ "${OG_HIT:-0}" -lt 1 ] || [ "${LOG_ERR:-1}" != "0" ]; then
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
