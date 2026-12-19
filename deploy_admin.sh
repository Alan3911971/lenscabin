#!/bin/bash
# LensCabin mod-admin 部署：客户档案钱包（备份->替换->重启->验证）
set -e
cp /opt/lenscabin/mod-admin.jar /opt/lenscabin/backup/mod-admin.jar.bak-20260927-1600
mv /tmp/mod-admin.jar /opt/lenscabin/mod-admin.jar
kill $(pgrep -f 'mod-admin.jar') || true
sleep 3
cd /opt/lenscabin
nohup java -jar /opt/lenscabin/mod-admin.jar --spring.profiles.active=admin-prod > /opt/lenscabin/mod-admin.log 2>&1 &
sleep 30
echo '== 进程 =='
pgrep -f 'mod-admin.jar' && echo RESTART_OK || echo RESTART_FAIL
echo '== 页面测试 =='
curl -s -o /dev/null -w 'customer-list http=%{http_code}\n' 'http://127.0.0.1:8089/admin/store/customer'
echo '== 日志尾部 =='
tail -5 /opt/lenscabin/mod-admin.log
