#!/bin/bash
# LensCabin site-api 部署：钱包接口（备份->替换->重启->验证）
set -e
cp /opt/lenscabin/mod-site-api.jar /opt/lenscabin/backup/mod-site-api.jar.bak-20260927-1200
mv /tmp/mod-site-api.jar /opt/lenscabin/mod-site-api.jar
kill $(pgrep -f 'mod-site-api.jar') || true
sleep 3
cd /opt/lenscabin
nohup java -jar /opt/lenscabin/mod-site-api.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml > /opt/lenscabin/site-api.log 2>&1 &
sleep 25
echo '== 进程 =='
pgrep -f 'mod-site-api.jar' && echo RESTART_OK || echo RESTART_FAIL
echo '== 接口测试 =='
curl -s 'http://127.0.0.1:8081/api/v1/wechat/wallet?openid=ou2pr3WMXl6CMiQIWv3vxBMLtRbk&storeId=1'
echo
