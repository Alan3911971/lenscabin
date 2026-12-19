#!/bin/bash
# 2026-10-28 后台 P1 修复部署：mod-merchant + mod-admin
# 用法：在本地仓库根 bash _tools/deploy_fix_20261028.sh
set -e
SSH="ssh -o HostKeyAlgorithms=+ssh-rsa -o PubkeyAcceptedAlgorithms=+ssh-rsa -o KexAlgorithms=+diffie-hellman-group1-sha1 -i C:/Users/Administrator/.ssh/lenscabin_5366_key -p 5366 root@121.229.160.2"

MJ=mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar
AJ=mod-admin/target/mod-admin-1.0.0-SNAPSHOT.jar
test -f "$MJ" || { echo "missing $MJ"; exit 1; }
test -f "$AJ" || { echo "missing $AJ"; exit 1; }

echo "[1/6] upload merchant jar ($(du -m $MJ | cut -f1)MB) ..."
$SSH "cat > /tmp/mod-merchant-new.jar" < "$MJ"

echo "[2/6] upload admin jar ($(du -m $AJ | cut -f1)MB) ..."
$SSH "cat > /tmp/mod-admin-new.jar" < "$AJ"

echo "[3/6] class-list diff (both modules) ..."
$SSH 'cd /opt/lenscabin && unzip -l mod-merchant.jar | awk "{print \$4}" | grep "\.class$" | sort > /tmp/cls_m_old.txt; unzip -l mod-admin.jar | awk "{print \$4}" | grep "\.class$" | sort > /tmp/cls_a_old.txt; export LC_ALL=C; unzip -l /tmp/mod-merchant-new.jar | awk "{print \$4}" | grep "\.class$" | sort > /tmp/cls_m_new.txt; unzip -l /tmp/mod-admin-new.jar | awk "{print \$4}" | grep "\.class$" | sort > /tmp/cls_a_new.txt; echo "--- merchant lost classes:"; comm -23 /tmp/cls_m_old.txt /tmp/cls_m_new.txt | head -5; echo "--- admin lost classes:"; comm -23 /tmp/cls_a_old.txt /tmp/cls_a_new.txt | head -5'

echo "[4/6] deploy merchant ..."
$SSH 'ts=$(date +%Y%m%d-%H%M%S); cp /opt/lenscabin/mod-merchant.jar /opt/lenscabin/backup/mod-merchant.jar.bak-$ts; mv /tmp/mod-merchant-new.jar /opt/lenscabin/mod-merchant.jar; systemctl restart lenscabin-merchant; echo "merchant ts=$ts"'

echo "[5/6] deploy admin ..."
$SSH 'ts=$(date +%Y%m%d-%H%M%S); cp /opt/lenscabin/mod-admin.jar /opt/lenscabin/backup/mod-admin.jar.bak-$ts; mv /tmp/mod-admin-new.jar /opt/lenscabin/mod-admin.jar; systemctl restart lenscabin-admin; echo "admin ts=$ts"'

echo "[6/6] wait & verify services ..."
sleep 25
$SSH 'systemctl is-active lenscabin-merchant lenscabin-admin; ss -tlnp | grep -E ":8090|:8089" | head -4'
echo "DEPLOY DONE"
