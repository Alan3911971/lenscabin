#!/bin/bash
# Build script for TRYON-STUDIO-V3-001
# Usage: bash build-tryon-v3.sh
# Requires: JDK 17+, Maven 3.9+

set -e

cd "$(dirname "$0")/../.."
ROOT=$(pwd)
FRONTEND_JAR="mod-site-frontend/target/mod-site-frontend-1.0.0-SNAPSHOT.jar"

echo "[TRYON-V3] Building from $ROOT"

# 1. 构建
mvn clean package -DskipTests -Pprod -pl mod-site-frontend -am

# 2. 校验产物
if [ ! -f "$FRONTEND_JAR" ]; then
  echo "[TRYON-V3] ERROR: jar not found at $FRONTEND_JAR"
  exit 1
fi

JAR_SIZE=$(stat -c%s "$FRONTEND_JAR" 2>/dev/null || stat -f%z "$FRONTEND_JAR" 2>/dev/null)
JAR_MD5=$(md5sum "$FRONTEND_JAR" | awk '{print $1}')
echo "[TRYON-V3] Built OK: $FRONTEND_JAR size=$JAR_SIZE md5=$JAR_MD5"

# 3. 校验模板存在
if jar tf "$FRONTEND_JAR" | grep -q 'templates/site/tryon-studio.html'; then
  echo "[TRYON-V3] Template check: templates/site/tryon-studio.html OK"
else
  echo "[TRYON-V3] ERROR: tryon-studio.html not found in jar"
  exit 1
fi

# 4. 拷贝到 inbox
mkdir -p "$ROOT/inbox/codex-d1"
OUT="$ROOT/inbox/codex-d1/mod-site-frontend-1.0.0-SNAPSHOT.jar.tryon-v3-$(date +%Y%m%d-%H%M%S)"
cp "$FRONTEND_JAR" "$OUT"
echo "[TRYON-V3] Delivered: $OUT"
