#!/bin/bash
# 2026-10-27 三端一次性部署（admin / merchant / site-api）
# 用法：bash deploy_three_20261027.sh <admin|merchant|site-api> ...   （只传要部署的名字）
# 与 deploy_merchant.sh 的区别：本脚本用 *.jar.new 作为新件来源，先备份当前 jar 再替换，
# 备份内容恒定是"替换前的旧件"，不依赖调用顺序。
set -u
cd /opt/lenscabin || exit 1
[ -d backup ] || mkdir -p backup
ts=$(date +%Y%m%d-%H%M%S)
declare -A UNIT=( [admin]=lenscabin-admin [merchant]=lenscabin-merchant [site-api]=lenscabin-api )
declare -A PORT=( [admin]=8089 [merchant]=8090 [site-api]=8081 )

for name in "$@"; do
  jar="mod-${name}.jar"
  new="${jar}.new"
  unit="${UNIT[$name]}"
  port="${PORT[$name]}"
  if [ ! -f "$new" ]; then echo "SKIP $name : $new 不存在"; continue; fi
  sz=$(stat -c %s "$new")
  if [ "$sz" -lt 50000000 ]; then echo "ABORT $name : $new 只有 $sz 字节，明显不完整"; continue; fi
  cp "$jar" "backup/${jar}.bak-${ts}"
  oldmd5=$(md5sum "$jar" | awk '{print $1}')
  newmd5=$(md5sum "$new" | awk '{print $1}')
  mv -f "$new" "$jar"
  systemctl restart "$unit"
  ok=""
  for i in $(seq 1 60); do
    if ss -tln 2>/dev/null | grep -q ":${port} "; then ok="UP"; break; fi
    sleep 1
  done
  sleep 3
  echo "$name | unit=$unit | port=$port | ${ok:-DOWN} | old=$oldmd5 | new=$newmd5 | backup=backup/${jar}.bak-${ts}"
done
echo "DEPLOY_TS=${ts}"
systemctl is-active lenscabin-admin lenscabin-merchant lenscabin-api lenscabin-tryon
