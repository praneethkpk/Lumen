<#
.SYNOPSIS
    Install Lumen - universal search for Windows.

.DESCRIPTION
    Downloads the latest Lumen release zip from GitHub, installs it to
    %LOCALAPPDATA%\Programs\Lumen (no admin rights, no Java needed - the
    runtime is bundled), creates desktop/start-menu/autostart shortcuts,
    and launches it.

.PARAMETER Version
    Specific version to install, e.g. 0.1.0 (default: latest release).

.PARAMETER ZipPath
    Install from a local zip file instead of downloading.

.PARAMETER NoShortcut
    Skip desktop and start-menu shortcuts.

.PARAMETER NoAutostart
    Skip the Startup-folder autostart shortcut.

.PARAMETER NoLaunch
    Install only; do not start Lumen afterwards.

.EXAMPLE
    powershell -File .\install.ps1

.EXAMPLE
    powershell -File .\install.ps1 -Version 0.1.0
#>

param(
    [string]$Version = "latest",
    [string]$ZipPath = "",
    [string]$Sha256 = "",
    [string]$ImagePath = "",
    [switch]$NoShortcut,
    [switch]$NoAutostart,
    [switch]$NoLaunch
)

$ErrorActionPreference = "Stop"

function Format-Size {
    param($bytes)
    if ($bytes -lt 1KB) { return "$bytes B" }
    if ($bytes -lt 1MB) { return "{0:N1} KB" -f ($bytes / 1KB) }
    if ($bytes -lt 1GB) { return "{0:N1} MB" -f ($bytes / 1MB) }
    return "{0:N1} GB" -f ($bytes / 1GB)
}

function Get-File {
    param([string]$Uri, [string]$OutFile, [long]$ExpectedSize = 0, [int]$Attempts = 3)
    if ($ExpectedSize -gt 0 -and (Test-Path $OutFile) -and ((Get-Item $OutFile).Length -eq $ExpectedSize)) {
        Write-Host "Using cached download: $OutFile"
        return
    }
    # curl.exe ships with Windows 10+ and retries/resumes far better than
    # Invoke-WebRequest, which is the slow, silent fallback.
    $curl = Get-Command curl.exe -ErrorAction SilentlyContinue
    for ($i = 1; $i -le $Attempts; $i++) {
        try {
            if ($curl) {
                & $curl.Source --location --fail --silent --show-error `
                    --retry 3 --retry-delay 2 --connect-timeout 30 `
                    --continue-at - --output $OutFile $Uri
                if ($LASTEXITCODE -ne 0) { throw "curl exited with $LASTEXITCODE" }
            } else {
                $old = $ProgressPreference
                $ProgressPreference = 'SilentlyContinue'
                try {
                    Invoke-WebRequest -Uri $Uri -OutFile $OutFile -UseBasicParsing
                } finally {
                    $ProgressPreference = $old
                }
            }
            if ((Get-Item $OutFile).Length -gt 0) { return }
            throw "downloaded file is empty"
        } catch {
            Remove-Item $OutFile -Force -ErrorAction SilentlyContinue
            if ($i -eq $Attempts) { throw "Download failed after $Attempts attempts: $Uri`n$($_.Exception.Message)" }
            Write-Warning "Download attempt $i failed; retrying..."
            Start-Sleep -Seconds (2 * $i)
        }
    }
}

function Remove-DirRetry {
    param([string]$Path, [int]$Attempts = 4, [switch]$Soft)
    for ($i = 0; $i -lt $Attempts; $i++) {
        if (-not (Test-Path $Path)) { return $true }
        try {
            Get-ChildItem -LiteralPath $Path -Recurse -Force -ErrorAction SilentlyContinue | ForEach-Object { $_.Attributes = 'Normal' }
            # -Soft keeps deleting everything that is not locked instead of
            # aborting on the first file another app still has open.
            $errAction = if ($Soft) { 'SilentlyContinue' } else { 'Stop' }
            Remove-Item -LiteralPath $Path -Recurse -Force -ErrorAction $errAction
            if (-not (Test-Path $Path)) { return $true }
        } catch {
            if (-not $Soft -and $i -eq $Attempts - 1) { throw }
        }
        if ($i -lt $Attempts - 1) { Start-Sleep -Seconds 2 }
    }
    return (-not (Test-Path $Path))
}

$repo = "praneethkpk/Lumen"
$target = Join-Path $env:LOCALAPPDATA 'Programs\Lumen'
$log = Join-Path $env:LOCALAPPDATA 'Lumen\lumen.log'

Write-Host "Lumen installer" -ForegroundColor Cyan
Write-Host "===============" -ForegroundColor Cyan

function Stop-LumenInstall {
    # Never kill a running instance during an upgrade.
    $prefix = [IO.Path]::GetFullPath($target) + '\'
    $active = Get-Process -ErrorAction SilentlyContinue | Where-Object {
        $_.Path -and $_.Path.StartsWith($prefix, [StringComparison]::OrdinalIgnoreCase)
    }
    if ($active) { throw "Quit Lumen from the tray before upgrading." }
}

# --- Obtain the zip (local file or GitHub release) -------------------------
$downloadPath = $ZipPath
if (-not $downloadPath -and -not $ImagePath) {
    $headers = @{ "Accept" = "application/vnd.github.v3+json" }
    if ($Version -eq "latest") {
        $release = Invoke-RestMethod -Uri "https://api.github.com/repos/$repo/releases/latest" -Headers $headers
    } else {
        $release = Invoke-RestMethod -Uri "https://api.github.com/repos/$repo/releases/tags/v$Version" -Headers $headers
    }
    $ver = $release.tag_name.TrimStart('v')
    Write-Host "Found version: $ver" -ForegroundColor Green

    $asset = $release.assets | Where-Object { $_.name -eq "lumen-$ver-windows-x64.zip" } | Select-Object -First 1
    if (!$asset -or $ver -notmatch '^\d+\.\d+\.\d+(-beta\.\d+)?$') {throw 'Missing Windows x64 ZIP'}
    if ($asset.digest -notmatch '^sha256:([a-f0-9]{64})$') {
        throw 'Missing GitHub asset digest. Download a verified release from the releases page.'
    }
    $published = $Matches[1]
    if ($Sha256 -and $published -ne $Sha256) { throw 'Unexpected published digest' }
    $Sha256 = $published
    $downloadPath = Join-Path $env:TEMP $asset.name
    Get-File -Uri $asset.browser_download_url -OutFile $downloadPath -ExpectedSize $asset.size
}

if ($downloadPath -and $Sha256) {
    if ((Get-FileHash -LiteralPath $downloadPath -Algorithm SHA256).Hash -ne $Sha256) {
        throw 'Installer SHA-256 mismatch. Existing installation unchanged.'
    }
}

# Stage and validate the new image before touching the last working installation.
if ($downloadPath -or $ImagePath) {
    $parent = Split-Path $target
    New-Item -ItemType Directory -Force $parent | Out-Null
    $id = [guid]::NewGuid().ToString('N')
    $staging = Join-Path $parent "lumen-stage-$id"
    $backup = Join-Path $parent "lumen-backup-$id"
    New-Item -ItemType Directory $staging | Out-Null
    try {
        if ($ImagePath) {
            $source = Join-Path $staging 'Lumen'
            Copy-Item -LiteralPath $ImagePath -Destination $source -Recurse
        } else {
            Expand-Archive -LiteralPath $downloadPath -DestinationPath $staging -Force
            $exeFound = Get-ChildItem -LiteralPath $staging -Recurse -File |
                Where-Object { $_.Name -eq 'Lumen.exe' } | Select-Object -First 1
            if (-not $exeFound) { throw "Lumen.exe not found inside $downloadPath" }
            $source = $exeFound.Directory.FullName
        }
        foreach ($part in @('Lumen.exe', 'runtime\bin\server\jvm.dll', 'app\Lumen.cfg')) {
            if (-not (Test-Path -LiteralPath (Join-Path $source $part) -PathType Leaf)) {
                throw "Incomplete application image: $part is missing"
            }
        }
        $mainJar = Get-ChildItem -LiteralPath (Join-Path $source 'app') -Filter 'lumen-*.jar' -File
        if (-not $mainJar) { throw 'Incomplete application image: Lumen jar is missing' }
        if (Test-Path -LiteralPath $target) {
            Stop-LumenInstall
            Move-Item -LiteralPath $target -Destination $backup
        }
        try {
            Move-Item -LiteralPath $source -Destination $target
        } catch {
            if (Test-Path -LiteralPath $backup) {
                Move-Item -LiteralPath $backup -Destination $target
            }
            throw
        }
        if (Test-Path -LiteralPath $backup) {
            if (-not (Remove-DirRetry $backup -Soft)) { Write-Warning "Previous image retained at $backup" }
        }
        Write-Host "Installed to $target" -ForegroundColor Green
    } finally {
        if (Test-Path -LiteralPath $staging) {
            Remove-Item -LiteralPath $staging -Recurse -Force -ErrorAction SilentlyContinue
        }
    }
}

$exe = Join-Path $target 'Lumen.exe'
if (-not (Test-Path -LiteralPath $exe)) { throw "Install failed: $exe is missing" }

# --- Shortcuts -----------------------------------------------------------------
if (-not $NoShortcut) {
    $shell = New-Object -ComObject WScript.Shell
    $desktopLink = Join-Path ([Environment]::GetFolderPath('Desktop')) 'Lumen.lnk'
    $link = $shell.CreateShortcut($desktopLink)
    $link.TargetPath = $exe
    $link.WorkingDirectory = $target
    $link.Description = 'Lumen'
    $link.Save()

    $startDir = Join-Path ([Environment]::GetFolderPath('Programs')) 'Lumen'
    New-Item -ItemType Directory -Force $startDir | Out-Null
    $menuLink = $shell.CreateShortcut((Join-Path $startDir 'Lumen.lnk'))
    $menuLink.TargetPath = $exe
    $menuLink.WorkingDirectory = $target
    $menuLink.Description = 'Lumen'
    $menuLink.Save()
    Write-Host "Shortcuts created (Desktop, Start Menu)"
}

if (-not $NoAutostart) {
    $startup = [Environment]::GetFolderPath('Startup')
    $shell = New-Object -ComObject WScript.Shell
    $autoLink = $shell.CreateShortcut((Join-Path $startup 'Lumen.lnk'))
    $autoLink.TargetPath = $exe
    $autoLink.WorkingDirectory = $target
    $autoLink.Description = 'Lumen'
    $autoLink.Save()
    Write-Host "Autostart enabled"
}

# --- Launch and wait until the hotkey is live -----------------------------------
if (-not $NoLaunch) {
    $started = Get-Date
    Start-Process $exe -WindowStyle Hidden
    $deadline = (Get-Date).AddSeconds(30)
    while ((Get-Date) -lt $deadline) {
        if ((Test-Path $log) -and ((Get-Item $log).LastWriteTime -ge $started) -and (Select-String -Path $log -Pattern 'hotkey. registered' -Quiet -ErrorAction SilentlyContinue)) { break }
        Start-Sleep -Milliseconds 100
    }
    if (Test-Path $log) { Get-Content $log -ErrorAction SilentlyContinue | Select-Object -Last 10 }
}

Write-Host ""
Write-Host "Lumen installed!" -ForegroundColor Green
Write-Host "Press ALT+SPACE to open (fallbacks: Ctrl+Alt+Space, Ctrl+Shift+Space, Alt+backtick)" -ForegroundColor Cyan
Write-Host "Config: $env:LOCALAPPDATA\Lumen\config.json"
Write-Host "Logs:   $log"
