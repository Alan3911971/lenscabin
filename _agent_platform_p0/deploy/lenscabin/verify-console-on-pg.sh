#!/bin/sh
# 在真实 PostgreSQL 上跑「控制台」验收
#
#   docker run --rm --network agent-platform-dp_data \
#     -v /opt/agentp:/opt/agentp:ro -v /opt/agentp/secrets:/secrets:ro \
#     -v /opt/agentp/deploy/lenscabin/verify-console-on-pg.sh:/run.sh:ro \
#     --tmpfs /tmp --entrypoint sh agentp/gateway:0.1.0 /run.sh
#
# ★ 用 gateway 镜像跑而不是 console 镜像：console 镜像是**零第三方依赖**的
#   （只用标准库，这是它的设计目标），里面没有 PyYAML；
#   而验证脚本要复用 gateway 的测试夹具（Env/TENANT），那个夹具要 yaml。
#   console 运行时本身能不能跑，由生产那个 healthy 的 console 容器证明。
#   跑的是宿主机挂载的源码（PYTHONPATH 指向 /opt/agentp/console），
#   不是镜像里那份 —— 避免"改完没 build"让验证变成走过场。
set -e

: "${AP_PG_HOST:=pg}"
: "${AP_PG_PORT:=5432}"
: "${AP_PG_USER:=agentp}"

PW=$(cat /secrets/pg_pass)
export PYTHONPATH=/opt/agentp/gateway:/opt/agentp/console
export AP_E2E_PG="postgresql://${AP_PG_USER}:${PW}@${AP_PG_HOST}:${AP_PG_PORT}"
export PYTHONDONTWRITEBYTECODE=1

cd /opt/agentp
exec python console/verify/e2e_console.py
