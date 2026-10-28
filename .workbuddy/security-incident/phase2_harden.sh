#!/bin/bash
# 阶段二：清除恶意代码 + 防火墙收紧（无业务中断）
set -u
echo "########## 阶段二 清除与加固 $(date '+%F %T') ##########"

echo; echo "===== [1] 彻底删除隔离区恶意代码 ====="
Q=/opt/lenscabin/_quarantine_20261028
echo "删除前文件数: $(find $Q -type f 2>/dev/null | wc -l)"
# 保留取证报告本身(.out/.sh)，删除恶意样本
find $Q -type f \( -name "*.php" -o -name "*.elf" -o -name "*.bin" -o -name "*.txt" -o -name "*.sql" \) 2>/dev/null | while read f; do
  case "$f" in
    *.out|*.sh) ;;   # 取证报告保留
    *) rm -f "$f" ;;
  esac
done
rmdir $Q/webshells $Q/rwgy_uploads 2>/dev/null
echo "删除后剩余: $(find $Q -type f 2>/dev/null | wc -l) 个文件(应为取证报告)"

echo; echo "===== [2] 清除站点目录残留恶意文件 ====="
# 攻击者在 attachment 下建的子目录与残留
rm -rf /www/wwwroot/xx.ybgtc.com/attachment/jx 2>/dev/null && echo "jx/ 已删除"
find /www/wwwroot/xx.ybgtc.com/attachment -type f -name "*.php" -delete 2>/dev/null
find /www/wwwroot/xx.ybgtc.com/attachment -type f -name "*.sql" -delete 2>/dev/null
find /www/wwwroot/xx.ybgtc.com/attachment -type f -name "*.txt" -delete 2>/dev/null
echo "attachment 剩余文件数: $(find /www/wwwroot/xx.ybgtc.com/attachment -type f 2>/dev/null | wc -l)"
# /var/opt 整个目录是攻击者创建的
rm -rf /var/opt 2>/dev/null && echo "/var/opt 已删除"
rm -f /tmp/log_de.log 2>/dev/null

echo; echo "===== [3] 全站复查:是否还有 webshell 残留 ====="
echo "--- 近 7 天新增 php(应为空) ---"
find /www/wwwroot -name "*.php" -mtime -7 2>/dev/null | head -10
echo "(以上为空即正常)"
echo "--- uploads 目录下的 php(应为空) ---"
find /www/wwwroot -path "*/uploads/*" -name "*.php" 2>/dev/null | head -10

echo; echo "===== [4] 防火墙收紧:移除高危对外端口 ====="
# 记录当前配置到备份
firewall-cmd --list-all > /opt/lenscabin/backup/firewalld-before-$(date +%Y%m%d).txt 2>&1
# 要移除的高危端口
for p in 20/tcp 21/tcp 23/tcp 39000-40000/tcp 6080/tcp 6081-6084/tcp 5901-5904/tcp; do
  firewall-cmd --permanent --remove-port=$p 2>&1 | grep -v "^Warning" | sed "s/^/  移除 $p: /"
done
echo "--- 应用永久配置 ---"
firewall-cmd --reload 2>&1
echo "--- 收紧后运行时放行端口 ---"
firewall-cmd --list-ports

echo; echo "===== [5] 显式封禁攻击者用过的端口(iptables direct,优先于 zone 放行) ====="
for p in 39998 39999; do
  firewall-cmd --permanent --direct --add-rule ipv4 filter INPUT_direct 0 -p tcp --dport $p -j DROP 2>&1 | sed "s/^/  /"
done
firewall-cmd --reload 2>&1
iptables -S INPUT_direct 2>/dev/null | head -5

echo; echo "===== [6] fail2ban 加强 ====="
FJ=/etc/fail2ban/jail.local
if [ -f "$FJ" ]; then cp -a $FJ $FJ.bak-$(date +%Y%m%d); fi
cat > $FJ <<'EOF'
[DEFAULT]
bantime  = 86400
findtime = 3600
maxretry = 5
backend  = systemd

[sshd]
enabled  = true
port     = 22,5366
filter   = sshd
logpath  = /var/log/secure
maxretry = 5
bantime  = 86400
EOF
systemctl restart fail2ban 2>&1
systemctl is-active fail2ban
sleep 3
fail2ban-client status sshd 2>&1 | head -6

echo; echo "===== [7] 复查:端口与站点 ====="
echo "--- 已下线站点 ---"
for s in xx.ybgtc.com bd.ybgtc.com www.ybgtc.com sjz.ybgtc.com ggf.ybgtc.com zp.ybgtc.com ybgtc.com; do
  echo "$s -> $(curl -s -o /dev/null -w '%{http_code}' --max-time 5 http://$s/)"
done
echo "--- 业务站点 ---"
echo "lenscabin.com -> $(curl -s -o /dev/null -w '%{http_code}' --max-time 8 https://lenscabin.com/)"
echo "merchant -> $(curl -s -o /dev/null -w '%{http_code}' --max-time 8 https://lenscabin.com/merchant/)"

echo; echo "########## 阶段二完成 $(date '+%F %T') ##########"
