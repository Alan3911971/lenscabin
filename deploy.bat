@echo off
chcp 65001 >nul
title LensCabin Platform Deploy
setlocal enabledelayedexpansion

REM ─────────────────────────────────────────────────
REM   LensCabin Platform — 统一部署脚本
REM   规范代码位置: Z:\workspace-java\lenscabin-platform\  (NAS)
REM   部署前请确保在此目录下运行
REM ─────────────────────────────────────────────────

echo ============================================
echo   LensCabin Platform Deploy
echo   代码源: Z:\workspace-java\lenscabin-platform
echo ============================================

if "%~1"=="prod" (
    set PROFILE=prod
    echo [生产模式] MySQL + 正式配置
) else (
    set PROFILE=dev
    echo [开发模式] H2内存库 + 调试配置
)

set JAVA_HOME=%JAVA_HOME%
if "%JAVA_HOME%"=="" (
    echo [错误] 未设置JAVA_HOME环境变量
    pause
    exit /b 1
)

cd /d "%~dp0"

echo.
echo [1/4] 编译项目(跳过测试)...
call mvn clean package -DskipTests -P%PROFILE% -q
if errorlevel 1 (
    echo [错误] 编译失败, 检查pom.xml和代码
    pause
    exit /b 1
)

echo [2/4] 启动 mod-site-frontend (8080)...
start "LC-Site-8080" java -jar mod-site-frontend\target\mod-site-frontend-*.jar --spring.profiles.active=%PROFILE%

timeout /t 3 >nul
echo [3/4] 启动 mod-site-api (8081)...
start "LC-API-8081" java -jar mod-site-api\target\mod-site-api-*.jar --spring.profiles.active=%PROFILE%

timeout /t 3 >nul
REM mod-factory retired -> mod-merchant
echo [4/4] 启动 mod-admin (8089) + mod-merchant (8090)...
start "LC-Admin-8089" java -jar mod-admin\target\mod-admin-*.jar --spring.profiles.active=%PROFILE%
start "LC-Factory-8090" java -jar mod-factory\target\mod-factory-*.jar --spring.profiles.active=%PROFILE%

echo.
echo ============================================
echo   Deployment Complete!
echo   Site:   http://localhost:8080
echo   API:    http://localhost:8081/api/v1
echo   Admin:  http://localhost:8089/admin/login
echo   Factory:http://localhost:8090/factory/login
echo ============================================
echo   管理员账号: admin / admin123
echo ============================================
pause