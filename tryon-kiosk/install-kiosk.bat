@echo off
chcp 65001 >nul
title LensCabin AI Kiosk Installer
cd /d "%~dp0"

echo ════════════════════════════════════════════
echo   LensCabin AI Glasses Try-On Kiosk
echo   Windows Touchscreen Installer
echo ════════════════════════════════════════════
echo.

:: ─── Check Chrome ───
echo [1/5] Checking Chrome...
where chrome.exe >nul 2>&1
if errorlevel 1 (
    if exist "C:\Program Files\Google\Chrome\Application\chrome.exe" (
        set CHROME=C:\Program Files\Google\Chrome\Application\chrome.exe
    ) else if exist "C:\Program Files (x86)\Google\Chrome\Application\chrome.exe" (
        set CHROME=C:\Program Files (x86)\Google\Chrome\Application\chrome.exe
    ) else (
        echo   [WARN] Chrome not found at default locations
        echo   Please enter Chrome path:
        set /p CHROME="Path: "
    )
) else (
    for /f "delims=" %%a in ('where chrome.exe') do set CHROME=%%a
)
echo   [OK] Chrome: %CHROME%

:: ─── Check backend URL ───
echo.
echo [2/5] Backend API configuration...
set DEFAULT_URL=http://192.168.31.228:8081
echo   Default NAS API: %DEFAULT_URL%
set /p API_URL="Enter API URL (or press Enter for default): "
if "%API_URL%"=="" set API_URL=%DEFAULT_URL%
echo   [OK] API endpoint: %API_URL%

:: ─── Device registration ───
echo.
echo [3/5] Device configuration...
set /p DEVICE_SN="Enter Device SN (e.g. TC-KIOSK001): "
if "%DEVICE_SN%"=="" (
    echo   [ERR] Device SN required
    pause
    exit /b 1
)
set /p DEVICE_KEY="Enter Device Key: "

:: ─── Create startup shortcut ───
echo.
echo [4/5] Installing auto-start...
set STARTUP_DIR=%APPDATA%\Microsoft\Windows\Start Menu\Programs\Startup
set SHORTCUT_NAME=LensCabin-Kiosk.url

echo [InternetShortcut] > "%STARTUP_DIR%\%SHORTCUT_NAME%"
echo URL="%CHROME%" --kiosk --disable-features=Translate --no-first-run --disable-sync --no-default-browser-check --disable-infobars --disable-session-crashed-bubble --noerrdialogs --disable-prompt-on-repost --disable-features=ChromeWhatsNewUI --disable-features=MediaRouter --flag-switches-begin --disable-features=TranslateUI --flag-switches-end %API_URL%/tryon/kiosk?sn=%DEVICE_SN% >> "%STARTUP_DIR%\%SHORTCUT_NAME%"
echo IconIndex=0 >> "%STARTUP_DIR%\%SHORTCUT_NAME%"

:: ─── Create start/stop scripts ───
echo.
echo [5/5] Creating launcher scripts...

:: Start script
echo @echo off > start-kiosk.bat
echo chcp 65001 ^>nul >> start-kiosk.bat
echo start "" "%CHROME%" --kiosk --disable-features=Translate --no-first-run --disable-sync --no-default-browser-check --disable-infobars --disable-session-crashed-bubble --noerrdialogs --disable-prompt-on-repost --disable-features=ChromeWhatsNewUI,MediaRouter,TranslateUI %API_URL%/tryon/kiosk?sn=%DEVICE_SN% >> start-kiosk.bat
echo exit >> start-kiosk.bat

:: Stop script
echo @echo off > stop-kiosk.bat
echo chcp 65001 ^>nul >> stop-kiosk.bat
echo echo Stopping Chrome kiosk... >> stop-kiosk.bat
echo taskkill /f /im chrome.exe ^>nul 2^>^&1 >> stop-kiosk.bat
echo echo [OK] Kiosk stopped >> stop-kiosk.bat
echo pause >> stop-kiosk.bat

echo.
echo ════════════════════════════════════════════
echo   Installation Complete!
echo ════════════════════════════════════════════
echo.
echo   Device: %DEVICE_SN%
echo   API:    %API_URL%
echo   Kiosk:  %API_URL%/tryon/kiosk?sn=%DEVICE_SN%
echo.
echo   Auto-start installed to:
echo     %STARTUP_DIR%\%SHORTCUT_NAME%
echo.
echo   Manual launch: start-kiosk.bat
echo   Stop kiosk:    stop-kiosk.bat
echo.
echo   [NOTE] Restart computer to test auto-start
echo   [NOTE] Make sure Chrome is set as default browser
echo.
pause
