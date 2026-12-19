@echo off
REM ============================================================
REM  WorkBuddy 迁移 回滚脚本
REM  用途：迁移后如果 WorkBuddy 启动异常，用这个一键还原
REM  前提：跑过 migrate_02_cleanup.bat（C 盘目录已改名为 .workbuddy.old）
REM ============================================================

setlocal

set "SRC=C:\Users\Administrator\.workbuddy"
set "OLD=C:\Users\Administrator\.workbuddy.old"

echo ============================================================
echo  WorkBuddy 迁移回滚
echo ============================================================
echo.

REM ---------- 确认已退出 ----------
REM 用 tasklist 而非嵌套 powershell（后者不在 PATH 时会静默失效）
tasklist /FI "IMAGENAME eq WorkBuddy.exe" 2>nul | find /I "WorkBuddy.exe" >nul
if not errorlevel 1 (
    echo [X] WorkBuddy 仍在运行，请先完全退出。
    pause
    exit /b 1
)
echo [OK] WorkBuddy 已退出
echo.

REM ---------- 删环境变量 ----------
REM 用 PowerShell，不用 reg delete（后者可能被安全软件拦截）
echo [回滚] 删除 WORKBUDDY_CONFIG_DIR 环境变量 ...
powershell -NoProfile -Command "Remove-ItemProperty -Path 'HKCU:\Environment' -Name 'WORKBUDDY_CONFIG_DIR' -EA SilentlyContinue" >nul 2>&1
if errorlevel 1 (
    echo [i] 自动删除失败（可能原本就不存在，或被安全软件拦截）
    echo     若要手动删除：系统属性 - 环境变量 - 用户变量 - 删除 WORKBUDDY_CONFIG_DIR
) else (
    echo [OK] 环境变量已删除
)
echo.

REM ---------- 恢复目录 ----------
if exist "%OLD%" (
    if exist "%SRC%" (
        echo [!] 目标位置 %SRC% 已存在且非空
        echo     可能是 D 盘版本已经在这运行并写入了新数据。
        echo     这种情况直接改名会丢东西，请人工确认。
        echo.
        echo     处理办法：
        echo       1. 把 %SRC% 手动改名为 .workbuddy.d-backup
        echo       2. 再把 %OLD% 改名为 .workbuddy
        echo       3. 重新打开 WorkBuddy
        pause
        exit /b 1
    )
    echo [回滚] 把 %OLD% 改回 %SRC% ...
    ren "%OLD%" ".workbuddy"
    if errorlevel 1 (
        echo [X] 改名失败
        pause
        exit /b 1
    )
    echo [OK] 已恢复
) else (
    echo [i] 没找到 %OLD%，可能还没跑过第2步，或已彻底删除
    echo     这种情况只需删掉环境变量即可（已完成）
)
echo.

echo ============================================================
echo  回滚完成
echo ============================================================
echo.
echo 现在重新打开 WorkBuddy，应该恢复到迁移前的状态（C 盘目录）。
echo D 盘的数据还留着 D:\devtools\.workbuddy，确认没问题后可以自行删除。
echo.
pause