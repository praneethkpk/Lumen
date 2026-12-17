param(
    [switch]$NoLaunch,
    [switch]$NoAutostart
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$source = Join-Path $root 'dist\Lumen'
if (-not (Test-Path -LiteralPath (Join-Path $source 'Lumen.exe'))) {
    throw "Build first: scripts\build-installer.ps1"
}

& (Join-Path $root 'install.ps1') -ImagePath $source -NoShortcut -NoLaunch:$NoLaunch -NoAutostart:$NoAutostart
