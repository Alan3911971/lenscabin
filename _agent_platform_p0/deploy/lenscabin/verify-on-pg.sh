#!/bin/sh
# 在真实 PostgreSQL 上跑完整 e2e 套件（数据面自证用）
#
# 用法（在服务器上，/opt/agentp 为部署根）：
#   docker run --rm --network agent-platform-dp_data \
#     -v /opt/agentp:/opt/agentp:ro -v /opt/agentp/secrets:/secrets:ro \
#     -v /opt/agentp/deploy/lenscabin/verify-on-pg.sh:/run.sh:ro \
#     --tmpfs /tmp --entrypoint sh agentp/gateway:0.1.0 /run.sh
#
# 为什么要有这个脚本：口令不能进命令行（会留在 bash history / docker inspect），
# 也不能靠多层引号去 $(cat) —— 实测被外层吃掉了。写进脚本最稳。
set -e

: "${AP_PG_HOST:=pg}"
: "${AP_PG_PORT:=5432}"
: "${AP_PG_USER:=agentp}"

PW=$(cat /secrets/pg_pass)
export PYTHONPATH=/opt/agentp/gateway
export AP_E2E_PG="postgresql://${AP_PG_USER}:${PW}@${AP_PG_HOST}:${AP_PG_PORT}"
export PYTHONDONTWRITEBYTECODE=1

cd /opt/agentp/gateway
exec python verify/e2e_gateway.py
