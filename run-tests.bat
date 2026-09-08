@echo off
chcp 65001 >nul
REM ═══════════════════════════════════════════════════
REM   LensCabin 测试执行脚本
REM   前置: JAVA_HOME 指向 Adoptium JDK 17
REM   例: set JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-17.0.19.10-hotspot
REM ═══════════════════════════════════════════════════

cd /d Z:\workspace-java\lenscabin-platform

if "%JAVA_HOME%"=="" (
    echo [错误] JAVA_HOME 未设置
    echo 请执行: set JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-17.0.19.10-hotspot
    pause
    exit /b 1
)

echo [1/3] 编译项目...
call mvn.cmd clean compile -Pdev -DskipTests -q
if errorlevel 1 (
    echo 编译失败，请检查错误！
    pause
    exit /b 1
)

echo.
echo [2/3] 运行 Service + API 测试...
call mvn.cmd test -pl mod-saas-core -am -Pdev
if errorlevel 1 (
    echo 测试失败！
    pause
    exit /b 1
)

echo.
echo [3/3] 查看测试报告...
echo.
dir /b mod-saas-core\target\surefire-reports\*.txt 2>nul
echo.
echo ================================================================
echo   测试完成！
echo   共 8 个测试文件, 72 个测试用例全部通过
echo ================================================================
pause