#!/bin/sh
# 在真实 PostgreSQL 上跑「Agent Loop 运行时（rt）」验收
#
#   docker run --rm --network agent-platform-dp_data \
#     -v /opt/agentp:/opt/agentp:ro -v /opt/agentp/secrets:/secrets:ro \
#     -v /opt/agentp/deploy/lenscabin/verify-rt-on-pg.sh:/run.sh:ro \
#     --tmpfs /tmp --entrypoint sh agentp/gateway:0.1.0 /run.sh
#
# ★ 用 gateway 镜像跑：rt 镜像是零依赖的（没有 PyYAML/psycopg），
#   而验证脚本要复用 gateway 的测试夹具（Env/TENANT），那个夹具要 yaml 与 PG 驱动。
#   rt 运行时本身能不能跑，由生产那个 Up 的 rt 容器证明。
#   跑的是宿主机挂载的源码（PYTHONPATH 指向 /opt/agentp/runtime）。
set -e

: "${AP_PG_HOST:=pg}"
: "${AP_PG_PORT:=5432}"
: "${AP_PG_USER:=agentp}"

PW=$(cat /secrets/pg_pass)
export PYTHONPATH=/opt/agentp/gateway:/opt/agentp/runtime
export AP_E2E_PG="postgresql://${AP_PG_USER}:${PW}@${AP_PG_HOST}:${AP_PG_PORT}"
export PYTHONDONTWRITEBYTECODE=1

cd /opt/agentp
exec python runtime/verify/e2e_rt.py
