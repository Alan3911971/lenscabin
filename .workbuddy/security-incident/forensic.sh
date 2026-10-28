#!/bin/bash
# LensCabin 安全事件取证脚本（只读，不杀进程、不删文件）
# 用法: bash /tmp/forensic.sh > /tmp/forensic.out 2>&1
echo "########## 取证时间: $(date '+%F %T %Z') ##########"

echo; echo "===== [1] 恶意进程树 ====="
ps -eo pid,ppid,user,lstart,etime,cmd --sort=start_time | grep -E 'bush|kworker/0:2|39998|xx.ybgtc' | grep -v grep
echo "--- 进程详情(pid 387620/387619/343017) ---"
for p in 387620 387619 343017; do
  if [ -d /proc/$p ]; then
    echo "== pid $p =="
    echo -n "cmdline: "; tr '\0' ' ' < /proc/$p/cmdline; echo
    echo "exe: $(ls -l /proc/$p/exe 2>/dev/null | sed 's/.*-> //')"
    echo "cwd: $(ls -l /proc/$p/cwd 2>/dev/null | sed 's/.*-> //')"
    echo -n "ppid: "; grep -m1 PPid /proc/$p/status
    echo -n "启动时间字段: "; stat -c '%y' /proc/$p 2>/dev/null
    echo "--- 打开的文件(fd) ---"; ls -l /proc/$p/fd 2>/dev/null | head -20
  else
    echo "== pid $p 已不存在 =="
  fi
done

echo; echo "===== [2] /var/opt 目录 ====="
ls -la /var/opt/ 2>&1
echo "--- bush 文件属性 ---"
[ -e /var/opt/bush ] && {
  file /var/opt/bush 2>&1
  ls -la /var/opt/bush
  echo -n "sha256: "; sha256sum /var/opt/bush
  echo -n "size: "; stat -c '%s bytes, mtime %y' /var/opt/bush
  echo "--- 文件头(前 256 字节可打印) ---"
  head -c 256 /var/opt/bush | tr -c '[:print:]\n' '.' ; echo
  echo "--- strings 关键片段 ---"
  strings /var/opt/bush 2>/dev/null | grep -iE 'http|/bin/|curl|wget|chmod|passwd|/tmp/|/var/|cron|ssh' | head -30
} || echo "/var/opt/bush 不存在"

echo; echo "===== [3] 全部对外网络连接 ====="
ss -tnp 2>/dev/null | grep -vE '127.0.0.1|::1' | head -40
echo "--- 监听 0.0.0.0 的全部端口 ---"
ss -lntp 2>/dev/null | grep '0.0.0.0\|\[::\]' | head -40

echo; echo "===== [4] 持久化排查: 计划任务 ====="
echo "--- root crontab ---"; crontab -l -u root 2>&1 | grep -v '^$' | head -30
echo "--- www crontab ---"; crontab -l -u www 2>&1 | head -20
echo "--- /etc/cron.d/ ---"; ls -la /etc/cron.d/ 2>&1 | head -20
echo "--- /var/spool/cron/ ---"; ls -laR /var/spool/cron/ 2>&1 | head -30
echo "--- cron.hourly/daily 可疑 ---"; ls -la /etc/cron.hourly/ /etc/cron.daily/ 2>&1 | head -30

echo; echo "===== [5] 持久化排查: SSH 授权 key ====="
for f in /root/.ssh/authorized_keys /home/*/.ssh/authorized_keys /www/.ssh/authorized_keys; do
  [ -f "$f" ] && { echo "== $f ($(stat -c '%y' $f)) =="; cat "$f"; }
done
echo "--- .ssh 目录 ---"; ls -la /root/.ssh/ 2>&1

echo; echo "===== [6] 持久化排查: systemd / rc.local / profile ====="
systemctl list-unit-files --type=service --state=enabled 2>/dev/null | grep -viE 'lenscabin|nginx|mysql|redis|sshd|cron|docker|bt-|panel|getty|dbus|systemd|rpcbind|irqbalance|auditd|tuned|polkit|rsyslog|nfs|smartd|chrony|firewalld|network|nscd|postfix|kdump|qemu|libvirt|ModemManager|NetworkManager|atd|blk-avail|chrony|cpupower|ebtables|kdump|mdmonitor|multipath|netcf|nfs-|rhsm|rngd|sssd' | head -30
echo "--- rc.local ---"; cat /etc/rc.local 2>&1 | head -20
echo "--- profile.d ---"; ls -la /etc/profile.d/ 2>&1 | head -20

echo; echo "===== [7] 可疑站点 xx.ybgtc.com ====="
ls -la /www/wwwroot/ 2>&1 | head -30
echo "--- xx.ybgtc.com 目录 ---"
ls -laR /www/wwwroot/xx.ybgtc.com/ 2>&1 | head -60
echo "--- nginx 里是否有该站点 ---"
grep -rl 'ybgtc' /www/server/panel/vhost/nginx/ 2>/dev/null | head
grep -rl 'ybgtc' /www/server/nginx/conf/ 2>/dev/null | head

echo; echo "===== [8] 最近 48 小时被修改的可疑文件(排除日志/缓存) ====="
find /www/wwwroot /var/opt /opt /usr/local/bin /etc/cron.d /root -mmin -2880 -type f \
  ! -path '*/logs/*' ! -path '*/log/*' ! -path '*/cache/*' ! -name '*.log' \
  2>/dev/null | head -60

echo; echo "===== [9] 系统用户与近期登录 ====="
echo "--- 有 shell 的用户 ---"; grep -E ':/bin/(bash|sh|zsh)$' /etc/passwd
echo "--- last 登录 ---"; last -20 2>/dev/null | head -25
echo "--- 当前登录 ---"; w 2>/dev/null | head

echo; echo "########## 取证结束 $(date '+%F %T') ##########"
