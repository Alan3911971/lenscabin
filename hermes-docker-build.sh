#!/bin/bash
set -e
ROOT=/volume1/Download/workspace-java/lenscabin-platform
IMG=maven:3.9-eclipse-temurin-17
VOL="-v $ROOT:$ROOT"
M2="$ROOT/_hermes_m2"
mkdir -p "$M2"

mkdir -p $ROOT/_hermes_build_logs
LOG=$ROOT/_hermes_build_logs/build-$(date +%Y%m%d-%H%M%S).log

log() { echo "[$(date '+%H:%M:%S')] $1" | tee -a $LOG; }

log "=== Single phase: mod-common + mod-saas-core + mod-merchant + mod-site-frontend ==="
docker run --rm $VOL -v "$M2:/root/.m2" -w $ROOT $IMG \
  mvn clean package -Dmaven.test.skip=true -DskipTests -Pprod -pl mod-merchant,mod-site-frontend -am \
  >> $LOG 2>&1
[ $? -eq 0 ] || { log "FAILED build"; exit 1; }
log "Build OK"

log "=== Verify ==="
for f in $ROOT/mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar \
         $ROOT/mod-site-frontend/target/mod-site-frontend-1.0.0-SNAPSHOT.jar; do
  [ -f "$f" ] || { log "ERROR: $f not found"; exit 1; }
  log "OK: $(basename $f) $(stat -c%s $f) bytes"
done
log "=== BUILD COMPLETE $(date) ==="
