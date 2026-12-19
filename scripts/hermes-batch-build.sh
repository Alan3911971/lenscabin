set -e
ROOT=/volume1/Download/workspace-java/lenscabin-platform
LOG=$ROOT/_hermes_build_logs/build-lenscabin-$(date +%Y%m%d-%H%M%S).log
mkdir -p $ROOT/_hermes_build_logs
exec > >(tee -a $LOG) 2>&1

echo "[BUILD] Starting at $(date)"
cd $ROOT

# Build mod-common + mod-saas-core install first
echo "[BUILD] mvn install -pl mod-common,mod-saas-core -am -DskipTests -Pprod"
mvn clean install -DskipTests -Pprod -pl mod-common,mod-saas-core -am || { echo "mod-common/saas-core install failed"; exit 1; }

# Build mod-merchant
echo "[BUILD] mvn package -pl mod-merchant -am -DskipTests -Pprod"
mvn package -DskipTests -Pprod -pl mod-merchant -am || { echo "mod-merchant package failed"; exit 1; }

# Build mod-site-frontend
echo "[BUILD] mvn package -pl mod-site-frontend -am -DskipTests -Pprod"
mvn package -DskipTests -Pprod -pl mod-site-frontend -am || { echo "mod-site-frontend package failed"; exit 1; }

# Check outputs
JAR_MERCHANT=$ROOT/mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar
JAR_FRONTEND=$ROOT/mod-site-frontend/target/mod-site-frontend-1.0.0-SNAPSHOT.jar
for f in $JAR_MERCHANT $JAR_FRONTEND; do
  if [ ! -f "$f" ]; then
    echo "[BUILD] ERROR: $f not found"
    exit 1
  fi
  SIZE=$(stat -c%s "$f" 2>/dev/null || stat -f%z "$f")
  MD5=$(md5sum "$f" | awk '{print $1}')
  echo "[BUILD] OK: $f size=$SIZE md5=$MD5"
done

echo "[BUILD] Completed at $(date)"

EOF
chmod +x /volume1/Download/workspace-java/lenscabin-platform/scripts/hermes-batch-build.sh
