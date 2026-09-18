#!/bin/bash
set -e
# stop flapping unit first
systemctl stop lenscabin-merchant 2>/dev/null || true
# kill orphan process holding 8090
pid=$(ss -tlnp 2>/dev/null | grep ':8090 ' | grep -oP 'pid=\K[0-9]+' | head -1)
if [ -n "$pid" ]; then
  echo "killing orphan pid=$pid"
  kill -9 "$pid"
  sleep 2
fi
# confirm port released
if ss -tlnp 2>/dev/null | grep -q ':8090 '; then
  echo "ERROR: port 8090 still held"; exit 1
fi
echo "port 8090 released"
# start under systemd
systemctl start lenscabin-merchant
echo "systemd start issued"
