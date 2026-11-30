@echo off
REM Lumen - Quick Build Script
REM Builds portable JAR and MSI installer

echo 🔨 Lumen Quick Build
echo ====================

REM Check Maven
where mvn >nul 2>nul
if %errorlevel% neq 0 (
    echo Error: Maven not found. Install from https://maven.apache.org/
    pause
    exit /b 1
)

REM Check Java
java -version 2>&1 | findstr /R "version.*2[1-9]" >nul
if %errorlevel% neq 0 (
    echo Warning: Java 21+ recommended for building
)

echo Building with Maven...
mvn clean package -Pwix,jpackage -DskipTests

if %errorlevel% equ 0 (
    echo.
    echo ✅ Build successful!
    echo.
    echo 📦 Artifacts:
    if exist target\lumen-*.jar (
        for %%f in (target\lumen-*.jar) do (
            if not "%%~nf"=="lumen-sources" if not "%%~nf"=="lumen-javadoc" (
                echo   Portable JAR: target\%%~nxf
            )
        )
    )
    if exist target\wix\lumen-*.msi (
        for %%f in (target\wix\lumen-*.msi) do (
            echo   MSI Installer: target\wix\%%~nxf
        )
    )
    if exist target\dist\Lumen (
        echo   App Image: target\dist\Lumen\
    )
    echo.
) else (
    echo.
    echo ❌ Build failed
    echo.
)

pause