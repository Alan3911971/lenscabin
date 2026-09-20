#!/bin/bash
echo '=== systemd unit ==='
systemctl show lenscabin-admin -p NRestarts,ActiveEnterTimestamp,SubState,UnitFileState 2>&1
echo '=== current process ==='
ps -eo pid,etime,rss,cmd | grep '[m]od-admin.jar'
echo '=== recent systemd events ==='
journalctl -u lenscabin-admin --no-pager -n 100 2>/dev/null | grep -E 'Started|FAILED|Stopped|Main PID' | tail -10
echo '=== 3x stability ==='
for i in 1 2 3; do
  curl -s -o /dev/null -w "  try$i: %{http_code} %{time_total}s\n" http://127.0.0.1:8089/admin/login
done
