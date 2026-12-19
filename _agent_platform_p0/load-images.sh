#!/usr/bin/env bash
# 离线镜像导入（客户现场无外网，镜像只能来自 tar 包）
# 用法：bash load-images.sh   （把 images/*.tar 一起拷到本目录后执行）

set -euo pipefail
cd "$(dirname "$0")"

if ! ls images/*.tar >/dev/null 2>&1; then
  echo "[FAIL] images/ 下没有 .tar 镜像包"
  echo "       请把交付介质里的 images/*.tar 拷到本目录再执行"
  exit 1
fi

for f in images/*.tar; do
  echo "导入 $f ..."
  docker load -i "$f"
done

echo
echo "已导入镜像："
docker images --filter "reference=agentp/*" --format "  {{.Repository}}:{{.Tag}}  {{.Size}}"
echo
echo "完成。接着跑：bash install-check.sh"
