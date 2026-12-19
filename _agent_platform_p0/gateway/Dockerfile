# 网关镜像。build context 必须是 _agent_platform_p0（要同时拿到 gateway/ 与 init/）。
#
#   docker build -f gateway/Dockerfile -t agentp/gateway:0.1.0 .
#   docker build --build-arg WITH_PG=1 -f gateway/Dockerfile -t agentp/gateway:0.1.0 .
#   docker save agentp/gateway:0.1.0 | gzip > images/agentp-gateway-0.1.0.tar.gz
#
# ★ 索引源：构建期才需要 pip，客户现场只 load 镜像不装包。
#   pypi.org 在国内多数机房不通（表现为依赖解析报 "no matching distributions"，
#   极具误导性 —— 不是版本冲突，是索引里根本没返回包）。构建时显式给镜像：
#     --build-arg PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple
#     --build-arg PIP_TRUSTED_HOST=mirrors.aliyun.com

FROM python:3.13-slim

ARG WITH_PG=0
ARG PIP_INDEX_URL="https://pypi.org/simple"
ARG PIP_TRUSTED_HOST=""

ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1 \
    PIP_INDEX_URL=${PIP_INDEX_URL} \
    PIP_TRUSTED_HOST=${PIP_TRUSTED_HOST}

WORKDIR /app

COPY gateway/requirements.txt /app/gateway/requirements.txt
RUN pip install --no-cache-dir -r /app/gateway/requirements.txt \
 && if [ "$WITH_PG" = "1" ]; then pip install --no-cache-dir "psycopg[binary]>=3.1"; fi

# 目录结构必须保持 /app/gateway/agentp + /app/init，
# 因为 __main__ 里的 DEFAULT_SCHEMA 是 "../init/001_schema.sql" 相对 __file__ 推导的
COPY gateway/agentp /app/gateway/agentp
COPY init /app/init

# 不以 root 跑；数据面在客户内网，权限越少越好。
# ★ GID 必须固定（不用 useradd -r 自动分配）：宿主机要把 secrets/pg_pass 做成
#   root:10001 640，容器才能读；若 GID 每次构建都变，口令文件必然 PermissionError，
#   表现是 gw 无限重启（本地 sqlite 验证永远发现不了，因为根本没有口令文件）。
RUN groupadd -g 10001 agentp \
 && useradd -u 10001 -g 10001 -M -s /usr/sbin/nologin agentp \
 && chown -R 10001:10001 /app
USER 10001:10001

WORKDIR /app/gateway
ENTRYPOINT ["python", "-m", "agentp"]
CMD ["serve"]
