@echo off
chcp 65001 >nul
echo ================================================================
echo   一键缓存依赖 + 运行测试
echo ================================================================
echo.

cd /d Z:\workspace-java\lenscabin-platform

echo 缓存 Maven 依赖...
call setup-sandbox-repo.bat

echo.
echo 运行全部测试 (离线 + 本地仓库)...
call C:\tools\apache-maven-3.9.5\bin\mvn.cmd test -Pdev,sandbox -o

echo.
echo ================================================================
echo   完成！
echo ================================================================
pause