#!/bin/bash
cd /opt/lenscabin

# 杀掉所有现有的mod-site-api进程
pkill -9 -f mod-site-api.jar 2>/dev/null
sleep 3

# 启动新的mod-site-api服务，设置正确的上传目录
nohup java -Dlenscabin.upload.dir=/www/wwwroot/lenscabin.com/uploads \
  -jar mod-site-api.jar \
  --spring.profiles.active=prod \
  --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml \
  >> logs/api.log 2>&1 &

echo "Service started with PID: $!"
sleep 20

# 检查服务状态
echo "Checking service status..."
ps -ef | grep mod-site-api | grep -v grep
echo "---"
curl -s -o /dev/null -w "HTTP Status: %{http_code}\n" "http://localhost:8081/api/v1/device/status?deviceSn=test"
echo "---"

# 检查JVM参数
PID=$(ps -ef | grep mod-site-api | grep -v grep | head -1 | awk '{print $2}')
if [ -n "$PID" ]; then
    echo "JVM parameters for PID $PID:"
    cat /proc/$PID/cmdline | tr '\0' ' '
    echo ""
fi
