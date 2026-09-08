#!/bin/bash
# LensCabin mod-admin 部署脚本 (Hermes v2 — fixes config path)
set -e

JAR_LOCAL="/z/workspace-java/lenscabin-platform/mod-admin/target/mod-admin-1.0.0-SNAPSHOT.jar"
JAR_REMOTE="/opt/lenscabin/mod-admin.jar"
SSH="ssh -p 5366 -i /c/Users/Administrator/prod_key -o StrictHostKeyChecking=no root@121.229.160.2"
CONFIG_ARG="--spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml"

echo "[1/4] Uploading..."
scp -P 5366 -i /c/Users/Administrator/prod_key -o StrictHostKeyChecking=no "$JAR_LOCAL" root@121.229.160.2:"$JAR_REMOTE"

echo "[2/4] Killing old..."
$SSH 'kill -9 $(pgrep -f "java.*mod-admin.jar") 2>/dev/null; sleep 2; echo done'

echo "[3/4] Starting new..."
$SSH "setsid nohup java -jar $JAR_REMOTE $CONFIG_ARG > /opt/lenscabin/mod-admin.log 2>&1 & sleep 3; echo started"

echo "[4/4] Verifying..."
sleep 25
$SSH 'curl -s -o /dev/null -w "%{http_code}" --max-time 5 http://127.0.0.1:8089/admin/login && echo " login OK" || echo " login FAIL"'
$SSH 'curl -s -o /dev/null -w "%{http_code}" --max-time 5 http://127.0.0.1:8089/admin/dashboard && echo " dashboard OK" || echo " dashboard FAIL"'

echo "=== Deploy complete ==="
