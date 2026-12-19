@echo off
REM ============================================================
REM  WorkBuddy 迁移 第2步：清理 C 盘原件
REM  ★ 必须先跑 migrate_01_copy.bat、重开 WorkBuddy、确认一切正常后再跑这个
REM
REM  安全策略：
REM   · 先把 C 盘目录改名（.workbuddy.old）而不是直接删
REM   · 观察一两天没问题，再用脚本第3步真删
REM  改名+观察 比 直接删 安全：出问题还能改回来
REM ============================================================

setlocal enabledelayedexpansion

set "SRC=C:\Users\Administrator\.workbuddy"
set "OLD=C:\Users\Administrator\.workbuddy.old"

echo ============================================================
echo  WorkBuddy 迁移 第2步：C 盘原件改名留存
echo ============================================================
echo.
echo 这一步**不删除任何数据**，只是把目录改名。
echo 改名后 WorkBuddy 会从 D:\devtools\.workbuddy 读取。
echo 观察一两天没问题，再跑 migrate_03_delete.bat 真正删除。
echo.

REM ---------- 确认已退出 ----------
REM 用 tasklist 而非嵌套 powershell（后者不在 PATH 时会静默失效）
echo [检查] WorkBuddy 是否还在运行...
tasklist /FI "IMAGENAME eq WorkBuddy.exe" 2>nul | find /I "WorkBuddy.exe" >nul
if not errorlevel 1 (
    echo [X] WorkBuddy 仍在运行，请先完全退出。
    pause
    exit /b 1
)
echo [OK] WorkBuddy 已退出
echo.

REM ---------- 环境变量检查 ----------
REM 用 PowerShell 的GetEnvironmentVariable 读，不用 reg query。
REM 两个原因：
REM  1) reg query 的输出要靠 tokens 切分，格式一变就取错值（很容易静默取到 REG_SZ）
REM  2) 某些安全软件/沙箱会拦 reg.exe
echo [检查] WORKBUDDY_CONFIG_DIR ...
set "ENVVAL="
for /f "usebackq delims=" %%a in (`powershell -NoProfile -Command "[Environment]::GetEnvironmentVariable('WORKBUDDY_CONFIG_DIR','User')"`) do set "ENVVAL=%%a"

if "%ENVVAL%"=="" (
    echo [X] 没读到 WORKBUDDY_CONFIG_DIR 环境变量。
    echo     可能原因：① 第1步没成功跑完 ② 环境变量没生效需重启系统
    echo     请先运行 migrate_01_copy.bat
    pause
    exit /b 1
)
echo [OK] 环境变量 = %ENVVAL%
echo.

REM ---------- 目标目录非空检查 ----------
if not exist "%ENVVAL%\workbuddy.db" (
    echo [X] D 盘目标里没有 workbuddy.db，说明复制没成功。
    echo     请重新运行 migrate_01_copy.bat
    pause
    exit /b 1
)
echo [OK] D 盘目标含 workbuddy.db
echo.

REM ---------- 确认已改名过 ----------
if exist "%OLD%" (
    echo [!] 发现 %OLD% 已存在
    echo     为防误删，这里不做任何操作。
    echo     如果确认它就是旧数据，可以手动删掉后重跑本脚本。
    pause
    exit /b 1
)

REM ---------- 改名 ----------
echo [执行] 把 %SRC% 改名为 %OLD% ...
ren "%SRC%" ".workbuddy.old"
if errorlevel 1 (
    echo [X] 改名失败
    echo     可能原因：文件被占用、权限不足、或目录名冲突
    pause
    exit /b 1
)
echo [OK] 已改名为 %OLD%
echo.
echo ============================================================
echo  完成
echo ============================================================
echo.
echo 现在请重新打开 WorkBuddy，确认：
echo   · 能正常登录
echo   · 历史会话能看到
echo   · 插件、Skills 都在
echo   · 这个对话还在
echo.
echo 都正常的话，C 盘已经腾出约 2GB。
echo 旧数据在 C:\Users\Administrator\.workbuddy.old，观察一两天后
echo 运行 migrate_03_delete.bat 彻底删除（能多腾 2GB）。
echo.
echo 万一启动异常，把下面的命令粘到 cmd 里即可回滚：
echo   ren C:\Users\Administrator\.workbuddy.old .workbuddy
echo   reg delete "HKCU\Environment" /v WORKBUDDY_CONFIG_DIR /f
echo.
pause