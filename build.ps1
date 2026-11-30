<#
.SYNOPSIS
    Build Lumen - Universal search for Windows

.DESCRIPTION
    Builds Lumen with Maven, creating:
    - Portable JAR (runnable with Java 21+)
    - MSI installer (Windows, per-user, no admin)
    - App-image distribution (jpackage)

.PARAMETER Target
    Build target: Jar, Msi, AppImage, All (default: All)

.PARAMETER SkipTests
    Skip unit tests (default: true)

.PARAMETER Version
    Override version from pom.xml

.EXAMPLE
    .\build.ps1
    # Builds all artifacts

.EXAMPLE
    .\build.ps1 -Target Msi
    # Builds only MSI installer

.EXAMPLE
    .\build.ps1 -Target Jar -SkipTests $false
    # Builds JAR with tests
#>

param(
    [ValidateSet('Jar','Msi','AppImage','All')]
    [string]$Target = 'All',
    [switch]$SkipTests = $true,
    [string]$Version = ""
)

$ErrorActionPreference = "Stop"

Write-Host "🔨 Lumen Build" -ForegroundColor Cyan
Write-Host "============" -ForegroundColor Cyan

# Check Maven
if (-not (Get-Command mvn -ErrorAction SilentlyContinue)) {
    Write-Error "Maven not found. Install from https://maven.apache.org/"
    exit 1
}

# Check Java
$javaVersion = java -version 2>&1 | Select-String "version\s+\"(\d+)"
if ($javaVersion) {
    $ver = [int]$javaVersion.Matches[0].Groups[1].Value
    Write-Host "Java: $ver" -ForegroundColor Gray
    if ($ver -lt 21) {
        Write-Warning "Java $ver detected. Lumen requires Java 21+ for building."
    }
} else {
    Write-Error "Java not found. Install JDK 21+ from https://adoptium.net/"
    exit 1
}

# Build Maven arguments
$mvnArgs = @("clean", "package")
if ($SkipTests) { $mvnArgs += "-DskipTests" }
if ($Version) { $mvnArgs += "-Drevision=$Version" }

$profiles = @()
if ($Target -in @('Msi', 'All')) { $profiles += 'wix' }
if ($Target -in @('AppImage', 'All')) { $profiles += 'jpackage' }
# Jar is always built

if ($profiles.Count -gt 0) {
    $mvnArgs += "-P" + ($profiles -join ',')
}

Write-Host "Running: mvn $($mvnArgs -join ' ')" -ForegroundColor Gray
$exitCode = (Start-Process mvn -ArgumentList $mvnArgs -Wait -PassThru -NoNewWindow).ExitCode

if ($exitCode -ne 0) {
    Write-Error "Build failed with exit code $exitCode"
    exit $exitCode
}

Write-Host ""
Write-Host "✅ Build successful!" -ForegroundColor Green
Write-Host ""

# Show artifacts
$artifacts = @()

if ($Target -in @('Jar', 'All')) {
    $jar = Get-ChildItem target/lumen-*.jar | Where-Object { $_.Name -notmatch 'sources|javadoc' } | Select-Object -First 1
    if ($jar) {
        $artifacts += @{ Name = "Portable JAR"; Path = $jar.FullName; Size = Format-Size $jar.Length }
    }
}

if ($Target -in @('Msi', 'All')) {
    $msi = Get-ChildItem target/wix/lumen-*.msi | Select-Object -First 1
    if ($msi) {
        $artifacts += @{ Name = "MSI Installer"; Path = $msi.FullName; Size = Format-Size $msi.Length }
    }
}

if ($Target -in @('AppImage', 'All')) {
    $appImage = Get-ChildItem target/dist/Lumen -Directory -ErrorAction SilentlyContinue
    if ($appImage) {
        $size = (Get-ChildItem $appImage.FullName -Recurse | Measure-Object -Property Length -Sum).Sum
        $artifacts += @{ Name = "App Image"; Path = $appImage.FullName; Size = Format-Size $size }
    }
}

if ($artifacts.Count -gt 0) {
    Write-Host "📦 Artifacts:" -ForegroundColor Cyan
    $artifacts | ForEach-Object {
        Write-Host "  $($_.Name): $($_.Path) ($($_.Size))"
    }
}

Write-Host ""
Write-Host "🎉 Build complete!" -ForegroundColor Green

function Format-Size {
    param($bytes)
    if ($bytes -lt 1KB) { return "$bytes B" }
    if ($bytes -lt 1MB) { return "{0:N1} KB" -f ($bytes/1KB) }
    if ($bytes -lt 1GB) { return "{0:N1} MB" -f ($bytes/1MB) }
    return "{0:N1} GB" -f ($bytes/1GB)
}