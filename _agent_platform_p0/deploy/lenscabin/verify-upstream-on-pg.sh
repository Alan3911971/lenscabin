#!/bin/sh
# 在真实 PostgreSQL 上跑「真实上游链路」验收（Producer Provider）
#
#   docker run --rm --network agent-platform-dp_data \
#     -v /opt/agentp:/opt/agentp:ro -v /opt/agentp/secrets:/secrets:ro \
#     -v /opt/agentp/deploy/lenscabin/verify-upstream-on-pg.sh:/run.sh:ro \
#     --tmpfs /tmp --entrypoint sh agentp/gateway:0.1.0 /run.sh
#
# 跑的是宿主机上挂载的源码（PYTHONPATH 指向 /opt/agentp/gateway），不是镜像里那份，
# 这样"改完代码没重新 build 镜像"不会让验证变成走过场。
set -e

: "${AP_PG_HOST:=pg}"
: "${AP_PG_PORT:=5432}"
: "${AP_PG_USER:=agentp}"

PW=$(cat /secrets/pg_pass)
export PYTHONPATH=/opt/agentp/gateway
export AP_E2E_PG="postgresql://${AP_PG_USER}:${PW}@${AP_PG_HOST}:${AP_PG_PORT}"
export PYTHONDONTWRITEBYTECODE=1

cd /opt/agentp/gateway
exec python verify/e2e_upstream.py
