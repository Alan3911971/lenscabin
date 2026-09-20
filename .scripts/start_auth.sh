#!/bin/bash
cd /opt/lenscabin
mv mod-auth.jar.new mod-auth.jar
ls -la --time-style=+%H:%M:%S mod-auth.jar
nohup java -jar mod-auth.jar --server.port=8095 > /var/log/lenscabin-auth.log 2>&1 &
echo "pid $!"
for i in $(seq 1 40); do
  sleep 1
  code=$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8095/.well-known/openid-configuration 2>/dev/null)
  if [ "$code" = "200" ]; then
    echo "up after ${i}s"
    break
  fi
done
curl -s -o /dev/null -w "oidc: %{http_code} %{time_total}s\n" http://127.0.0.1:8095/.well-known/openid-configuration
