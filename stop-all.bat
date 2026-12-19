@echo off
chcp 65001 >nul
title LensCabin Platform 停止
echo ============================================
echo   正在停止所有 LensCabin 服务...
echo ============================================

taskkill /f /fi "WINDOWTITLE eq LC-Site-8080" 2>nul && echo [OK] 消费者端 (8080) 已停止 || echo [-] 消费者端 (8080) 未运行
taskkill /f /fi "WINDOWTITLE eq LC-API-8081" 2>nul && echo [OK] API端 (8081) 已停止 || echo [-] API端 (8081) 未运行
taskkill /f /fi "WINDOWTITLE eq LC-Admin-8089" 2>nul && echo [OK] 门店后台 (8089) 已停止 || echo [-] 门店后台 (8089) 未运行
taskkill /f /fi "WINDOWTITLE eq LC-Factory-8090" 2>nul && echo [OK] 工厂后台 (8090) 已停止 || echo [-] 工厂后台 (8090) 未运行

:: 兜底: 杀死未被窗口标题匹配的 java 进程中的 LensCabin
for /f "tokens=2 delims=," %%a in ('wmic process where "name='java.exe' and CommandLine like '%%lenscabin%%'" get ProcessId /format:csv 2^>nul') do (
    taskkill /f /pid %%a 2>nul && echo [OK] 额外 LensCabin 进程 (PID %%a) 已停止
)

echo ============================================
echo   全部服务已停止
echo ============================================
pause
