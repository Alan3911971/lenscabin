#!/bin/bash
# 1. 创建tryon目录并复制已经生成的图片
mkdir -p /www/wwwroot/lenscabin.com/uploads/tryon
cp -r /opt/lenscabin/uploads/tryon/* /www/wwwroot/lenscabin.com/uploads/tryon/ 2>/dev/null
chown -R www:www /www/wwwroot/lenscabin.com/uploads/tryon
echo "Images copied to /www/wwwroot/lenscabin.com/uploads/tryon/"

# 2. 停止当前的mod-site-api服务
echo "Stopping mod-site-api service..."
PIDS=$(fuser 8081/tcp 2>/dev/null)
if [ -n "$PIDS" ]; then
    kill -9 $PIDS 2>/dev/null
    sleep 3
fi

# 3. 启动新的mod-site-api服务，设置正确的上传目录
echo "Starting mod-site-api service with correct upload dir..."
cd /opt/lenscabin
setsid nohup java -Dlenscabin.upload.dir=/www/wwwroot/lenscabin.com/uploads \
  -jar mod-site-api.jar \
  --spring.profiles.active=prod \
  --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml \
  >> logs/api.log 2>&1 < /dev/null &
disown

echo "Service started, waiting for 15 seconds..."
sleep 15

# 4. 检查服务状态
echo "Checking service status..."
curl -s http://localhost:8081/api/v1/device/status | head -c 200
echo ""

# 5. 检查HuoshanTryonService配置
echo "Checking HuoshanTryonService configuration..."
tail -50 /opt/lenscabin/logs/api.log | grep -i 'huoshan\|ark\|configured\|upload.dir'
