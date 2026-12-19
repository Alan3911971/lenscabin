#!/bin/bash
# 替换 jar 并重启
pkill -f 'mod-merchant.jar'
sleep 2
mv -f /opt/lenscabin/mod-merchant.jar.new /opt/lenscabin/mod-merchant.jar
ls -la /opt/lenscabin/mod-merchant.jar
cd /opt/lenscabin
nohup java -jar mod-merchant.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-factory-prod.yml --spring.jpa.hibernate.ddl-auto=update > /opt/lenscabin/logs/merchant_nohup.log 2>&1 &
echo "NEW PID=$!"
