@echo off
chcp 65001 >nul
title LensCabin Platform 一键启动
echo ============================================
echo   LensCabin 眼镜平台 启动中...
echo ============================================

if "%JAVA_HOME%"=="" (
    echo [错误] 未设置JAVA_HOME环境变量
    echo 请安装JDK 17+ 并设置 JAVA_HOME
    pause
    exit /b 1
)

cd /d "%~dp0"

:: 1. 编译
echo [1/5] 编译项目...
call mvn clean package -DskipTests -q
if errorlevel 1 (
    echo [错误] 编译失败, 检查代码错误
    pause
    exit /b 1
)

:: 2. 启动各模块（间隔2秒避免端口冲突）
echo [2/5] 启动 mod-site-frontend (8080)...
start "LC-Site-8080" cmd /c "cd mod-site-frontend && mvn spring-boot:run -q"
timeout /t 2 >nul

echo [3/5] 启动 mod-site-api (8081)...
start "LC-API-8081" cmd /c "cd mod-site-api && mvn spring-boot:run -q"
timeout /t 2 >nul

echo [4/5] 启动 mod-admin (8089)...
start "LC-Admin-8089" cmd /c "cd mod-admin && mvn spring-boot:run -q"
timeout /t 2 >nul

echo [5/5] 启动 mod-factory (8090)...
start "LC-Factory-8090" cmd /c "cd mod-factory && mvn spring-boot:run -q"

echo ============================================
echo   启动完成！
echo   消费者端: http://localhost:8080
echo   API端:    http://localhost:8081/api/v1
echo   门店后台: http://localhost:8089/admin/login
echo   工厂后台: http://localhost:8090/factory/login
echo ============================================
echo   停止全部: 运行 stop-all.bat
echo ============================================
echo   按任意键打开浏览器...
pause >nul
start http://localhost:8080
start http://localhost:8089/admin/login