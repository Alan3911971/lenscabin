#!/bin/bash
# 部署 mod-merchant（UI 修复版）
P=$(ps aux | grep 'mod-merchant.jar' | grep -v grep | awk '{print $2}' | head -1)
echo "OLD PID=$P"
cp /opt/lenscabin/mod-merchant.jar /opt/lenscabin/mod-merchant.jar.bak-pipeline-ui2
mv /opt/lenscabin/mod-merchant.jar.new /opt/lenscabin/mod-merchant.jar
[ -n "$P" ] && kill $P
sleep 2
cd /opt/lenscabin
nohup java -jar mod-merchant.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-factory-prod.yml --spring.jpa.hibernate.ddl-auto=update > /opt/lenscabin/logs/merchant_nohup.log 2>&1 &
echo "NEW PID=$!"
sleep 1
echo DEPLOYED
