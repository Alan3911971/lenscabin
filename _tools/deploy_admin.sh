#!/bin/bash
# 部署 SaaS 后台（8089）
# 与 deploy_merchant.sh 的差别：这里显式接收新 jar 路径，先备份旧 jar 再替换。
# （deploy_merchant.sh 是"先替换 jar 再跑脚本"，那份备份拷到的是新文件，别学它）
set -e
NEWJAR="${1:-/tmp/mod-admin-new.jar}"
cd /opt/lenscabin
[ -f "$NEWJAR" ] || { echo "NO_SUCH_JAR $NEWJAR"; exit 1; }
ts=$(date +%Y%m%d-%H%M%S)
cp mod-admin.jar "backup/mod-admin.jar.bak-${ts}"
cp "$NEWJAR" mod-admin.jar
systemctl stop lenscabin-admin
for i in $(seq 1 15); do
  if ! ss -tlnp 2>/dev/null | grep -q ':8089 '; then
    break
  fi
  sleep 1
done
left=$(ss -tlnp 2>/dev/null | grep ':8089 ' || true)
if [ -n "$left" ]; then
  pid=$(echo "$left" | grep -oP 'pid=\K[0-9]+' | head -1)
  if [ -n "$pid" ]; then kill -9 "$pid"; sleep 1; fi
fi
systemctl start lenscabin-admin
echo "DEPLOY_TS=${ts}"
echo "BACKUP=backup/mod-admin.jar.bak-${ts}"
