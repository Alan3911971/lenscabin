#!/bin/bash
# 服务端部署等待器（2026-10-10 12:12）
# 背景：用户正在真实扫码绑抖音，此时重启会打断 bind-scan 回调、丢绑定。
# 做法：轮询扫码进程，归零后自动 mv + restart；最多等 12 分钟（扫码脚本自身 600s 超时）。
cd /opt/lenscabin || exit 1

LOG=/opt/lenscabin/wait_deploy.log
echo "[$(date '+%F %T')] 等待器启动，等待扫码进程归零" >> "$LOG"

for i in $(seq 1 144); do
  # 精确匹配 python3 + 脚本绝对路径：避免把 ssh/bash -c 的命令行也算进来（pgrep 只排除自身）
  N=$(pgrep -f "python3 /opt/lenscabin-ai-publisher/scan_bind.py" | wc -l)
  if [ "$N" -eq 0 ]; then
    echo "[$(date '+%F %T')] 扫码进程已归零，开始部署" >> "$LOG"
    if [ ! -f mod-merchant.jar.new ]; then
      echo "[$(date '+%F %T')] 找不到 mod-merchant.jar.new，放弃" >> "$LOG"
      exit 2
    fi
    cp -f mod-merchant.jar backup/bak-20261010-1212-nosend || exit 3
    echo "[$(date '+%F %T')] 已备份 $(stat -c%s backup/bak-20261010-1212-nosend) bytes" >> "$LOG"
    mv -f mod-merchant.jar.new mod-merchant.jar || exit 4
    echo "[$(date '+%F %T')] 已替换 $(stat -c%s mod-merchant.jar) bytes，开始重启" >> "$LOG"
    bash deploy_merchant.sh >> "$LOG" 2>&1
    echo "[$(date '+%F %T')] 重启完成，状态=$(systemctl is-active lenscabin-merchant)" >> "$LOG"
    exit 0
  fi
  if [ $((i % 12)) -eq 0 ]; then
    echo "[$(date '+%F %T')] 仍在扫码（进程 $N），已等 $((i*5))s" >> "$LOG"
  fi
  sleep 5
done
echo "[$(date '+%F %T')] 超时 12 分钟，扫码进程仍未归零，未部署" >> "$LOG"
exit 5
