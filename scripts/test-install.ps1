param([Parameter(Mandatory)][string]$ZipPath, [string]$PreviousZip)

# Exercise the real installer under a disposable profile. Never launch, register
# shortcuts, or modify the interactive user's startup entries.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$installer = Join-Path $root 'install.ps1'
$archive = (Resolve-Path -LiteralPath $ZipPath).Path
$profileRoot = Join-Path $root ('target\install-test-' + [guid]::NewGuid().ToString('N'))
$original = $env:LOCALAPPDATA
$options = @{ NoLaunch = $true; NoAutostart = $true; NoShortcut = $true }
try {
    New-Item -ItemType Directory -Path $profileRoot -Force | Out-Null
    $env:LOCALAPPDATA = $profileRoot
    $first = if ($PreviousZip) { (Resolve-Path $PreviousZip).Path } else { $archive }
    & $installer @options -ZipPath $first
    $app = Join-Path $profileRoot 'Programs\Lumen'
    $exe = Join-Path $app 'Lumen.exe'
    $hash = (Get-FileHash -LiteralPath $exe).Hash
    $data = Join-Path $profileRoot 'Lumen'
    New-Item -ItemType Directory -Path $data | Out-Null
    $settings = Join-Path $data 'config.json'
    Set-Content -LiteralPath $settings -Value '{"hotkey":"CTRL+SPACE"}'
    $obsolete = Join-Path $app 'old.txt'
    Set-Content -LiteralPath $obsolete -Value 'previous version'
    try {
        & $installer @options -ZipPath $archive -Sha256 ('0' * 64)
        throw 'Invalid digest accepted'
    } catch {
        if ($_.Exception.Message -notlike '*SHA-256 mismatch*') { throw }
    }
    $bad = Join-Path $profileRoot 'incomplete'
    New-Item -ItemType Directory -Path $bad | Out-Null
    try {
        & $installer @options -ImagePath $bad
        throw 'Incomplete image accepted'
    } catch {
        if ($_.Exception.Message -notlike 'Incomplete application image*') { throw }
    }
    if ((Get-FileHash -LiteralPath $exe).Hash -ne $hash -or !(Test-Path -LiteralPath $obsolete)) {
        throw 'Invalid update damaged existing image'
    }
    & $installer @options -ZipPath $archive -Sha256 (Get-FileHash $archive).Hash
    $version = (Get-Content "$root/src/main/resources/version.txt" -Raw).Trim()
    if (!(Test-Path "$app/app/lumen-$version.jar") -or !(Test-Path $exe) -or (Test-Path -LiteralPath $obsolete)) {
        throw 'Upgrade failed to replace image'
    }
    if ((Get-Content -LiteralPath $settings) -ne '{"hotkey":"CTRL+SPACE"}') { throw 'Lost settings' }
    Write-Host 'PASS: fresh install, invalid hash and image rejection, upgrade, settings retention'
} finally {
    $env:LOCALAPPDATA = $original
    $resolved = (Resolve-Path -LiteralPath $profileRoot).Path
    if ((Split-Path $resolved -Parent) -eq (Join-Path $root 'target') -and
        (Split-Path $resolved -Leaf) -match '^install-test-[0-9a-f]{32}$') {
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
