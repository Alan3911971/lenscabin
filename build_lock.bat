@echo off
REM LensCabin 项目编译锁机制（Windows版本）
REM 用于避免多个AI助手同时编译打包同一个项目，导致冲突

setlocal enabledelayedexpansion

set "LOCK_FILE=%TEMP%\lenscabin_build.lock"
set "LOCK_TIMEOUT=300"

if "%1"=="acquire" goto acquire
if "%1"=="release" goto release
if "%1"=="check" goto check

echo 用法：%0 {acquire^|release^|check} [所有者名称]
echo   acquire ^<所有者^>  - 获取锁
echo   release ^<所有者^>  - 释放锁
echo   check             - 检查锁状态
exit /b 1

:acquire
set "OWNER=%2"
if "%OWNER%"=="" set "OWNER=unknown"

:acquire_loop
if not exist "%LOCK_FILE%" (
    echo %OWNER%> "%LOCK_FILE%"
    echo %date% %time%>> "%LOCK_FILE%"
    echo ✅ 获取锁成功，所有者：%OWNER%
    exit /b 0
)

set /p LOCK_OWNER=< "%LOCK_FILE%"
for /f "skip=1 delims=" %%a in ('type "%LOCK_FILE%"') do set "LOCK_TIME=%%a"

for /f "tokens=2 delims==" %%a in ('wmic os get localdatetime /value') do set "CURRENT_TIME=%%a"
set "CURRENT_YEAR=!CURRENT_TIME:~0,4!"
set "CURRENT_MONTH=!CURRENT_TIME:~4,2!"
set "CURRENT_DAY=!CURRENT_TIME:~6,2!"
set "CURRENT_HOUR=!CURRENT_TIME:~8,2!"
set "CURRENT_MINUTE=!CURRENT_TIME:~10,2!"
set "CURRENT_SECOND=!CURRENT_TIME:~12,2!"

echo ⏳ 等待锁释放，当前所有者：%LOCK_OWNER%
timeout /t 5 /nobreak >nul
goto acquire_loop

:release
set "OWNER=%2"
if "%OWNER%"=="" set "OWNER=unknown"

if exist "%LOCK_FILE%" (
    set /p LOCK_OWNER=< "%LOCK_FILE%"
    if "!LOCK_OWNER!"=="%OWNER%" (
        del /f "%LOCK_FILE%"
        echo ✅ 释放锁成功，所有者：%OWNER%
        exit /b 0
    ) else (
        echo ⚠️  锁所有者不匹配，当前所有者：!LOCK_OWNER!，请求释放者：%OWNER%
        exit /b 1
    )
) else (
    echo ⚠️  锁文件不存在，无需释放
    exit /b 0
)

:check
if exist "%LOCK_FILE%" (
    set /p LOCK_OWNER=< "%LOCK_FILE%"
    echo 🔒 锁状态：已锁定
    echo    所有者：%LOCK_OWNER%
    exit /b 0
) else (
    echo 🔓 锁状态：未锁定
    exit /b 0
)
