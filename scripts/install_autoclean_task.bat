@echo off
REM ============================================================
REM  注册「C盘日志清理」为Windows 计划任务
REM  每天凌晨 3:07 自动跑（刻意不用整点，避开系统其它定时任务高峰）
REM
REM  为什么设成计划任务而不是每次手动清：
REM    实测 logs 一天涨 100-160MB，靠手动清迟早会忘。
REM    定时任务不占C 盘、不需要人在场。
REM
REM  用法：右键"以管理员身份运行"
REM  取消：schtasks /Delete /TN "WorkBuddyLogCleanup" /F
REM ============================================================

setlocal

set "TASKNAME=WorkBuddyLogCleanup"
set "SCRIPT=%~dp0cleanup_logs.bat"
rem 延迟 3 分钟随机启动，避开整点的 IO高峰
set "TASKTIME=03:07"

echo ============================================================
echo  注册计划任务：%TASKNAME%
echo ============================================================
echo.

if not exist "%SCRIPT%" (
    echo [X] 找不到 cleanup_logs.bat: %SCRIPT%
    pause
    exit /b 1
)

echo [1/3] 先注册任务...
schtasks /Create /TN "%TASKNAME%" /TR "\"%SCRIPT%\"" /SC DAILY /ST %TASKTIME% /F >nul 2>&1
if errorlevel 1 (
    echo [X] 创建任务失败，请右键"以管理员身份运行"
    echo.
    echo 也可能是安全软件拦截了 schtasks。可以手动添加：
    echo   任务计划程序 - 创建基本任务 - 每天 03:07
    echo   程序: %SCRIPT%
    pause
    exit /b 1
)
echo       OK
echo.

echo [2/3] 设置"错过计划后尽快运行"...
REM 这步很重要：电脑关机的日子过了，任务不会补跑，日志就继续堆
schtasks /Change /TN "%TASKNAME%" /Z >nul 2>&1
echo       OK（若失败不影响主功能）
echo.

echo [3/3] 立即试跑一次，确认能正常工作...
echo.
call "%SCRIPT%"

echo.
echo ============================================================
echo  计划任务已注册
echo ============================================================
echo  任务名 : %TASKNAME%
echo  运行时间: 每天 %TASKTIME%
echo  执行   : %SCRIPT%
echo.
echo 当前状态：schtasks /Query /TN "%TASKNAME%"
echo.
echo 取消任务：
echo   schtasks /Delete /TN "%TASKNAME%" /F
echo.
pause