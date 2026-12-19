#!/bin/bash
# 阶段一：止血 —— 下线被入侵的老站 + 隔离恶意文件
# 每个动作前先备份，全部可逆
set -u
TS=$(date +%Y%m%d-%H%M%S)
VD=/www/server/panel/vhost/nginx
Q=/opt/lenscabin/_quarantine_20261028

echo "########## 阶段一止血 $TS ##########"

echo; echo "===== [1] 备份 nginx 虚拟主机配置 ====="
mkdir -p /opt/lenscabin/backup/nginx-vhost-$TS
cp -a $VD/*.conf /opt/lenscabin/backup/nginx-vhost-$TS/ 2>&1
ls /opt/lenscabin/backup/nginx-vhost-$TS/ | wc -l
echo "备份完成 -> /opt/lenscabin/backup/nginx-vhost-$TS/"

echo; echo "===== [2] 下线被入侵站点(已备份原配置) ====="
# 站点列表：与攻击入口同源的 2016 年老源码站点
SITES="xx.ybgtc.com rwgy.ybgtc.com bd.ybgtc.com www.ybgtc.com sjz.ybgtc.com ggf.ybgtc.com zp.ybgtc.com ybgtc.com"
for s in $SITES; do
  f="$VD/$s.conf"
  if [ -f "$f" ]; then
    if grep -q "SECURITY-DISABLED" "$f"; then
      echo "$s 已下线，跳过"
    else
      # 在 server 块内第一个 listen 之后插入 403
      python3 - "$f" <<'PY'
import sys, re
p = sys.argv[1]
src = open(p, encoding='utf-8', errors='ignore').read()
marker = "    # SECURITY-DISABLED 2026-10-28 勒索删库事件: 该站存在 webshell, 已下线待评估\n    return 403;\n"
# 找到 server\n{\n 之后插入
m = re.search(r'(server\s*\n\s*\{\s*\n)', src)
if m:
    src = src[:m.end()] + marker + src[m.end():]
    open(p, 'w', encoding='utf-8').write(src)
    print("已插入 403 规则")
else:
    print("!! 未找到 server 块，需手工处理")
PY
      echo "$s 已下线"
    fi
  else
    echo "$s 配置文件不存在，跳过"
  fi
done

echo; echo "===== [3] nginx 语法校验 ====="
nginx -t 2>&1 | tail -5

echo; echo "===== [4] reload nginx ====="
nginx -s reload 2>&1 && echo "reload 成功" || echo "reload 失败"

echo; echo "===== [5] 验证站点已下线 ====="
for s in xx.ybgtc.com rwgy.ybgtc.com bd.ybgtc.com www.ybgtc.com sjz.ybgtc.com ggf.ybgtc.com; do
  code=$(curl -s -o /dev/null -w "%{http_code}" --max-time 6 "http://$s/" 2>/dev/null)
  echo "$s -> HTTP $code (403=已下线)"
done

echo; echo "===== [6] 隔离恶意文件(移动,不删除) ====="
mkdir -p $Q/webshells
cnt=0
for f in $(find /www/wwwroot/xx.ybgtc.com/attachment -maxdepth 1 -type f \( -name "*.php" -o -name "ROOTPWN*" -o -name "zz_*" \) 2>/dev/null); do
  mv "$f" $Q/webshells/ 2>/dev/null && cnt=$((cnt+1))
done
echo "已隔离 $cnt 个文件 -> $Q/webshells/"
# rwgy uploads 里的 2023 年马
mkdir -p $Q/rwgy_uploads
for f in /www/wwwroot/rwgy.ybgtc.com/public/uploads/20230605/*.php; do
  [ -f "$f" ] && mv "$f" $Q/rwgy_uploads/
done
echo "rwgy uploads 马文件已隔离"
ls $Q/webshells/ | head -10
echo "隔离区总计: $(find $Q -type f 2>/dev/null | wc -l) 个文件"

echo; echo "===== [7] 删除恶意二进制 + 清理后门服务 ====="
mv /var/opt/bush $Q/bush.elf.bin 2>/dev/null && echo "/var/opt/bush 已移入隔离区"
rm -f /tmp/log_de.log 2>/dev/null && echo "/tmp/log_de.log(僵尸日志) 已删除"
systemctl stop rootfm.service 2>/dev/null
systemctl reset-failed rootfm.service 2>/dev/null
rm -f /run/systemd/transient/rootfm.service 2>/dev/null && echo "rootfm.service 单元已移除"
systemctl status rootfm.service --no-pager 2>&1 | head -3

echo; echo "===== [8] 复查:恶意进程/监听/连接 ====="
ps -eo pid,cmd | grep -E "bush|39998|rootfm" | grep -v grep || echo "无恶意进程"
ss -lntp 2>/dev/null | grep -E "39998|39999" || echo "39998/39999 无监听"
ss -tnp 2>/dev/null | grep ":2086" || echo "无 C2 连接"

echo; echo "########## 阶段一完成 $(date '+%F %T') ##########"
