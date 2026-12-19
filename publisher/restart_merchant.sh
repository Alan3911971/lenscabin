#!/bin/bash
# 彻底重启 mod-merchant
pkill -f 'mod-merchant.jar'
sleep 3
cd /opt/lenscabin
nohup java -jar mod-merchant.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-factory-prod.yml --spring.jpa.hibernate.ddl-auto=update > /opt/lenscabin/logs/merchant_nohup.log 2>&1 &
echo "NEW PID=$!"
sleep 1
ps aux | grep mod-merchant.jar | grep -v grep
