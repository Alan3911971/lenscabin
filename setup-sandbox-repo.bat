@echo off
REM ═══════════════════════════════════════════════════════════════
REM setup-sandbox-repo.bat — 沙箱兼容 Maven 仓库设置
REM 用法: 双击运行（管理员），或在 Maven 卡 JAR 时执行
REM ═══════════════════════════════════════════════════════════════
setlocal enabledelayedexpansion

set PROJECT_DIR=%~dp0
set LIB_REPO=%PROJECT_DIR%\lib-repo
set M2_DIR=%USERPROFILE%\.m2\repository

echo [1/3] 检查 lib-repo 目录...
if not exist "%LIB_REPO%" mkdir "%LIB_REPO%"
if not exist "%LIB_REPO%\org\yaml\snakeyaml\2.2" mkdir "%LIB_REPO%\org\yaml\snakeyaml\2.2"
if not exist "%LIB_REPO%\org\yaml\snakeyaml\2.2\snakeyaml-2.2.jar" (
    if exist "%M2_DIR%\org\yaml\snakeyaml\2.2\snakeyaml-2.2.jar" (
        copy "%M2_DIR%\org\yaml\snakeyaml\2.2\snakeyaml-2.2.jar" "%LIB_REPO%\org\yaml\snakeyaml\2.2\snakeyaml-2.2.jar" >nul
        echo   ✓ snakeyaml-2.2.jar 已缓存
    ) else (
        echo   ✗ 找不到 snakeyaml-2.2.jar，请先 mvn compile 下载依赖
    )
) else (
    echo   ✓ snakeyaml-2.2.jar 已存在
)

echo [2/3] 统计已缓存 JAR 数量...
set COUNT=0
for /r "%LIB_REPO%" %%f in (*.jar) do set /a COUNT+=1
echo   共 %COUNT% 个 JAR 文件

echo [3/3] 沙箱环境 Maven 使用方式：
echo.
echo   mvn test -Pdev,sandbox ^(使用项目本地仓库^)
echo   mvn test -Pdev,sandbox -o ^(完全离线，推荐^)
echo.
echo ═══════════════════════════════════════════════════════════════
echo 如需缓存更多 JAR，可运行:
echo   mvn dependency:copy-dependencies -DoutputDirectory=%%CD%%\lib-repo
echo ═══════════════════════════════════════════════════════════════
pause
