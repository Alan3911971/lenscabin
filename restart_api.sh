#!/bin/bash
# 杀死占用8081端口的进程
echo "Killing processes on port 8081..."
PIDS=$(fuser 8081/tcp 2>/dev/null)
if [ -n "$PIDS" ]; then
    kill -9 $PIDS 2>/dev/null
    sleep 3
fi

# 再次检查
PIDS=$(fuser 8081/tcp 2>/dev/null)
if [ -n "$PIDS" ]; then
    echo "Still running: $PIDS, force kill again..."
    kill -9 $PIDS 2>/dev/null
    sleep 3
fi

echo "Port 8081 cleared"

# 启动新的mod-site-api服务
cd /opt/lenscabin
setsid nohup java -jar mod-site-api.jar \
  --spring.profiles.active=prod \
  --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml \
  >> logs/api.log 2>&1 < /dev/null &
disown

echo "mod-site-api started, waiting for 15 seconds..."
sleep 15

# 检查服务状态
echo "Checking service status..."
curl -s http://localhost:8081/api/v1/device/status | head -c 200
echo ""

# 检查HuoshanTryonService配置
echo "Checking HuoshanTryonService configuration..."
tail -50 /opt/lenscabin/logs/api.log | grep -i 'huoshan\|ark\|configured\|balance'
