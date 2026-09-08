#!/bin/bash
# LensCabin Platform - 一键部署脚本
# 用法: bash deploy.sh [dev|prod]

set -e
MODE="${1:-dev}"

if [ "$MODE" = "prod" ]; then
    PROFILE=prod
    SKIP_TEST=false
else
    PROFILE=dev
    SKIP_TEST=true
fi

echo "========================================="
echo " LensCabin Platform Deploy ($MODE)"
echo "========================================="

echo "[1/4] Building all modules..."
mvn clean install -DskipTests=$SKIP_TEST -q

echo "[2/4] Packaging frontend..."
cd mod-site-frontend
mvn package -DskipTests=$SKIP_TEST -q
cd ..

echo "[3/4] Packaging admin + factory..."
cd mod-admin && mvn package -DskipTests=$SKIP_TEST -q && cd ..

echo "[4/4] Packaging API..."
cd mod-site-api && mvn package -DskipTests=$SKIP_TEST -q && cd ..

echo ""
echo "========================================="
echo " Start all services:"
echo "========================================="
echo ""
echo " Frontend (port 8080):"
echo "   java -jar mod-site-frontend/target/mod-site-frontend-1.0.0-SNAPSHOT.jar --spring.profiles.active=$PROFILE &"
echo ""
echo " API (port 8081):"
echo "   java -jar mod-site-api/target/mod-site-api-1.0.0-SNAPSHOT.jar --spring.profiles.active=$PROFILE &"
echo ""
echo " Admin (port 8089):"
echo "   java -jar mod-admin/target/mod-admin-1.0.0-SNAPSHOT.jar --spring.profiles.active=$PROFILE &"
echo ""
echo " Factory (port 8090):"
echo "   java -jar mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar --spring.profiles.active=$PROFILE &"
echo ""
echo " Frontend: http://localhost:8080"
echo " API:      http://localhost:8081/api/v1"
echo " Admin:    http://localhost:8089/admin/login"
echo " Factory:  http://localhost:8090/factory/login"
echo "========================================="

if [ "$MODE" = "prod" ]; then
    echo ""
    echo " [IMPORTANT] 生产部署前请执行:"
    echo " 1. 执行 db/schema-mysql.sql 建表"
    echo " 2. 修改 application-prod.yml 中的数据库密码"
    echo " 3. 确认 uploads 目录权限"
fi