@echo off
REM Lumen - Quick Installer for Windows
REM Downloads and installs the latest Lumen MSI

set REPO=yourusername/lumen
set API_URL=https://api.github.com/repos/%REPO%/releases/latest

echo 🔍 Lumen Quick Installer
echo ========================

REM Check if curl is available
where curl >nul 2>nul
if %errorlevel% neq 0 (
    echo Error: curl.exe not found. Windows 10+ includes curl by default.
    echo Try: powershell -ExecutionPolicy Bypass -File install.ps1
    pause
    exit /b 1
)

echo Fetching latest release info...
for /f "tokens=*" %%i in ('curl -s -H "Accept: application/vnd.github.v3+json" %API_URL% ^| findstr /R "browser_download_url.*\.msi\"$"') do (
    set ASSET_URL=%%i
)

REM Extract URL from JSON
for /f "tokens=2 delims=:" %%a in ("%ASSET_URL%") do set ASSET_URL=%%a
set ASSET_URL=%ASSET_URL:"=%
set ASSET_URL=%ASSET_URL: =%

if "%ASSET_URL%"=="" (
    echo Error: Could not find MSI asset in latest release.
    echo Check: %API_URL%
    pause
    exit /b 1
)

echo Downloading Lumen MSI...
set INSTALLER=%TEMP%\lumen-latest.msi
curl -L -o "%INSTALLER%" "%ASSET_URL%"

if not exist "%INSTALLER%" (
    echo Error: Download failed.
    pause
    exit /b 1
)

echo Installing Lumen (per-user, no admin required)...
msiexec /i "%INSTALLER%" /qn /norestart

if %errorlevel% equ 0 (
    echo.
    echo ✅ Lumen installed successfully!
    echo Press ALT+SPACE to open
    echo.
    echo Config: %LOCALAPPDATA%\Lumen\config.json
    echo Logs:   %LOCALAPPDATA%\Lumen\lumen.log
) else (
    echo.
    echo ❌ Installation failed (code %errorlevel%)
    echo Try running as administrator or use: powershell -ExecutionPolicy Bypass -File install.ps1
)

pause