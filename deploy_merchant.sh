#!/bin/bash
set -e
cd /opt/lenscabin
ts=$(date +%Y%m%d-%H%M%S)
cp mod-merchant.jar "backup/mod-merchant.jar.bak-${ts}"
systemctl stop lenscabin-merchant
# wait for old process to fully release port 8090
for i in $(seq 1 15); do
  if ! ss -tlnp 2>/dev/null | grep -q ':8090 '; then
    break
  fi
  sleep 1
done
# force-kill any leftover java on 8090
left=$(ss -tlnp 2>/dev/null | grep ':8090 ' || true)
if [ -n "$left" ]; then
  pid=$(echo "$left" | grep -oP 'pid=\K[0-9]+' | head -1)
  if [ -n "$pid" ]; then kill -9 "$pid"; sleep 1; fi
fi
systemctl start lenscabin-merchant
echo "DEPLOY_TS=${ts}"
