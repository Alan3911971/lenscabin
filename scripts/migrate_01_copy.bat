@echo off
REM ============================================================
REM  WorkBuddy 运行目录迁移脚本（C:\Users\...\ .workbuddy -> D:\devtools\.workbuddy）
REM  生成时间: 2026-10-19
REM
REM  ★ 用法（顺序很重要，别跳步）：
REM     1. 完全退出 WorkBuddy（托盘图标也退出，确认任务管理器里没有进程）
REM     2. 右键"以管理员身份运行"本脚本  → 会先备份再复制
REM     3. 脚本设好环境变量 WORKBUDDY_CONFIG_DIR
REM     4. 重新打开 WorkBuddy，确认能正常用
REM     5. 确认无误后，跑 migrate_02_cleanup.bat 删 C 盘原件
REM
REM  ★ 为什么分两步：
REM    先复制不删除。workbuddy.db 是 SQLite 且带 WAL（-wal/-shm），
REM    程序没完全退出就搬会丢数据甚至损坏数据库。
REM    复制阶段出问题也不影响你原来能用的程序。
REM
REM  ★ 环境变量作用：app.asar 里的 resolveConfigDir() 逻辑是
REM       WORKBUDDY_CONFIG_DIR  >  WORKBUDDY_DATA_FOLDER_NAME  >  ~/.workbuddy
REM    设了第一个就会覆盖默认的 C 盘路径。
REM ============================================================

setlocal enabledelayedexpansion

set "SRC=C:\Users\Administrator\.workbuddy"
set "DST=D:\devtools\.workbuddy"
set "ENVNAME=WORKBUDDY_CONFIG_DIR"

echo ============================================================
echo  WorkBuddy 运行目录迁移  第1步：备份 + 复制
echo  源:  %SRC%
echo  目标: %DST%
echo ============================================================
echo.

REM---------- 安全检查：必须先退出 WorkBuddy ----------
REM 用 tasklist 而不是嵌套调 powershell —— 后者在某些环境里不在 PATH，会静默失效，
REM 那样脚本会在程序还开着的时候就去搬数据库。
echo [检查] WorkBuddy 是否还在运行...
tasklist /FI "IMAGENAME eq WorkBuddy.exe" 2>nul | find /I "WorkBuddy.exe" >nul
if not errorlevel 1 (
    echo.
    echo [X] 检测到 WorkBuddy 仍在运行。
    echo     请完全退出后重试（托盘图标也要退出，或任务管理器结束所有 WorkBuddy.exe）。
    echo     原因：workbuddy.db 正在写入，程序未退出就复制会得到不一致的数据库。
    echo.
    pause
    exit /b 1
)
echo [OK] WorkBuddy 已退出
echo.

REM ---------- 建目标目录 ----------
if not exist "%DST%" (
    mkdir "%DST%" 2>nul
    if not exist "%DST%" (
        echo [X] 无法创建目标目录: %DST%
        pause
        exit /b 1
    )
)
echo [OK] 目标目录就绪: %DST%
echo.

REM ---------- 复制（robocopy 比 xcopy 更适合，保留属性/重试）----------
echo [复制] 正在复制，这一步可能要几分钟...
echo        源目录约 2GB，其中 plugins/binaries 文件很多，请耐心等待。
echo.
robocopy "%SRC%" "%DST%" /E /COPY:DAT /DCOPY:DAT /R:2 /W:2 /XJ /NFL /NDL /NP
REM robocopy: 0-7 都算成功，>=8 才是真失败
set RC=%ERRORLEVEL%
if %RC% GEQ 8 (
    echo.
    echo [X] robocopy 失败，返回码 %RC%
    echo     C 盘原件未动，WorkBuddy 仍可正常使用。
    pause
    exit /b 1
)
echo.
echo [OK] 复制完成 (robocopy 返回码 %RC%)
echo.

REM ---------- 设环境变量 ----------
REM 用 PowerShell 写注册表，不用 reg add —— 后者可能被安全软件/沙箱拦截。
REM Set-ItemProperty 是可靠写法（[Environment]::SetEnvironmentVariable 在某些环境下会静默失败）。
echo [配置] 设置用户级环境变量 %ENVNAME% ...
powershell -NoProfile -Command "Set-ItemProperty -Path 'HKCU:\Environment' -Name '%ENVNAME%' -Value '%DST%' -ErrorAction Stop" >nul 2>&1
if errorlevel 1 (
    echo [!] 自动设置失败（可能是权限或安全软件拦截）。
    echo     请手动设置，否则 WorkBuddy 还会读 C 盘：
    echo.
    echo     方式一：系统属性 - 环境变量 - 用户变量 - 新建
    echo       变量名: %ENVNAME%
    echo       变量值: %DST%
    echo
    echo     方式二：以管理员身份运行下面这行
    echo       powershell -NoProfile -Command "Set-ItemProperty -Path 'HKCU:\Environment' -Name '%ENVNAME%' -Value '%DST%'"
    echo.
    echo [继续] 其余步骤照常，但**未设置环境变量的话重启后 WorkBuddy 仍会读 C 盘**
) else (
    echo [OK] 已设置: %ENVNAME% = %DST%
)
echo.

REM ---------- 核对 ----------
echo [核对] 比对源与目标的文件数...
REM 写成单行：bat 里用 ^ 续行接powershell 很容易在某处丢引号导致解析失败
powershell -NoProfile -Command "$s=(Get-ChildItem '%SRC%' -Recurse -File -Force -EA SilentlyContinue | Measure-Object Length -Sum); $d=(Get-ChildItem '%DST%' -Recurse -File -Force -EA SilentlyContinue | Measure-Object Length -Sum); Write-Host ('  C 盘源  : {0:N0} 文件, {1:N0} MB' -f $s.Count, ($s.Sum/1MB)); Write-Host ('  D 盘目标: {0:N0} 文件, {1:N0} MB' -f $d.Count, ($d.Sum/1MB)); if ($d.Count -eq 0) { Write-Host '  [X] 目标为空，迁移失败！请检查上方 robocopy 输出' } elseif ($d.Count -lt $s.Count*0.95) { Write-Host '  [!] 目标文件数明显偏少，建议重跑本脚本（robocopy 支持增量续传）' } else { Write-Host '  [OK] 文件数量基本一致' }"
echo.

echo ============================================================
echo  第1步完成
echo ============================================================
echo.
echo 接下来请：
echo   1. 重新打开 WorkBuddy，进去随便点几个页面，确认登录状态、会话历史、插件都正常
echo   2. 特别确认：旧会话还能看到吗？（这是数据库搬对没搬对的关键标志）
echo   3. 确认没问题后，再运行 migrate_02_cleanup.bat 删除 C 盘原件
echo.
echo 如果启动异常：
echo   删掉环境变量即可恢复 —— 运行 migrate_03_rollback.bat
echo.
pause