#!/bin/bash
# 2026-12-12 全量三服务发版（api / admin / merchant）
# 规则：§5.2 八步 —— 逐服务 双份备份 → 上传校验 → 替换 → 重启 → 验活 → 失败回滚
# 顺序：admin(后台) → api(C端) → merchant(商家后台)
set -u
cd "$(dirname "$0")/.." || exit 1
SSH="ssh -o HostKeyAlgorithms=+ssh-rsa -o PubkeyAcceptedAlgorithms=+ssh-rsa -o KexAlgorithms=+diffie-hellman-group1-sha1 -o ConnectTimeout=20 tycloud"
TS=$(date +%Y%m%d_%H%M%S)

SERVICES="${*:-admin api merchant}"
FAILED=""
PASSED=""

# name -> local jar / remote jar / unit / port / endpoints
local_jar() { case $1 in
  api) echo "mod-site-api/target/mod-site-api-1.0.0-SNAPSHOT.jar";;
  admin) echo "mod-admin/target/mod-admin-1.0.0-SNAPSHOT.jar";;
  merchant) echo "mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar";;
esac; }
remote_jar() { case $1 in
  api) echo "/opt/lenscabin/mod-site-api.jar";;
  admin) echo "/opt/lenscabin/mod-admin.jar";;
  merchant) echo "/opt/lenscabin/mod-merchant.jar";;
esac; }
unit_name() { case $1 in
  api) echo "lenscabin-api";;
  admin) echo "lenscabin-admin";;
  merchant) echo "lenscabin-merchant";;
esac; }
port_of() { case $1 in api) echo 8081;; admin) echo 8089;; merchant) echo 8090;; esac; }
endpoints() { case $1 in
  api) echo "/actuator/health /api/v1/products";;
  admin) echo "/actuator/health /admin/login";;
  merchant) echo "/actuator/health /merchant/login";;
esac; }

deploy_one() {
  NAME=$1
  L=$(local_jar "$NAME"); R=$(remote_jar "$NAME"); U=$(unit_name "$NAME"); P=$(port_of "$NAME")
  echo ""
  echo "########## [$NAME] unit=$U port=$P ##########"
  [ -f "$L" ] || { echo "  RESULT=$NAME FAIL(local jar missing)"; FAILED="$FAILED $NAME"; return 1; }
  LSHA=$(sha256sum "$L" | awk '{print $1}')
  LSIZE=$(stat -c %s "$L")
  echo "  local sha=${LSHA:0:16} size=$LSIZE"

  echo "  -- upload --"
  $SSH "cat > /tmp/${NAME}-new.jar" < "$L" || { echo "  RESULT=$NAME FAIL(upload)"; FAILED="$FAILED $NAME"; return 1; }

  RSHA=$($SSH "sha256sum /tmp/${NAME}-new.jar | awk '{print \$1}'" 2>/dev/null)
  [ "$RSHA" = "$LSHA" ] || { echo "  RESULT=$NAME FAIL(upload sha mismatch remote=${RSHA:0:12})"; FAILED="$FAILED $NAME"; return 1; }
  echo "  upload sha OK"

  echo "  -- backup x2 --"
  $SSH "set -e
    mkdir -p /opt/lenscabin/backup
    cp -a $R $R.bak.$TS
    cp -a $R /opt/lenscabin/backup/$(basename $R).bak-$TS
    echo BACKUP_OK" || { echo "  RESULT=$NAME FAIL(backup)"; FAILED="$FAILED $NAME"; return 1; }

  echo "  -- replace + restart --"
  $SSH "set -e
    cp /tmp/${NAME}-new.jar $R
    chown root:root $R
    rm -f /tmp/${NAME}-new.jar
    systemctl restart $U
    echo RESTART_ISSUED" || { echo "  RESULT=$NAME FAIL(replace/restart)"; FAILED="$FAILED $NAME"; return 1; }

  echo "  -- verify (wait 50s) --"
  EP_LIST=$(endpoints "$NAME")
  V=$($SSH "UNIT=$U PORT=$P JARFILE=$(basename "$R") JARPATH=$R EPS='$EP_LIST' bash -s" <<'REMOTE' 2>&1
sleep 50
echo "ACTIVE=$(systemctl is-active "$UNIT")"
echo "PID=$(pgrep -f "$JARFILE" | head -1)"
echo "LIVE_SHA=$(sha256sum "$JARPATH" | awk '{print $1}')"
for ep in $EPS; do
  echo "EP$ep=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "http://127.0.0.1:$PORT$ep")"
done
echo "LOG_ERR=$(journalctl -u "$UNIT" --since '3 minutes ago' --no-pager 2>/dev/null | grep -c 'APPLICATION FAILED TO START\|BeanCreationException\|Port already in use')"
echo "LISTEN=$(ss -tln 2>/dev/null | grep -c ":$PORT ")"
REMOTE
)
  echo "$V" | grep -E '^(ACTIVE|PID|LIVE_SHA|HEALTH|EP|LOG_ERR|LISTEN)' | sed 's/^/    /'

  ACTIVE=$(echo "$V" | grep '^ACTIVE=' | cut -d= -f2)
  LIVESHA=$(echo "$V" | grep '^LIVE_SHA=' | cut -d= -f2)
  LOGERR=$(echo "$V" | grep '^LOG_ERR=' | cut -d= -f2-)
  LISTEN=$(echo "$V" | grep '^LISTEN=' | cut -d= -f2)
  EPN=$(echo "$V" | grep -cE '^EP.*=200')
  EPT=$(echo "$EP_LIST" | wc -w)

  if [ "$ACTIVE" = "active" ] && [ "$LIVESHA" = "$LSHA" ] && [ "${LOGERR:-1}" = "0" ] && [ "${LISTEN:-0}" -ge 1 ] && [ "$EPN" -ge "$EPT" ]; then
    echo "  RESULT=$NAME PASS  (backup: $R.bak.$TS)"
    PASSED="$PASSED $NAME"
    return 0
  fi

  echo "  RESULT=$NAME FAIL -> ROLLBACK"
  RB=$($SSH "set -e
    cp -a $R.bak.$TS $R
    chown root:root $R
    systemctl restart $U
    sleep 40
    echo RB_ACTIVE=\$(systemctl is-active $U)
    echo RB_SHA=\$(sha256sum $R | awk '{print \$1}')
    echo RB_HEALTH=\$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 http://127.0.0.1:$P/actuator/health)" 2>&1)
  echo "$RB" | sed 's/^/    /'
  FAILED="$FAILED $NAME"
  return 1
}

echo "===== 全量发版 TS=$TS ====="
for s in $SERVICES; do
  deploy_one "$s"
done

echo ""
echo "===== 总结 ====="
echo "PASSED:$PASSED"
echo "FAILED:$FAILED"
for s in $SERVICES; do echo "  $s=$( $SSH "systemctl is-active $(unit_name $s)" 2>/dev/null)"; done
[ -z "$FAILED" ] && echo "VERDICT=ALL_PASS" || echo "VERDICT=HAS_FAIL"
echo "DEPLOY_TS=$TS"
