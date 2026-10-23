#!/bin/bash
# LensCabin 双主题部署：mod-merchant(8090) + mod-admin(8089)
# 用法：jar 已上传到 /tmp/mod-merchant.jar 与 /tmp/mod-admin.jar 后执行本脚本
set -e
cd /opt/lenscabin
mkdir -p backup
ts=$(date +%Y%m%d-%H%M%S)

echo "== 1. 备份当前 jar =="
cp mod-merchant.jar "backup/mod-merchant.jar.bak-${ts}"
cp mod-admin.jar    "backup/mod-admin.jar.bak-${ts}"
ls -la backup/mod-merchant.jar.bak-${ts} backup/mod-admin.jar.bak-${ts}
echo "BACKUP_TS=${ts}"

echo "== 2. merchant 8090 =="
systemctl stop lenscabin-merchant
for i in $(seq 1 20); do
  ss -tlnp 2>/dev/null | grep -q ':8090 ' || break
  sleep 1
done
mv /tmp/mod-merchant.jar /opt/lenscabin/mod-merchant.jar
systemctl start lenscabin-merchant

echo "== 3. admin 8089 =="
systemctl stop lenscabin-admin
for i in $(seq 1 20); do
  ss -tlnp 2>/dev/null | grep -q ':8089 ' || break
  sleep 1
done
mv /tmp/mod-admin.jar /opt/lenscabin/mod-admin.jar
systemctl start lenscabin-admin

echo "== 4. 等待启动 =="
for i in $(seq 1 40); do
  m=$(systemctl is-active lenscabin-merchant); a=$(systemctl is-active lenscabin-admin)
  echo "  ${i}s merchant=$m admin=$a"
  [ "$m" = "active" ] && [ "$a" = "active" ] && ss -tlnp 2>/dev/null | grep -q ':8090 ' && ss -tlnp 2>/dev/null | grep -q ':8089 ' && break
  sleep 2
done

echo "== 5. 状态 =="
systemctl is-active lenscabin-merchant lenscabin-admin
ss -tlnp 2>/dev/null | grep -E ':(8090|8089) ' || echo "PORT_NOT_LISTENING"
