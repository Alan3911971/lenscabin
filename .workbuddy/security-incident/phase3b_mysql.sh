#!/bin/bash
# 阶段三-B：MySQL 只监听本机 + 应用账号密码轮换 + 服务重启
# 有短暂中断：重启 MySQL 与 4 个 Java 服务
set -u
TS=$(date +%Y%m%d-%H%M%S)
echo "########## 阶段三-B MySQL 加固 $TS ##########"

echo; echo "===== [1] 备份配置文件 ====="
mkdir -p /opt/lenscabin/backup/mysql-hardening-$TS
cp -a /etc/my.cnf /opt/lenscabin/backup/mysql-hardening-$TS/my.cnf
cp -a /opt/lenscabin/config/*.yml /opt/lenscabin/backup/mysql-hardening-$TS/ 2>/dev/null
cp -a /root/.my.cnf /opt/lenscabin/backup/mysql-hardening-$TS/dot_my.cnf
ls /opt/lenscabin/backup/mysql-hardening-$TS/
echo "备份完成"

echo; echo "===== [2] my.cnf 加 bind-address=127.0.0.1 ====="
if grep -q "^bind-address" /etc/my.cnf; then
  sed -i "s/^bind-address.*/bind-address = 127.0.0.1/" /etc/my.cnf
  echo "已修改现有 bind-address"
else
  sed -i '0,/^\[mysqld\]/s/^\[mysqld\]/[mysqld]\nbind-address = 127.0.0.1/' /etc/my.cnf
  echo "已插入 bind-address"
fi
grep -n -A2 "^\[mysqld\]" /etc/my.cnf | head -5

echo; echo "===== [3] 生成新密码 ====="
NEWPW=$(openssl rand -base64 24 | tr -d '/+=' | head -c 24)
if [ ${#NEWPW} -lt 16 ]; then NEWPW=$(openssl rand -hex 16); fi
echo "新密码已生成（长度 ${#NEWPW}），存入 /root/mysql_pw_${TS}.txt (600)"
echo "$NEWPW" > /root/mysql_pw_${TS}.txt
chmod 600 /root/mysql_pw_${TS}.txt
rm -f /root/mysql_pw_20261022.txt 2>/dev/null && echo "已删除过期密码文件 mysql_pw_20261022.txt"

echo; echo "===== [4] 修改数据库账号密码 ====="
echo "--- 改 @localhost ---"
mysql --defaults-file=/root/.my.cnf -e "SET PASSWORD = PASSWORD('$NEWPW');" 2>&1 | grep -v Warning
echo "退出码: $?"
echo "--- 尝试改 @127.0.0.1 ---"
mysql --defaults-file=/root/.my.cnf -e "SET PASSWORD FOR 'lenscabin_com'@'127.0.0.1' = PASSWORD('$NEWPW');" 2>&1 | grep -v Warning
echo "(若报权限不足属预期：应用账号仅库级权限，见报告待办)"

echo; echo "===== [5] 更新应用配置(4 个服务) ====="
OLDPW=$(grep -h 'password:' /opt/lenscabin/backup/mysql-hardening-$TS/*.yml 2>/dev/null | head -1 | sed 's/.*password: *//; s/["'"'"']//g' | tr -d '\r')
echo "旧密码长度: ${#OLDPW}"
for f in /opt/lenscabin/config/*.yml; do
  if grep -q "$OLDPW" "$f"; then
    sed -i "s/$OLDPW/$NEWPW/g" "$f"
    echo "已更新: $(basename $f)"
  fi
done
echo "--- 确认无残留旧密码 ---"
grep -rl "$OLDPW" /opt/lenscabin/config/ 2>/dev/null || echo "无残留"

echo; echo "===== [6] 更新备份凭据 /root/.my.cnf ====="
cat > /root/.my.cnf <<EOF
[client]
user=lenscabin_com
password=$NEWPW
host=127.0.0.1
EOF
chmod 600 /root/.my.cnf
echo "已更新"

echo; echo "===== [7] 重启 MySQL ====="
systemctl restart mysqld 2>&1 || /etc/init.d/mysqld restart 2>&1
sleep 8
systemctl is-active mysqld
echo "--- 验证 bind_address 已生效 ---"
mysql --defaults-file=/root/.my.cnf -e "SELECT @@bind_address AS bind_addr, @@port AS port;" 2>&1 | grep -v Warning
echo "--- 验证监听地址 ---"
ss -lntp 2>/dev/null | grep 3306

echo; echo "===== [8] 重启 4 个 Java 服务 ====="
for s in lenscabin-api lenscabin-merchant lenscabin-tryon lenscabin-admin; do
  echo -n "重启 $s ... "
  systemctl restart $s 2>&1
  sleep 2
  echo "$(systemctl is-active $s)"
done

echo; echo "===== [9] 等待服务就绪(90s) ====="
sleep 90
for s in lenscabin-api lenscabin-merchant lenscabin-tryon lenscabin-admin; do
  echo "$s: $(systemctl is-active $s)"
done

echo; echo "===== [10] 验证业务 ====="
echo "lenscabin.com -> $(curl -s -o /dev/null -w '%{http_code}' --max-time 10 https://lenscabin.com/)"
echo "merchant -> $(curl -s -o /dev/null -w '%{http_code}' --max-time 10 https://lenscabin.com/merchant/)"
echo "saas -> $(curl -s -o /dev/null -w '%{http_code}' --max-time 10 https://saas.lenscabin.com/)"

echo; echo "===== [11] 验证备份脚本在新密码下仍可用 ====="
bash /opt/lenscabin/backup.sh
echo "退出码: $?"
ls -lh /opt/lenscabin/backups/*.sql.gz | tail -2

echo; echo "########## 阶段三-B 完成 $(date '+%F %T') ##########"
