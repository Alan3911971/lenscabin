# 内网控制台镜像（console）
#
#   docker build -f console/Dockerfile -t agentp/console:0.1.0 .
#   docker save agentp/console:0.1.0 | gzip > images/agentp-console-0.1.0.tar.gz
#
# ★ 零第三方依赖：只用 Python 标准库。
#   理由与网关一致 —— 控制台是"能起、能看、能审"的最小件，
#   引框架只会让离线交付包变大、让"页面没起来"的原因变多。
#   ★ 同时满足架构约束「数据面制品零公网 CDN / 零外部字体」：
#     CSS 全在源码里，不引用任何外部资源。

FROM python:3.13-slim

ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1

WORKDIR /app

COPY console/console /app/console

# 不以 root 跑（与网关同一套原则：数据面在客户内网，权限越少越好）。
# GID 固定 10001，与网关一致 —— 部署脚本统一按 0:10001 修权限。
RUN groupadd -g 10001 agentp \
 && useradd -u 10001 -g 10001 -M -s /usr/sbin/nologin agentp \
 && chown -R 10001:10001 /app
USER 10001:10001

WORKDIR /app
EXPOSE 80
ENTRYPOINT ["python", "-m", "console"]
