# Agent Loop 运行时镜像（rt）
#
#   docker build -f runtime/Dockerfile -t agentp/runtime:0.1.0 .
#   docker save agentp/runtime:0.1.0 | gzip > images/agentp-runtime-0.1.0.tar.gz
#
# ★ 零第三方依赖：只用 Python 标准库。
#   rt 是"只能通过网关说话"的运行时，它不需要任何 SDK。
# ★ ★ 这个容器**绝不能挂 front 网**（那是出网网）。
#   它只挂 edge（internal）→ 物理上只能连到 gw。
#   镜像里没有凭据、没有 pg_pass 挂载、没有任何模型 SDK。

FROM python:3.13-slim

ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1

WORKDIR /app

COPY runtime/rtp /app/rtp

RUN groupadd -g 10001 agentp \
 && useradd -u 10001 -g 10001 -M -s /usr/sbin/nologin agentp \
 && chown -R 10001:10001 /app
USER 10001:10001

WORKDIR /app
ENTRYPOINT ["python", "-m", "rtp"]
# ★ 默认空转（idle）：rt 是"接到任务才跑"的工作进程。
#   默认跑 run 会读到空 stdin 然后拿空任务去调模型 —— 白烧 token。
#   起一次性任务用：docker compose run --rm rt run --task "..."
CMD ["idle"]
