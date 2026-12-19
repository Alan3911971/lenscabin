#!/bin/bash
# ─────────────────────────────────────────────
# mod-site-api 部署脚本（沿用 deploy_merchant.sh 模式）
# 流程：备份 → 停服 → 覆盖 jar → 启动 → 等端口 → 健康检查
# 端口：8081 (lenscabin-api)
# ─────────────────────────────────────────────
set -e
cd /opt/lenscabin

ts=$(date +%Y%m%d-%H%M%S)
echo "=== 部署 mod-site-api @ ${ts} ==="

# 1. 备份当前 jar
cp mod-site-api.jar "backup/mod-site-api.jar.bak-${ts}"
echo "[1/5] 备份完成: backup/mod-site-api.jar.bak-${ts}"

# 2. 停服
systemctl stop lenscabin-api
echo "[2/5] 已 stop lenscabin-api"

# 3. 等 8081 端口完全释放
for i in $(seq 1 15); do
  if ! ss -tlnp 2>/dev/null | grep -q ':8081 '; then
    echo "[3/5] 8081 已释放（用时 ${i}s）"
    break
  fi
  sleep 1
done

# 兜底：强杀
left=$(ss -tlnp 2>/dev/null | grep ':8081 ' || true)
if [ -n "$left" ]; then
  pid=$(echo "$left" | grep -oP 'pid=\K[0-9]+' | head -1)
  if [ -n "$pid" ]; then
    echo "[3/5] 端口残留，kill -9 ${pid}"
    kill -9 "$pid"
    sleep 1
  fi
fi

# 4. 覆盖 jar（由上传者完成，本脚本只做轮换位置；如要 scp 上传请用 ssh ... "cat > /opt/lenscabin/mod-site-api.jar.new"
#    然后在这里 mv 新 jar 到线上）
if [ -f mod-site-api.jar.new ]; then
  mv -f mod-site-api.jar.new mod-site-api.jar
  echo "[4/5] 已替换 jar"
else
  echo "[4/5] 未发现 mod-site-api.jar.new，跳过替换（请先上传）"
fi

# 5. 启动
systemctl start lenscabin-api
echo "[5/5] 已 start lenscabin-api"

# 6. 等启动完成（健康检查）
for i in $(seq 1 30); do
  code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 http://127.0.0.1:8081/actuator/health 2>/dev/null || echo 000)
  if [ "$code" = "200" ]; then
    echo "HEALTH_OK after ${i}s (HTTP 200)"
    echo "DEPLOY_TS=${ts}"
    exit 0
  fi
  sleep 1
done

echo "HEALTH_TIMEOUT after 30s, last_code=${code}"
echo "DEPLOY_TS=${ts}"
exit 2
