#!/bin/bash
echo '=== before ==='
ss -tlnp | grep 8089 | head -1
kill 4090770
echo 'killed, waiting for port release...'
for i in $(seq 1 15); do
  if ! ss -tlnp 2>/dev/null | grep -q ':8089 '; then
    echo "port 8089 free after ${i}s"
    break
  fi
  sleep 1
done
cd /opt/lenscabin
nohup java -jar mod-admin.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml > /var/log/lenscabin-admin.log 2>&1 &
echo "started pid $!"
echo '=== waiting for startup ==='
for i in $(seq 1 40); do
  sleep 1
  code=$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8089/admin/login 2>/dev/null)
  if [ "$code" = "200" ]; then
    echo "up after ${i}s, login=$code"
    break
  fi
done
echo '=== static resource test ==='
curl -s -o /dev/null -w "all.min.css: %{http_code} %{time_total}s\n" http://127.0.0.1:8089/static/admin/fontawesome/css/all.min.css
curl -s -o /dev/null -w "login: %{http_code} %{time_total}s\n" http://127.0.0.1:8089/admin/login
