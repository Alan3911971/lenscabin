#!/bin/bash
cd /opt/lenscabin
echo '=== restore backup ==='
cp mod-admin.jar mod-admin.jar.broken-$(date +%Y%m%d-%H%M%S)
cp mod-admin.jar.bak-202609181000 mod-admin.jar
ls -la --time-style=+%H:%M:%S mod-admin.jar
echo '=== start ==='
nohup java -jar mod-admin.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml > /var/log/lenscabin-admin.log 2>&1 &
echo "pid $!"
for i in $(seq 1 50); do
  sleep 1
  code=$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8089/admin/login 2>/dev/null)
  if [ "$code" = "200" ]; then
    echo "up after ${i}s, login=$code"
    break
  fi
done
curl -s -o /dev/null -w "login: %{http_code} %{time_total}s\n" http://127.0.0.1:8089/admin/login
curl -s -o /dev/null -w "all.min.css: %{http_code} %{time_total}s\n" http://127.0.0.1:8089/static/admin/fontawesome/css/all.min.css
