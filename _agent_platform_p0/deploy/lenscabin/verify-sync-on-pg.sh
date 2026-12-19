#!/bin/sh
# 在真实 PostgreSQL 上跑「用量上行」e2e（数据面自证用）
#
# 用法（在服务器上，/opt/agentp 为部署根）：
#   docker run --rm --network agent-platform-dp_data \
#     -v /opt/agentp:/opt/agentp:ro -v /opt/agentp/secrets:/secrets:ro \
#     -v /opt/agentp/deploy/lenscabin/verify-sync-on-pg.sh:/run.sh:ro \
#     --tmpfs /tmp --entrypoint sh agentp/gateway:0.1.0 /run.sh
#
# 为什么口令不能进命令行：会留在 bash history / docker inspect 里。
# 也不能靠多层引号去 $(cat) —— 实测被外层吃掉，写进脚本最稳。
set -e

: "${AP_PG_HOST:=pg}"
: "${AP_PG_PORT:=5432}"
: "${AP_PG_USER:=agentp}"

PW=$(cat /secrets/pg_pass)
export PYTHONPATH=/opt/agentp/gateway
export AP_E2E_PG="postgresql://${AP_PG_USER}:${PW}@${AP_PG_HOST}:${AP_PG_PORT}"
export PYTHONDONTWRITEBYTECODE=1

# ★ 注意不是 gateway/verify 而是 verify/：
#   /opt/agentp/verify 放的是「跨组件的验证脚本」（ledger_ref.py 也在那），
#   /opt/agentp/gateway/verify 放的才是网关自身的套件。
cd /opt/agentp
exec python verify/e2e_sync.py
