@echo off
REM Lumen installer - downloads install.ps1 from GitHub and runs it.
REM Installs to %LOCALAPPDATA%\Programs\Lumen (no admin, no Java needed).
setlocal
set "SCRIPT_URL=https://raw.githubusercontent.com/praneethkpk/Lumen/claude/compassionate-bardeen-9ccd74/install.ps1"
set "SCRIPT=%TEMP%\lumen-install.ps1"

echo Downloading Lumen installer...
powershell -NoProfile -ExecutionPolicy Bypass -Command "Invoke-WebRequest -Uri '%SCRIPT_URL%' -OutFile '%SCRIPT%' -UseBasicParsing"
if %errorlevel% neq 0 (
    echo.
    echo Download failed. Check your connection, or install manually from:
    echo   https://github.com/praneethkpk/Lumen/releases
    pause
    exit /b 1
)

powershell -NoProfile -ExecutionPolicy Bypass -File "%SCRIPT%"
pause
