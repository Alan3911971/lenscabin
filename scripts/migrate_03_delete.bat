@echo off
REM ============================================================
REM  WorkBuddy 迁移 第3步：彻底删除 C 盘旧目录
REM  ★ 请先观察 1-2 天，确认 WorkBuddy 一切正常后再运行
REM  ★ 运行后 C 盘旧数据不可恢复
REM ============================================================

setlocal

set "OLD=C:\Users\Administrator\.workbuddy.old"

echo ============================================================
echo  WorkBuddy 迁移 第3步：删除 C 盘旧数据
echo ============================================================
echo.

if not exist "%OLD%" (
    echo [X] 找不到 %OLD%
    echo     可能已经删过了，或第2步没执行。
    pause
    exit /b 1
)

REM ---------- 占用检查 ----------
REM 用 tasklist 而非嵌套 powershell（后者不在 PATH 时会静默失效）
echo [检查] 是否有进程在占用...
tasklist /FI "IMAGENAME eq WorkBuddy.exe" 2>nul | find /I "WorkBuddy.exe" >nul
if not errorlevel 1 (
    echo [X] WorkBuddy 仍在运行，请先完全退出。
    pause
    exit /b 1
)
echo [OK] WorkBuddy 已退出
echo.

REM ---------- 显示将要删除的内容 ----------
powershell -NoProfile -Command ^
  "$m=Get-ChildItem '%OLD%' -Recurse -File -Force -EA SilentlyContinue | Measure-Object Length -Sum;" ^
  "Write-Host ('将删除: {0:N0} 个文件, {1:N0} MB' -f $m.Count, ($m.Sum/1MB))"
echo.

echo ============================================================
echo  警告：这一步会**永久删除** C 盘旧数据
echo ============================================================
echo.
echo 确认前请自问：
echo   · 已经重开过 WorkBuddy 了吗？
echo   · 登录状态、历史会话、插件都正常吗？
echo   · 已经观察 1-2 天了吗？
echo.
set /p ANS=确认无误请输入大写 YES 回车（其它任何输入都取消）:
if /i not "%ANS%"=="YES" (
    echo.
    echo 已取消，未删除任何内容。
    pause
    exit /b 0
)

echo.
echo [删除中] 这一步可能要几分钟...
rd /s /q "%OLD%"
if exist "%OLD%" (
    echo.
    echo [X] 删除未完全成功，有文件被占用。
    echo     关掉可能占用它的程序（IDE、资源管理器窗口）后重跑本脚本。
    echo     或手动删除该目录。
) else (
    echo.
    echo [OK] 已彻底删除
)

echo.
echo 请核对磁盘空间：运行 df -h /c 或看"此电脑"属性
echo.
pause