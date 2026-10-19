@echo off
REM ============================================================
REM  C 盘日志清理（根治方案）
REM
REM  背景（2026-10-19 实测）：
REM    .workbuddy\logs 一天涨 100-160MB，单个 sandbox 日志能有 100MB+，
REM    因为沙箱日志不轮转，一个进程写一天。
REM    查过app.asar：日志清理只对`prefix-YYYY-MM-DD.log` 生效，
REM    且 retentionDays 没对外暴露配置项 —— **官方没有开关可用**。
REM    所以自己动手清。
REM
REM  删除策略（保守）：
REM    · 保留最近 3 天
REM    · 只删 expired-* 归档 和 3 天前的日期目录
REM    · **绝不删当天的**（正在被写）
REM    · 每次删完打印实际释放了多少
REM
REM  用法：
REM    手动：右键"以管理员身份运行"
REM    自动：由 install_autoclean_task.bat 注册成每天凌晨 3:07 的计划任务
REM ============================================================

setlocal enabledelayedexpansion

rem ---------- 可调参数 ----------
set "LOGROOT=%USERPROFILE%\.workbuddy\logs"
set "KEEPDAYS=3"
rem 沙箱单文件超过这个大小（MB）就顺手清掉，防止又长回来
set "BIGFILE_MB=80"

echo ============================================================
echo  C 盘日志清理
echo  目录: %LOGROOT%
echo  保留: 最近 %KEEPDAYS% 天
echo ============================================================
echo.

if not exist "%LOGROOT%" (
    echo [i] 日志目录不存在，跳过: %LOGROOT%
    echo     （如果 WorkBuddy 已迁移到 D 盘，请把 LOGROOT 改成 D 盘路径）
    pause
    exit /b 0
)

rem ---------- 清理前统计 ----------
for /f "tokens=3" %%a in ('dir /-c "%LOGROOT%" 2^>nul ^| findstr /c:"File(s)"') do set "BEFORE_KB=%%a"
echo [清理前] 约 %BEFORE_KB% KB
echo.

set "DELETED=0"

rem ---------- 1) 删 expired 归档目录（这些是已过期的，最老）----------
echo [1/3] 清理过期归档（*.expired-*）...
for /d %%d in ("%LOGROOT%\*.expired-*") do (
    if exist "%%d" (
        rd /s /q "%%d" 2>nul
        if not exist "%%d" (
            set /a DELETED+=1
        )
    )
)
echo       已删除 !DELETED! 个归档目录
echo.

rem ---------- 2) 删 N 天前的日期目录 ----------
echo [2/3] 清理 %KEEPDAYS% 天前的日期目录...
for /d %%d in ("%LOGROOT%\2026-*") do (
    set "DNAME=%%~nxd"
    rem 取日期部分（跳过 .expired-xxx 后缀）
    for /f "tokens=1 delims=." %%b in ("!DNAME!") do set "DPURE=%%b"
    rem 转成可比较的数字 YYYYMMDD
    set "DNUM=!DPURE!:-=!"
    rem 算出今天往前 N 天的日期数字
    for /f "skip=!KEEPDAYS!" %%c in ('powershell -NoProfile -Command "(Get-Date).AddDays(-%KEEPDAYS%).ToString('yyyyMMdd')"') do set "THRESHOLD=%%c"
    if defined DNUM if defined THRESHOLD (
        if !DNUM! LSS !THRESHOLD! (
            rd /s /q "%%d" 2>nul
            if not exist "%%d" echo       已删 !DPURE!
        )
    )
)
echo.

rem ---------- 3) 删过大的单文件（沙箱日志最容易长成100MB+）----------
REM forfiles /d -N 的语义是「最近 N 天内【修改过】的文件」，不是「早于 N 天」。
REM 所以这里的逻辑是：**只在「超过保留期的文件」里，挑出超大单文件删掉**，
REM 保留期内的文件即便超过 BIGFILE_MB 也不动（正在被写）。
echo [3/3] 清理过期的超大日志文件（单个 > %BIGFILE_MB%MB）...
forfiles /p "%LOGROOT%" /s /m *.log /d -%KEEPDAYS% /c "cmd /c if @fsize GEQ %BIGFILE_MB%000000 del /q @path" 2>nul
echo       完成（保留期内的大文件不删，避免干扰正在写入的日志）
echo.

rem ---------- 清理后统计 ----------
for /f "tokens=3" %%a in ('dir /-c "%LOGROOT%" 2^>nul ^| findstr /c:"File(s)"') do set "AFTER_KB=%%a"
echo.
echo ============================================================
echo  完成
echo ============================================================
echo  清理前: %BEFORE_KB% KB
echo  清理后: %AFTER_KB% KB
if defined BEFORE_KB if defined AFTER_KB (
    set /a FREED_KB=BEFORE_KB-AFTER_KB
    echo  释放  : !FREED_KB! KB ^(约 !FREED_KB! KB^)
)
echo.
pause