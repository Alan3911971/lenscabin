#!/bin/bash
cd /opt/lenscabin
pkill -f 'mod-auth.jar'
sleep 3
mv mod-auth.jar.new mod-auth.jar
nohup java -jar mod-auth.jar > /var/log/lenscabin-auth.log 2>&1 &
echo "pid $!"
sleep 12
curl -s -o /dev/null -w "login: %{http_code}\n" http://127.0.0.1:8095/login
