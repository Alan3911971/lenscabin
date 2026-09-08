@echo off
REM LensCabin Maven Wrapper - 沙箱环境专用
REM 自动使用离线模式，避免网络访问失败
REM 如需联网下载依赖，运行: mvnw.cmd --online <命令>
setlocal enabledelayedexpansion

set "MVN_CMD=mvn"

:parse_args
set "FIRST=%~1"
if "%FIRST%"=="--online" (
    shift
    goto :run_maven
)
if "%FIRST%"=="" goto :run_maven_offline

:run_maven_offline
echo [LensCabin] 离线模式 (使用本地.m2缓存)
echo [LensCabin] 如需联网: mvnw --online <命令>
%MVN_CMD% --offline %*
goto :eof

:run_maven
%MVN_CMD% %*
goto :eof
