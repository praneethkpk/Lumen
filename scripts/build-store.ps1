param(
    [Parameter(Mandatory)][version]$Version,
    [string]$Image='dist/Lumen', [string]$Output='dist/store',
    [string]$Identity=$env:LUMEN_STORE_IDENTITY,
    [string]$Publisher=$env:LUMEN_STORE_PUBLISHER,
    [string]$PublisherName=$env:LUMEN_STORE_PUBLISHER_NAME,
    [string]$DisplayName='Lumen', [string]$MakeAppx, [switch]$TestIdentity
)
$ErrorActionPreference='Stop'
if ($TestIdentity) {
    $Identity='Lumen.DesktopSmoke'
    $Publisher='CN=Lumen Desktop Smoke Test'
    $PublisherName=$DisplayName='Lumen Test'
}
if ($Identity -notmatch '^[a-zA-Z0-9.-]{3,50}$' -or $Publisher -notmatch '^CN=.+' -or
    [string]::IsNullOrWhiteSpace($PublisherName) -or [string]::IsNullOrWhiteSpace($DisplayName)) {
    throw 'Supply Partner Center identity, publisher DN and publisher display name or use -TestIdentity.'
}
if ($Version.Major -lt 1 -or $Version.Build -lt 0 -or $Version.Revision -ne 0 -or
    [Math]::Max([Math]::Max($Version.Major,$Version.Minor),$Version.Build) -gt 65535) {
    throw 'Provide a four-part Store version such as 1.0.1.0 with revision zero.'
}
if (!$MakeAppx) {
    $kit=Join-Path ([Environment]::GetFolderPath('ProgramFilesX86')) 'Windows Kits\10\bin'
    $MakeAppx=Get-ChildItem "$kit\*\x64\makeappx.exe" | Sort-Object FullName -Descending |
        Select-Object -First 1 -ExpandProperty FullName
}
if (!$MakeAppx) {throw 'Install Windows SDK or pass -MakeAppx.'}
foreach ($part in 'app/Lumen.cfg','runtime/bin/java.exe','Lumen.exe') {
    if (!(Test-Path -LiteralPath "$Image/$part" -PathType Leaf)) {throw "Missing $part"}
}
$dest=(New-Item -Type Directory -Force $Output).FullName
$file=Join-Path $dest "$Identity-$Version-x64.msix"
if (Test-Path -LiteralPath $file) {throw 'Output already exists. Increment version or use a fresh output directory.'}
$work=(New-Item -Type Directory (Join-Path $env:TEMP ('LumenStore-'+[guid]::NewGuid()))).FullName
try {
    foreach ($part in 'app','runtime','Lumen.exe') {
        Copy-Item -LiteralPath "$Image/$part" -Destination $work -Recurse
    }
    $cfg=Join-Path $work 'app/Lumen.cfg'
    if (!(Select-String -LiteralPath $cfg -SimpleMatch '[JavaOptions]')) {throw 'Invalid launcher configuration'}
    [IO.File]::AppendAllText($cfg,[Environment]::NewLine+'java-options=-Dlumen.store=true'+[Environment]::NewLine)
    $art=(New-Item -Type Directory "$work/Assets").FullName
    Add-Type -AssemblyName System.Drawing
    $icon=[Drawing.Icon]::new((Resolve-Path "$PSScriptRoot/../assets/lumen.ico").Path,256,256)
    try {
        $bitmap=$icon.ToBitmap()
        foreach ($size in 44,50,150) {
            $logo=[Drawing.Bitmap]::new($bitmap,$size,$size)
            $logo.Save("$art/$size.png",[Drawing.Imaging.ImageFormat]::Png)
            $logo.Dispose()
        }
        $bitmap.Dispose()
    } finally { $icon.Dispose() }
    [xml]$manifest=Get-Content "$PSScriptRoot/store-manifest.xml" -Raw
    $manifest.Package.Identity.SetAttribute('Name',$Identity)
    $manifest.Package.Identity.SetAttribute('Publisher',$Publisher)
    $manifest.Package.Identity.SetAttribute('Version',$Version.ToString())
    $manifest.Package.Properties.DisplayName=$DisplayName
    $manifest.Package.Properties.PublisherDisplayName=$PublisherName
    $app=$manifest.Package.Applications.Application
    $app.VisualElements.SetAttribute('DisplayName',$DisplayName)
    $app.Extensions.Extension.StartupTask.SetAttribute('DisplayName',$DisplayName)
    $manifest.Save("$work/AppxManifest.xml")
    & $MakeAppx pack /d $work /p $file /h SHA256 /o
    if ($LASTEXITCODE) {throw 'MakeAppx failed'}
    Get-FileHash -LiteralPath $file
} finally {
    $temp=[IO.Path]::GetFullPath($env:TEMP).TrimEnd('\')
    if ([IO.Path]::GetDirectoryName($work) -eq $temp -and [IO.Path]::GetFileName($work) -match '^LumenStore-[0-9a-f-]{36}$') {
        Remove-Item -LiteralPath $work -Recurse -Force
    }
}
