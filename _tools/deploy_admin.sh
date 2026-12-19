#!/bin/bash
# 部署 SaaS 后台（8089）
# 显式接收新 jar 路径，先备份旧 jar 再替换，备份顺序不依赖调用方。
# deploy_merchant.sh 没有参数，cp 的是 /opt/lenscabin/mod-merchant.jar 的当前内容，
# 所以它"先替换再跑"还是"先跑再替换"会得到完全不同的备份。本脚本按参数取新件，
# 先 cp 旧件到 backup/ 再替换，无论调用顺序如何，那份 bak 都是可回滚的旧版本。
# 2026-10-27 复核：生产 backup/ 下当日 4 份 merchant 备份 md5 各不相同、均不等于当前
# mod-merchant.jar，说明历史备份是有效的；但那条链路依赖调用顺序，别照抄。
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
