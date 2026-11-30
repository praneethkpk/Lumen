<#
.SYNOPSIS
    Install Lumen - Universal search for Windows

.DESCRIPTION
    Downloads and installs the latest Lumen release.
    Supports MSI installer (default) or portable JAR.

.PARAMETER Portable
    Install as portable JAR instead of MSI (requires Java 21+)

.PARAMETER Version
    Specific version to install (default: latest)

.PARAMETER NoShortcut
    Skip creating desktop/start menu shortcuts

.EXAMPLE
    .\install.ps1
    # Installs latest MSI to %LOCALAPPDATA%\Programs\Lumen

.EXAMPLE
    .\install.ps1 -Portable
    # Downloads portable JAR to %LOCALAPPDATA%\Lumen\

.EXAMPLE
    .\install.ps1 -Version 0.2.0
    # Installs specific version
#>

param(
    [switch]$Portable,
    [string]$Version = "latest",
    [switch]$NoShortcut
)

$ErrorActionPreference = "Stop"

# GitHub repo - UPDATE THIS TO YOUR REPO
$repo = "yourusername/lumen"
$apiUrl = "https://api.github.com/repos/$repo/releases"

Write-Host "🔍 Lumen Installer" -ForegroundColor Cyan
Write-Host "==================" -ForegroundColor Cyan

# Check for Java if portable
if ($Portable) {
    try {
        $javaVersion = java -version 2>&1 | Select-String "version\s+\"(\d+)"
        if ($javaVersion) {
            $ver = [int]$javaVersion.Matches[0].Groups[1].Value
            if ($ver -lt 21) {
                Write-Warning "Java $ver detected. Lumen requires Java 21+. Install from https://adoptium.net/"
            } else {
                Write-Host "✅ Java $ver detected" -ForegroundColor Green
            }
        }
    } catch {
        Write-Error "Java not found. Install Java 21+ from https://adoptium.net/ or use MSI installer (no Java needed)."
        exit 1
    }
}

# Get release info
Write-Host "Fetching release info..."
$headers = @{ "Accept" = "application/vnd.github.v3+json" }
if ($Version -eq "latest") {
    $release = Invoke-RestMethod -Uri "$apiUrl/latest" -Headers $headers
} else {
    $release = Invoke-RestMethod -Uri "$apiUrl/tags/v$Version" -Headers $headers
}

$ver = $release.tag_name.TrimStart('v')
Write-Host "Found version: $ver" -ForegroundColor Green

# Find asset
$assetName = if ($Portable) { "lumen-$ver.jar" } else { "lumen-$ver.msi" }
$asset = $release.assets | Where-Object { $_.name -eq $assetName }

if (-not $asset) {
    Write-Error "Asset '$assetName' not found in release $ver"
    Write-Host "Available assets:" -ForegroundColor Yellow
    $release.assets | ForEach-Object { Write-Host "  - $($_.name)" }
    exit 1
}

# Download
$installDir = if ($Portable) {
    "$env:LOCALAPPDATA\Lumen"
} else {
    "$env:LOCALAPPDATA\Programs\Lumen"
}

$downloadPath = "$env:TEMP\$assetName"
Write-Host "Downloading $assetName ($(Format-Size $asset.size))...." -ForegroundColor Cyan
Invoke-WebRequest -Uri $asset.browser_download_url -OutFile $downloadPath -ProgressAction SilentlyContinue

if ($Portable) {
    # Portable JAR install
    New-Item -ItemType Directory -Force -Path $installDir | Out-Null
    Move-Item -Force -Path $downloadPath -Destination "$installDir\lumen.jar"
    Write-Host "✅ Installed to $installDir\lumen.jar" -ForegroundColor Green

    if (-not $NoShortcut) {
        $shortcutPath = "$env:USERPROFILE\Desktop\Lumen.lnk"
        $ws = New-Object -ComObject WScript.Shell
        $shortcut = $ws.CreateShortcut($shortcutPath)
        $shortcut.TargetPath = "java.exe"
        $shortcut.Arguments = "-jar `"$installDir\lumen.jar`""
        $shortcut.WorkingDirectory = $installDir
        $shortcut.Description = "Lumen - Universal Search"
        $shortcut.Save()
        Write-Host "🔗 Created desktop shortcut" -ForegroundColor Green
    }

    Write-Host ""
    Write-Host "Run with: java -jar `"$installDir\lumen.jar`"" -ForegroundColor Cyan
} else {
    # MSI install
    Write-Host "Running MSI installer..." -ForegroundColor Cyan
    $msiArgs = "/i `"$downloadPath`" /qn /norestart"
    if ($NoShortcut) { $msiArgs += " NO_SHORTCUTS=1" }
    Start-Process msiexec.exe -ArgumentList $msiArgs -Wait -NoNewWindow
    Write-Host "✅ Installed to $installDir" -ForegroundColor Green
}

Write-Host ""
Write-Host "🎉 Lumen $ver installed!" -ForegroundColor Green
Write-Host "Press ALT+SPACE to open" -ForegroundColor Cyan
Write-Host ""
Write-Host "Config: $env:LOCALAPPDATA\Lumen\config.json" -ForegroundColor Gray
Write-Host "Logs:   $env:LOCALAPPDATA\Lumen\lumen.log" -ForegroundColor Gray

function Format-Size {
    param($bytes)
    if ($bytes -lt 1KB) { return "$bytes B" }
    if ($bytes -lt 1MB) { return "{0:N1} KB" -f ($bytes/1KB) }
    if ($bytes -lt 1GB) { return "{0:N1} MB" -f ($bytes/1MB) }
    return "{0:N1} GB" -f ($bytes/1GB)
}